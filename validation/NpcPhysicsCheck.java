package ru.pearl.walk;

/** Contacts use simulated movement and verify independent rigid sections of the rendered body. */
public final class NpcPhysicsCheck {
    private static final float DT = 1f / 60f;

    private static final class Ground implements NpcSystem.Environment {
        final float wall;
        Ground(float wall) { this.wall = wall; }
        @Override public float floor(float x, float z) { return 0f; }
        @Override public boolean canOccupy(float x, float z, float radius, float y) {
            return Math.abs(z - wall) > .05f + radius;
        }
        @Override public boolean lineClear(float x, float y, float z, float tx, float ty, float tz) {
            return Float.isInfinite(wall) || (z - wall) * (tz - wall) > 0;
        }
    }

    private static void require(boolean valid, String reason) {
        if (!valid) throw new AssertionError(reason);
    }

    private static NpcSystem.Actor pedestrian(NpcSystem npcs, float x, float z) {
        return npcs.find(npcs.spawn(NpcSystem.Kind.HUMAN, x, z, 0, 8));
    }

    private static void sweep(NpcSystem npcs, float y, float end, float speed) {
        npcs.playerSweep(0, y, 1.00f, 0, y, end, (1f - end) / speed);
    }

    public static void main(String[] args) {
        Ground open = new Ground(Float.POSITIVE_INFINITY);
        NpcSystem npcs = new NpcSystem(open);
        NpcSystem.Actor target = pedestrian(npcs, 0, 0);
        sweep(npcs, 3f, .50f, 5f);
        require(!target.reactingToImpact(), "The impact crossed a floor");
        npcs.playerSweep(0, 0, .63f, 0, 0, .57f, .0667f);
        require(!target.reactingToImpact(), "A slow brush launched a pedestrian");
        npcs.playerSweep(0,0,.4f,0,0,1.0f,.12f);
        require(!target.reactingToImpact(), "Moving away caused an impact");
        NpcSystem blocked = new NpcSystem(new Ground(.39f));
        NpcSystem.Actor throughWall = pedestrian(blocked,0,0);
        sweep(blocked,0,.50f,5f);
        require(!throughWall.reactingToImpact(), "A wall did not block the impact");

        sweep(npcs, 0, .50f, 5f);
        require(target.ragdoll != null && target.ragdoll.active(), "A sprint must move the joints under physics");
        NpcRagdoll body = target.ragdoll;
        float[] transforms = new float[NpcRagdoll.TRANSFORM_FLOATS];
        float separation = 0f, launch = 0f, hipPeak = 0f;
        for (int i = 0; i < 144; i++) {
            npcs.step(DT, 0, 0, 6, false);
            if (!body.active()) break;
            body.writeTransforms(transforms);
            for (float value : transforms) require(Float.isFinite(value), "Invalid rendered transformation");
            separation = Math.max(separation, Math.abs(transforms[8*12+5] - transforms[10*12+5]));
            launch = Math.max(launch, -target.z);
            hipPeak = Math.max(hipPeak, body.y());
            require(body.maximumStretch() < .05f, "The limbs stretched beyond their constraints: " + body.maximumStretch());
        }
        require(launch > .8f && hipPeak > 1.0f && separation > .18f,
                "Expected translation, lift and independently rotating arms: " + launch + "/" + hipPeak + "/" + separation);
        require(!body.active() && !target.reactingToImpact() && target.y < .05f,
                "The fallen pedestrian did not settle and recover");

        NpcSystem wallNpcs = new NpcSystem(new Ground(-.94f));
        NpcSystem.Actor nearWall = pedestrian(wallNpcs,0,0);
        sweep(wallNpcs,0,.50f,5f);
        for (int i = 0; i < 180; i++) {
            wallNpcs.step(DT,0,0,6,false);
            require(nearWall.z > -.89f, "The ragdoll crossed the wall");
        }
        require(!nearWall.reactingToImpact(), "The wall left the character disabled");

        NpcSystem cars = new NpcSystem(open);
        NpcSystem.Actor runner = pedestrian(cars,0,0);
        cars.vehicleSweep(0,0,2.30f,0,0,0,.75f,0,.8f,1.0f,.12f);
        require(runner.ragdoll != null && runner.ragdoll.active(), "The vehicle entry point should share the articulated fall");
        for (int i = 0; i < 180; i++) cars.step(DT,0,0,10,false);
        require(!runner.reactingToImpact() && runner.z < -.8f, "The vehicle impact lost movement or recovery");

        NpcSystem bicycle = new NpcSystem(open);
        NpcSystem.Actor courier = bicycle.find(bicycle.spawn(NpcSystem.Kind.RIVAL, 0, 0, 0, 0));
        courier.onBicycle = true;
        sweep(bicycle,0,.50f,5f);
        require(courier.ragdoll != null && courier.ragdoll.active(), "A hard contact should dismount the courier");
        bicycle.leaveBicycle(courier,.75f,0,.15f,0,false,0,1);
        require(Math.abs(courier.ragdoll.x()-.75f)<.01f && Math.abs(courier.ragdoll.z()-.15f)<.01f,
                "The articulated fall returned to the bicycle after a safe dismount");
        checkStorySupport();
        checkContinuousArm(open);
        System.out.printf("NPC physics: %.2f m travel, %.2f m hip peak, independent limbs, terrain, shared vehicle contact and recovery.%n", launch, hipPeak);
    }

    private static void checkStorySupport() {
        NpcSystem npcs = new NpcSystem(new NpcSystem.Environment() {
            @Override public float floor(float x, float z) { return z < -.80f ? -.82f : 0f; }
            @Override public boolean canOccupy(float x, float z, float radius, float y) { return true; }
            @Override public boolean lineClear(float x, float y, float z, float tx, float ty, float tz) { return true; }
        });
        NpcSystem.Actor actor = npcs.find(npcs.spawn(NpcSystem.Kind.STORY, 0, 0, 0, 0));
        sweep(npcs,0,.50f,5f);
        require(actor.ragdoll != null && actor.ragdoll.active(), "A story character can fall when pushed");
        for (int i = 0; i < 660; i++) npcs.step(DT,0,0,8,false);
        require(actor.y == 0f && Math.abs(actor.z) < .18f && !actor.reactingToImpact(),
                "A story character was stranded below the interaction level");
    }

    private static void checkContinuousArm(Ground ground) {
        NpcRagdoll body = new NpcRagdoll();
        body.launch(0,0,0,(float)(59*Math.PI/36),.50f,.55f,0,2.62f,-3.84f,0,-1,1,0,false);
        float[] a = new float[NpcRagdoll.TRANSFORM_FLOATS], b = a.clone();
        body.writeTransforms(a);
        for (int frame = 0; frame < 180; frame++) {
            body.advance(1f/90f,ground);
            body.writeTransforms(b);
            for (int part = 7; part <= 10; part++) {
                int i = part * 12;
                float continuity = a[i]*b[i] + a[i+4]*b[i+4] + a[i+8]*b[i+8];
                require(continuity > .30f, "An arm flipped axially in one fixed step");
            }
            float[] previous = a;
            a = b;
            b = previous;
        }
    }
}
