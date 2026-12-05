package ru.pearl.walk;

import android.content.Context;
import android.media.AudioAttributes;
import android.media.AudioManager;
import android.media.MediaPlayer;
import android.util.Log;
import java.util.Objects;

/** Local audio for story lines and nearby voices during ordinary play. */
final class DenisStoryVoice {
    private static final AudioAttributes SPEECH = new AudioAttributes.Builder()
            .setUsage(AudioAttributes.USAGE_GAME).setContentType(AudioAttributes.CONTENT_TYPE_SPEECH).build();

    private final Context context;
    private String caption;
    private PoliceWindow.Playback windowPlayback;
    private MediaPlayer track;
    private boolean paused;

    DenisStoryVoice(Context context) { this.context = context; }

    void update(String currentCaption, BoatDialogue.Line boat, float boatTime, PoliceWindow.Playback window) {
        String clip = window == null ? currentCaption : null;
        if (windowPlayback == window && Objects.equals(caption, clip)) {
            if (paused && track != null) start();
            return;
        }
        releaseTrack();
        windowPlayback = window;
        caption = clip;
        int resource = window != null ? R.raw.police_window : boat == null ? resourceFor(caption) : resourceFor(boat);
        if (resource == 0) return;
        try {
            track = MediaPlayer.create(context, resource, SPEECH, AudioManager.AUDIO_SESSION_ID_GENERATE);
            if (track == null) {
                failTrack();
                return;
            }
            if (window == null && boat != null && boatTime > .12f) {
                int offset = Math.round(1_000f * boatTime);
                if (offset >= track.getDuration() - 35) {
                    releaseTrack();
                    return;
                }
                track.seekTo(offset);
            }
            track.setOnCompletionListener(player -> {
                if (track != player) return;
                if (window != null) window.finish();
                releaseTrack();
            });
            track.setOnErrorListener((player, what, extra) -> {
                if (track == player) failTrack();
                return true;
            });
            start();
        } catch (RuntimeException unavailable) {
            Log.w("PearlWalk", "Cannot open a story voice line", unavailable);
            failTrack();
        }
    }

    void pause() {
        if (track == null || paused) return;
        try {
            track.pause();
            paused = true;
        } catch (IllegalStateException unavailable) {
            failTrack();
        }
    }

    void stop() {
        caption = null;
        windowPlayback = null;
        releaseTrack();
    }

    private void start() {
        try {
            track.start();
            paused = false;
        } catch (IllegalStateException unavailable) {
            failTrack();
        }
    }

    private void failTrack() {
        if (windowPlayback != null) windowPlayback.fail();
        releaseTrack();
    }

    private void releaseTrack() {
        MediaPlayer player = track;
        track = null;
        paused = false;
        if (player != null) player.release();
    }

    private static int resourceFor(BoatDialogue.Line line) {
        switch (line) {
            case QUESTION: return R.raw.boat_denis_intro;
            case REPLY: return R.raw.boat_passenger_reply;
            default: return R.raw.boat_denis_outro;
        }
    }

    private static int resourceFor(String caption) {
        if (caption == null) return 0;
        switch (caption) {
            case "Денис: Вывернулся! Догоню тебя на повороте.": return R.raw.denis_mark_chase;
            case "Денис: Артём, просыпайся!": return R.raw.denis_clinic_bench;
            case ClinicConversation.REQUEST: return R.raw.clinic_man_request;
            case ClinicConversation.OFFER: return R.raw.clinic_man_offer;
            case ClinicConversation.CONFIRMATION: return R.raw.clinic_man_confirmation;
            case ClinicConversation.REFUSAL: return R.raw.clinic_nurse_reply;
            case ClinicConversation.PRICE: return R.raw.clinic_nurse_price;
            case ClinicConversation.AGREEMENT: return R.raw.clinic_nurse_agreement;
            case SchoolElephant.LINE: return R.raw.school_elephant;
            case "Денис: Пойду постучу.": return R.raw.denis_grisha_wait;
            case "Денис: Все в сборе. Поехали ко мне.": return R.raw.denis_grisha_balcony;
            default: return 0;
        }
    }
}
