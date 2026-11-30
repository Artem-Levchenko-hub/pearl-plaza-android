package ru.pearl.walk;

import android.content.Context;
import android.content.res.AssetFileDescriptor;
import android.media.AudioAttributes;
import android.media.MediaPlayer;
import android.os.SystemClock;
import android.util.Log;
import java.io.IOException;

/** Optional local music and effects, with the game timeline as the playback clock. */
final class BirthdayStageAudio {
    private final Context context;
    private LiveCutscene shot;
    private MediaPlayer track;
    private boolean playing, seeking;
    private long nextSync;

    BirthdayStageAudio(Context context) {
        this.context = context;
    }

    void update(LiveCutscene live) {
        if (live == null || live.finishedForSave() || !live.shot.authored && !live.atSeryoga()) {
            stop();
            return;
        }
        if (shot != live && live.position() > 0) {
            open(live);
        } else if (playing && !seeking && SystemClock.uptimeMillis() >= nextSync) {
            scheduleSync();
            int position = Math.min(live.position(), track.getDuration());
            if (Math.abs(position - track.getCurrentPosition()) > 350) seek(position);
        }
    }

    private void open(LiveCutscene live) {
        stop();
        shot = live;
        try (AssetFileDescriptor asset = context.getAssets().openFd("story-audio/" + live.shot.id + ".m4a")) {
            track = new MediaPlayer();
            track.setAudioAttributes(new AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_GAME)
                    .setContentType(AudioAttributes.CONTENT_TYPE_MUSIC).build());
            track.setDataSource(asset.getFileDescriptor(), asset.getStartOffset(), asset.getLength());
            track.setOnPreparedListener(player -> {
                if (track != player) return;
                int position = Math.min(live.position(), player.getDuration());
                if (position > 80) seek(position);
                else play();
            });
            track.setOnSeekCompleteListener(player -> {
                if (track != player) return;
                seeking = false;
                if (!playing) play();
            });
            track.setOnCompletionListener(player -> {
                if (track == player) releaseTrack();
            });
            track.setOnErrorListener((player, what, extra) -> {
                if (track == player) releaseTrack();
                return true;
            });
            track.prepareAsync();
        } catch (IOException | RuntimeException unavailable) {
            Log.w("PearlWalk", "Cannot play sound for " + live.shot.id, unavailable);
            releaseTrack();
        }
    }

    private void play() {
        if (shot.finishedForSave()) {
            releaseTrack();
        } else {
            track.start();
            playing = true;
            scheduleSync();
        }
    }

    private void seek(int milliseconds) {
        seeking = true;
        track.seekTo(milliseconds);
    }

    private void scheduleSync() { nextSync = SystemClock.uptimeMillis() + 900; }

    void stop() {
        releaseTrack();
        shot = null;
    }

    private void releaseTrack() {
        MediaPlayer player = track;
        track = null;
        playing = seeking = false;
        if (player != null) player.release();
    }
}
