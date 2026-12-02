package ru.pearl.walk;

/** A local actor in the open courtyard of School No. 547 (OSM relation 4100384). */
final class SchoolElephant {
    static final float X = 423.85f, Z = 158.40f, HEADING = -1.92f;
    static final String LABEL = "Поговорить со слоном";
    static final String LINE = "Слон: Как настроение?";
    static final float REPLY_SECONDS = 2.45f;
    static final float LEG_X = .53f, FRONT_Z = -.70f, REAR_Z = .89f;
    private static final float HEADING_COS = (float) Math.cos(HEADING);
    private static final float HEADING_SIN = (float) Math.sin(HEADING);
    private static final float INTERACTION_RANGE = 3.52f;

    private final World world;
    final float floor;
    final boolean present;
    private float phase;
    private float replyAge = REPLY_SECONDS;
    private boolean completedReply;

    SchoolElephant(World world) {
        this.world = world;
        floor = world.floorNear(X, Z, 0f);
        present = supported();
    }

    private boolean supported() {
        if (!Float.isFinite(floor) || !world.walkable(X, Z, floor)) return false;
        for (int side = -1; side <= 1; side += 2) {
            if (!footSupported(side * LEG_X, FRONT_Z) || !footSupported(side * LEG_X, REAR_Z)) return false;
        }
        return true;
    }

    private boolean footSupported(float lx, float lz) {
        float x = worldX(lx, lz), z = worldZ(lx, lz);
        if (!world.walkable(x, z, floor) || world.solidAt(x, z, .27f, floor + .38f)) return false;
        return Math.abs(world.floorNear(x, z, floor) - floor) <= .025f;
    }

    static float worldX(float lx, float lz) { return X + HEADING_COS * lx - HEADING_SIN * lz; }
    static float worldZ(float lx, float lz) { return Z + HEADING_SIN * lx + HEADING_COS * lz; }

    void advance(float dt) {
        if (!(dt > 0f) || !Float.isFinite(dt)) return;
        phase = (phase + dt) % 31.415927f;
        if (replyAge < REPLY_SECONDS) {
            replyAge = Math.min(REPLY_SECONDS, replyAge + dt);
            if (replyAge == REPLY_SECONDS) completedReply = true;
        }
    }

    String action(Runner runner) { return withinReach(runner) ? LABEL : null; }

    String interact(Runner runner) {
        if (!withinReach(runner)) return null;
        if (replyAge == REPLY_SECONDS) replyAge = 0f;
        return LINE;
    }

    String caption() { return replyAge < REPLY_SECONDS ? LINE : null; }

    boolean pollCompleted() {
        boolean completed = completedReply;
        completedReply = false;
        return completed;
    }

    void cancelReply() {
        replyAge = REPLY_SECONDS;
        completedReply = false;
    }

    float phase() { return phase; }
    float greeting() {
        return ease(replyAge / .44f) * (1f - ease((replyAge - .78f) / 1.26f));
    }

    private boolean withinReach(Runner runner) {
        if (!present || !runner.grounded || runner.fallen || runner.climb.active()
                || Math.abs(runner.y - floor) > .46f) return false;
        float dx = X - runner.x, dz = Z - runner.z;
        if (dx * dx + dz * dz > INTERACTION_RANGE * INTERACTION_RANGE) return false;
        // Keep the same support and line of sight if a map change moves a fence into this approach.
        for (int i = 1; i < 5; i++) {
            float x = runner.x + dx * i * .2f, z = runner.z + dz * i * .2f;
            if (world.solidAt(x, z, .13f, floor + 1.12f)) return false;
        }
        return true;
    }

    void guardWalker(Runner runner, float oldX, float oldZ) {
        if (!present || runner.y < floor - .35f || runner.y > floor + 2.55f
                || Math.abs(runner.x - X) > 2.5f || Math.abs(runner.z - Z) > 2.5f) return;
        if (bodyMetric(runner.x, runner.z) >= 1f || bodyMetric(oldX, oldZ) < 1f) return;
        runner.x = oldX;
        runner.z = oldZ;
        runner.vx *= .25f;
        runner.vz *= .25f;
        runner.speed *= .25f;
    }

    private static float bodyMetric(float x, float z) {
        float dx = x - X, dz = z - Z;
        float side = (HEADING_COS * dx + HEADING_SIN * dz) / 1.11f;
        float length = (-HEADING_SIN * dx + HEADING_COS * dz + .22f) / 1.87f;
        return side * side + length * length;
    }

    private static float ease(float value) {
        float t = Math.max(0f, Math.min(1f, value));
        return t * t * (3f - 2f * t);
    }
}
