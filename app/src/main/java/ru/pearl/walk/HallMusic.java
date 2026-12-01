package ru.pearl.walk;

import android.content.Context;
import android.content.res.AssetFileDescriptor;
import android.media.AudioAttributes;
import android.media.MediaPlayer;
import android.os.SystemClock;
import android.util.Log;
import java.io.IOException;

/** Prepares the playable hallway cue silently and follows the encounter on the main thread. */
final class HallMusic {
    private static final String ASSET = "story-audio/grisha_hall_fight.ogg";
    private static final float VOLUME = .70f;
    private static final long FADE_MILLIS = 500;

    private final Context context;
    private MediaPlayer track;
    private boolean inHall, fighting, ready, playing;
    private long fadeStart = -1;

    HallMusic(Context context) {
        this.context = context;
    }

    void update(boolean inside, boolean fighting) {
        if (!inside) {
            if (inHall) stop();
            return;
        }

        boolean entering = !inHall;
        boolean firstHit = fighting && !this.fighting;
        boolean fightEnded = !fighting && this.fighting;
        inHall = true;
        this.fighting = fighting;

        if (entering || (firstHit && track == null)) prepare();
        if (firstHit && ready) play();
        if (fightEnded && !playing) releaseTrack();
        if (!fighting && playing) fade();
    }

    private void prepare() {
        try (AssetFileDescriptor asset = context.getAssets().openFd(ASSET)) {
            track = new MediaPlayer();
            track.setAudioAttributes(new AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_GAME)
                    .setContentType(AudioAttributes.CONTENT_TYPE_MUSIC).build());
            track.setDataSource(asset.getFileDescriptor(), asset.getStartOffset(), asset.getLength());
            track.setOnPreparedListener(player -> {
                if (player != track) return;
                ready = true;
                if (fighting) play();
            });
            track.setOnErrorListener((player, what, extra) -> {
                if (player == track) releaseTrack();
                return true;
            });
            track.prepareAsync();
        } catch (IOException | RuntimeException unavailable) {
            Log.w("PearlWalk", "Cannot prepare hallway fight music", unavailable);
            releaseTrack();
        }
    }

    private void play() {
        fadeStart = -1;
        try {
            track.setVolume(VOLUME, VOLUME);
            if (!playing) {
                track.setLooping(true);
                track.start();
                playing = true;
            }
        } catch (RuntimeException unavailable) {
            Log.w("PearlWalk", "Cannot start hallway fight music", unavailable);
            releaseTrack();
        }
    }

    private void fade() {
        long now = SystemClock.uptimeMillis();
        if (fadeStart < 0) fadeStart = now;
        float remaining = 1f - (now - fadeStart) / (float) FADE_MILLIS;
        if (remaining <= 0f) {
            track.setVolume(0f, 0f);
            releaseTrack();
            return;
        }
        float gain = VOLUME * remaining * remaining;
        track.setVolume(gain, gain);
    }

    void stop() {
        inHall = fighting = false;
        releaseTrack();
    }

    private void releaseTrack() {
        MediaPlayer player = track;
        track = null;
        ready = playing = false;
        fadeStart = -1;
        if (player != null) player.release();
    }
}
