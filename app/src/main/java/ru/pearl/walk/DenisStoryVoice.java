package ru.pearl.walk;

import android.content.Context;
import android.media.AudioAttributes;
import android.media.AudioManager;
import android.media.MediaPlayer;
import android.util.Log;
import java.util.Objects;

/** Local audio for the story lines displayed during ordinary play. */
final class DenisStoryVoice {
    private static final AudioAttributes SPEECH = new AudioAttributes.Builder()
            .setUsage(AudioAttributes.USAGE_GAME).setContentType(AudioAttributes.CONTENT_TYPE_SPEECH).build();

    private final Context context;
    private String caption;
    private MediaPlayer track;
    private boolean paused;

    DenisStoryVoice(Context context) { this.context = context; }

    void update(String currentCaption) {
        if (Objects.equals(caption, currentCaption)) {
            if (paused && track != null) start();
            return;
        }
        releaseTrack();
        caption = currentCaption;
        int resource = resourceFor(caption);
        if (resource == 0) return;
        try {
            track = MediaPlayer.create(context, resource, SPEECH, AudioManager.AUDIO_SESSION_ID_GENERATE);
            if (track == null) return;
            track.setOnCompletionListener(player -> {
                if (track == player) releaseTrack();
            });
            track.setOnErrorListener((player, what, extra) -> {
                if (track == player) releaseTrack();
                return true;
            });
            start();
        } catch (RuntimeException unavailable) {
            Log.w("PearlWalk", "Cannot open a story voice line", unavailable);
            releaseTrack();
        }
    }

    void pause() {
        if (track == null || paused) return;
        try {
            track.pause();
            paused = true;
        } catch (IllegalStateException unavailable) {
            releaseTrack();
        }
    }

    void stop() {
        caption = null;
        releaseTrack();
    }

    private void start() {
        try {
            track.start();
            paused = false;
        } catch (IllegalStateException unavailable) {
            releaseTrack();
        }
    }

    private void releaseTrack() {
        MediaPlayer player = track;
        track = null;
        paused = false;
        if (player != null) player.release();
    }

    private static int resourceFor(String caption) {
        if (caption == null) return 0;
        switch (caption) {
            case "Денис: Вывернулся! Догоню тебя на повороте.": return R.raw.denis_mark_chase;
            case "Денис: Артём, просыпайся!": return R.raw.denis_clinic_bench;
            case "Денис: Пойду постучу.": return R.raw.denis_grisha_wait;
            case "Денис: Все в сборе. Поехали ко мне.": return R.raw.denis_grisha_balcony;
            default: return 0;
        }
    }
}
