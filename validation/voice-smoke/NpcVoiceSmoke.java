package ru.pearl.walk;

import android.app.Activity;
import android.app.Instrumentation;
import android.media.AudioFormat;
import android.media.AudioRecord;
import android.media.MediaRecorder;
import android.os.Bundle;
import android.os.Debug;
import android.os.Handler;
import android.os.Looper;
import android.os.Process;
import android.os.SystemClock;

import org.vosk.LibVosk;
import org.vosk.LogLevel;
import org.vosk.Model;
import org.vosk.Recognizer;

import java.io.DataInputStream;
import java.io.EOFException;
import java.lang.reflect.Constructor;
import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.util.Map;
import java.util.concurrent.BlockingQueue;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.FutureTask;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;

/** Run with validation/voice-smoke/run.sh on a disposable API 28 cloud emulator. */
public final class NpcVoiceSmoke extends Instrumentation {
    private static final long SNAPSHOT_DELAY_MS = 2_000;
    private static final long RELEASE_DEADLINE_MS = 2_500;
    private static final int MAX_WORKER_FRAMES = 10;

    private final BlockingQueue<NpcVoiceInput.Status> states = new LinkedBlockingQueue<>();
    private final AtomicInteger phrases = new AtomicInteger();
    private NpcVoiceInput voice;
    private boolean denied;
    private boolean decodeOnly;

    @Override public void onCreate(Bundle args) {
        super.onCreate(args);
        String mode = args == null ? null : args.getString("mode");
        denied = "denied".equals(mode);
        decodeOnly = "decode".equals(mode);
        start();
    }

    @Override public void onStart() {
        Bundle result = new Bundle();
        try {
            if (!decodeOnly) {
                runOnMainSync(() -> voice = new NpcVoiceInput(getTargetContext(),
                        new NpcVoiceInput.Listener() {
                            @Override public void onStatus(NpcVoiceInput.Status status) {
                                states.add(status);
                            }

                            @Override public void onPhrase(String text) {
                                phrases.incrementAndGet();
                            }
                        }));
                if (denied) {
                    runOnMainSync(() -> voice.setListening(true));
                    expect(NpcVoiceInput.Status.PERMISSION_REQUIRED);
                    require(session() == null, "Denied request created a capture session");
                    runOnMainSync(() -> voice.setListening(false));
                    expect(NpcVoiceInput.Status.IDLE);
                } else {
                    exerciseCapture(result);
                }
            }
            if (!denied) {
                decodeSyntheticRussian();
                result.putString("offline_pcm", "Russian endpoint recognized from packaged model");
            }
            result.putString("voice_smoke", "PASS");
        } catch (Throwable e) {
            result.putString("voice_smoke", "FAIL");
            result.putString("failure", e.toString());
        } finally {
            if (voice != null) runOnMainSync(voice::close);
        }
        finish("PASS".equals(result.getString("voice_smoke"))
                ? Activity.RESULT_OK : Activity.RESULT_CANCELED, result);
    }

