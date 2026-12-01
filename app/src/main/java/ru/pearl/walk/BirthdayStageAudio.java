package ru.pearl.walk;

import android.content.Context;
import android.content.res.AssetFileDescriptor;
import android.media.AudioAttributes;
import android.media.MediaPlayer;
import android.os.SystemClock;
import android.util.Log;
import java.io.IOException;

/** Plays the local story tracks against their scene timelines. */
final class BirthdayStageAudio {
    private final Context context;
    private LiveCutscene shot;
    private MediaPlayer track;
    private boolean prepared, playing, seeking;
    private long nextSync;

    BirthdayStageAudio(Context context) {
        this.context = context;
    }

    void update(LiveCutscene live) {
        if (live == null || live.finishedForSave()) {
            stop();
            return;
        }
        if (shot != live) {
            if (live.followsAudio() || live.position() > 0) open(live);
        } else if (prepared && !playing && !seeking) {
            startPrepared(live);
        } else if (playing && !seeking && live.followsAudio()) {
            live.setAudioPosition(track.getCurrentPosition());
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
                prepared = true;
                startPrepared(live);
            });
            track.setOnSeekCompleteListener(player -> {
                if (track != player) return;
                seeking = false;
                if (!playing) play();
            });
            track.setOnCompletionListener(player -> {
                if (track != player) return;
                if (live.followsAudio()) live.setAudioPosition(Math.round(live.shot.duration * 1000f));
                releaseTrack();
            });
            track.setOnErrorListener((player, what, extra) -> {
                if (track == player) {
                    live.continueWithoutAudio();
                    releaseTrack();
                }
                return true;
            });
            track.prepareAsync();
        } catch (IOException | RuntimeException unavailable) {
            Log.w("PearlWalk", "Cannot play sound for " + live.shot.id, unavailable);
            live.continueWithoutAudio();
            releaseTrack();
        }
    }

    private void startPrepared(LiveCutscene live) {
        if (!live.readyToStartAudio()) return;
        int position = Math.min(live.position(), track.getDuration());
        if (position > 80) seek(position);
        else play();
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
        prepared = playing = seeking = false;
        if (player != null) player.release();
    }
}
