package ru.pearl.walk;

import android.content.Context;
import android.content.res.AssetFileDescriptor;
import android.media.AudioAttributes;
import android.media.MediaDataSource;
import android.media.MediaPlayer;
import android.media.PlaybackParams;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;
import android.speech.tts.TextToSpeech;
import android.speech.tts.UtteranceProgressListener;
import android.speech.tts.Voice;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.regex.Pattern;

/** Plays nearby dialogue on the main thread and reports queued as well as audible speech. */
final class NpcSpokenOutput implements AutoCloseable {
    private static final AudioAttributes SPEECH = new AudioAttributes.Builder()
            .setUsage(AudioAttributes.USAGE_GAME).setContentType(AudioAttributes.CONTENT_TYPE_SPEECH).build();
    private static final long START_TIMEOUT_MS = 3_000;
    private static final float[] RATE = {.97f, .96f, 1f, 1.02f, .99f, .94f, 1.04f, .98f, .95f, 1.10f, 1.03f, .90f, .98f};
    private static final float[] PITCH = {1.03f, .96f, 1f, .98f, 1.05f, .92f, 1.02f, 1.01f, .97f, 1.04f, .99f, .91f, 1.03f};
    private static final Pattern SPEAKER_PREFIX = Pattern.compile(
            "^(?:[^·\\r\\n]{1,40}  ·  |(?:Денис|Игрок)\\s*:\\s*)",
            Pattern.CASE_INSENSITIVE | Pattern.UNICODE_CASE);
    private static final Pattern NAME_WORDS = Pattern.compile("[^\\p{L}]+");

    private enum EngineState { NEW, INITIALIZING, READY, UNAVAILABLE }
    private enum Gender { FEMININE, MASCULINE, UNKNOWN }
    private enum Backend { NEURAL, CLIP, SYSTEM, BUNDLED }

    private static final class Line {
        final String text, id;
        final int voiceIndex;
        final NpcAgent.Mood mood;
        boolean synthesizing;
        long startedAt = -1, lastPositionRead;
        int spokenOffset;
        float progress = -1f;
        Backend backend = Backend.CLIP;

        Line(String text, long number, int index, NpcAgent.Mood mood) {
            this.text = text;
            id = "npc-" + number;
            int slot = index % RATE.length;
            voiceIndex = slot < 0 ? slot + RATE.length : slot;
            this.mood = mood;
        }

        boolean feminine() { return voiceIndex % 2 == 0; }

        float moodRate() {
            switch (mood) {
                case WARY: return .95f;
                case DEFENSIVE: return .91f;
                case SCARED: return 1.13f;
                default: return 1f;
            }
        }

        float moodPitch() {
            switch (mood) {
                case WARY: return 1.02f;
                case DEFENSIVE: return .95f;
                case SCARED: return 1.11f;
                default: return 1f;
            }
        }

        float modelPitchShift() {
            double logPitch = Math.log(PITCH[voiceIndex] * moodPitch());
            return (float) Math.max(-.085, Math.min(.085, logPitch));
        }

        float modelPitchRange() {
            return mood == NpcAgent.Mood.SCARED ? 1.10f : mood == NpcAgent.Mood.DEFENSIVE ? .92f : 1f;
        }
    }

    private final Context context;
    private final NpcNeuralVoice neuralVoice;
    private final Handler main = new Handler(Looper.getMainLooper());
    private final ExecutorService synthesis = Executors.newSingleThreadExecutor(task -> new Thread(task, "npc-voice"));
    private final Runnable timeout = this::tryNextBackend;
    private final UtteranceProgressListener progress = new UtteranceProgressListener() {
        @Override public void onStart(String id) {
            main.post(() -> {
                if (currentSynthesis(id)) playbackStarted(current);
            });
        }

        @Override public void onRangeStart(String id, int start, int end, int frame) {
            main.post(() -> {
                if (currentSynthesis(id)) current.spokenOffset = start;
            });
        }

        @Override public void onDone(String id) { synthesisEnded(id); }
        @SuppressWarnings("deprecation")
        @Override public void onError(String id) { synthesisFailed(id); }
        @Override public void onError(String id, int error) { synthesisFailed(id); }
        @Override public void onStop(String id, boolean interrupted) { synthesisFailed(id); }
    };
    private EngineState engineState = EngineState.NEW;
    private TextToSpeech engine;
    private List<Voice> feminineVoices, masculineVoices;
    private MediaPlayer clip;
    private volatile Line current;
    private long nextLine;
    private boolean closed;

