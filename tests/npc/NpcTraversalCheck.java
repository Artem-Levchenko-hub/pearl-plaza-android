package ru.pearl.walk;

import android.content.Context;
import java.io.InputStream;

/** Exercises the bench next to Pearl Plaza's south entrance using shipped collision data. */
final class NpcTraversalCheck {
    private static final float BENCH_WEST = -65.539f, BENCH_EAST = -63.239f;
    private static final float BENCH_Z = 465.925f, BENCH_HEIGHT = .54f;
    private static final float PLAYER_X = -70f, PLAYER_Z = 482f;

    private static final class District implements NpcSystem.Environment {
        final World world;
        final RideSystem rides;
        final WaterSystem water;
        final World.Contact contact = new World.Contact();
        final NpcSystem npcs;
        boolean ceiling;
        boolean blockedLanding;

        District() throws Exception {
            Context context = new Context();
            world = new World(context);
            rides = new RideSystem(world);
            water = new WaterSystem(world, world.waterData, rides::overlapsVehicles);
            npcs = new NpcSystem(this, rides);
            try (InputStream routes = context.getAssets().open("pedestrian-routes.bin")) {
                npcs.loadStreetRoutes(routes);
            }
        }

        public float floor(float x, float z) { return world.floorNear(x, z, 0f); }

        public boolean canOccupy(float x, float z, float radius, float y) {
            return world.walkable(x, z, y) && !world.solidAt(x, z, radius, y + .4f)
                    && !water.blocksFenceClimb(x, z, radius) && !rides.overlapsParked(x, z, radius);
        }

        public float bodyFloor(float x, float z, float maxY, float radius) {
            return world.floorBelow(x, z, maxY, radius);
        }

        public boolean bodyClear(float x, float y, float z, float radius) {
            return World.inside(world.boundary, x, z)
                    && !world.contactHeight(x, z, radius, y - radius + .026f, y - radius, y + radius, contact)
                    && !rides.vehicleSolidAt(x, z, radius, y)
                    && (!water.blocksFenceClimb(x, z, radius) || world.floorBelow(x, z, y + radius, radius) > water.level() + .25f)
                    && (!ceiling || !nearBench(x, z) || y + radius < 2.12f)
                    && (!blockedLanding || x < -62.65f || Math.abs(z - BENCH_Z) > .45f);
        }

        public boolean lineClear(float x, float y, float z, float tx, float ty, float tz) {
            int samples = Math.max(1, (int) Math.ceil(Math.hypot(tx - x, tz - z) / .15f));
            for (int i = 1; i <= samples; i++) {
                float t = (float) i / samples, px = x + (tx - x) * t, py = y + (ty - y) * t, pz = z + (tz - z) * t;
                if (world.solidAt(px, pz, .08f, py) || rides.vehicleSolidAt(px, pz, .08f, py)) return false;
            }
            return true;
        }

        void step(float dt) { npcs.step(dt, PLAYER_X, 0f, PLAYER_Z, true); }

        NpcSystem.Actor awaitWalker(float dt) {
            for (int i = 0; i < (int) (5f / dt); i++) {
                step(dt);
                for (int slot = 0; slot < NpcSystem.CAPACITY; slot++) {
                    NpcSystem.Actor actor = npcs.actorAt(slot);
                    if (actor != null && actor.kind == NpcSystem.Kind.HUMAN && nearBench(actor.x, actor.z)) return actor;
                }
            }
            throw new AssertionError("ordinary pedestrian should arrive on the observed bench route");
        }
    }

    private static boolean nearBench(float x, float z) {
        return x > BENCH_WEST - 5.5f && x < BENCH_EAST + 3f && Math.abs(z - BENCH_Z) < 1.25f;
    }

    private static void require(boolean condition, String message) {
        if (!condition) throw new AssertionError(message);
    }

