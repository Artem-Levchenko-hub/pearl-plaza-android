package ru.pearl.walk;

/** Mark uses the same actor from the park chase through the companion and riding states. */
final class MarkEncounter {
    static final float[][][] ROUTES = {
            {{166.40f, 382.90f}, {162.67f, 382.92f}, {162.55f, 393.85f}, {162.75f, 399.45f},
             {167.8f, 400.54f}, {175.5f, 400.45f}},
            {{175.5f, 400.45f}, {189.0f, 400.5f}, {192.2f, 400.6f}, {193.0f, 391.0f},
             {193.1f, 383.6f}, {183.5f, 382.9f}}
    };
    static final String MOUNT = "Сесть на Марка", DISMOUNT = "Слезть с Марка";
    private static final float CATCH_DISTANCE = 1.6f, MOUNT_DISTANCE = 1.85f;
    private static final float MOUNT_SCALE = 1.52f;
    private static final float[] FOOTPRINT = {-.72f, .68f};
    private static final float[] SIDE_ANGLES = {(float) Math.PI / 2f, -(float) Math.PI / 2f, (float) Math.PI};

    private final NpcSystem cast;
    private final World.Contact collision = new World.Contact();
    private final float[] riderPose = new float[32];
    private int markId = -1, nextPoint = 1;
    private boolean riding;

    MarkEncounter(NpcSystem cast) { this.cast = cast; }

    NpcSystem.Actor actor() { return cast.find(markId); }
    boolean riding() { return riding; }

    void reset() {
        cast.removeStoryActor(markId);
        markId = -1;
        nextPoint = 1;
        riding = false;
    }

    void startNextRun() { nextPoint = 1; }
    void stopRiding() {
        riding = false;
        NpcSystem.Actor dog = actor();
        if (dog != null) {
            dog.storyDogMounted = false;
            dog.storyDogAir = 0f;
            cast.stopStoryActor(dog);
        }
    }

    static float[] bondPlace() {
        float[][] route = ROUTES[ROUTES.length - 1];
        return route[route.length - 1];
    }

    private NpcSystem.Actor spawn(float x, float z, float heading) {
        markId = cast.spawn(NpcSystem.Kind.STORY, x, z, heading, BirthdayScenario.MARK_APPEARANCE);
        NpcSystem.Actor dog = actor();
        if (dog != null) dog.storyDog = true;
        return dog;
    }

    void waitAtPark(Runner runner, float[] spot) {
        if (actor() == null && Math.hypot(runner.x - spot[0], runner.z - spot[1]) < 58f)
            spawn(spot[0], spot[1], .2f);
    }

    void pursue(float dt, Runner runner, int leg, boolean onFoot) {
        float[][] route = ROUTES[leg];
        waitAtPark(runner, route[0]);
        NpcSystem.Actor dog = actor();
        if (dog == null) return;
        float distance = distance(runner, dog);
        // Mark looks back and waits if Denis falls behind, then takes off again.
        if (!onFoot || Math.abs(runner.y - dog.y) > .65f || distance > 10.8f || nextPoint == route.length) {
            cast.stopStoryActor(dog);
            if (onFoot && distance > .5f && distance < 24f) turnToward(dog, runner.x, runner.z, dt);
            return;
        }
        float[] next = route[nextPoint];
        float pace = nextPoint == route.length - 1 ? 2.2f : 3.65f + leg * .20f;
        if (distance > 7f) pace *= .68f;
        if (cast.moveStoryActor(dog, next[0], next[1], pace, dt, runner)) nextPoint++;
    }

    boolean canCatch(Runner runner, int leg) {
        return nextPoint >= ROUTES[leg].length - 1 && cast.storyActorInReach(actor(), runner, CATCH_DISTANCE);
    }

    float[] snapshotChase() {
        NpcSystem.Actor dog = actor();
        return dog == null ? null : new float[]{dog.x, dog.z, dog.heading, nextPoint};
    }

    void restoreChase(float[] saved, int leg) {
        if (saved == null || saved.length != 4 || actor() != null) return;
        for (float value : saved) if (!Float.isFinite(value)) return;
        int point = (int) saved[3];
        float[][] route = ROUTES[leg];
        if (point != saved[3] || point < 1 || point > route.length) return;
        float[] last = route[point - 1], next = route[Math.min(point, route.length - 1)];
        if (Math.hypot(saved[0] - last[0], saved[1] - last[1]) > Math.hypot(next[0] - last[0], next[1] - last[1]) + 4f) return;
        if (spawn(saved[0], saved[1], saved[2]) != null) nextPoint = point;
    }

    void bond(Runner runner) {
        waitAtPark(runner, bondPlace());
        NpcSystem.Actor dog = actor();
        if (dog != null) cast.stopStoryActor(dog);
    }

