package ru.pearl.walk;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.DataOutputStream;

final class NpcVehicleCheck {
    private static final float DT = 1f / 60f;
    private static final float HALF_WIDTH = .92f, HALF_LENGTH = 1.65f;

    private static final class Ground implements NpcSystem.Environment {
        float wall = Float.NEGATIVE_INFINITY;
        float shelf = Float.NEGATIVE_INFINITY;
        boolean slidingBody;

        public float floor(float x, float z) { return z < shelf ? -.24f : 0f; }
        public boolean canOccupy(float x, float z, float radius, float fromY) {
            return z >= wall + radius && (!slidingBody || z < -.52f || z > .12f);
        }
        public boolean lineClear(float x, float y, float z, float tx, float ty, float tz) {
            return (z >= wall) == (tz >= wall);
        }
    }

    private static final class Fixture {
        final Ground ground = new Ground();
        final NpcSystem npcs = new NpcSystem(ground);

        NpcSystem.Actor place(NpcSystem.Kind kind, float x, float z) {
            int id = npcs.spawn(kind, x, z, 0f, 2);
            require(id >= 0, "fixture could not spawn an actor");
            return npcs.find(id);
        }

        void sweep(float x0, float y0, float z0, float heading0,
                   float x1, float y1, float z1, float heading1, float dt) {
            npcs.vehicleSweep(x0, y0, z0, heading0, x1, y1, z1, heading1, HALF_WIDTH, HALF_LENGTH, dt);
        }

        void fast() { sweep(0f, 0f, 3f, 0f, 0f, 0f, -3f, 0f, .10f); }
        void frame() { npcs.step(DT, 24f, 0f, 18f, false); }

        Sample observe(NpcSystem.Actor actor, float seconds) {
            Sample sample = new Sample();
            float initialX = actor.x, initialZ = actor.z;
            for (int i = 0; i < seconds / DT; i++) {
                frame();
                require(Float.isFinite(actor.x) && Float.isFinite(actor.y) && Float.isFinite(actor.z),
                        "vehicle reaction produced a nonfinite position");
                sample.loft = Math.max(sample.loft, actor.y - ground.floor(actor.x, actor.z));
                sample.distance = Math.max(sample.distance,
                        (float) Math.hypot(actor.x - initialX, actor.z - initialZ));
                sample.minZ = Math.min(sample.minZ, actor.z);
                sample.tilt = Math.max(sample.tilt, actor.fall);
            }
            return sample;
        }
    }

    private static final class Sample {
        float loft, distance, tilt, minZ = Float.POSITIVE_INFINITY;
    }

    private static void sweptContactAndRecovery() {
        Fixture f = new Fixture();
        NpcSystem.Actor actor = f.place(NpcSystem.Kind.STORY, 0f, 0f);
        int id = actor.id;
        f.fast();
        Sample motion = f.observe(actor, .85f);
        require(motion.loft > .19f && motion.distance > .75f && motion.tilt > .35f,
                "vehicle passing completely between its endpoints never knocked the actor");
        require(motion.distance < 3.6f && motion.loft < .9f,
                "swept contact exceeded the game animation envelope");
        f.observe(actor, 3f);
        require(f.npcs.find(id) == actor && Math.abs(actor.y) < .02f
                        && actor.fall == 0f && actor.recoil == 0f && actor.kneel == 0f,
                "actor failed to land, stand up and retain its original ID");
    }

    private static void speedAndAngle() {
        Fixture slow = new Fixture();
        NpcSystem.Actor walker = slow.place(NpcSystem.Kind.STORY, 0f, 0f);
        slow.sweep(0f, 0f, 2.08f, 0f, 0f, 0f, 1.88f, 0f, .10f);
        Sample bump = slow.observe(walker, .7f);
        require(bump.distance > .035f && bump.distance < .62f && bump.loft < .035f,
                "slow body contact should cause a small grounded stumble");

        Fixture glancing = new Fixture();
        NpcSystem.Actor side = glancing.place(NpcSystem.Kind.STORY, 0f, 0f);
        glancing.sweep(-1.36f, 0f, .84f, 0f, -1.04f, 0f, -.99f, 0f, .10f);
        Sample graze = glancing.observe(side, .32f);
        require(graze.distance > .045f && graze.distance < .70f && graze.loft < .04f,
                "fast tangent travel should glance off the side with little normal impulse");
        require(side.x > .03f && side.z < -.02f, "a glance needs both an outward shove and a sideways carry");
    }

