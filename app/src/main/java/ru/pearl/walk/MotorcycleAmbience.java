package ru.pearl.walk;

import android.content.Context;
import android.media.AudioAttributes;
import android.media.AudioManager;
import android.media.MediaPlayer;
import android.util.Log;

/** Loops the localized motorcycle recording on the activity's main thread. */
final class MotorcycleAmbience {
    private static final AudioAttributes SOUND = new AudioAttributes.Builder()
            .setUsage(AudioAttributes.USAGE_GAME)
            .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION).build();

    private final Context context;
    private MediaPlayer track;
    private boolean playing, unavailable, released, adjustPitch = true;
    private float leftGain, rightGain, playbackPitch = 1f;

    MotorcycleAmbience(Context context) {
        this.context = context;
    }

    void update(float left, float right, float pitch) {
        if (released) return;
        left = gain(left);
        right = gain(right);
        if (left == 0f && right == 0f) {
            pause();
            return;
        }
        if (unavailable) return;

        try {
            if (track == null) {
                track = MediaPlayer.create(context, R.raw.motorcycle_ambience, SOUND,
                        AudioManager.AUDIO_SESSION_ID_GENERATE);
                if (track == null) {
                    unavailable = true;
                    return;
                }
                track.setLooping(true);
                track.setOnErrorListener((player, what, extra) -> {
                    if (track == player) {
                        unavailable = true;
                        releaseTrack();
                    }
                    return true;
                });
                leftGain = rightGain = -1f;
                playbackPitch = 1f;
            }
            if (left != leftGain || right != rightGain) {
                track.setVolume(left, right);
                leftGain = left;
                rightGain = right;
            }
            if (!playing) {
                track.start();
                playing = true;
            }
            if (adjustPitch && Math.abs(pitch - playbackPitch) >= .045f) {
                try {
                    track.setPlaybackParams(track.getPlaybackParams().setPitch(pitch));
                    playbackPitch = pitch;
                } catch (IllegalArgumentException unsupported) {
                    adjustPitch = false;
                }
            }
        } catch (RuntimeException failure) {
            Log.w("PearlWalk", "Cannot play motorcycle ambience", failure);
            unavailable = true;
            releaseTrack();
        }
    }

    void pause() {
        unavailable = false;
        if (!playing) return;
        try {
            track.pause();
            playing = false;
        } catch (IllegalStateException failure) {
            releaseTrack();
        }
    }

    void release() {
        released = true;
        releaseTrack();
    }

    private void releaseTrack() {
        MediaPlayer player = track;
        track = null;
        playing = false;
        if (player != null) player.release();
    }

    private static float gain(float volume) {
        return volume > 0f ? Math.min(1f, volume) : 0f;
    }
}