    private void exerciseCapture(Bundle result) throws Exception {
        result.putLong("idle_pss_kib", Debug.getPss());
        result.putLong("idle_cpu_ms_per_second", cpuForOneSecond());
        long started = SystemClock.elapsedRealtime();
        Object first = startCapture();
        result.putLong("first_start_ms", SystemClock.elapsedRealtime() - started);
        result.putLong("active_pss_kib", Debug.getPss());
        result.putLong("active_cpu_ms_per_second", cpuForOneSecond());

        // Queue a final result on main and turn off the gate before main can deliver it.
        Method post = NpcVoiceInput.class.getDeclaredMethod("postPhrase", first.getClass(), String.class);
        post.setAccessible(true);
        int before = phrases.get();
        long stopping = SystemClock.elapsedRealtime();
        runOnMainSync(() -> {
            try {
                post.invoke(voice, first, "проверка старой фразы");
            } catch (ReflectiveOperationException e) {
                throw new AssertionError(e);
            }
            voice.setListening(false);
        });
        long gateOff = SystemClock.elapsedRealtime();
        expect(NpcVoiceInput.Status.IDLE);
        awaitRelease(first, gateOff, "gate_off", result);
        result.putLong("gate_to_release_ms", SystemClock.elapsedRealtime() - stopping);
        waitForIdleSync();
        require(phrases.get() == before, "Stale final result reached the listener");

        exercisePauseDuringStart();
        result.putString("pause_during_start", "No native start after pause returned");

        // Cancel while loading, then re-enter. Only the latest capture may start.
        runOnMainSync(() -> {
            voice.setListening(true);
            voice.setListening(false);
        });
        expect(NpcVoiceInput.Status.LOADING);
        expect(NpcVoiceInput.Status.IDLE);
        Object last = exerciseDeviceLoss();
        result.putString("device_loss", "Canceled retry stayed idle; live retry opened once");
        runOnMainSync(voice::close);
        awaitRelease(last, SystemClock.elapsedRealtime(), "close", result);
        waitForIdleSync();
        require(states.isEmpty(), "Unexpected status after cancellation/close: " + states);
        require(session() == null, "Controller retained the closed capture session");
        Field worker = accessibleField(NpcVoiceInput.class, "capture");
        require(((ExecutorService) worker.get(voice)).awaitTermination(5, TimeUnit.SECONDS),
                "Native model worker did not exit after close");
        result.putLong("released_pss_kib", Debug.getPss());
    }

    private void exercisePauseDuringStart() throws Exception {
        Object pending = armPendingSession();
        Class<?> sessionType = pending.getClass();
        Method start = sessionType.getDeclaredMethod("startMicrophone", AudioRecord.class);
        Method release = sessionType.getDeclaredMethod("releaseMicrophone", AudioRecord.class);
        start.setAccessible(true);
        release.setAccessible(true);

        CountDownLatch startEntered = new CountDownLatch(1);
        CountDownLatch allowNativeStart = new CountDownLatch(1);
        CountDownLatch pauseEntered = new CountDownLatch(1);
        CountDownLatch pauseReturned = new CountDownLatch(1);
        AtomicBoolean startedAfterPause = new AtomicBoolean();
        AtomicReference<ReflectiveOperationException> startFailure = new AtomicReference<>();
        int buffers = AudioRecord.getMinBufferSize(16000, AudioFormat.CHANNEL_IN_MONO,
                AudioFormat.ENCODING_PCM_16BIT);
        AudioRecord microphone = new AudioRecord(MediaRecorder.AudioSource.VOICE_RECOGNITION,
                16000, AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT,
                Math.max(4096, buffers)) {
            @Override public void startRecording() {
                startEntered.countDown();
                try {
                    require(allowNativeStart.await(5, TimeUnit.SECONDS), "Start probe timed out");
                } catch (InterruptedException interrupted) {
                    throw new AssertionError(interrupted);
                }
                startedAfterPause.set(pauseReturned.getCount() == 0);
                super.startRecording();
            }
        };

        Thread opening = new Thread(() -> {
            try {
                try {
                    start.invoke(pending, microphone);
                } finally {
                    release.invoke(pending, microphone);
                }
            } catch (ReflectiveOperationException failure) {
                startFailure.set(failure);
            }
        }, "voice start race probe");
        opening.start();
        try {
            require(startEntered.await(5, TimeUnit.SECONDS), "Start probe did not enter");
            new Handler(Looper.getMainLooper()).post(() -> {
                pauseEntered.countDown();
                voice.setListening(false);
                pauseReturned.countDown();
            });
            require(pauseEntered.await(5, TimeUnit.SECONDS), "Pause probe did not enter");
            boolean returnedEarly = pauseReturned.await(200, TimeUnit.MILLISECONDS);
            allowNativeStart.countDown();
            require(pauseReturned.await(5, TimeUnit.SECONDS), "Pause did not return");
            require(!returnedEarly && !startedAfterPause.get(),
                    "A native microphone start occurred after pause returned");
        } finally {
            allowNativeStart.countDown();
            opening.join(5_000);
        }
        require(!opening.isAlive(), "Start probe leaked its worker");
        require(startFailure.get() == null, "Start probe failed: " + startFailure.get());
        require(session() == null, "Pause retained its capture session");
    }

