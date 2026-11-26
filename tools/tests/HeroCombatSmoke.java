package ru.pearl.walk;

import java.nio.FloatBuffer;

/** Headless smoke test. Compile with the four land-combat source classes using javac. */
public final class HeroCombatSmoke {
    private static final float[] GAIT = restPose();
    private static final HeroCombat.BladeOcclusion CLEAR = (x, z, radius, y) -> false;

    public static void main(String[] args) {
        contactUsesRenderedBlade();
        reachesOnlyEligibleTargets();
        obstructionFollowsBladePath();
        oneContactAndOneBufferedStrike();
        movementAndCancellation();
        finiteBatchedMesh();
        System.out.println("HeroCombatSmoke passed");
    }

    private static float[] restPose() {
        float[] pose = new float[32];
        pose[16] = pose[20] = .17f;
        pose[17] = pose[21] = .85f;
        pose[18] = .18f;
        pose[22] = -.18f;
        return pose;
    }

    private static HeroInventory equipped() {
        HeroInventory inventory = new HeroInventory(0f, 0f, 0f);
        require(inventory.tryPickup(0f, 0f, 0f), "pickup");
        return inventory;
    }

    private static HeroCombat enabled() {
        HeroCombat combat = new HeroCombat();
        combat.setEnabled(true);
        return combat;
    }

    private static void contactUsesRenderedBlade() {
        HeroInventory inventory = equipped();
        HeroCombat combat = enabled();
        require(combat.requestAttack(inventory, true), "attack request");
        float[] firstBladePoint = new float[3];
        combat.advance(.24f, inventory, true, -47.7f, 0f, 445.1f, .5f, .04f, GAIT, CLEAR,
                (hx, hy, hz, bx, by, bz, radius) -> {
                    firstBladePoint[0] = bx;
                    firstBladePoint[1] = by;
                    firstBladePoint[2] = bz;
                    return true;
                });
        float[] pose = new float[32];
        float[] right = new float[16], left = new float[16];
        combat.applyPose(GAIT, pose, true);
        combat.heldModels(new float[16], right, new float[16], left,
                pose, -47.7f, 0f, 445.1f, .5f, .04f);
        float[] volume = TideBladeMesh.CONTACT[0];
        for (int i = 0; i < 3; i++) {
            float expected = right[12 + i] + right[i] * volume[0] + right[4 + i] * volume[1];
            require(Math.abs(firstBladePoint[i] - expected) < .00004f, "render/contact mismatch");
        }
        require(pose[0] == GAIT[0] && pose[8] == GAIT[8] && pose[11] == GAIT[11], "planted pelvis and foot");
    }

    private static void reachesOnlyEligibleTargets() {
        for (float step : new float[]{1f / 120f, .10f}) {
            require(strikeZombie(false, -.83f, step, true), "right close contact");
            require(strikeZombie(true, -.83f, step, true), "left close contact");
            require(strikeZombie(false, -1.48f, step, true), "right long contact");
            require(strikeZombie(true, -1.48f, step, true), "left long contact");
            require(!strikeZombie(false, -2.32f, step, true), "far target");
            require(!strikeZombie(true, 1f, step, true), "behind hero");
            require(!strikeZombie(false, -.83f, step, false), "behind wall");
        }
        NpcSystem npcs = newTargets(true);
        require(npcs.spawn(NpcSystem.Kind.HUMAN, 0f, -.83f, 0f, 0) >= 0, "civilian spawn");
        HeroCombat combat = enabled();
        HeroInventory inventory = equipped();
        require(combat.requestAttack(inventory, true), "attack at civilian");
        run(combat, inventory, .10f, receiver(npcs));
        require(npcs.actorAt(0).state == NpcSystem.State.PAUSE, "civilian remains undamaged");
    }

