package ru.pearl.walk;

import android.content.Context;
import java.io.InputStream;

public final class GrishaHallCheck {
    private static final float DT = 1f / 120f;
    private static final float FLOOR = 15.25f;

    public static void main(String[] args) throws Exception {
        GrishaHall hall = new GrishaHall(new Context());
        checkRoom(hall);
        checkProvocation(hall);
        checkWinAndReset(hall);
        checkEquippedBlades(hall);
        System.out.println("Grisha hall passed room physics, provocation, jumping, 5 HP hits, defeat, reset and equipped blade combat.");
    }

    private static void checkRoom(GrishaHall hall) {
        Runner runner = hall.enter();
        require(runner.world == hall.world && runner.grounded && runner.y == FLOOR, "player starts on the sixth floor");
        float peak = runner.y;
        runner.jump();
        for (int i = 0; i < 150; i++) {
            runner.step(0f, 0f, DT);
            peak = Math.max(peak, runner.y);
        }
        require(peak > FLOOR + .50f && peak <= 17.83f - Runner.STANDING_HEIGHT + .005f,
                "the jump must rise and stop under the ceiling");
        for (int i = 0; i < 150; i++) runner.step(1f, 0f, DT);
        require(runner.x <= -561.93f && runner.x >= -562.10f && runner.y == FLOOR,
                "the hallway side wall must hold the player on the deck");
        runner.z = 271.09f;
        require(!hall.nearExit(runner), "the exit opened before defeating all five opponents");
    }

    private static void checkProvocation(GrishaHall hall) {
        Runner runner = hall.enter();
        HeroVitals vitals = new HeroVitals();
        NpcSystem.Actor[] women = cast(hall);
        float firstZ = women[0].z;
        hall.step(DT, runner, true, false, vitals);
        require(!hall.fighting(), "pressing attack started the encounter before contact");
        wait(hall, runner, vitals, 90);
        require(!hall.fighting() && hall.remaining() == 5 && vitals.health() == 100 && women[0].z == firstZ,
                "a missed punch provoked the neutral group");

        lineUp(hall, runner, women[0]);
        hall.step(DT, runner, true, false, vitals);
        wait(hall, runner, vitals, 24);
        require(hall.fighting() && hall.remaining() == 5, "the first successful punch must provoke without defeating");
        for (NpcSystem.Actor woman : women) require(woman.guard > .1f, "a member of the group stayed neutral");

        float peak = FLOOR;
        int lastHealth = vitals.health(), lastHit = -120;
        for (int i = 0; i < 235; i++) {
            hall.step(DT, runner, false, false, vitals);
            for (NpcSystem.Actor woman : women) {
                peak = Math.max(peak, woman.y);
                require(hall.world.walkable(woman.x, woman.z, FLOOR), "a lunging opponent crossed a wall");
            }
            if (vitals.health() != lastHealth) {
                require(lastHealth - vitals.health() == 5 && i - lastHit >= 73, "each valid hit must remove 5 HP and respect contact grace");
                lastHit = i;
                lastHealth = vitals.health();
            }
        }
        require(peak > FLOOR + .28f && vitals.health() < 100, "the hostile group must jump and land a hit");
        vitals.restore(5);
        wait(hall, runner, vitals, 300);
        require(!vitals.alive() && runner.fallen, "a final 5 HP hit did not defeat the player");
        int remaining = hall.remaining();
        hall.step(DT, runner, true, false, vitals);
        wait(hall, runner, vitals, 90);
        require(hall.remaining() == remaining, "the defeated player could still attack");
    }

