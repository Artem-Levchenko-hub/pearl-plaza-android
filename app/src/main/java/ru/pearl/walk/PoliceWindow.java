package ru.pearl.walk;

/** A short sound from the eastern recess of the baked police station (OSM way 1063403528). */
final class PoliceWindow {
    static final float X = -214.70f, Y = 1.60f, Z = -215.38f;
    static final String CAPTION = "Из окна: Тринадцатая колония отдыхает!";
    static final float LINE_START = 1.62f, LINE_END = 4.22f, DURATION = 7.40f;
    private static final float START_RANGE = 8f, HEAR_RANGE = 11f;

    static final class Sound {
        final float seconds, left, right;

        Sound(float seconds, float left, float right) {
            this.seconds = seconds;
            this.left = left;
            this.right = right;
        }
    }

    private float time = -1f;
    private boolean playedHere, completed;
    private volatile Sound sound;

    Sound sound() { return sound; }

    String caption() {
        Sound playing = sound;
        return playing != null && playing.seconds >= LINE_START && playing.seconds < LINE_END ? CAPTION : null;
    }

    void update(float elapsed, Runner runner, float yaw, boolean listen) {
        float dx = runner.x - X, dz = runner.z - Z;
        float distanceSquared = dx * dx + dz * dz;
        boolean within = dx > 0f && distanceSquared < HEAR_RANGE * HEAR_RANGE
                && Math.abs(runner.y + 1.52f - Y) < 1.5f;
        if (!within) playedHere = false;
        if (!within || !listen) {
            stop();
            return;
        }
        if (time < 0f) {
            if (playedHere || distanceSquared > START_RANGE * START_RANGE) return;
            playedHere = true;
            time = 0f;
        } else {
            time += elapsed;
        }
        if (time >= DURATION) {
            stop();
            completed = true;
            return;
        }
        float distance = (float)Math.sqrt(distanceSquared);
        float gain = .90f * Math.min(1f, (HEAR_RANGE - distance) / 3f) / (1f + .025f * distanceSquared);
        float pan = (float)(-dx * Math.cos(yaw) - dz * Math.sin(yaw)) / distance;
        sound = new Sound(time, gain * (1f - .55f * Math.max(0f, pan)),
                gain * (1f + .55f * Math.min(0f, pan)));
    }

    boolean pollCompleted() {
        boolean result = completed;
        completed = false;
        return result;
    }

    void reset() {
        stop();
        playedHere = completed = false;
    }

    private void stop() {
        time = -1f;
        sound = null;
    }
}
