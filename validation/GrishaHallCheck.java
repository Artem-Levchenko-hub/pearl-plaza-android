package ru.pearl.walk;

import android.content.Context;
import java.io.InputStream;

public final class GrishaHallCheck {
    private static final float DT = 1f / 120f;
    private static final float FLOOR = 15.25f;

    public static void main(String[] args) throws Exception {
        GrishaHall hall = new GrishaHall(new Context());
        checkRoom(hall);
        checkResistsTwoBladeHits(hall);
        checkProvocation(hall);
        checkGrabEscapeAndGuard(hall);
        checkCombo(hall);
        checkWinAndReset(hall);
        checkEquippedBlades(hall);
        System.out.println("Grisha hall passed room physics, provocation, jumping, 5 HP hits, grabs, guard, combo, reset and equipped blade combat.");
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
        HeroMelee melee = new HeroMelee();
        melee.attack();
        require(!hall.fighting(), "pressing attack started the encounter before contact");
        wait(hall, runner, vitals, melee, 90);
        require(!hall.fighting() && hall.remaining() == 5 && vitals.health() == 100 && women[0].z == firstZ,
                "a missed punch provoked the neutral group");

        lineUp(hall, runner, women[0]);
        melee.attack();
        wait(hall, runner, vitals, melee, 24);
        require(hall.fighting() && hall.remaining() == 5, "the first successful punch must provoke without defeating");
        for (NpcSystem.Actor woman : women) require(woman.guard > .1f, "a member of the group stayed neutral");

        float peak = FLOOR;
        int lastHealth = vitals.health(), lastHit = -120;
        for (int i = 0; i < 235; i++) {
            tick(hall, runner, vitals, melee);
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
        wait(hall, runner, vitals, melee, 300);
        require(!vitals.alive() && runner.fallen, "a final 5 HP hit did not defeat the player");
        int remaining = hall.remaining();
        melee.attack();
        wait(hall, runner, vitals, melee, 90);
        require(hall.remaining() == remaining, "the defeated player could still attack");
    }

    private static void checkResistsTwoBladeHits(GrishaHall hall) {
        Runner runner = hall.enter();
        NpcSystem.Actor first = cast(hall)[0];
        HeroVitals vitals = new HeroVitals();
        lineUp(hall, runner, first);
        HeroMelee melee = new HeroMelee();
        for (int i = 0; i < 3; i++) {
            require(hall.bladeContact.hit(runner.x, runner.y, runner.z, first.x, first.y + 1f, first.z, .12f),
                    "first opponent should accept a second clean strike after recovering");
            wait(hall, runner, vitals, melee, 42);
            if (i < 2) require(hall.remaining() == 5, "two blade hits still defeat a hallway opponent");
        }
        require(hall.remaining() == 4, "three clean blade strikes should defeat one opponent");
    }

    private static void checkGrabEscapeAndGuard(GrishaHall hall) {
        Runner runner = hall.enter();
        HeroVitals vitals = new HeroVitals();
        HeroMelee melee = new HeroMelee();
        lineUp(hall, runner, cast(hall)[0]);
        require(hall.meleeContact.hit(runner, 1.1f, 9), "provoke the room with a melee contact");
        for (int i = 0; i < 250 && !hall.grabbed(); i++) tick(hall, runner, vitals, melee);
        require(hall.grabbed() && vitals.health() == 95, "pounce did not catch the unguarded player");
        float[] pose = new float[32];
        hall.applyGrabPose(pose);
        require(pose[17] > 1f && pose[21] > 1f, "capture does not animate both player arms");
        wait(hall, runner, vitals, melee, 85);
        require(hall.grabbed() && vitals.health() == 90, "the hold did not apply its next 5 HP tick");
        require(hall.struggle(1) && hall.grabbed(), "a single escape tap released the player");
        require(hall.struggle(1) && !hall.grabbed(), "two escape taps did not release the player");

        runner = hall.enter();
        vitals = new HeroVitals();
        NpcSystem.Actor[] opponents = cast(hall);
        lineUp(hall, runner, opponents[0]);
        require(hall.meleeContact.hit(runner, 1.1f, 9), "provoke the group before holding guard");
        melee.guard(true);
        require(melee.blocks(runner, runner.x, runner.z - 1f)
                && !melee.blocks(runner, runner.x, runner.z + 1f), "guard must be directional");
        boolean jumped = false;
        for (int i = 0; i < 164; i++) {
            tick(hall, runner, vitals, melee);
            for (NpcSystem.Actor actor : opponents) jumped |= actor.y > FLOOR + .29f;
        }
        require(jumped && !hall.grabbed() && vitals.health() == 100, "front guard did not stop the attempted lunge");
    }

    private static void checkCombo(GrishaHall hall) {
        Runner runner = hall.enter();
        HeroMelee melee = new HeroMelee();
        HeroVitals vitals = new HeroVitals();
        NpcSystem.Actor target = cast(hall)[0];
        lineUp(hall, runner, target);
        int[] blows = new int[3];
        int[] count = {0};
        HeroMelee.Contact contact = (hero, reach, damage) -> {
            require(hall.meleeContact.hit(hero, reach, damage), "combo strike missed a valid target");
            blows[count[0]++] = damage;
            return true;
        };
        melee.attack();
        for (int i = 0; i < 168; i++) {
            if (i == 20 || i == 61) melee.attack();
            melee.advance(DT, true, runner, contact);
            // Keep the ordinary per-opponent stagger clock running between contacts.
            target.y = FLOOR;
            hall.step(DT, runner, vitals, melee);
            if (count[0] < 3) lineUp(hall, runner, target);
        }
        require(count[0] == 3 && blows[2] > blows[1] && hall.remaining() == 4, "the three-hit combo did not land its finisher");
    }

    private static void checkWinAndReset(GrishaHall hall) {
        Runner runner = hall.enter();
        HeroVitals vitals = new HeroVitals();
        HeroMelee melee = new HeroMelee();
        int swings = 0;
        while (hall.remaining() > 0 && swings < 21) {
            NpcSystem.Actor target = null;
            for (int i = 0; i < NpcSystem.CAPACITY && target == null; i++) {
                NpcSystem.Actor actor = hall.cast.actorAt(i);
                if (actor != null && actor.state != NpcSystem.State.DOWN && actor.state != NpcSystem.State.FALL) target = actor;
            }
            require(target != null, "no opponent remained to defeat");
            lineUp(hall, runner, target);
            require(hall.bladeContact.hit(runner.x, runner.y, runner.z, target.x, target.y + 1f, target.z, .12f),
                    "the remaining opponent did not accept the strike");
            wait(hall, runner, vitals, melee, 38);
            if (hall.grabbed()) hall.struggle(2);
            swings++;
        }
        require(hall.remaining() == 0 && !hall.fighting() && vitals.alive() && swings == 15,
                "the five opponents did not clear after repeated successful strikes");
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
        HeroMelee melee = new HeroMelee();
        for (int i = 0; i < 86; i++) {
            hall.step(DT, runner, vitals, melee);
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

    private static void wait(GrishaHall hall, Runner runner, HeroVitals vitals, HeroMelee melee, int frames) {
        for (int i = 0; i < frames; i++) tick(hall, runner, vitals, melee);
    }

    private static void tick(GrishaHall hall, Runner runner, HeroVitals vitals, HeroMelee melee) {
        hall.step(DT, runner, vitals, melee);
        melee.advance(DT, vitals.alive() && !hall.grabbed(), runner, hall.meleeContact);
    }

    private static void require(boolean condition, String detail) {
        if (!condition) throw new AssertionError(detail);
    }
}
