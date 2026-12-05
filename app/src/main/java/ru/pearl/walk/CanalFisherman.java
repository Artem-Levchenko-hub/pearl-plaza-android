package ru.pearl.walk;

/** Optional conversation on the dry eastern end of the Matisov pier. */
final class CanalFisherman {
    static final String ID = "canal_fisherman";
    static final String ACTION = "Поговорить с рыбаком";
    static final String CAPTION = "Рыбак: Хуй вам, а не каноэ!";
    static final float X = -39.25f, Y = -3.65f, Z = 349.32f;
    static final float DURATION = 6.125f, LINE_START = 3.14f, LINE_END = 4.86f;
    private static final float REACH = 2.20f;
    private static final float RECORDING_START = 3f;
    // Amplitude of the supplied recording sampled at 20 Hz.
    private static final int[] MOUTH = {
            0, 0, 0, 0, 10, 37, 60, 65, 49, 100, 100, 100, 100, 63, 85, 56,
            43, 63, 74, 81, 80, 18, 31, 80, 52, 79, 99, 100, 84, 58, 46, 22,
            0, 0, 0, 0, 0
    };
    private boolean requested;

    static float mouth(float seconds) {
        float sample = (seconds - RECORDING_START) * 20f;
        if (sample < 0f || sample >= MOUTH.length - 1) return 0f;
        int left = (int) sample;
        return (MOUTH[left] + (MOUTH[left + 1] - MOUTH[left]) * (sample - left)) * .01f;
    }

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
