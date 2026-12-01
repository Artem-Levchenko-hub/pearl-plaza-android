package ru.pearl.walk;

import java.nio.FloatBuffer;

/** Headless smoke test of the production combat, hit volumes and render data. */
public final class HeroCombatSmoke {
    private static final float[] GAIT = restPose();
    private static final HeroCombat.BladeOcclusion CLEAR = (x, z, radius, y) -> false;
    private static final float FIRST_CUT = .190f;

    public static void main(String[] args) {
        reachesAcrossFront();
        contactUsesRenderedBlade();
        reachesOnlyEligibleTargets();
        obstructionFollowsBladePath();
        strikeCuesAndBuffering();
        movementAndCancellation();
        ribbonExpiresAndBreaks();
        restingBladesHangBesideTheLegs();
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

    private static void reachesAcrossFront() {
        NpcSystem npcs = newTargets(true);
        require(npcs.spawn(NpcSystem.Kind.RIVAL, 1.56f, -.78f, 0f, 0) >= 0, "right rival");
        require(npcs.spawn(NpcSystem.Kind.RIVAL, 0f, -2.12f, 0f, 0) >= 0, "front rival");
        require(npcs.spawn(NpcSystem.Kind.RIVAL, 0f, -3.45f, 0f, 0) >= 0, "out of reach rival");
        HeroCombat combat = enabled();
        HeroInventory inventory = equipped();
        require(combat.requestAttack(inventory, true), "wide cast");
        run(combat, inventory, .05f, receiver(npcs));
        require(npcs.actorAt(0).state == NpcSystem.State.STAGGER, "arc reaches the right flank");
        require(npcs.actorAt(1).state == NpcSystem.State.STAGGER, "same arc reaches a second rival at 2.12 m");
        require(npcs.actorAt(2).state != NpcSystem.State.STAGGER, "3.45 m is outside the arc");
    }

    private static void contactUsesRenderedBlade() {
        HeroInventory inventory = equipped();
        HeroCombat combat = enabled();
        require(combat.requestAttack(inventory, true), "attack request");
        float[] firstBladePoint = new float[3];
        boolean[] first = {true};
        combat.advance(FIRST_CUT, inventory, true, -47.7f, 0f, 445.1f, .5f, .04f, GAIT, CLEAR,
                (hx, hy, hz, bx, by, bz, radius) -> {
                    if (first[0]) {
                        firstBladePoint[0] = bx;
                        firstBladePoint[1] = by;
                        firstBladePoint[2] = bz;
                        first[0] = false;
                    }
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
            require(strikeRival(false, -.83f, step, true), "right close contact");
            require(strikeRival(true, -.83f, step, true), "left close contact");
            require(strikeRival(false, -1.48f, step, true), "right long contact");
            require(strikeRival(true, -1.48f, step, true), "left long contact");
            require(!strikeRival(false, -3.45f, step, true), "far target");
            require(!strikeRival(true, 1f, step, true), "behind hero");
            require(!strikeRival(false, -.83f, step, false), "behind wall");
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
        HeroInventory inventory = equipped();
        HeroCombat combat = enabled();
        require(combat.requestAttack(inventory, true), "cast near obstacles");
        advance(combat, inventory, FIRST_CUT, null);
        float[] pose = new float[32], grip = new float[16], blade = new float[16];
        combat.applyPose(GAIT, pose, true);
        combat.heldModels(grip, blade, new float[16], new float[16], pose, 0f, 0f, 0f, 0f, 0f);
        float midX = .5f * (grip[12] + grip[4] * TideBladeMesh.GRIP_EYE + blade[12]);
        float midZ = .5f * (grip[14] + grip[6] * TideBladeMesh.GRIP_EYE + blade[14]);
        float chainY = .5f * (grip[13] + grip[5] * TideBladeMesh.GRIP_EYE + blade[13]);
        require(probesWhen((x, z, radius, y) -> y < chainY - .18f
                && Math.hypot(x - midX, z - midZ) < radius + .023f) == 5, "cast clears a low obstacle");
        require(probesWhen((x, z, radius, y) ->
                Math.hypot(x - midX, z - midZ) < radius + .023f) == 0, "post blocks mid-chain");

        float[] heel = TideBladeMesh.CONTACT[0];
        float heelX = blade[12] + blade[0] * heel[0] + blade[4] * heel[1];
        float heelZ = blade[14] + blade[2] * heel[0] + blade[6] * heel[1];
        require(probesWhen((x, z, radius, y) -> radius > .07f
                && Math.hypot(x - heelX, z - heelZ) < radius + .010f) == 0,
                "blocked heel caps cutting-edge reach");
    }

    private static int probesWhen(HeroCombat.BladeOcclusion occlusion) {
        HeroInventory inventory = equipped();
        HeroCombat combat = enabled();
        require(combat.requestAttack(inventory, true), "cast under test");
        int[] probes = {0};
        combat.advance(FIRST_CUT, inventory, true, 0f, 0f, 0f, 0f, 0f, GAIT, occlusion,
                (hx, hy, hz, bx, by, bz, radius) -> {
                    if (radius > .046f) probes[0]++;
                    return false;
                });
        return probes[0];
    }

    private static boolean strikeRival(boolean left, float z, float step, boolean visible) {
        NpcSystem npcs = newTargets(visible);
        require(npcs.spawn(NpcSystem.Kind.RIVAL, 0f, z, 0f, 0) >= 0, "rival spawn");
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

    private static void strikeCuesAndBuffering() {
        HeroInventory inventory = equipped();
        HeroCombat combat = enabled();
        HeroCombat.FantasyContact callback = (hx, hy, hz, bx, by, bz, radius) -> true;
        require(combat.requestAttack(inventory, true), "start");
        require(!combat.requestAttack(inventory, true), "no early button repeat");
        advance(combat, inventory, .26f, callback);
        require(combat.takeSweepCue() == 1 && combat.takeContactCue(), "right sweep and impact sound");
        advance(combat, inventory, .27f, callback);
        require(combat.takeSweepCue() == 0 && !combat.takeContactCue(), "once per cast per sound");
        require(combat.requestAttack(inventory, true), "buffer during recovery");
        require(!combat.requestAttack(inventory, true), "exactly one buffered request");
        run(combat, inventory, .07f, callback);
        require(combat.takeSweepCue() == 2 && combat.takeContactCue(), "buffered left sweep");
    }

    private static void movementAndCancellation() {
        HeroInventory inventory = equipped();
        HeroCombat combat = new HeroCombat();
        require(!combat.requestAttack(inventory, true), "scenario disabled");
        combat.setEnabled(true);
        require(!combat.requestAttack(inventory, false), "airborne or in water");
        require(combat.requestAttack(inventory, true), "walk attack");
        advance(combat, inventory, .15f, null);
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

    private static void ribbonExpiresAndBreaks() {
        HeroCombat combat = enabled();
        HeroInventory inventory = equipped();
        require(combat.requestAttack(inventory, true), "swing for ribbon");
        advance(combat, inventory, .25f, null);
        FloatBuffer ribbon = FloatBuffer.allocate(BladeTrail.MAX_VERTICES * BladeTrail.FLOATS_PER_VERTEX);
        combat.trail.writeVertices(ribbon);
        int initialVertices = ribbon.position();
        require(initialVertices >= 6 * BladeTrail.FLOATS_PER_VERTEX, "unobstructed strike emits ribbon");
        combat.advance(.016f, inventory, true, 0f, 0f, 0f, 0f, 0f, GAIT,
                (x, z, radius, y) -> true, null);
        advance(combat, inventory, .0084f, null);
        ribbon.clear();
        combat.trail.writeVertices(ribbon);
        require(ribbon.position() == initialVertices, "blocked arc leaves a break between samples");
        run(combat, inventory, .10f, null);
        require(combat.trail.empty(), "the ribbon expires in recovery");
        require(combat.requestAttack(inventory, true), "another swing for cancellation");
        advance(combat, inventory, .26f, null);
        require(!combat.trail.empty(), "left ribbon");
        combat.cancelAttack();
        require(combat.trail.empty() && combat.takeSweepCue() == 0, "cancellation clears visuals and audio");
    }

    private static void restingBladesHangBesideTheLegs() {
        HeroCombat combat = enabled();
        float[] pose = new float[32], right = new float[16], left = new float[16];
        combat.applyPose(GAIT, pose, true);
        combat.heldModels(new float[16], right, new float[16], left, pose, 0f, 0f, 0f, 0f, 0f);
        for (int side : new int[]{1, -1}) {
            float[] blade = side > 0 ? right : left;
            float dx = blade[12] + blade[0] * side * TideBladeMesh.TIP_X + blade[4] * TideBladeMesh.TIP_Y;
            float y = blade[13] + blade[1] * side * TideBladeMesh.TIP_X + blade[5] * TideBladeMesh.TIP_Y;
            require(side * dx > .42f && y > .14f && y < .60f, "resting blade is visible beside the leg and above the floor");
        }
    }

    private static void finiteBatchedMesh() {
        FloatBuffer mesh = TideBladeMesh.vertices();
        int stride = TideBladeMesh.STRIDE / Float.BYTES;
        int vertices = mesh.remaining() / stride;
        require(vertices < 7000 && vertices % 6 == 0, "single batch budget and two mirrored meshes");
        int[] pieces = new int[7];
        float spine = Float.POSITIVE_INFINITY, edge = Float.NEGATIVE_INFINITY, guard = 0f;
        while (mesh.hasRemaining()) {
            int base = mesh.position();
            for (int i = 0; i < stride; i++) require(Float.isFinite(mesh.get()), "finite mesh vertex");
            int part = (int) mesh.get(base + 6);
            require(part >= -3 && part <= 3 && part != 0, "vertex part");
            pieces[part + 3]++;
            if (part == 1) guard = Math.max(guard, Math.abs(mesh.get(base)));
            if (part == 2) {
                spine = Math.min(spine, mesh.get(base));
                edge = Math.max(edge, mesh.get(base));
            }
            if (Math.abs(part) == 3) {
                float station = mesh.get(base + 11);
                require(station >= 0f && station < 15f && (int) station == station, "fixed-size chain link");
            }
        }
        for (int part = 1; part <= 3; part++) {
            require(pieces[3 + part] > 0 && pieces[3 - part] == pieces[3 + part], "both hands contain every piece");
        }
        require(edge - spine < .21f && guard > .078f, "long blade silhouette and a distinct crossguard");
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