    private static void rotatingBodyAndNearMiss() {
        Fixture turning = new Fixture();
        NpcSystem.Actor corner = turning.place(NpcSystem.Kind.STORY, 1.32f, -1.08f);
        turning.sweep(0f, 0f, 0f, 0f, 0f, 0f, 0f, .33f, .10f);
        require(turning.observe(corner, .6f).distance > .025f,
                "the moving corner of a turning vehicle can reach an actor");

        Fixture misses = new Fixture();
        NpcSystem.Actor untouched = misses.place(NpcSystem.Kind.STORY, 1.27f, 0f);
        misses.fast();
        require(misses.observe(untouched, 2f).distance < .0001f,
                "a sweep beyond the vehicle's side sent the actor flying");
    }

    private static void terrainAndHeightSeparation() {
        Fixture wall = new Fixture();
        wall.ground.wall = -.66f;
        NpcSystem.Actor pinned = wall.place(NpcSystem.Kind.STORY, 0f, 0f);
        wall.fast();
        Sample blocked = wall.observe(pinned, 1.4f);
        require(blocked.minZ < -.06f && blocked.minZ >= -.361f && blocked.tilt < .40f,
                "a wall should stop both the root and the long fall pose");
        require(wall.ground.canOccupy(pinned.x, pinned.z, NpcSystem.RADIUS, pinned.y),
                "airborne or recovery motion entered the wall");

        Fixture shelf = new Fixture();
        shelf.ground.shelf = -.48f;
        NpcSystem.Actor falling = shelf.place(NpcSystem.Kind.RIVAL, 0f, 0f);
        shelf.fast();
        int landed = 0;
        for (int i = 0; i < 72; i++) {
            shelf.frame();
            require(falling.y >= shelf.ground.floor(falling.x, falling.z) - .002f,
                    "leaping actor passed below the local support");
            if (falling.z < -.60f && Math.abs(falling.y + .24f) < .02f) landed++;
        }
        require(landed > 3, "an actor travels over an edge and lands on the lower support");

        Fixture separated = new Fixture();
        NpcSystem.Actor actor = separated.place(NpcSystem.Kind.STORY, 0f, 0f);
        separated.sweep(0f, 3f, 3f, 0f, 0f, 3f, -3f, 0f, .10f);
        separated.sweep(0f, -3f, 3f, 0f, 0f, -3f, -3f, 0f, .10f);
        require(separated.observe(actor, 2f).distance < .0001f, "a car on another level landed a contact");
    }

    private static void movingObstacleClearsThePath() {
        Fixture f = new Fixture();
        NpcSystem.Actor actor = f.place(NpcSystem.Kind.STORY, 0f, 0f);
        f.fast();
        f.ground.slidingBody = true;
        require(f.observe(actor, .13f).distance < .0001f,
                "an existing collider should block the immediate horizontal step");
        f.ground.slidingBody = false;
        require(f.observe(actor, .28f).minZ < -.30f,
                "sliding body cleared the root, but the contact lost all remaining momentum");
    }

    private static void overlapAndRingStayIndependent() {
        Fixture f = new Fixture();
        NpcSystem.Actor actor = f.place(NpcSystem.Kind.RIVAL, 0f, 0f);
        int id = actor.id;
        f.fast();
        float max = 0f;
        for (int i = 0; i < 180; i++) {
            f.sweep(actor.x, 0f, actor.z + .04f, 0f, actor.x, 0f, actor.z - .04f, 0f, DT);
            f.frame();
            max = Math.max(max, (float) Math.hypot(actor.x, actor.z));
        }
        require(max < 3.6f && actor.fall == 0f && actor.recoil == 0f && actor.kneel == 0f,
                "an already overlapping body kept restarting the reaction");
        require(f.npcs.find(id) == actor && !actor.defeated()
                        && f.npcs.applyContact(id, actor.x, actor.z + 1f) && !actor.defeated(),
                "a vehicle impact consumed or blocked an ordinary ring contact after recovery");
        f.observe(actor, .65f);
        require(f.npcs.applyContact(id, actor.x, actor.z + 1f) && actor.defeated(),
                "the second ring contact still defeats the rival");
    }