    void direct(LiveCutscene shot, Runner runner, float dt) {
        NpcSystem.Actor dog = actor();
        if (dog == null) return;
        if (shot.shot == LiveCutscene.Shot.MARK_MEET) {
            float[] exit = ROUTES[0][1];
            if (shot.position() >= 2300) turnToward(dog, exit[0], exit[1], dt);
            else turnToward(dog, runner.x, runner.z, dt);
        } else {
            float trust = shot.markTrust();
            dog.storyDogScale = 1f + (MOUNT_SCALE - 1f) * trust;
            double heading = Math.atan2(dog.x - runner.x, runner.z - dog.z);
            double turn = (heading + Math.PI * (1.0 - .46 * trust)) - dog.heading;
            dog.heading += (float) Math.IEEEremainder(turn, 2 * Math.PI) * Math.min(1f, 4f * dt);
            runner.heading += (float) Math.IEEEremainder(heading - runner.heading, 2 * Math.PI) * Math.min(1f, 3f * dt);
        }
    }

    void stageForHandoff(float x, float z, float heading) {
        if (riding) return;
        NpcSystem.Actor dog = actor();
        if (dog == null) dog = spawn(x, z, heading);
        else if (!cast.placeStoryActor(dog, x, z, heading)) return;
        if (dog != null) dog.storyDogScale = MOUNT_SCALE;
    }

    void follow(float dt, Runner runner, boolean onFoot) {
        if (riding || !onFoot) return;
        NpcSystem.Actor dog = actor();
        if (dog != null && (distance(runner, dog) > 28f || Math.abs(runner.y - dog.y) > 2f)) {
            cast.removeStoryActor(markId);
            markId = -1;
            dog = null;
        }
        if (dog == null && runner.grounded && !runner.world.interiorAt(runner.x, runner.z)) {
            for (float side : SIDE_ANGLES) {
                float heading = runner.heading + side;
                dog = spawn(runner.x + 1.55f * (float) Math.sin(heading),
                            runner.z - 1.55f * (float) Math.cos(heading), runner.heading);
                if (dog != null) break;
            }
        }
        if (dog == null) return;
        dog.storyDogScale = MOUNT_SCALE;
        if (distance(runner, dog) <= 2.15f || Math.abs(runner.y - dog.y) > .45f) {
            cast.stopStoryActor(dog);
            return;
        }
        float behindX = runner.x - 1.35f * (float) Math.sin(runner.heading);
        float behindZ = runner.z + 1.35f * (float) Math.cos(runner.heading);
        cast.moveStoryActor(dog, behindX, behindZ, Math.max(1.72f, Math.min(5.25f, runner.speed + .55f)), dt, runner);
    }

    boolean canMount(Runner runner) {
        return runner.grounded && !runner.fallen && !runner.climb.active()
                && cast.storyActorInReach(actor(), runner, MOUNT_DISTANCE);
    }

    boolean mount(Runner runner, RideSystem rides, WaterSystem water) {
        if (riding || !canMount(runner)) return false;
        NpcSystem.Actor dog = actor();
        if (!clearTransfer(runner, rides, water, dog.x, dog.y, dog.z)
                || !clearRide(runner.world, rides, water, dog.x, dog.y, dog.z, dog.heading)) return false;
        place(runner, dog.x, dog.y, dog.z);
        runner.heading = dog.heading;
        runner.resetBackwardRun();
        runner.clearBufferedJump();
        dog.storyDogScale = MOUNT_SCALE;
        dog.storyDogMounted = true;
        dog.speed = 0f;
        riding = true;
        return true;
    }

    boolean dismount(Runner runner, RideSystem rides, WaterSystem water) {
        if (!riding || !runner.grounded || runner.speed > .62f) return false;
        for (float side : SIDE_ANGLES) {
            float direction = runner.heading + side;
            float x = runner.x + 1.16f * (float) Math.sin(direction);
            float z = runner.z - 1.16f * (float) Math.cos(direction);
            float y = runner.world.floorNear(x, z, runner.y);
            if (Math.abs(y - runner.y) > .26f || !clearTransfer(runner, rides, water, x, y, z)) continue;
            place(runner, x, y, z);
            stopRiding();
            return true;
        }
        return false;
    }

