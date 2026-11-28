package ru.pearl.walk;

import android.content.Context;
import android.content.res.AssetFileDescriptor;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.Color;
import android.graphics.SurfaceTexture;
import android.media.AudioAttributes;
import android.media.MediaPlayer;
import android.util.Log;
import android.view.Gravity;
import android.view.Surface;
import android.view.TextureView;
import android.view.View;
import android.widget.Button;
import android.widget.FrameLayout;
import android.widget.ImageView;

import java.io.IOException;
import java.io.InputStream;
import java.util.regex.Pattern;

/** Main-thread playback of packaged story films. The simulation is paused by WalkActivity. */
final class BirthdayFilmPlayer implements TextureView.SurfaceTextureListener {
    private static final Pattern NAME = Pattern.compile("[a-z_]{1,32}");
    private final FrameLayout layer;
    private final TextureView video;
    private final ImageView handoffStill;
    private final Runnable finished;
    private MediaPlayer player;
    private Surface output;
    private String clip;
    private int position, videoWidth, videoHeight;
    private boolean ready, paused = true, holdLastFrame, finishing;

    BirthdayFilmPlayer(Context context, Runnable finished) {
        this.finished = finished;
        layer = new FrameLayout(context);
        layer.setBackgroundColor(Color.BLACK);
        layer.setClickable(true);
        layer.setVisibility(View.GONE);
        video = new TextureView(context);
        video.setSurfaceTextureListener(this);
        layer.addView(video, new FrameLayout.LayoutParams(-1, -1, Gravity.CENTER));
        handoffStill = new ImageView(context);
        handoffStill.setBackgroundColor(Color.BLACK);
        handoffStill.setScaleType(ImageView.ScaleType.FIT_CENTER);
        handoffStill.setVisibility(View.GONE);
        layer.addView(handoffStill, new FrameLayout.LayoutParams(-1, -1, Gravity.CENTER));
        layer.addOnLayoutChangeListener((view, left, top, right, bottom, oldLeft, oldTop, oldRight, oldBottom) ->
                fitVideo());
        Button skip = new Button(context);
        skip.setText("Пропустить");
        skip.setAllCaps(false);
        skip.setOnClickListener(view -> skip());
        FrameLayout.LayoutParams placement = new FrameLayout.LayoutParams(-2, -2, Gravity.END | Gravity.BOTTOM);
        int margin = Math.round(12f * context.getResources().getDisplayMetrics().density);
        placement.setMarginEnd(margin);
        placement.bottomMargin = margin;
        layer.addView(skip, placement);
    }

    View view() { return layer; }
    boolean active() { return clip != null; }

    int position() {
        if (ready && player != null) position = player.getCurrentPosition();
        return position;
    }

    void play(String name, int offset, boolean holdLastFrame) {
        if (active()) throw new IllegalStateException("A birthday film is already playing");
        if (!NAME.matcher(name).matches()) {
            finished.run();
            return;
        }
        clip = name;
        this.holdLastFrame = holdLastFrame;
        position = Math.max(0, offset);
        layer.setVisibility(View.VISIBLE);
        if (video.isAvailable()) open(video.getSurfaceTexture());
    }

    void pause() {
        paused = true;
        if (!finishing && ready && player != null) {
            position();
            player.pause();
        }
    }

    void resume() {
        paused = false;
        if (finishing) return;
        if (ready && player != null) player.start();
        else if (active() && video.isAvailable()) open(video.getSurfaceTexture());
    }

    void skip() {
        finish(false);
    }

    private void finish(boolean ended) {
        if (!active() || finishing) return;
        if (holdLastFrame && ready) {
            finishing = true;
            if (!ended && !paused && player != null) player.pause();
            // Slow decoders can finish without presenting the final video buffer.
            if (ended && showHandoffStill()) {
                layer.postOnAnimation(() -> {
                    if (finishing) finished.run();
                });
                return;
            }
        } else {
            dispose();
        }
        finished.run();
    }

    void dispose() {
        clip = null;
        holdLastFrame = finishing = false;
        releasePlayer();
        position = videoWidth = videoHeight = 0;
        handoffStill.setImageDrawable(null);
        handoffStill.setVisibility(View.GONE);
        layer.setVisibility(View.GONE);
    }

    private boolean showHandoffStill() {
        String name = "birthday/" + clip + "_handoff.webp";
        try (InputStream asset = layer.getContext().getAssets().open(name)) {
            Bitmap frame = BitmapFactory.decodeStream(asset);
            if (frame == null) return false;
            handoffStill.setImageBitmap(frame);
            handoffStill.setVisibility(View.VISIBLE);
            return true;
        } catch (IOException failure) {
            Log.w("PearlWalk", "Could not open handoff frame " + name, failure);
            return false;
        }
    }

    private void open(SurfaceTexture texture) {
        if (paused || finishing || !active() || player != null || texture == null) return;
        player = new MediaPlayer();
        output = new Surface(texture);
        try (AssetFileDescriptor asset = layer.getContext().getAssets().openFd("birthday/" + clip + ".mp4")) {
            player.setDataSource(asset.getFileDescriptor(), asset.getStartOffset(), asset.getLength());
            player.setAudioAttributes(new AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_GAME)
                    .setContentType(AudioAttributes.CONTENT_TYPE_MOVIE).build());
            player.setSurface(output);
            player.setOnVideoSizeChangedListener((media, width, height) -> {
                if (media != player) return;
                videoWidth = width;
                videoHeight = height;
                fitVideo();
            });
            player.setOnPreparedListener(media -> {
                if (media != player) return;
                ready = true;
                if (position > 0) media.seekTo(Math.min(position, Math.max(0, media.getDuration() - 1)));
                if (!paused) media.start();
            });
            player.setOnCompletionListener(media -> {
                if (media == player) finish(true);
            });
            player.setOnErrorListener((media, what, extra) -> {
                if (media == player) {
                    Log.w("PearlWalk", "Birthday film " + clip + " could not play: " + what + "/" + extra);
                    ready = false;
                    skip();
                }
                return true;
            });
            player.prepareAsync();
        } catch (IOException | RuntimeException error) {
            Log.w("PearlWalk", "Birthday film " + clip + " could not open", error);
            skip();
        }
    }

    private void fitVideo() {
        if (videoWidth <= 0 || videoHeight <= 0 || layer.getWidth() <= 0 || layer.getHeight() <= 0) return;
        float scale = Math.min((float) layer.getWidth() / videoWidth, (float) layer.getHeight() / videoHeight);
        int width = Math.round(videoWidth * scale), height = Math.round(videoHeight * scale);
        FrameLayout.LayoutParams layout = (FrameLayout.LayoutParams) video.getLayoutParams();
        if (layout.width != width || layout.height != height) {
            layout.width = width;
            layout.height = height;
            video.setLayoutParams(layout);
        }
    }

    private void releasePlayer() {
        ready = false;
        if (player != null) {
            MediaPlayer previous = player;
            player = null;
            previous.release();
        }
        if (output != null) {
            output.release();
            output = null;
        }
    }

    @Override public void onSurfaceTextureAvailable(SurfaceTexture texture, int width, int height) { open(texture); }
    @Override public void onSurfaceTextureSizeChanged(SurfaceTexture texture, int width, int height) { }
    @Override public void onSurfaceTextureUpdated(SurfaceTexture texture) { }

    @Override public boolean onSurfaceTextureDestroyed(SurfaceTexture texture) {
        position();
        releasePlayer();
        return true;
    }
}