    NpcSpokenOutput(Context context) {
        this.context = context.getApplicationContext();
        neuralVoice = new NpcNeuralVoice(this.context.getAssets());
    }

    void play(String line, int voiceIndex, NpcAgent.Mood mood) {
        if (closed) return;
        stop();
        if (line == null) return;
        String text = SPEAKER_PREFIX.matcher(line.trim()).replaceFirst("").trim();
        if (text.isEmpty()) return;

        Line request = new Line(text, ++nextLine, voiceIndex, mood);
        current = request;
        playNeural(request);
    }

    private void playNeural(Line request) {
        request.backend = Backend.NEURAL;
        synthesis.execute(() -> {
            if (current != request) return;
            byte[] wave = neuralVoice.synthesize(request.text, request.feminine(),
                    RATE[request.voiceIndex] * request.moodRate(), request.modelPitchShift(), request.modelPitchRange());
            main.post(() -> {
                if (current != request || request.backend != Backend.NEURAL) return;
                if (wave == null) playFallback(request);
                else playGenerated(request, wave);
            });
        });
    }

    private void playFallback(Line request) {
        request.backend = Backend.CLIP;
        startupDeadline();
        if (!playClip(request)) synthesize(request);
    }

    boolean isSpeaking() { return current != null; }
    boolean playbackStarted() { return current != null && current.startedAt >= 0; }

    /** Caption timing follows media playback. System voices may only supply a sentence clock. */
    float playbackProgress() {
        Line playing = current;
        if (playing == null || playing.startedAt < 0) return -1f;
        long now = SystemClock.uptimeMillis();
        if (now - playing.lastPositionRead < 38) return playing.progress;
        playing.lastPositionRead = now;
        float position;
        if (clip != null) {
            try {
                position = clip.getCurrentPosition() / (float) Math.max(1, clip.getDuration());
            } catch (IllegalStateException released) {
                return playing.progress;
            }
        } else if (playing.spokenOffset > 0) {
            position = playing.spokenOffset / (float) playing.text.length();
        } else {
            float expected = Math.max(420f, 78f * playing.text.length()) / playing.moodRate();
            position = (now - playing.startedAt) / expected;
        }
        // The completion callbacks report the end. Voice engines can estimate imprecisely.
        playing.progress = Math.max(playing.progress, Math.min(.98f, position));
        return playing.progress;
    }

    void stop() {
        boolean stopEngine = current != null && current.synthesizing;
        clearLine();
        if (stopEngine) stopEngineUtterance();
    }

    private void stopEngineUtterance() {
        if (engine != null) {
            try {
                engine.stop();
            } catch (RuntimeException disconnected) {
                engineState = EngineState.UNAVAILABLE;
                shutdownEngine();
            }
        }
    }

    @Override public void close() {
        if (closed) return;
        closed = true;
        stop();
        synthesis.execute(neuralVoice::close);
        synthesis.shutdown();
        main.removeCallbacksAndMessages(null);
        shutdownEngine();
    }

    private boolean playClip(Line request) {
        try (AssetFileDescriptor asset = context.getAssets().openFd(clipPath(request))) {
            clip = new MediaPlayer();
            clip.setAudioAttributes(SPEECH);
            clip.setDataSource(asset.getFileDescriptor(), asset.getStartOffset(), asset.getLength());
            prepareClip(request);
            return true;
        } catch (IOException | RuntimeException unavailable) {
            releaseClip();
            return false;
        }
    }

    private void prepareClip(Line request) {
        clip.setOnPreparedListener(player -> {
            if (clip != player || current != request) return;
            try {
                player.start();
                if (request.backend != Backend.NEURAL && request.mood != NpcAgent.Mood.CALM) {
                    try {
                        player.setPlaybackParams(new PlaybackParams().setSpeed(request.moodRate()).setPitch(request.moodPitch()));
                    } catch (IllegalArgumentException | IllegalStateException unavailable) {
                        // The decoded line remains playable with the backend's settings.
                    }
                }
                playbackStarted(request);
            } catch (RuntimeException unavailable) {
                tryNextBackend();
            }
        });
        clip.setOnCompletionListener(player -> {
            if (clip == player && current == request) clearLine();
        });
        clip.setOnErrorListener((player, what, extra) -> {
            if (clip == player && current == request) tryNextBackend();
            return true;
        });
        clip.prepareAsync();
    }