    private static void checkWinAndReset(GrishaHall hall) {
        Runner runner = hall.enter();
        HeroVitals vitals = new HeroVitals();
        int swings = 0;
        while (hall.remaining() > 0 && swings < 25) {
            NpcSystem.Actor target = null;
            for (int i = 0; i < NpcSystem.CAPACITY && target == null; i++) {
                NpcSystem.Actor actor = hall.cast.actorAt(i);
                if (actor != null && actor.state != NpcSystem.State.DOWN && actor.state != NpcSystem.State.FALL) target = actor;
            }
            require(target != null, "no opponent remained to defeat");
            lineUp(hall, runner, target);
            hall.step(DT, runner, true, false, vitals);
            float[] rig = new float[32];
            hall.applyPose(rig);
            require(rig[17] > 0f || rig[21] > 0f, "punch overlay was missing from the hero rig");
            wait(hall, runner, vitals, 56);
            swings++;
        }
        require(hall.remaining() == 0 && !hall.fighting() && vitals.alive() && swings >= 10,
                "the five opponents did not clear after repeated successful punches");
        runner.x = -563.21f;
        runner.z = 271.09f;
        require(hall.nearExit(runner), "defeating everyone did not open the entrance-side exit");
        runner.grounded = false;
        require(!hall.nearExit(runner), "exit was active while the player was airborne");

        Runner reset = hall.enter();
        cast(hall);
        require(!hall.fighting() && hall.remaining() == 5 && reset.grounded && reset.y == FLOOR,
                "the next entry did not restore the neutral encounter");
    }

    private static void checkEquippedBlades(GrishaHall hall) throws Exception {
        Runner runner = hall.enter();
        HeroVitals vitals = new HeroVitals();
        NpcSystem.Actor target = cast(hall)[0];
        runner.x = target.x;
        runner.z = target.z + 1.60f;
        runner.heading = 0f;
        HeroInventory inventory = new HeroInventory(runner.x, runner.y, runner.z);
        require(inventory.tryPickup(runner.x, runner.y, runner.z), "equip both blades");
        HeroCombat combat = new HeroCombat();
        combat.setEnabled(true);
        GaitPose gait;
        try (InputStream input = new Context().getAssets().open("gait.bin")) {
            gait = new GaitPose(input);
        }
        gait.update(hall.world, runner, DT);
        require(combat.requestAttack(inventory, true), "equipped hallway attack");
        boolean contacted = false;
        for (int i = 0; i < 86; i++) {
            hall.step(DT, runner, i == 0, true, vitals);
            combat.advance(DT, inventory, vitals.alive(), runner.x, runner.y, runner.z, runner.heading,
                    runner.tip, gait.uniforms, hall.bladeOcclusion, hall.bladeContact);
            contacted |= combat.takeContactCue();
        }
        require(contacted && hall.fighting() && hall.remaining() == 5,
                "one real blade sweep reaches beyond fist range and provokes without defeating an opponent");
        require(inventory.isEquipped(), "the encounter removed the equipped item");
        float[] pose = new float[32];
        combat.applyPose(gait.uniforms, pose, true);
        require(pose[17] != gait.uniforms[17] && pose[21] != gait.uniforms[21], "both hands retain the blade carry pose");
    }

    private static NpcSystem.Actor[] cast(GrishaHall hall) {
        NpcSystem.Actor[] women = new NpcSystem.Actor[5];
        for (int i = 0; i < NpcSystem.CAPACITY; i++) {
            NpcSystem.Actor actor = hall.cast.actorAt(i);
            if (actor == null) continue;
            int appearance = actor.storySpectator;
            require(actor.kind == NpcSystem.Kind.STORY && appearance >= 0 && appearance < women.length
                    && women[appearance] == null, "each woman needs her own spectator appearance");
            women[appearance] = actor;
        }
        for (NpcSystem.Actor woman : women) require(woman != null, "hall cast is incomplete");
        return women;
    }

    private static void lineUp(GrishaHall hall, Runner runner, NpcSystem.Actor target) {
        runner.x = target.x;
        runner.y = FLOOR;
        runner.z = target.z + .72f;
        runner.heading = 0f;
        if (!hall.world.walkable(runner.x, runner.z, runner.y)) {
            runner.z = target.z - .72f;
            runner.heading = (float) Math.PI;
        }
        require(hall.world.walkable(runner.x, runner.z, runner.y), "test punch stance outside hall");
    }

    private static void wait(GrishaHall hall, Runner runner, HeroVitals vitals, int frames) {
        for (int i = 0; i < frames; i++) hall.step(DT, runner, false, false, vitals);
    }

    private static void require(boolean condition, String detail) {
        if (!condition) throw new AssertionError(detail);
    }
}