    void stepRiding(Runner runner, RideSystem rides, WaterSystem water, float dx, float dz, float dt) {
        NpcSystem.Actor dog = actor();
        if (dog == null) { riding = false; return; }
        float x = runner.x, y = runner.y, z = runner.z, heading = runner.heading, vy = runner.vy;
        boolean grounded = runner.grounded;
        runner.stepMounted(dx, dz, dt);
        if (!clearRide(runner.world, rides, water, runner.x, runner.y, runner.z, runner.heading)) {
            runner.x = x;
            runner.z = z;
            runner.heading = heading;
            runner.vx = runner.vz = runner.speed = 0f;
            if (!clearRide(runner.world, rides, water, x, runner.y, z, heading)) {
                runner.y = y;
                runner.vy = grounded ? 0f : Math.min(0f, vy);
                runner.grounded = grounded;
            }
        }
        dog.x = runner.x;
        dog.y = runner.y;
        dog.z = runner.z;
        dog.heading = runner.heading;
        dog.speed = runner.speed;
        if (runner.grounded) dog.phase = (dog.phase + runner.speed * dt / 2.35f) % 1f;
        dog.storyDogAir = runner.grounded ? 0f : Math.min(1f, Math.abs(runner.vy) * .18f + .46f);
    }

    float[] pose(Runner runner) {
        NpcSystem.Actor dog = actor();
        float gallop = Math.min(1f, runner.speed / 4f);
        float swing = dog == null ? 0f : (float) Math.sin(dog.phase * (float) (2 * Math.PI));
        float body = .062f * gallop * swing - .063f * Math.min(1f, runner.compression);
        float lean = -.22f - .11f * gallop;
        float roll = .030f * Math.max(-1f, Math.min(1f, runner.turnRate / 3f));
        riderPose[9] = .34f + body;
        riderPose[10] = .095f;
        riderPose[12] = lean;
        riderPose[14] = roll;
        riderPose[28] = roll * .5f;
        for (int i = 0; i < 2; i++) {
            float side = i == 0 ? 1f : -1f;
            int foot = i * 4, hand = 16 + i * 4;
            riderPose[foot] = .34f * side;
            riderPose[foot + 1] = .59f + .38f * body;
            riderPose[foot + 2] = .15f - side * .04f;
            riderPose[hand] = .205f * side;
            riderPose[hand + 1] = 1.35f + .55f * body;
            riderPose[hand + 2] = -.53f;
        }
        return riderPose;
    }

    private boolean clearRide(World world, RideSystem rides, WaterSystem water,
                              float x, float y, float z, float heading) {
        if (!clear(world, rides, water, x, y, z, Runner.MOUNT_RADIUS, Runner.MOUNT_HEIGHT)) return false;
        float sin = (float) Math.sin(heading), cos = (float) Math.cos(heading);
        for (float length : FOOTPRINT) {
            if (!clear(world, rides, water, x + sin * length, y, z - cos * length, .34f, 1.31f)) return false;
        }
        return true;
    }

    private boolean clearTransfer(Runner runner, RideSystem rides, WaterSystem water, float x, float y, float z) {
        float dx = x - runner.x, dz = z - runner.z, dy = y - runner.y;
        int samples = Math.max(1, (int) Math.ceil(Math.hypot(dx, dz) / .12f));
        float previousY = runner.y;
        for (int i = 1; i <= samples; i++) {
            float t = (float) i / samples;
            float px = runner.x + dx * t, pz = runner.z + dz * t;
            float floor = runner.world.floorNear(px, pz, runner.y + dy * t);
            if (Math.abs(floor - previousY) > .17f || !clear(runner.world, rides, water, px, floor, pz,
                    Runner.RADIUS, Runner.STANDING_HEIGHT)) return false;
            previousY = floor;
        }
        return true;
    }

    private boolean clear(World world, RideSystem rides, WaterSystem water,
                          float x, float y, float z, float radius, float height) {
        if (!Float.isFinite(y) || !World.inside(world.boundary, x, z)
                || world.contactHeight(x, z, radius, y + .17f, y, y + height, collision)) return false;
        // Parked vehicles are indexed by their support level, including during a jump.
        float floor = world.floorBelow(x, z, y + .17f, radius);
        return !rides.overlapsVehicles(x, z, radius, floor)
                && (!water.blocksFenceClimb(x, z, radius) || floor > water.level() + .25f);
    }

    private static void place(Runner runner, float x, float y, float z) {
        runner.x = x;
        runner.y = y;
        runner.z = z;
        runner.vx = runner.vy = runner.vz = runner.speed = 0f;
        runner.grounded = true;
    }

    private static float distance(Runner runner, NpcSystem.Actor dog) {
        return (float) Math.hypot(runner.x - dog.x, runner.z - dog.z);
    }

    private static void turnToward(NpcSystem.Actor dog, float x, float z, float dt) {
        double delta = Math.IEEEremainder(Math.atan2(x - dog.x, dog.z - z) - dog.heading, 2 * Math.PI);
        dog.heading += (float) delta * Math.min(1f, 5f * dt);
    }
}