    private void tryNextBackend() {
        Line request = current;
        if (request == null) return;
        request.startedAt = -1;
        request.progress = -1f;
        releaseClip();
        if (request.backend == Backend.NEURAL) playFallback(request);
        else if (request.backend == Backend.CLIP) synthesize(request);
        else if (request.backend == Backend.SYSTEM) bundled(request);
        else clearLine();
    }

    private void releaseClip() {
        MediaPlayer player = clip;
        clip = null;
        if (player != null) player.release();
    }

    private void synthesize(Line request) {
        request.backend = Backend.SYSTEM;
        startupDeadline();
        if (engineState == EngineState.NEW) {
            engineState = EngineState.INITIALIZING;
            try {
                // Some devices invoke the initialization listener from the constructor.
                engine = new TextToSpeech(context, status -> main.post(() -> onInitialized(status)));
            } catch (RuntimeException unavailable) {
                engineState = EngineState.UNAVAILABLE;
            }
        }
        if (engineState == EngineState.INITIALIZING) return;

        if (engineState == EngineState.READY && request.text.length() <= TextToSpeech.getMaxSpeechInputLength()) {
            try {
                for (Voice voice : request.feminine() ? feminineVoices : masculineVoices) {
                    if (engine.setVoice(voice) != TextToSpeech.SUCCESS) continue;
                    engine.setSpeechRate(RATE[request.voiceIndex] * request.moodRate());
                    engine.setPitch(PITCH[request.voiceIndex] * request.moodPitch());
                    request.synthesizing = true;
                    if (engine.speak(request.text, TextToSpeech.QUEUE_FLUSH, null, request.id)
                            == TextToSpeech.SUCCESS) return;
                    break;
                }
            } catch (RuntimeException unavailable) {
                // The caption remains available if the engine stops responding.
            }
        }
        bundled(request);
    }

    private void bundled(Line request) {
        boolean stopEngine = request.synthesizing;
        request.synthesizing = false;
        request.startedAt = -1;
        request.progress = -1f;
        request.backend = Backend.BUNDLED;
        if (stopEngine) stopEngineUtterance();
        // The bounded native render runs off-thread. Time the media startup once the WAV is ready.
        main.removeCallbacks(timeout);
        synthesis.execute(() -> {
            if (current != request) return;
            byte[] wave;
            try {
                wave = NpcRussianVoice.synthesize(request.text, request.voiceIndex);
            } catch (LinkageError | RuntimeException unavailable) {
                wave = null;
            }
            byte[] rendered = wave;
            main.post(() -> playGenerated(request, rendered));
        });
    }

    private void playGenerated(Line request, byte[] wave) {
        if (request != current) return;
        if (wave == null) {
            clearLine();
            return;
        }
        try {
            startupDeadline();
            clip = new MediaPlayer();
            clip.setAudioAttributes(SPEECH);
            clip.setDataSource(new MediaDataSource() {
                @Override public int readAt(long position, byte[] buffer, int offset, int size) {
                    if (size == 0) return 0;
                    if (position < 0 || position >= wave.length) return -1;
                    int count = Math.min(size, wave.length - (int) position);
                    System.arraycopy(wave, (int) position, buffer, offset, count);
                    return count;
                }
                @Override public long getSize() { return wave.length; }
                @Override public void close() {}
            });
            prepareClip(request);
        } catch (RuntimeException unavailable) {
            tryNextBackend();
        }
    }

    private void startupDeadline() {
        main.removeCallbacks(timeout);
        main.postDelayed(timeout, START_TIMEOUT_MS);
    }

