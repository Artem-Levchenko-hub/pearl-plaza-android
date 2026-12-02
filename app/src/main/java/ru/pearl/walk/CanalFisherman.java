package ru.pearl.walk;

/** Optional conversation on the dry eastern end of the Matisov pier. */
final class CanalFisherman {
    static final String ID = "canal_fisherman";
    static final String ACTION = "Поговорить с рыбаком";
    static final String CAPTION = "Рыбак: Хуй вам, а не каноэ!";
    static final float X = -39.25f, Y = -3.65f, Z = 349.32f;
    static final float DURATION = 6.5f, LINE_START = 3f, LINE_END = 5.23f;
    private static final float REACH = 2.20f;
    private boolean requested;

    static boolean inReach(Runner runner) {
        if (!runner.grounded || runner.fallen || runner.climb.active() || Math.abs(runner.y - Y) > .28f)
            return false;
        float dx = runner.x - X, dz = runner.z - Z;
        return dx * dx + dz * dz <= REACH * REACH;
    }

    synchronized boolean request(Runner runner, boolean available) {
        if (requested || !available || !inReach(runner)) return false;
        runner.vx = runner.vz = runner.speed = 0f;
        runner.clearBufferedJump();
        requested = true;
        return true;
    }

    synchronized String poll() {
        if (!requested) return null;
        requested = false;
        return ID;
    }

    synchronized void clear() { requested = false; }
}