    private static void traverse(float dt) throws Exception {
        District district = new District();
        require(district.world.floorNear(-64.5f, BENCH_Z, 0f) == BENCH_HEIGHT, "shipped bench must be a real support");
        NpcSystem.Actor walker = district.awaitWalker(dt);
        boolean roseFromGround = false, stoodOnBench = false, airborneOutside = false, landed = false;
        float lastX = walker.x, lastY = walker.y, lastZ = walker.z, previousDelta = 0f;
        int acceleratingFrames = 0;
        for (int i = 0; i < (int) (22f / dt); i++) {
            district.step(dt);
            float dx = walker.x - lastX, dy = walker.y - lastY, dz = walker.z - lastZ;
            require(Math.hypot(Math.hypot(dx, dz), dy) <= 5f * dt + .001f, "continuous motion at frame " + i);
            require(district.bodyClear(walker.x, walker.y + .33f, walker.z, .29f)
                    && district.bodyClear(walker.x, walker.y + 1.04f, walker.z, .43f)
                    && district.bodyClear(walker.x, walker.y + 1.69f, walker.z, .22f), "body must not pass through the bench or walls");
            if (walker.x < BENCH_WEST && walker.y > .14f) {
                roseFromGround = true;
                require(!walker.readyToTalk(), "a mantle cannot be interrupted by selecting the NPC for dialogue");
            }
            if (walker.x > BENCH_WEST && walker.x < BENCH_EAST && walker.y == BENCH_HEIGHT) stoodOnBench = true;
            if (stoodOnBench && walker.x > BENCH_EAST + .05f && walker.y > .08f) {
                airborneOutside = true;
                if (dy < 0f && previousDelta < 0f && dy < previousDelta - .0001f) acceleratingFrames++;
            }
            if (airborneOutside && walker.y == 0f) {
                landed = true;
                break;
            }
            lastX = walker.x;
            lastY = walker.y;
            lastZ = walker.z;
            previousDelta = dy;
        }
        require(roseFromGround && stoodOnBench, "pedestrian mantles from the paving onto supported bench top");
        require(airborneOutside && landed && acceleratingFrames >= 2, "pedestrian leaves the edge, accelerates under gravity and lands on the paving");
        System.out.printf(java.util.Locale.ROOT, "Bench approach, mantle and descent at %.4f s: x %.3f, z %.3f%n", dt, walker.x, walker.z);
        boolean bypassed = false;
        for (int i = 0; i < (int) (35f / dt); i++) {
            district.step(dt);
            if (walker.z > 468.8f) bypassed = true;
            if (bypassed && walker.y == BENCH_HEIGHT && walker.x > BENCH_WEST && walker.x < BENCH_EAST) return;
        }
        throw new AssertionError("pedestrian should loop back around the obstacle and climb again");
    }

    private static void blocksUnsafeClimb() throws Exception {
        District district = new District();
        district.ceiling = true;
        NpcSystem.Actor walker = district.awaitWalker(.02f);
        for (int i = 0; i < 450; i++) {
            district.step(.02f);
            require(walker.y == 0f, "blocked climb must leave the pedestrian on the paving");
        }
        district.ceiling = false;
        for (int i = 0; i < 500; i++) {
            district.step(.02f);
            if (walker.y == BENCH_HEIGHT && walker.x > BENCH_WEST && walker.x < BENCH_EAST) return;
        }
        throw new AssertionError("pedestrian did not retry when the clearance returned");
    }

    private static void brakesWhenLandingChanges() throws Exception {
        District district = new District();
        float dt = .02f;
        NpcSystem.Actor walker = district.awaitWalker(dt);
        for (int i = 0; i < 900 && walker.x <= -62.93f; i++) district.step(dt);
        require(walker.y > .18f && walker.x > -62.93f && walker.x < -62.65f,
                "blocker enters after launch when the pedestrian is still outside its footprint");
        district.blockedLanding = true;
        for (int i = 0; i < 45; i++) {
            float oldY = walker.y;
            district.step(dt);
            require(walker.y <= oldY + .001f, "an interrupted descent must keep falling without rewinding");
            require(walker.x < -62.65f, "flight brakes before the new obstruction");
            if (walker.y == 0f) return;
        }
        throw new AssertionError("pedestrian must land on a nearby clear support when the endpoint closes");
    }

    public static void main(String[] args) throws Exception {
        traverse(1f / 120f);
        traverse(.05f);
        blocksUnsafeClimb();
        brakesWhenLandingChanges();
    }
}
