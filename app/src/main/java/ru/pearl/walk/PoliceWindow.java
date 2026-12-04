package ru.pearl.walk;

/** Triggers the recording at the eastern recess of the baked police station (OSM way 1063403528). */
final class PoliceWindow {
    static final float X = -214.70f, Y = 1.60f, Z = -215.38f;
    private static final float START_RANGE = 8f, REARM_RANGE = 11f;

    private enum Result { ACTIVE, COMPLETE, FAILED }

    static final class Playback {
        private volatile Result result = Result.ACTIVE;

        void finish() { result = Result.COMPLETE; }
        void fail() { result = Result.FAILED; }
    }

    private boolean playedHere, completed;
    private volatile Playback playback;

    Playback playback() { return playback; }

    void rearm() { if (playback == null) playedHere = false; }

    void update(Runner runner, boolean listen) {
        Playback current = playback;
        if (current != null) {
            Result result = current.result;
            if (result == Result.ACTIVE) return;
            playback = null;
            if (result == Result.COMPLETE) completed = true;
        }
        float dx = runner.x - X, dz = runner.z - Z;
        float distanceSquared = dx * dx + dz * dz;
        boolean within = dx > 0f && distanceSquared < REARM_RANGE * REARM_RANGE
                && Math.abs(runner.y + 1.52f - Y) < 1.5f;
        if (!within) playedHere = false;
        if (!within || !listen || playedHere || distanceSquared > START_RANGE * START_RANGE) return;
        playedHere = true;
        playback = new Playback();
    }

    boolean pollCompleted() {
        boolean result = completed;
        completed = false;
        return result;
    }

    void reset() {
        playback = null;
        playedHere = completed = false;
    }
}
