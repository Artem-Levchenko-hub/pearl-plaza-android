package ru.pearl.walk;

import android.Manifest;
import android.annotation.SuppressLint;
import android.content.Context;
import android.content.pm.PackageManager;
import android.media.AudioFormat;
import android.media.AudioRecord;
import android.media.MediaRecorder;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;

import org.json.JSONException;
import org.json.JSONObject;
import org.vosk.LibVosk;
import org.vosk.LogLevel;
import org.vosk.Model;
import org.vosk.Recognizer;

import java.io.File;
import java.io.IOException;
import java.util.Arrays;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/** Main-thread lifecycle for offline recognition while a nearby NPC can respond. */
final class NpcVoiceInput implements AutoCloseable {
    enum Status { IDLE, LOADING, LISTENING, PERMISSION_REQUIRED, UNAVAILABLE }

    interface Listener {
        void onStatus(Status status);
        void onPhrase(String text);
    }

    private static final int SAMPLE_RATE = 16_000;
    private static final int BLOCK_SAMPLES = SAMPLE_RATE / 25;
    private static final int MAX_PHRASE_CHARS = 160;
    private static final long DEVICE_RETRY_DELAY_MS = 400;

    private final Context context;
    private final Object microphoneStartGate = new Object();
    private final Handler main = new Handler(Looper.getMainLooper());
    private final ExecutorService capture = Executors.newSingleThreadExecutor(
            work -> new Thread(work, "NPC voice capture"));
    private final ExecutorService stopAudio = Executors.newSingleThreadExecutor(
            work -> new Thread(work, "NPC voice stop"));

    private volatile Session current;
    private Listener listener;
    private Status status = Status.IDLE;
    private boolean requested;
    private boolean deviceRetryUsed;
    private boolean closed;

    NpcVoiceInput(Context context, Listener listener) {
        this.context = context.getApplicationContext();
        this.listener = listener;
    }

    /** Call from the main thread with the combined foreground and proximity gate. */
    void setListening(boolean enabled) {
        if (closed || requested == enabled) return;
        requested = enabled;
        if (!enabled) {
            cancelSession();
            setStatus(Status.IDLE);
            return;
        }
        if (!hasPermission()) {
            setStatus(Status.PERMISSION_REQUIRED);
            return;
        }

        deviceRetryUsed = false;
        startSession();
    }

    private void startSession() {
        Session session = new Session();
        current = session;
        capture.execute(() -> recognize(session));
        setStatus(Status.LOADING);
    }

    @Override public void close() {
        if (closed) return;
        closed = true;
        listener = null;
        cancelSession();
        main.removeCallbacksAndMessages(null);
        capture.shutdownNow();
        stopAudio.shutdown();
    }

    private void cancelSession() {
        Session session;
        synchronized (microphoneStartGate) {
            // Once this returns, the canceled session cannot start recording.
            session = current;
            current = null;
        }
        if (session != null) {
            main.removeCallbacksAndMessages(session);
            stopAudio.execute(session::stopMicrophone);
        }
    }

    private void onAudioDeviceLost(Session session) {
        main.post(() -> {
            if (current != session) return;
            if (!hasPermission()) {
                setStatus(Status.PERMISSION_REQUIRED);
                return;
            }
            if (deviceRetryUsed) {
                setStatus(Status.UNAVAILABLE);
                return;
            }

            deviceRetryUsed = true;
            main.postAtTime(() -> {
                if (current != session) return;
                if (hasPermission()) startSession();
                else setStatus(Status.PERMISSION_REQUIRED);
            }, session, SystemClock.uptimeMillis() + DEVICE_RETRY_DELAY_MS);
            setStatus(Status.LOADING);
        });
    }

    private boolean hasPermission() {
        return context.checkSelfPermission(Manifest.permission.RECORD_AUDIO)
                == PackageManager.PERMISSION_GRANTED;
    }

    private void setStatus(Status next) {
        if (status == next) return;
        status = next;
        listener.onStatus(next);
    }

    private void postStatus(Session session, Status next) {
        if (current != session) return;
        main.post(() -> {
            if (current == session) setStatus(next);
        });
    }

    private void postPhrase(Session session, String phrase) {
        if (current != session) return;
        main.post(() -> {
            if (current == session && hasPermission()) listener.onPhrase(phrase);
        });
    }

