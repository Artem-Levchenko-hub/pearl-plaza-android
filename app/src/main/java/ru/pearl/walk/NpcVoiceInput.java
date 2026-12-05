package ru.pearl.walk;

import android.Manifest;
import android.annotation.SuppressLint;
import android.content.Context;
import android.content.pm.PackageManager;
import android.media.AudioFormat;
import android.media.AudioRecord;
import android.media.MediaRecorder;
import android.media.audiofx.AcousticEchoCanceler;
import android.media.audiofx.NoiseSuppressor;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;

import com.k2fsa.sherpa.onnx.OnlineStream;
import com.k2fsa.sherpa.onnx.Vad;

import java.io.IOException;
import java.util.ArrayDeque;
import java.util.Arrays;
import java.util.concurrent.ArrayBlockingQueue;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;

/** Main-thread lifecycle for offline recognition while a nearby NPC can respond. */
final class NpcVoiceInput implements AutoCloseable {
    enum Status { IDLE, LOADING, LISTENING, PROCESSING, PERMISSION_REQUIRED, UNAVAILABLE }

    interface Listener {
        void onStatus(Status status);
        void onSpeechStarted();
        void onPhrase(String text);
        void onSpeechEnded();
        default void onTranscript(String recognized, String phrase) {}
    }

    private static final int SAMPLE_RATE = RussianSpeech.SAMPLE_RATE;
    private static final int BLOCK_SAMPLES = SAMPLE_RATE / 25;
    private static final int BLOCKS_PER_SECOND = SAMPLE_RATE / BLOCK_SAMPLES;
    private static final int SPEECH_PREROLL_BLOCKS = BLOCKS_PER_SECOND / 2 + 1;
    private static final int MAX_QUEUED_BLOCKS = BLOCKS_PER_SECOND * 24;
    private static final int MAX_PHRASE_CHARS = 160;
    private static final long DEVICE_RETRY_DELAY_MS = 400;

    private static final class AudioBlock {
        final short[] samples;
        final int count;
        final String heardDuring;

        AudioBlock(short[] samples, int count, String heardDuring) {
            this.samples = samples;
            this.count = count;
            this.heardDuring = heardDuring;
        }
    }

    private final Context context;
    private final Object microphoneStartGate = new Object();
    private final Handler main = new Handler(Looper.getMainLooper());
    private final ExecutorService decoder = Executors.newSingleThreadExecutor(
            work -> new Thread(work, "NPC voice recognition"));
    private final ExecutorService capture = Executors.newSingleThreadExecutor(
            work -> new Thread(work, "NPC microphone reader"));
    private final ExecutorService stopAudio = Executors.newSingleThreadExecutor(
            work -> new Thread(work, "NPC voice stop"));

    private volatile Session current;
    private volatile String npcPlayback = "";
    private Listener listener;
    private Status status = Status.IDLE;
    private boolean requested;
    private boolean deviceRetryUsed;
    private boolean closed;
    private RussianSpeech preparedModel; // Owned by the decoder thread.

    NpcVoiceInput(Context context, Listener listener) {
        this.context = context.getApplicationContext();
        this.listener = listener;
    }

    void setNpcPlayback(String line) { npcPlayback = line == null ? "" : line; }

    /** Call from the main thread with the combined foreground and proximity gate. */
    void setListening(boolean enabled) {
        if (enabled) startListening(false);
        else if (!closed && requested) {
            requested = false;
            cancelSession();
            setStatus(Status.IDLE);
        }
    }

    boolean startHold() {
        if (closed || requested) return false;
        startListening(true);
        return true;
    }

    void finishHold() {
        Session session = current;
        if (session == null || !session.holdToTalk || session.finishing) return;
        boolean started;
        synchronized (microphoneStartGate) {
            session.finishing = true;
            started = session.started;
        }
        if (!started) {
            setListening(false);
            return;
        }
        stopAudio.execute(session::stopMicrophone);
        setStatus(Status.PROCESSING);
    }

