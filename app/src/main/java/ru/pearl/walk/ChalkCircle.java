package ru.pearl.walk;

/** The chalk ring is on the east entrance apron of the mapped Decathlon building. */
final class ChalkCircle {
    static final String SHOT_ID = "chalk_circle", LINE = "Ну ты и тряпка";
    static final float DURATION = 5.60f, LINE_START = 2.25f, LINE_END = 3.85f;
    // Old-name POI 7048704117 and main door 11056632465 in the gameplay OSM snapshot.
    static final float X = 55.62f, Z = -237.02f, RADIUS = .75f;
    static final float WOMAN_X = 54.68f, WOMAN_Z = -234.77f;
    static final float WOMAN_HEADING = (float) Math.atan2(X - WOMAN_X, WOMAN_Z - Z);
    private static final float PLAYER_HEADING = WOMAN_HEADING - (float) Math.PI;
    private static final float PRESS = .065f, RELEASE = .05f;
    private static final int ESCAPE_ATTEMPTS = 3;

    private enum State { OPEN, TRAPPED, SCENE, COMPLETE }

    private final World world;
    private final float floor;
    private State state = State.OPEN;
    private boolean armed, pending;
    private int attempts;

    ChalkCircle(World world) {
        this.world = world;
        floor = world.floorNear(X, Z, 0f);
    }

    float floor() { return floor; }

    synchronized boolean trapped() { return state == State.TRAPPED || state == State.SCENE; }

    /** Called after ordinary walking. Returns true only for an actual recentering teleport. */
    synchronized boolean advance(Runner runner, float moveX, float moveZ, boolean freeOnFoot) {
        if (state == State.COMPLETE) return false;
        float dx = runner.x - X, dz = runner.z - Z, distance2 = dx * dx + dz * dz;
        boolean atSite = runner.world == world && runner.y >= floor - .22f && runner.y <= floor + 1.60f;
        if (!freeOnFoot || !atSite || runner.fallen || runner.climb.active()) {
            if (state == State.TRAPPED && (!atSite || runner.fallen || distance2 > 2.5f * 2.5f))
                reset();
            return false;
        }

        if (state == State.OPEN) {
            if (!runner.grounded || Math.abs(runner.y - floor) > .22f || distance2 > RADIUS * RADIUS) return false;
            state = State.TRAPPED;
            armed = true;
        }

        if (state == State.SCENE) {
            center(runner);
            runner.heading = PLAYER_HEADING;
            return false;
        }

        float input2 = moveX * moveX + moveZ * moveZ;
        if (input2 <= RELEASE * RELEASE) armed = true;
        if (distance2 <= RADIUS * RADIUS) return false;
        if (armed && input2 >= PRESS * PRESS && dx * moveX + dz * moveZ > 0f) {
            center(runner);
            armed = false;
            if (++attempts == ESCAPE_ATTEMPTS) {
                runner.heading = PLAYER_HEADING;
                state = State.SCENE;
                pending = true;
            }
            return true;
        }

        // A held stick can still steer inside the chalk, but cannot create another attempt.
        float inverse = 1f / (float) Math.sqrt(distance2);
        float nx = dx * inverse, nz = dz * inverse;
        runner.x = X + nx * (RADIUS - .008f);
        runner.z = Z + nz * (RADIUS - .008f);
        float outward = Math.max(0f, runner.vx * nx + runner.vz * nz);
        runner.vx -= outward * nx;
        runner.vz -= outward * nz;
        runner.speed = (float) Math.hypot(runner.vx, runner.vz);
        return false;
    }

    private void center(Runner runner) {
        runner.x = X;
        runner.y = floor;
        runner.z = Z;
        runner.vx = runner.vy = runner.vz = runner.speed = 0f;
        runner.stride = runner.runBlend = runner.stepOffset = runner.turnRate = 0f;
        runner.comOffset = runner.comVelocity = runner.landingImpact = runner.compression = 0f;
        runner.grounded = true;
        runner.clearBufferedJump();
        runner.resetBackwardRun();
    }

    synchronized String poll() {
        if (!pending) return null;
        pending = false;
        return SHOT_ID;
    }

    synchronized void finishCutscene() {
        state = State.COMPLETE;
        pending = false;
    }

    synchronized void reset() {
        state = State.OPEN;
        attempts = 0;
        armed = pending = false;
    }

    static void compose(float seconds, Runner hero, float[] view) {
        float reveal = smooth(seconds, .30f, 1.37f);
        float close = smooth(seconds, 1.31f, 2.28f);
        float linger = smooth(seconds, 4.35f, 5.30f);
        float y = hero.y;
        // Start low over the chalk. Slide to show the woman in front of the blue entrance arch.
        view[0] = mix(58.85f - .38f * reveal, 57.21f + .25f * linger, close);
        view[1] = y + mix(1.85f - .09f * reveal, 1.59f, close);
        view[2] = mix(-238.86f + .58f * reveal, -236.11f - .14f * linger, close);
        view[3] = mix(X - .42f * reveal, WOMAN_X, close);
        view[4] = y + mix(.82f + .23f * reveal, 1.37f, close);
        view[5] = mix(Z + .61f * reveal, WOMAN_Z, close);
    }

    static void poseDenis(float seconds, float cameraWeight, float[] rig) {
        float settle = smooth(seconds, 0f, .29f) * (1f - smooth(seconds, .41f, 1.13f)) * cameraWeight;
        float response = smooth(seconds, 2.60f, 3.11f) * (1f - smooth(seconds, 4.51f, 5.48f)) * cameraWeight;
        rig[12] += .11f * settle - .046f * response;
        rig[14] -= .048f * response;
        rig[16] += .33f * settle + .18f * response;
        rig[17] += .38f * settle + .31f * response;
        rig[18] += .13f * response;
        rig[20] += .23f * settle;
        rig[21] += .35f * settle;
    }

    static float smooth(float value, float start, float end) {
        float t = Math.max(0f, Math.min(1f, (value - start) / (end - start)));
        return t * t * (3f - 2f * t);
    }

    static float mix(float a, float b, float weight) { return a + (b - a) * weight; }
}