    private void recognize(Session session) {
        if (current != session) return;
        try {
            File directory = NpcVoiceModel.install(context, () -> current == session);
            if (current != session) return;
            if (!hasPermission()) {
                postStatus(session, Status.PERMISSION_REQUIRED);
                return;
            }

            LibVosk.setLogLevel(LogLevel.WARNINGS);
            try (Model model = new Model(directory.getPath())) {
                if (current != session) return;
                try (Recognizer recognizer = new Recognizer(model, SAMPLE_RATE)) {
                    record(session, recognizer);
                }
            }
        } catch (SecurityException denied) {
            postStatus(session, Status.PERMISSION_REQUIRED);
        } catch (IOException | RuntimeException | LinkageError failure) {
            postStatus(session, hasPermission() ? Status.UNAVAILABLE : Status.PERMISSION_REQUIRED);
        }
    }

    @SuppressLint("MissingPermission") // Permission is checked before construction and recording.
    private void record(Session session, Recognizer recognizer) throws IOException {
        if (current != session) return;
        if (!hasPermission()) throw new SecurityException();
        int minBytes = AudioRecord.getMinBufferSize(
                SAMPLE_RATE, AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT);
        if (minBytes <= 0) throw new IOException("Unsupported microphone format");
        AudioRecord microphone = new AudioRecord(MediaRecorder.AudioSource.VOICE_RECOGNITION,
                SAMPLE_RATE, AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT,
                Math.max(minBytes, BLOCK_SAMPLES * Short.BYTES * 4));

        short[] samples = new short[BLOCK_SAMPLES];
        try {
            if (microphone.getState() != AudioRecord.STATE_INITIALIZED) {
                throw new IOException("Microphone did not initialize");
            }
            if (!session.startMicrophone(microphone)) return;
            postStatus(session, Status.LISTENING);

            int filled = 0;
            while (current == session) {
                // A silent or stalled driver must not keep the capture worker inside read().
                int count = microphone.read(samples, filled, samples.length - filled,
                        AudioRecord.READ_NON_BLOCKING);
                if (current != session) break;
                if (count == AudioRecord.ERROR_DEAD_OBJECT) {
                    onAudioDeviceLost(session);
                    return;
                }
                if (count < 0) throw new IOException("Microphone read failed: " + count);
                if (count == 0) {
                    SystemClock.sleep(16);
                    continue;
                }

                filled += count;
                if (filled < samples.length) continue;
                filled = 0;
                if (recognizer.acceptWaveForm(samples, samples.length) && current == session) {
                    String phrase = finalPhrase(recognizer.getResult());
                    if (!phrase.isEmpty()) postPhrase(session, phrase);
                }
            }
        } finally {
            Arrays.fill(samples, (short) 0);
            session.releaseMicrophone(microphone);
        }
    }

    static String finalPhrase(String json) {
        if (json == null) return "";
        try {
            String phrase = new JSONObject(json).optString("text", "").trim();
            if (phrase.length() <= MAX_PHRASE_CHARS) return phrase;
            int end = MAX_PHRASE_CHARS;
            if (Character.isHighSurrogate(phrase.charAt(end - 1))) end--;
            return phrase.substring(0, end).trim();
        } catch (JSONException malformed) {
            return "";
        }
    }

    private final class Session {
        private AudioRecord microphone;

        @SuppressLint("MissingPermission") // Recheck after model loading on the capture thread.
        synchronized boolean startMicrophone(AudioRecord input) throws IOException {
            if (current != this) return false;
            if (!hasPermission()) throw new SecurityException();
            synchronized (microphoneStartGate) {
                if (current != this) return false;
                microphone = input;
                input.startRecording();
            }
            if (current != this) return false; // The capture finally block stops and releases input.
            if (input.getRecordingState() != AudioRecord.RECORDSTATE_RECORDING) {
                throw new IOException("Microphone did not start");
            }
            return true;
        }

        synchronized void stopMicrophone() {
            if (microphone == null) return;
            try {
                if (microphone.getRecordingState() == AudioRecord.RECORDSTATE_RECORDING) {
                    microphone.stop();
                }
            } catch (IllegalStateException unavailable) {
                // The capture worker still releases an invalidated audio device.
            }
        }

        synchronized void releaseMicrophone(AudioRecord input) {
            stopMicrophone();
            microphone = null;
            input.release();
        }
    }
}