    private void startListening(boolean holdToTalk) {
        if (closed || requested) return;
        requested = true;
        if (!hasPermission()) {
            setStatus(Status.PERMISSION_REQUIRED);
            return;
        }

        deviceRetryUsed = false;
        startSession(holdToTalk);
    }

    private void startSession(boolean holdToTalk) {
        Session session = new Session(holdToTalk);
        current = session;
        decoder.execute(() -> recognize(session));
        setStatus(Status.LOADING);
    }

    @Override public void close() {
        if (closed) return;
        closed = true;
        listener = null;
        cancelSession();
        main.removeCallbacksAndMessages(null);
        decoder.execute(() -> {
            if (preparedModel != null) preparedModel.close();
        });
        decoder.shutdown();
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
                if (hasPermission()) startSession(false);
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
            if (current == session && !session.finishing) setStatus(next);
        });
    }

    private void postSpeechStart(Session session) {
        if (current != session) return;
        main.post(() -> {
            if (current == session && hasPermission()) listener.onSpeechStarted();
        });
    }

    private void postPhrase(Session session, String recognized, String phrase, boolean alreadySpeaking) {
        if (current != session) return;
        main.post(() -> {
            if (current != session || !hasPermission()) return;
            if (!phrase.isEmpty()) {
                if (!alreadySpeaking) listener.onSpeechStarted();
                listener.onPhrase(phrase);
            }
            if (!recognized.isEmpty()) listener.onTranscript(recognized, phrase);
            if (alreadySpeaking || !phrase.isEmpty()) listener.onSpeechEnded();
        });
    }

    private void recognize(Session session) {
        if (current != session) return;
        try {
            if (!session.holdToTalk && !prepareModel(session)) return;
            record(session);
        } catch (SecurityException denied) {
            recognitionFailed(session, Status.PERMISSION_REQUIRED);
        } catch (IOException | RuntimeException | LinkageError failure) {
            recognitionFailed(session, hasPermission() ? Status.UNAVAILABLE : Status.PERMISSION_REQUIRED);
        }
    }

    private boolean prepareModel(Session session) throws IOException {
        if (current != session) return false;
        if (preparedModel == null) {
            preparedModel = new RussianSpeech(context.getAssets());
        }
        return current == session;
    }

    private void recognitionFailed(Session session, Status failure) {
        if (session.holdToTalk) completeHold(session, "", "", failure);
        else postStatus(session, failure);
    }

    private void completeHold(Session session, String recognized, String phrase, Status next) {
        main.post(() -> {
            if (current != session) return;
            current = null;
            requested = false;
            if (hasPermission()) {
                if (!phrase.isEmpty()) listener.onPhrase(phrase);
                if (!recognized.isEmpty()) listener.onTranscript(recognized, phrase);
            }
            setStatus(next);
        });
    }

    @SuppressLint("MissingPermission") // Permission is checked before construction and recording.
    private void record(Session session) throws IOException {
        if (current != session || session.finishing) return;
        if (!hasPermission()) throw new SecurityException();
        int minBytes = AudioRecord.getMinBufferSize(
                SAMPLE_RATE, AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT);
        if (minBytes <= 0) throw new IOException("Unsupported microphone format");
        boolean echoControlAvailable = AcousticEchoCanceler.isAvailable();
        int source = echoControlAvailable ? MediaRecorder.AudioSource.VOICE_COMMUNICATION : MediaRecorder.AudioSource.VOICE_RECOGNITION;
        AudioRecord microphone = new AudioRecord(source,
                SAMPLE_RATE, AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT,
                Math.max(minBytes, BLOCK_SAMPLES * Short.BYTES * 4));

        ArrayBlockingQueue<AudioBlock> captured = new ArrayBlockingQueue<>(MAX_QUEUED_BLOCKS);
        AcousticEchoCanceler echoControl = null;
        NoiseSuppressor noiseControl = null;
        boolean reading = false;
        try {
            if (microphone.getState() != AudioRecord.STATE_INITIALIZED) {
                throw new IOException("Microphone did not initialize");
            }
            if (echoControlAvailable) echoControl = attachEchoControl(microphone.getAudioSessionId());
            if (session.holdToTalk) noiseControl = attachNoiseControl(microphone.getAudioSessionId());
            if (!session.startMicrophone(microphone)) return;
            capture.execute(() -> readMicrophone(session, microphone, captured));
            reading = true;
            postStatus(session, Status.LISTENING);

            // The hold can begin while the packaged model loads.
            if (prepareModel(session)) decode(session, captured);
        } catch (InterruptedException stopped) {
            Thread.currentThread().interrupt();
        } finally {
            if (noiseControl != null) noiseControl.release();
            if (echoControl != null) echoControl.release();
            if (reading) session.stopMicrophone();
            else session.releaseMicrophone(microphone);
            for (AudioBlock block : captured) {
                if (block.samples != null) Arrays.fill(block.samples, (short) 0);
            }
        }
    }

    private void decode(Session session, ArrayBlockingQueue<AudioBlock> captured)
            throws IOException, InterruptedException {
        Vad detector = preparedModel.newSegmenter();
        OnlineStream held = null;
        ArrayDeque<float[]> preRoll = new ArrayDeque<>(SPEECH_PREROLL_BLOCKS);
        String overlappingPlayback = "";
        boolean playerSpeaking = false;
        boolean streamedSegment = false;
        try {
            if (session.holdToTalk) held = preparedModel.start();
            while (current == session) {
                boolean finished = session.captureFinished && captured.isEmpty();
                if (finished) {
                    if (held == null || !session.finishing) return;
                    // Flush the final partial analysis window without taking any more microphone audio.
                    detector.acceptWaveform(new float[BLOCK_SAMPLES]);
                    detector.flush();
                } else {
                    AudioBlock block = captured.poll(250, TimeUnit.MILLISECONDS);
                    if (current != session) return;
                    if (block == null) continue;
                    if (block.count == AudioRecord.ERROR_DEAD_OBJECT && !session.holdToTalk) {
                        onAudioDeviceLost(session);
                        return;
                    }
                    if (block.count < 0) throw new IOException("Microphone read failed: " + block.count);
                    if (!block.heardDuring.isEmpty() && !playerSpeaking) overlappingPlayback = block.heardDuring;
                    float[] signal = new float[block.count];
                    for (int i = 0; i < block.count; i++) signal[i] = block.samples[i] / 32768f;
                    Arrays.fill(block.samples, (short) 0);
                    detector.acceptWaveform(signal);
                    if (held != null) {
                        if (detector.isSpeechDetected()) {
                            while (!preRoll.isEmpty()) preparedModel.accept(held, preRoll.removeFirst());
                            preparedModel.accept(held, signal);
                            streamedSegment = true;
                        } else {
                            // Keep the start of the next word while the VAD decides if speech has begun.
                            if (preRoll.size() == SPEECH_PREROLL_BLOCKS) preRoll.removeFirst();
                            preRoll.addLast(signal);
                        }
                    } else if (!playerSpeaking && overlappingPlayback.isEmpty()
                            && detector.isSpeechDetected()) {
                        playerSpeaking = true;
                        postSpeechStart(session);
                    }
                }

                while (!detector.empty() && current == session) {
                    if (held != null) {
                        if (!streamedSegment) preparedModel.accept(held, detector.front().getSamples());
                        playerSpeaking = true;
                        streamedSegment = false;
                        detector.pop();
                        continue;
                    }
                    float[] speech = detector.front().getSamples();
                    detector.pop();
                    String recognized = limitPhrase(preparedModel.transcribe(speech));
                    String outgoing = NpcVoiceEcho.playerWords(recognized, overlappingPlayback);
                    postPhrase(session, recognized, outgoing, playerSpeaking);
                    playerSpeaking = false;
                    overlappingPlayback = "";
                }
                if (finished) {
                    String recognized = playerSpeaking ? limitPhrase(preparedModel.finish(held)) : "";
                    completeHold(session, recognized, NpcVoiceEcho.playerWords(recognized, overlappingPlayback), Status.IDLE);
                    return;
                }
            }
        } finally {
            if (held != null) held.release();
            detector.release();
        }
    }

    private void readMicrophone(Session session, AudioRecord microphone, ArrayBlockingQueue<AudioBlock> captured) {
        int silence = 0;
        try {
            while (current == session && !session.finishing) {
                short[] samples = new short[BLOCK_SAMPLES];
                int count = microphone.read(samples, 0, samples.length, AudioRecord.READ_BLOCKING);
                if (current != session || session.finishing) return;
                if (count < 0) {
                    reportReadFailure(captured, count);
                    return;
                }
                if (count == 0) {
                    SystemClock.sleep(10);
                    continue;
                }
                silence = quiet(samples, count) ? Math.min(BLOCKS_PER_SECOND * 2, silence + 1) : 0;
                // Preserve the endpoint pause. During a processing spike, drop extra empty frames first.
                if (silence > BLOCKS_PER_SECOND && captured.size() >= BLOCKS_PER_SECOND) continue;
                if (!captured.offer(new AudioBlock(samples, count, npcPlayback))) Arrays.fill(samples, (short) 0);
            }
        } catch (RuntimeException unavailable) {
            if (current == session && !session.finishing) reportReadFailure(captured, AudioRecord.ERROR_INVALID_OPERATION);
        } finally {
            session.releaseMicrophone(microphone);
            session.captureFinished = true;
        }
    }

    private static void reportReadFailure(ArrayBlockingQueue<AudioBlock> captured, int count) {
        AudioBlock failure = new AudioBlock(null, count, "");
        if (!captured.offer(failure)) {
            AudioBlock discarded = captured.poll();
            if (discarded != null && discarded.samples != null) Arrays.fill(discarded.samples, (short) 0);
            captured.offer(failure);
        }
    }

    private static boolean quiet(short[] samples, int count) {
        for (int i = 0; i < count; i++) if (Math.abs((int) samples[i]) > 32) return false;
        return true;
    }

    private static AcousticEchoCanceler attachEchoControl(int audioSessionId) {
        AcousticEchoCanceler effect = null;
        try {
            effect = AcousticEchoCanceler.create(audioSessionId);
            if (effect != null) effect.setEnabled(true);
            return effect;
        } catch (RuntimeException unsupported) {
            if (effect != null) effect.release();
            return null;
        }
    }

    private static NoiseSuppressor attachNoiseControl(int audioSessionId) {
        if (!NoiseSuppressor.isAvailable()) return null;
        NoiseSuppressor effect = null;
        try {
            effect = NoiseSuppressor.create(audioSessionId);
            if (effect != null) effect.setEnabled(true);
            return effect;
        } catch (RuntimeException unsupported) {
            if (effect != null) effect.release();
            return null;
        }
    }

    private static String limitPhrase(String phrase) {
        if (phrase.length() <= MAX_PHRASE_CHARS) return phrase;
        int end = MAX_PHRASE_CHARS;
        if (Character.isHighSurrogate(phrase.charAt(end - 1))) end--;
        return phrase.substring(0, end).trim();
    }

    private final class Session {
        final boolean holdToTalk;
        volatile boolean finishing, captureFinished;
        boolean started; // Protected by microphoneStartGate.
        private AudioRecord microphone;

        Session(boolean holdToTalk) {
            this.holdToTalk = holdToTalk;
        }

        @SuppressLint("MissingPermission") // Recheck after model loading on the capture thread.
        synchronized boolean startMicrophone(AudioRecord input) throws IOException {
            if (current != this) return false;
            if (!hasPermission()) throw new SecurityException();
            synchronized (microphoneStartGate) {
                if (current != this || finishing) return false;
                microphone = input;
                input.startRecording();
                if (input.getRecordingState() != AudioRecord.RECORDSTATE_RECORDING) {
                    throw new IOException("Microphone did not start");
                }
                started = true;
            }
            return current == this; // The capture finally block stops and releases a canceled input.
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