    private void onInitialized(int status) {
        if (closed || engineState != EngineState.INITIALIZING) return;
        engineState = EngineState.UNAVAILABLE;
        if (status == TextToSpeech.SUCCESS) {
            try {
                Set<Voice> available = engine.getVoices();
                feminineVoices = voiceOptions(available, Gender.FEMININE);
                masculineVoices = voiceOptions(available, Gender.MASCULINE);
                if (!feminineVoices.isEmpty()
                        && engine.setOnUtteranceProgressListener(progress) == TextToSpeech.SUCCESS) {
                    engine.setAudioAttributes(SPEECH);
                    engineState = EngineState.READY;
                }
            } catch (RuntimeException unavailable) {
                // A missing or disconnected system engine still allows packaged playback.
            }
        }
        if (engineState == EngineState.UNAVAILABLE) shutdownEngine();
        if (current != null && current.backend == Backend.SYSTEM && !current.synthesizing) synthesize(current);
    }

    private boolean currentSynthesis(String id) {
        return current != null && current.synthesizing && current.id.equals(id);
    }

    private void synthesisEnded(String id) {
        main.post(() -> {
            if (currentSynthesis(id)) clearLine();
        });
    }

    private void synthesisFailed(String id) {
        main.post(() -> {
            if (currentSynthesis(id)) bundled(current);
        });
    }

    private void playbackStarted(Line request) {
        main.removeCallbacks(timeout);
        request.startedAt = SystemClock.uptimeMillis();
        request.progress = 0f;
        long budget = clip == null ? 12_000L + request.text.length() * 420L : 4_000L + clip.getDuration();
        main.postDelayed(timeout, budget);
    }

    private void clearLine() {
        current = null;
        main.removeCallbacks(timeout);
        releaseClip();
    }

    private void shutdownEngine() {
        TextToSpeech previous = engine;
        engine = null;
        if (previous != null) {
            try {
                previous.shutdown();
            } catch (RuntimeException disconnected) {
                // There is no engine left to release after a service disconnect.
            }
        }
    }

    private static String clipPath(Line request) {
        byte[] digest;
        try {
            digest = MessageDigest.getInstance("SHA-256").digest(request.text.getBytes(StandardCharsets.UTF_8));
        } catch (NoSuchAlgorithmException unavailable) {
            throw new AssertionError(unavailable);
        }
        char[] hash = new char[digest.length * 2];
        for (int i = 0; i < digest.length; i++) {
            hash[i * 2] = Character.forDigit((digest[i] & 0xff) >>> 4, 16);
            hash[i * 2 + 1] = Character.forDigit(digest[i] & 0xf, 16);
        }
        return "npc_voice/" + (request.feminine() ? "f/" : "m/") + new String(hash) + ".ogg";
    }

    private static List<Voice> voiceOptions(Set<Voice> available, Gender preferred) {
        List<Voice> voices = new ArrayList<>();
        if (available != null) {
            for (Voice voice : available) {
                String language = voice.getLocale().getLanguage();
                Set<String> features = voice.getFeatures();
                if (("ru".equals(language) || "rus".equals(language)) && !voice.isNetworkConnectionRequired()
                        && (features == null || !features.contains(TextToSpeech.Engine.KEY_FEATURE_NOT_INSTALLED))) {
                    voices.add(voice);
                }
            }
        }
        Collections.sort(voices, (left, right) -> {
            int comparison = Integer.compare(genderPriority(right, preferred), genderPriority(left, preferred));
            if (comparison == 0) comparison = Integer.compare(right.getQuality(), left.getQuality());
            if (comparison == 0) comparison = Integer.compare(left.getLatency(), right.getLatency());
            if (comparison == 0) comparison = left.getName().compareTo(right.getName());
            return comparison;
        });
        return voices;
    }

    private static int genderPriority(Voice voice, Gender preferred) {
        Gender gender = genderLabel(voice.getName());
        if (gender == Gender.UNKNOWN && voice.getFeatures() != null) {
            for (String feature : voice.getFeatures()) {
                gender = genderLabel(feature);
                if (gender != Gender.UNKNOWN) break;
            }
        }
        return gender == preferred ? 2 : gender == Gender.UNKNOWN ? 1 : 0;
    }

    private static Gender genderLabel(String label) {
        for (String word : NAME_WORDS.split(label.toLowerCase(Locale.ROOT))) {
            switch (word) {
                case "female":
                case "woman":
                case "женский":
                    return Gender.FEMININE;
                case "male":
                case "man":
                case "мужской":
                    return Gender.MASCULINE;
                default:
                    break;
            }
        }
        return Gender.UNKNOWN;
    }
}
