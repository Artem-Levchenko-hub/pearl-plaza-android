package ru.pearl.walk;

import android.content.Context;
import android.media.AudioAttributes;
import android.media.SoundPool;
import android.os.SystemClock;

/** The apartment door ambience and cues, driven by the hall simulation on the UI thread. */
final class HallDoorAudio {
    private static final int AMBIENCE = 0, KNOCK = 1, GRISHA = 2, SERYOGA = 3;
    private static final int[] RESOURCES = {
            R.raw.grisha_door_ambience, R.raw.grisha_door_knock,
            R.raw.grisha_door_reply, R.raw.seryoga_door_reply
    };
    private static final int[] CUE_SAMPLES = {KNOCK, KNOCK, KNOCK, GRISHA, SERYOGA};
    private static final float[] KNOCK_RATES = {1.02f, .94f, .99f};

    private final Context context;
    private final int[] samples = new int[RESOURCES.length];
    private final int[] streams = new int[CUE_SAMPLES.length];
    private SoundPool pool;
    private int loaded, settled, ambient, played;
    private long nextEffect;
    private boolean inHall, paused;

    HallDoorAudio(Context context) { this.context = context; }

    void update(boolean inside, float level, int cue) {
        if (!inside) {
            if (inHall) stop();
            return;
        }
        if (cue < played) stop();
        inHall = true;
        if (pool == null) load();
        if (paused) {
            pool.autoResume();
            paused = false;
        }

        if (level > 0f && ready(AMBIENCE)) {
            if (ambient == 0) ambient = pool.play(samples[AMBIENCE], level, level, 1, -1, 1f);
            else pool.setVolume(ambient, level, level);
        } else stopAmbient();

        long now = SystemClock.uptimeMillis();
        if (played >= cue || played >= streams.length || now < nextEffect) return;
        int sample = CUE_SAMPLES[played];
        if ((settled & (1 << sample)) == 0) return;
        if (ready(sample)) {
            float gain = sample == KNOCK ? .73f : .91f;
            float rate = sample == KNOCK ? KNOCK_RATES[played] : 1f;
            streams[played] = pool.play(samples[sample], gain, gain, 2, 0, rate);
        }
        played++;
        // A delayed UI frame still plays distinct knocks in order.
        nextEffect = now + 175L;
    }

    private void load() {
        AudioAttributes attributes = new AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_GAME)
                .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION).build();
        pool = new SoundPool.Builder().setMaxStreams(3).setAudioAttributes(attributes).build();
        pool.setOnLoadCompleteListener((source, id, status) -> {
            if (source != pool) return;
            for (int i = 0; i < samples.length; i++) {
                if (samples[i] != id) continue;
                settled |= 1 << i;
                if (status == 0) loaded |= 1 << i;
                return;
            }
        });
        for (int i = 0; i < RESOURCES.length; i++) {
            samples[i] = pool.load(context, RESOURCES[i], 1);
            if (samples[i] == 0) settled |= 1 << i;
        }
    }

    private boolean ready(int sample) { return (loaded & (1 << sample)) != 0; }

    void pause() {
        if (pool == null || paused) return;
        stopAmbient();
        pool.autoPause();
        paused = true;
    }

    void stop() {
        if (pool != null) {
            stopAmbient();
            for (int i = 0; i < streams.length; i++) {
                if (streams[i] != 0) pool.stop(streams[i]);
                streams[i] = 0;
            }
        }
        inHall = paused = false;
        played = 0;
        nextEffect = 0L;
    }

    private void stopAmbient() {
        if (ambient == 0) return;
        pool.stop(ambient);
        ambient = 0;
    }

    void release() {
        stop();
        if (pool == null) return;
        pool.setOnLoadCompleteListener(null);
        pool.release();
        pool = null;
    }
}
