package ru.pearl.walk;

import android.app.Activity;
import android.app.Instrumentation;
import android.os.Bundle;
import android.os.Debug;
import android.os.Process;
import android.os.SystemClock;

import org.vosk.LibVosk;
import org.vosk.LogLevel;
import org.vosk.Model;
import org.vosk.Recognizer;

import java.io.DataInputStream;
import java.io.EOFException;
import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.util.concurrent.BlockingQueue;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;

/** Run with validation/voice-smoke/run.sh on a disposable API 28 cloud emulator. */
public final class NpcVoiceSmoke extends Instrumentation {
    private final BlockingQueue<NpcVoiceInput.Status> states = new LinkedBlockingQueue<>();
    private final AtomicInteger phrases = new AtomicInteger();
    private NpcVoiceInput voice;
    private boolean denied;

    @Override public void onCreate(Bundle args) {
        super.onCreate(args);
        denied = "denied".equals(args.getString("mode"));
        start();
    }

    @Override public void onStart() {
        Bundle result = new Bundle();
        try {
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
        expect(NpcVoiceInput.Status.IDLE);
        awaitRelease(first);
        result.putLong("gate_to_release_ms", SystemClock.elapsedRealtime() - stopping);
        waitForIdleSync();
        require(phrases.get() == before, "Stale final result reached the listener");

        // Cancel while loading, then re-enter. Only the latest capture may start.
        runOnMainSync(() -> {
            voice.setListening(true);
            voice.setListening(false);
        });
        expect(NpcVoiceInput.Status.LOADING);
        expect(NpcVoiceInput.Status.IDLE);
        Object last = startCapture();
        runOnMainSync(voice::close);
        awaitRelease(last);
        waitForIdleSync();
        require(states.isEmpty(), "Unexpected status after cancellation/close: " + states);
        require(session() == null, "Controller retained the closed capture session");
        Field worker = NpcVoiceInput.class.getDeclaredField("capture");
        worker.setAccessible(true);
        require(((ExecutorService) worker.get(voice)).awaitTermination(5, TimeUnit.SECONDS),
                "Native model worker did not exit after close");
        result.putLong("released_pss_kib", Debug.getPss());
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
        Field current = NpcVoiceInput.class.getDeclaredField("current");
        current.setAccessible(true);
        return current.get(voice);
    }

    private static Object microphone(Object session) throws Exception {
        Field field = session.getClass().getDeclaredField("microphone");
        field.setAccessible(true);
        synchronized (session) {
            return field.get(session);
        }
    }

    private static void awaitRelease(Object session) throws Exception {
        long end = SystemClock.elapsedRealtime() + 2_500;
        while (microphone(session) != null && SystemClock.elapsedRealtime() < end) {
            SystemClock.sleep(5);
        }
        require(microphone(session) == null, "AudioRecord was not released within 2.5 s");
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