    private static void obstructionFollowsBladePath() {
        // Counter footprint from the furniture bake. The hero-to-target line is east of it.
        HeroCombat.BladeOcclusion counter = (x, z, radius, y) -> counterAt(x, z, radius, y, 1.05f);
        require(reachesCounterTarget(CLEAR, .2801f), "left cast touches target by 280 ms in the open");
        require(!reachesCounterTarget(counter, .2801f), "counter blocks the early cut");
        require(reachesCounterTarget(counter, .289f), "later cut clears counter");
        HeroCombat.BladeOcclusion lowerCounter = (x, z, radius, y) -> counterAt(x, z, radius, y, .80f);
        require(reachesCounterTarget(lowerCounter, .2801f), "cut clears a lower obstacle");

        // Narrow post at the middle of the deployed chain, clear of both eyes and the blade.
        HeroCombat.BladeOcclusion chainPost = (x, z, radius, y) ->
                y > .98f && y < 1.06f && Math.hypot(x + 74.88f, z - 417.40f) < radius + .02f;
        require(!reachesCounterTarget(chainPost, .2801f), "blocked chain cannot reach a clear blade sample");
        HeroCombat.BladeOcclusion heelPost = (x, z, radius, y) ->
                y > .975f && y < 1.007f && Math.hypot(x + 74.89f, z - 417.12f) < radius + .012f;
        require(!reachesCounterTarget(heelPost, .2801f), "obstruction at heel caps further blade reach");
    }

    private static boolean counterAt(float x, float z, float radius, float y, float top) {
        float dx = Math.max(0f, Math.abs(x + 76.3f) - 1.11f);
        float dz = Math.max(0f, Math.abs(z - 417.4f) - .45f);
        return y >= 0f && y <= top && Math.hypot(dx, dz) < .31f + radius;
    }

    private static boolean reachesCounterTarget(HeroCombat.BladeOcclusion occlusion, float time) {
        NpcSystem npcs = newTargets(true);
        require(npcs.spawn(NpcSystem.Kind.ZOMBIE, -74.62f, 416.65f, 0f, 0) >= 0, "counter target");
        HeroInventory inventory = equipped();
        HeroCombat combat = enabled();
        require(combat.requestAttack(inventory, true), "wind up for left cut");
        run(combat, inventory, .10f, null);
        require(combat.requestAttack(inventory, true), "left cut near counter");
        combat.advance(time, inventory, true, -74.62f, 0f, 418.15f, 0f, 0f, GAIT, occlusion, receiver(npcs));
        return npcs.actorAt(0).state == NpcSystem.State.STAGGER;
    }

    private static boolean strikeZombie(boolean left, float z, float step, boolean visible) {
        NpcSystem npcs = newTargets(visible);
        require(npcs.spawn(NpcSystem.Kind.ZOMBIE, 0f, z, 0f, 0) >= 0, "zombie spawn");
        HeroCombat combat = enabled();
        HeroInventory inventory = equipped();
        if (left) {
            require(combat.requestAttack(inventory, true), "lead attack");
            run(combat, inventory, step, null);
        }
        require(combat.requestAttack(inventory, true), "live attack");
        run(combat, inventory, step, receiver(npcs));
        return npcs.actorAt(0).state == NpcSystem.State.STAGGER;
    }

    private static NpcSystem newTargets(boolean visible) {
        return new NpcSystem(new NpcSystem.Environment() {
            @Override public float floor(float x, float z) { return 0f; }
            @Override public boolean canOccupy(float x, float z, float radius, float y) { return true; }
            @Override public boolean lineClear(float x, float y, float z, float tx, float ty, float tz) {
                return visible;
            }
        });
    }

    private static HeroCombat.FantasyContact receiver(NpcSystem npcs) {
        return (hx, hy, hz, bx, by, bz, radius) -> {
            int id = npcs.findRingContact(hx, hy, hz, bx, by, bz, radius);
            return id >= 0 && npcs.applyContact(id, hx, hz);
        };
    }

    private static void oneContactAndOneBufferedStrike() {
        HeroInventory inventory = equipped();
        HeroCombat combat = enabled();
        int[] hits = {0};
        HeroCombat.FantasyContact callback = (hx, hy, hz, bx, by, bz, radius) -> {
            hits[0]++;
            return true;
        };
        require(combat.requestAttack(inventory, true), "start");
        require(!combat.requestAttack(inventory, true), "no early button repeat");
        advance(combat, inventory, .26f, callback);
        advance(combat, inventory, .27f, callback);
        require(hits[0] == 1, "only one accepted contact in the first cut");
        require(combat.requestAttack(inventory, true), "buffer during recovery");
        require(!combat.requestAttack(inventory, true), "exactly one buffered request");
        run(combat, inventory, .07f, callback);
        require(hits[0] == 2, "the buffered return performs a separate cut");
    }

