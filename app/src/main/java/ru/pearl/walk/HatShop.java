package ru.pearl.walk;

/** Fixed booth and optional conversation on Pearl Plaza's upper gallery. */
final class HatShop {
    static final float X = -48.15f, Y = 10.20f, Z = 417.90f;
    static final float HALF_WIDTH = 1.28f, HALF_DEPTH = .72f;
    static final float COUNTER_FRONT = HALF_DEPTH, COUNTER_BACK = .10f, COUNTER_TOP = 1.04f;
    static final float POST_X = 1.22f, POST_Z = .66f, POST_HALF_WIDTH = .047f;
    static final float CANOPY_BOTTOM = 2.18f, CANOPY_TOP = 2.37f;
    static final float VENDOR_X = X - .38f, VENDOR_Z = Z - .51f;
    static final String ACTION = "Поговорить с продавщицей";
    private static final float WALK_RADIUS = .28f;
    private boolean requested;

    static boolean inReach(Runner runner) {
        if (!runner.grounded || runner.fallen || runner.climb.active() || Math.abs(runner.y - Y) > .28f
                || !runner.world.interiorAt(runner.x, runner.z)) return false;
        float dx = runner.x - X, front = runner.z - Z;
        return front >= 1.00f && dx * dx + (front - .62f) * (front - .62f) <= 1.92f * 1.92f;
    }

    synchronized boolean request(Runner runner, boolean available) {
        if (requested || !available || !inReach(runner)) return false;
        requested = true;
        return true;
    }

    synchronized String poll() {
        if (!requested) return null;
        requested = false;
        return LiveCutscene.Shot.HAT_SHOP.id;
    }

    synchronized void clear() { requested = false; }

    static void faceVendor(Runner runner) {
        runner.heading = (float) Math.atan2(VENDOR_X - runner.x, runner.z - VENDOR_Z);
        runner.vx = runner.vz = runner.speed = 0f;
        runner.clearBufferedJump();
    }

    static void guardWalker(Runner runner, float fromX, float fromY, float fromZ) {
        if (!intersectsBooth(runner.x, runner.y, runner.z) || intersectsBooth(fromX, fromY, fromZ)) return;
        if (!intersectsBooth(runner.x, runner.y, fromZ)) {
            runner.z = fromZ;
            runner.vz = 0f;
        } else {
            if (intersectsBooth(fromX, runner.y, runner.z)) {
                runner.z = fromZ;
                runner.vz = 0f;
            }
            runner.x = fromX;
            runner.vx = 0f;
        }
        runner.speed = (float) Math.hypot(runner.vx, runner.vz);
    }

    private static boolean intersectsBooth(float x, float y, float z) {
        return y > Y - .16f && y < Y + CANOPY_TOP && Math.abs(x - X) < HALF_WIDTH + WALK_RADIUS
                && Math.abs(z - Z) < HALF_DEPTH + WALK_RADIUS;
    }

    static boolean blocksCamera(float x, float z, float radius, float y) {
        x -= X;
        z -= Z;
        y -= Y;
        if (Math.abs(x) > HALF_WIDTH + .13f + radius || Math.abs(z) > HALF_DEPTH + .11f + radius
                || y < -radius || y > CANOPY_TOP + radius) return false;
        if (y >= CANOPY_BOTTOM - radius) return true;
        if (y <= COUNTER_TOP + radius && z >= COUNTER_BACK - radius && z <= COUNTER_FRONT + radius) return true;
        return Math.abs(Math.abs(x) - POST_X) <= POST_HALF_WIDTH + radius
                && Math.abs(Math.abs(z) - POST_Z) <= POST_HALF_WIDTH + radius;
    }

    static void compose(float seconds, Runner hero, float[] view) {
        if (seconds >= 8.08f) {
            float drift = smooth(seconds, 8.08f, 10.70f);
            view[0] = hero.x + 2.24f - .16f * drift;
            view[1] = Y + 1.62f;
            view[2] = Math.max(Z + 1.06f, hero.z - .54f);
            view[3] = hero.x;
            view[4] = Y + 1.40f;
            view[5] = hero.z;
            return;
        }
        float glide = smooth(seconds, .55f, 4.7f);
        float seller = smooth(seconds, 4.95f, 5.53f);
        // The camera stays on the east side of the counter for all three speakers.
        view[0] = mix(X + 3.55f - .37f * glide, X + 2.43f, seller);
        view[1] = mix(Y + 2.00f - .15f * glide, Y + 1.64f, seller);
        view[2] = mix(Z + 3.18f - .30f * glide, Z + 2.72f, seller);
        view[3] = mix((hero.x + VENDOR_X) * .5f, VENDOR_X - .10f, seller);
        view[4] = mix(Y + 1.31f, Y + 1.39f, seller);
        view[5] = mix((hero.z + VENDOR_Z) * .5f, Z - .18f, seller);
    }

    static void poseDenis(float seconds, float weight, float[] rig) {
        float ask = weight * smooth(seconds, .72f, 1.18f) * (1f - smooth(seconds, 4.68f, 5.13f));
        float answer = weight * smooth(seconds, 8.34f, 8.65f) * (1f - smooth(seconds, 9.93f, 10.48f));
        rig[16] += (.60f + .07f * (float) Math.sin(seconds * 5f)) * ask + .47f * answer;
        rig[17] += .62f * ask + .24f * answer;
        rig[18] += .17f * ask + .36f * answer;
        rig[12] += .045f * ask - .071f * answer;
    }

    static float smooth(float value, float begin, float end) {
        float t = Math.max(0f, Math.min(1f, (value - begin) / (end - begin)));
        return t * t * (3f - 2f * t);
    }

    private static float mix(float a, float b, float t) { return a + (b - a) * t; }
}