    private static void authoredRouteResumes() throws Exception {
        Fixture f = new Fixture();
        ByteArrayOutputStream bytes = new ByteArrayOutputStream();
        try (DataOutputStream route = new DataOutputStream(bytes)) {
            route.writeInt(0x4e505231);
            route.writeShort(1);
            route.writeByte(2);
            route.writeFloat(-10f);
            route.writeFloat(0f);
            route.writeFloat(10f);
            route.writeFloat(0f);
        }
        f.npcs.loadStreetRoutes(new ByteArrayInputStream(bytes.toByteArray()));
        f.frame();
        NpcSystem.Actor walker = f.npcs.actorAt(0);
        require(walker != null && walker.appearance == NpcSystem.STREET_APPEARANCE, "ambient route spawns");
        float x = walker.x;
        int id = walker.id;
        f.sweep(x, 0f, 3f, 0f, x, 0f, -3f, 0f, .10f);
        require(f.observe(walker, .65f).loft > .15f, "a street NPC should also react visibly");
        for (int i = 0; i < 120 && walker.reactingToImpact(); i++) f.frame();
        require(!walker.reactingToImpact() && walker.z < -.50f,
                "fixture needs a recovered actor still outside its authored lane");
        float z = walker.z;
        f.sweep(walker.x, 0f, z + 3f, 0f, walker.x, 0f, z - 3f, 0f, .10f);
        require(walker.reactingToImpact(), "new pass arrives after the first body separated");
        f.observe(walker, 6.0f);
        require(f.npcs.find(id) == walker && Math.abs(walker.z) < .45f,
                "the same street NPC needs to return to its marked path");
        // The pedestrian turns back along the sidewalk after approaching it from the side.
        f.observe(walker, 2.8f);
        require(Math.abs(walker.x - x) > .60f, "the street NPC resumed its original itinerary");
    }

    private static void storyMovementResumes() throws Exception {
        Fixture f = new Fixture();
        NpcSystem.Actor mark = f.place(NpcSystem.Kind.STORY, 0f, 0f);
        mark.storyDog = true;
        Runner runner = new Runner(new World(new android.content.Context()));
        runner.x = 24f;
        runner.z = 18f;
        f.fast();
        Sample reaction = f.observe(mark, .24f);
        require(reaction.distance > .08f && reaction.loft > .03f
                        && !f.npcs.moveStoryActor(mark, mark.x, mark.z, 2.25f, DT, runner),
                "the park NPC completed its scripted leg while still in the impact pose");
        f.observe(mark, 3.4f);
        require(mark.storyDog && f.npcs.find(mark.id) == mark && Math.abs(mark.y) < .02f,
                "Park Mark returned to the ground with his original id and model");
        for (int i = 0; i < 100; i++) {
            f.npcs.moveStoryActor(mark, 2f, 0f, 2.25f, DT, runner);
            f.frame();
        }
        require(mark.x > 1.73f, "the original scripted movement can finish after standing up");
    }

    private static void require(boolean condition, String failure) {
        if (!condition) throw new AssertionError(failure);
    }

    public static void main(String[] args) throws Exception {
        sweptContactAndRecovery();
        speedAndAngle();
        rotatingBodyAndNearMiss();
        terrainAndHeightSeparation();
        movingObstacleClearsThePath();
        overlapAndRingStayIndependent();
        authoredRouteResumes();
        storyMovementResumes();
        System.out.println("Vehicle NPC contact passed sweep, pace, angle, walls, level and recovery checks.");
    }
}