    private static void movementAndCancellation() {
        HeroInventory inventory = equipped();
        HeroCombat combat = new HeroCombat();
        require(!combat.requestAttack(inventory, true), "scenario disabled");
        combat.setEnabled(true);
        require(!combat.requestAttack(inventory, false), "airborne or in water");
        require(combat.requestAttack(inventory, true), "walk attack");
        advance(combat, inventory, .20f, null);
        require(combat.movementScale() < .35f, "plant reduces movement");
        int[] probes = {0};
        HeroCombat.FantasyContact movingContact = (hx, hy, hz, bx, by, bz, radius) -> {
            require(hx > .39f && hx <= 1.001f, "sample uses moving root between frames");
            probes[0]++;
            return false;
        };
        advance(combat, inventory, 0f, movingContact);
        advance(combat, inventory, Float.NaN, movingContact);
        require(probes[0] == 0, "invalid or paused frame leaves contact time");
        combat.advance(.10f, inventory, true, 1f, 0f, 0f, .20f, 0f, GAIT, CLEAR, movingContact);
        require(probes[0] > 1, "coarse moving frame samples the cut");
        combat.advance(.1f, inventory, false, 1f, 0f, 0f, 0f, 0f, GAIT, CLEAR,
                (hx, hy, hz, bx, by, bz, radius) -> { throw new AssertionError("water contact"); });
        require(!combat.isAttacking() && combat.movementScale() == 1f, "water clears attack");
        require(combat.requestAttack(inventory, true), "restart from land");
        advance(combat, inventory, .52f, null);
        require(combat.requestAttack(inventory, true), "buffer before pause");
        combat.cancelAttack();
        advance(combat, inventory, 1f, (hx, hy, hz, bx, by, bz, radius) -> {
            throw new AssertionError("paused command fired");
        });
        require(!combat.isAttacking(), "pause clears buffered swing");
        require(combat.requestAttack(inventory, true), "restart after pause");
        require(inventory.setEquipped(false), "unequip");
        advance(combat, inventory, 0f, null);
        require(!combat.isAttacking(), "unequip cancels");
    }

    private static void finiteBatchedMesh() {
        FloatBuffer mesh = TideBladeMesh.vertices();
        int stride = TideBladeMesh.STRIDE / Float.BYTES;
        int vertices = mesh.remaining() / stride;
        require(vertices < 4800 && vertices % 6 == 0, "single batch budget and two mirrored meshes");
        int[] pieces = new int[7];
        while (mesh.hasRemaining()) {
            int base = mesh.position();
            for (int i = 0; i < stride; i++) require(Float.isFinite(mesh.get()), "finite mesh vertex");
            int part = (int) mesh.get(base + 6);
            require(part >= -3 && part <= 3 && part != 0, "vertex part");
            pieces[part + 3]++;
            if (Math.abs(part) == 3) {
                float station = mesh.get(base + 11);
                require(station > 0f && station < 1f, "chain link along its span");
            }
        }
        for (int part = 1; part <= 3; part++) {
            require(pieces[3 + part] > 0 && pieces[3 - part] == pieces[3 + part], "both hands contain every piece");
        }
        System.out.println("Tide blade pair: " + vertices + " vertices, " + vertices * TideBladeMesh.STRIDE
                + " bytes in one VBO");
    }

    private static void run(HeroCombat combat, HeroInventory inventory, float dt, HeroCombat.FantasyContact contact) {
        for (int i = 0; i < 240 && combat.isAttacking(); i++) advance(combat, inventory, dt, contact);
        require(!combat.isAttacking(), "attack recovers");
    }

    private static void advance(HeroCombat combat, HeroInventory inventory, float dt,
                                HeroCombat.FantasyContact contact) {
        combat.advance(dt, inventory, true, 0f, 0f, 0f, 0f, 0f, GAIT, CLEAR, contact);
    }

    private static void require(boolean value, String message) {
        if (!value) throw new AssertionError(message);
    }
}