    private Object exerciseDeviceLoss() throws Exception {
        Object abandoned = armPendingSession();
        Method lost = NpcVoiceInput.class.getDeclaredMethod("onAudioDeviceLost", abandoned.getClass());
        lost.setAccessible(true);
        lost.invoke(voice, abandoned);
        expect(NpcVoiceInput.Status.LOADING);
        runOnMainSync(() -> voice.setListening(false));
        expect(NpcVoiceInput.Status.IDLE);
        SystemClock.sleep(500);
        require(session() == null && states.isEmpty(), "Retry escaped a canceled gate");

        Object waiting = armPendingSession();
        lost.invoke(voice, waiting);
        expect(NpcVoiceInput.Status.LOADING);
        expect(NpcVoiceInput.Status.LISTENING);
        Object restarted = session();
        require(restarted != null && restarted != waiting && microphone(restarted) != null,
                "Dead-device retry did not open a fresh capture");
        lost.invoke(voice, restarted);
        expect(NpcVoiceInput.Status.UNAVAILABLE);
        return restarted;
    }

    private Object armPendingSession() throws Exception {
        Class<?> type = Class.forName(NpcVoiceInput.class.getName() + "$Session");
        Constructor<?> constructor = type.getDeclaredConstructor(NpcVoiceInput.class);
        constructor.setAccessible(true);
        Object pending = constructor.newInstance(voice);
        Field current = accessibleField(NpcVoiceInput.class, "current");
        Field requested = accessibleField(NpcVoiceInput.class, "requested");
        Field retryUsed = accessibleField(NpcVoiceInput.class, "deviceRetryUsed");
        AtomicReference<IllegalAccessException> failure = new AtomicReference<>();
        runOnMainSync(() -> {
            try {
                if (current.get(voice) != null) throw new IllegalAccessException("Busy controller");
                current.set(voice, pending);
                requested.setBoolean(voice, true);
                retryUsed.setBoolean(voice, false);
            } catch (IllegalAccessException error) {
                failure.set(error);
            }
        });
        if (failure.get() != null) throw failure.get();
        return pending;
    }

    private static Field accessibleField(Class<?> type, String name) throws NoSuchFieldException {
        Field field = type.getDeclaredField(name);
        field.setAccessible(true);
        return field;
    }

    private Object startCapture() throws Exception {
        runOnMainSync(() -> voice.setListening(true));
        expect(NpcVoiceInput.Status.LOADING);
        expect(NpcVoiceInput.Status.LISTENING);
        Object active = session();
        require(active != null && microphone(active) != null, "Missing active microphone");
        return active;
    }

    private Object session() throws Exception {
        return accessibleField(NpcVoiceInput.class, "current").get(voice);
    }

    private static Object microphone(Object session) throws Exception {
        Field field = accessibleField(session.getClass(), "microphone");
        synchronized (session) {
            return field.get(session);
        }
    }

