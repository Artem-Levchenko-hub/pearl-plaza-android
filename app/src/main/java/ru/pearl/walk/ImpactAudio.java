package ru.pearl.walk;

/** Selects and positions a short one-shot from the resolved physics contacts. */
final class ImpactAudio {
    interface Playback {
        void play(ImpactEffects.Surface surface, float left, float right, float pitch);
    }

    private static final float MIN_SPEED = 1.4f;
    private static final float RANGE_SQUARED = 28f * 28f;
    private static final float QUIET_TIME = .15f;
    private final Playback playback;
    private ImpactEffects.Surface pending;
    private float eyeX, eyeY, eyeZ, x, y, z, speed, score, quiet;
    private boolean hasListener;

    ImpactAudio(Playback playback) { this.playback = playback; }

    void offer(ImpactEffects.Surface surface, float x, float y, float z, float speed) {
        if (surface == null || !(speed >= MIN_SPEED) || !Float.isFinite(speed + x + y + z)) return;
        float distance = hasListener ? distanceSquared(x - eyeX, y - eyeY, z - eyeZ) : 0f;
        if (distance >= RANGE_SQUARED) return;
        float audible = speed / (1f + distance / 70f);
        if (pending != null && audible <= score) return;
        pending = surface;
        this.x = x;
        this.y = y;
        this.z = z;
        this.speed = speed;
        score = audible;
    }

    void frame(float dt, float eyeX, float eyeY, float eyeZ, float rightX, float rightZ) {
        this.eyeX = eyeX;
        this.eyeY = eyeY;
        this.eyeZ = eyeZ;
        hasListener = true;
        quiet = Math.max(0f, quiet - dt);
        ImpactEffects.Surface surface = pending;
        pending = null;
        if (surface == null || quiet > 0f) return;
        float dx = x - eyeX, dy = y - eyeY, dz = z - eyeZ;
        float distance = distanceSquared(dx, dy, dz);
        if (distance >= RANGE_SQUARED) return;
        float strength = Math.min(1f, (speed - MIN_SPEED) / 20f);
        float gain = (.14f + .76f * strength) / (1f + distance / 70f);
        float pan = (dx * rightX + dz * rightZ) / Math.max(4f, (float) Math.hypot(dx, dz));
        playback.play(surface, gain * (1f - .7f * Math.max(0f, pan)),
                gain * (1f - .7f * Math.max(0f, -pan)), 1.12f - .24f * strength);
        quiet = QUIET_TIME;
    }

    private static float distanceSquared(float x, float y, float z) {
        return x * x + y * y + z * z;
    }
}