    private static void awaitRelease(Object session, long gateOff, String phase, Bundle result)
            throws Exception {
        // The probe may wait for the Session monitor. The instrumentation thread keeps the deadline.
        FutureTask<Long> release = new FutureTask<>(() -> {
            while (!Thread.currentThread().isInterrupted() && microphone(session) != null) {
                Thread.sleep(5);
            }
            return SystemClock.elapsedRealtime();
        });
        Thread probe = new Thread(release, "voice release probe");
        probe.setDaemon(true);
        probe.start();
        try {
            long releasedAt;
            try {
                releasedAt = release.get(timeUntil(gateOff + SNAPSHOT_DELAY_MS), TimeUnit.MILLISECONDS);
            } catch (TimeoutException delayed) {
                snapshotVoiceWorkers(result, phase, SystemClock.elapsedRealtime() - gateOff);
                try {
                    releasedAt = release.get(timeUntil(gateOff + RELEASE_DEADLINE_MS), TimeUnit.MILLISECONDS);
                } catch (TimeoutException deadline) {
                    throw new AssertionError("AudioRecord was not released within 2.5 s (" + phase + ")");
                }
            }
            require(releasedAt - gateOff <= RELEASE_DEADLINE_MS,
                    "AudioRecord was not released within 2.5 s (" + phase + ")");
        } finally {
            release.cancel(true);
        }
    }

    private static long timeUntil(long elapsedDeadline) {
        return Math.max(0, elapsedDeadline - SystemClock.elapsedRealtime());
    }

    private static void snapshotVoiceWorkers(Bundle result, String phase, long elapsedMs) {
        Map<Thread, StackTraceElement[]> traces = Thread.getAllStackTraces();
        String prefix = "voice_watchdog_" + phase + "_";
        result.putLong(prefix + "ms", elapsedMs);
        result.putString(prefix + "capture", workerTrace(traces, "NPC voice capture"));
        result.putString(prefix + "stop", workerTrace(traces, "NPC voice stop"));
    }

    private static String workerTrace(Map<Thread, StackTraceElement[]> traces, String name) {
        for (Map.Entry<Thread, StackTraceElement[]> entry : traces.entrySet()) {
            Thread thread = entry.getKey();
            if (!name.equals(thread.getName())) continue;
            StringBuilder stack = new StringBuilder(thread.getState().name());
            StackTraceElement[] frames = entry.getValue();
            for (int i = 0; i < Math.min(frames.length, MAX_WORKER_FRAMES); i++) {
                StackTraceElement frame = frames[i];
                stack.append(" | ").append(frame.getClassName()).append('#')
                        .append(frame.getMethodName()).append(':').append(frame.getLineNumber());
            }
            return stack.toString();
        }
        return "MISSING";
    }

    private void expect(NpcVoiceInput.Status expected) throws InterruptedException {
        NpcVoiceInput.Status actual = states.poll(30, TimeUnit.SECONDS);
        require(expected == actual, "Expected " + expected + ", got " + actual);
    }

    private static long cpuForOneSecond() {
        long before = Process.getElapsedCpuTime();
        SystemClock.sleep(1000);
        return Process.getElapsedCpuTime() - before;
    }

    private void decodeSyntheticRussian() throws Exception {
        LibVosk.setLogLevel(LogLevel.WARNINGS);
        String modelPath = NpcVoiceModel.install(getTargetContext(), () -> true).getPath();
        try (Model model = new Model(modelPath);
             Recognizer decoder = new Recognizer(model, 16000);
             DataInputStream audio = new DataInputStream(getContext().getAssets().open("russian.pcm"))) {
            short[] pcm = new short[640];
            StringBuilder transcript = new StringBuilder();
            int count;
            do {
                count = 0;
                try {
                    while (count < pcm.length) {
                        short littleEndian = Short.reverseBytes(audio.readShort());
                        pcm[count++] = littleEndian;
                    }
                } catch (EOFException finished) {
                    // The short final block is decoded below.
                }
                if (count != 0 && decoder.acceptWaveForm(pcm, count)) {
                    transcript.append(NpcVoiceInput.finalPhrase(decoder.getResult())).append(' ');
                }
            } while (count != 0);
            require(transcript.toString().contains("привет") && transcript.toString().contains("дела"),
                    "Russian endpoint result did not contain the two expected words");
        }
    }

    private static void require(boolean condition, String failure) {
        if (!condition) throw new AssertionError(failure);
    }
}
