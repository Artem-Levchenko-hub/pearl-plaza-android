package ru.pearl.walk;

import android.content.Context;
import java.io.InputStream;

public final class GrishaHallCheck {
    private static final float DT = 1f / 120f;
    private static final float FLOOR = 15.25f;

    public static void main(String[] args) throws Exception {
        GrishaHall hall = new GrishaHall(new Context());
        checkRoom(hall);
        checkBladeEndurance(hall);
        checkProvocation(hall);
        checkApproachAttack(hall);
        checkGrabEscapeAndGuard(hall);
        checkReadableAttacks(hall);
        checkCombo(hall);
        checkWinAndReset(hall);
        checkEquippedBlades(hall);
        System.out.println("Grisha hall passed room physics, 180 HP opponents, persistent falls, pursuit and rotating attacks, three hand knocks and the gated exit.");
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
        runner.x = GrishaHall.CENTER_X;
        runner.z = 264.90f;
        require(!hall.knock(runner) && hall.doorTarget(runner, hallwayView()) == null && hall.doorAudioLevel(runner) == 0f,
                "the door became interactive before the room was clear");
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

    private static void checkBladeEndurance(GrishaHall hall) {
        Runner runner = hall.enter();
        NpcSystem.Actor first = cast(hall)[0];
        HeroVitals vitals = new HeroVitals();
        lineUp(hall, runner, first);
        HeroMelee melee = new HeroMelee();
        for (int i = 0; i < 15; i++) {
            require(hall.bladeContact.hit(runner.x, runner.y, runner.z, first.x, first.y + 1f, first.z, .12f),
                    "first opponent should accept another clean strike after recovering");
            wait(hall, runner, vitals, melee, 42);
            if (i < 14) require(hall.remaining() == 5, "a hallway opponent was defeated before the fifteenth clean blade hit");
        }
        require(hall.remaining() == 4, "fifteen 12 HP blade strikes should defeat one 180 HP opponent");
    }

    private static void checkApproachAttack(GrishaHall hall) {
        Runner runner = hall.enter();
        HeroVitals vitals = new HeroVitals();
        HeroMelee melee = new HeroMelee();
        NpcSystem.Actor[] opponents = cast(hall);
        hall.provokeOnApproach(runner, vitals);
        require(!hall.fighting(), "the group rushed the entrance before Denis approached");
        for (int i = 0; i < 200 && runner.z > 268.77f; i++) {
            runner.step(0f, -.53f, DT);
            tick(hall, runner, vitals, melee);
        }
        require(!hall.fighting(), "merely walking during the introductory advice triggered the group");
        hall.provokeOnApproach(runner, vitals);
        require(hall.fighting() && hall.remaining() == 5, "the group waited for damage after an approach at the end of the advice");

        int windups = 0;
        boolean pounced = false;
        float furthestChaseZ = Float.NEGATIVE_INFINITY;
        for (int i = 0; i < 480; i++) {
            runner.step(0f, i < 260 ? .57f : 0f, DT);
            tick(hall, runner, vitals, melee);
            for (NpcSystem.Actor actor : opponents) {
                if (actor.state == NpcSystem.State.WINDUP) windups |= 1 << actor.storySpectator;
                furthestChaseZ = Math.max(furthestChaseZ, actor.z);
                require(hall.world.walkable(actor.x, actor.z, FLOOR), "an attacker crossed the hallway walls during pursuit");
            }
            if (hall.grabbed()) {
                pounced = vitals.health() < HeroVitals.MAX_HEALTH;
                hall.struggle(2);
            }
        }
        require(Integer.bitCount(windups) >= 3 && furthestChaseZ > 269.55f && pounced,
                "different opponents must chase Denis towards the entrance, lunge and pin him without his having swung first");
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

    private static void checkReadableAttacks(GrishaHall hall) {
        Runner runner = hall.enter();
        HeroVitals vitals = new HeroVitals();
        HeroMelee melee = new HeroMelee();
        NpcSystem.Actor[] opponents = cast(hall);
        lineUp(hall, runner, opponents[0]);
        require(hall.meleeContact.hit(runner, 1.1f, 9), "provoke both attack types");
        float[] pose = new float[32], extra = new float[5];
        boolean lowDive = false, slapWindup = false, slapFollowThrough = false, slapContact = false;
        for (int i = 0; i < 720; i++) {
            int previousHealth = vitals.health();
            tick(hall, runner, vitals, melee);
            for (NpcSystem.Actor opponent : opponents) {
                java.util.Arrays.fill(pose, 0f);
                for (int at = 6; at < pose.length; at += 2) pose[at] = 1f;
                hall.applyOpponentPose(opponent, pose, extra);
                lowDive |= opponent.y > FLOOR + .30f && pose[5] > .29f && pose[7] < -.83f;
                slapWindup |= extra[4] > .78f && pose[21] > .85f;
                slapFollowThrough |= extra[4] < -.70f;
                slapContact |= previousHealth - vitals.health() == 5 && !hall.grabbed()
                        && Math.abs(extra[4]) < .35f && pose[20] < -.19f;
            }
            if (hall.grabbed()) hall.struggle(2);
        }
        require(lowDive, "the floor-level dive did not play its Blender pose");
        require(slapWindup && slapFollowThrough, "the slap did not wind up to one side and visibly cross in front");
        require(slapContact, "the opponent's slap never made a non-grabbing 5 HP contact");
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
        require(count[0] == 3 && blows[2] > blows[1] && hall.remaining() == 5,
                "the combo needs to land its finisher while the stronger opponent survives");
    }

    private static void checkWinAndReset(GrishaHall hall) throws Exception {
        Runner runner = hall.enter();
        HeroVitals vitals = new HeroVitals();
        HeroMelee melee = new HeroMelee();
        NpcSystem.Actor[] women = cast(hall);
        int swings = 0;
        while (hall.remaining() > 0 && swings < 75) {
            NpcSystem.Actor target = null;
            for (int i = 0; i < NpcSystem.CAPACITY && target == null; i++) {
                NpcSystem.Actor actor = hall.cast.actorAt(i);
                if (actor != null && actor.state != NpcSystem.State.DOWN && actor.state != NpcSystem.State.FALL) target = actor;
            }
            require(target != null, "no opponent remained to defeat");
            lineUp(hall, runner, target);
            vitals.restore(HeroVitals.MAX_HEALTH);
            require(hall.bladeContact.hit(runner.x, runner.y, runner.z, target.x, target.y + 1f, target.z, .12f),
                    "the remaining opponent did not accept the strike");
            wait(hall, runner, vitals, melee, 38);
            if (hall.grabbed()) hall.struggle(2);
            swings++;
        }
        require(hall.remaining() == 0 && !hall.fighting() && vitals.alive() && swings == 75,
                "the five opponents did not clear after repeated successful strikes");
        wait(hall, runner, vitals, melee, 360);
        for (NpcSystem.Actor woman : women) {
            require(hall.cast.find(woman.id) == woman && woman.state == NpcSystem.State.DOWN
                            && woman.fall >= .99f && woman.y == FLOOR && woman.speed == 0f,
                    "a defeated opponent disappeared, stood up, or failed to finish lying down");
        }
        NpcSystem.Actor body = women[0];
        require(!hall.bladeContact.hit(runner.x, runner.y, runner.z, body.x, body.y + 1f, body.z, .12f),
                "a defeated opponent was still a combat target");
        int crossing = hall.cast.spawn(NpcSystem.Kind.STORY, body.x, body.z, 0f, 0);
        require(crossing >= 0, "a defeated opponent blocked a walking footprint");
        hall.cast.removeStoryActor(crossing);
        checkDoor(hall, runner, vitals, melee);

        Runner reset = hall.enter();
        cast(hall);
        require(!hall.fighting() && hall.remaining() == 5 && reset.grounded && reset.y == FLOOR
                        && hall.doorCue() == 0 && hall.doorCaption() == null,
                "the next entry did not restore the neutral encounter and unvisited door");
    }

    private static void checkDoor(GrishaHall hall, Runner runner, HeroVitals vitals, HeroMelee melee) throws Exception {
        runner.x = -563.21f;
        runner.z = 271.09f;
        require(!hall.nearExit(runner) && !hall.knock(runner) && hall.doorAudioLevel(runner) == 0f,
                "the entrance-side wall was mistaken for the apartment door");
        require(hall.doorObjective(runner).equals("Подойди к двери квартиры"), "the objective skipped the approach");

        for (int i = 0; runner.z > 266.60f && i < 900; i++) runner.step(0f, -1f, DT);
        float quiet = hall.doorAudioLevel(runner);
        require(quiet > 0f && !hall.knock(runner), "bathroom sounds must be audible before the player is within reach");
        for (int i = 0; runner.z > 264.94f && i < 900; i++) runner.step(0f, -1f, DT);
        require(hall.doorAudioLevel(runner) > quiet && "Постучать".equals(hall.doorAction(runner))
                        && "Нажми на дверь трижды".equals(hall.doorObjective(runner)),
                "the player could not walk to the authored door and hear a louder sound");
        runner.grounded = false;
        require(!hall.knock(runner) && hall.doorTarget(runner, hallwayView()) == null, "airborne knock activated");
        runner.grounded = true;

        float[] camera = hallwayView();
        GrishaHall.DoorTarget target = hall.doorTarget(runner, camera);
        require(target != null && target.hits(.50f, .54f) && !target.hits(.14f, .54f)
                        && !target.hits(.50f, .03f) && !target.hits(Float.NaN, .54f),
                "the touch area did not match the visible front face of the door");
        camera[15] = 263f;
        require(!hall.doorTarget(runner, camera).hits(.50f, .54f) && target.hits(.50f, .54f),
                "a door behind the camera accepted a tap, or frame data leaked into a published target");

        runner.x = GrishaHall.CENTER_X + .65f;
        runner.z = 265.28f;
        runner.heading = 2.24f;
        runner.vx = runner.vz = runner.speed = 0f;
        GaitPose gait = new GaitPose(new Context().getAssets().open("gait.bin"));
        float[] body = new float[32], hands = new float[8];
        require(hall.knock(runner), "the first knock was ignored");
        float startX = runner.x;
        for (int i = 0; i < 10; i++) doorFrame(hall, runner, vitals, melee, gait, body, hands);
        require(hall.doorCue() == 0 && hands[3] == 0f && runner.x < startX,
                "knock sounded before Denis could walk up and lift his hand to the door");
        checkHandContact(hall, runner, vitals, melee, gait, body, hands, 1);

        for (int i = 0; i < 75; i++) doorFrame(hall, runner, vitals, melee, gait, body, hands);
        require(hall.doorCue() == 1 && hall.doorCaption() == null && !hall.knocking() && hands[3] == 0f,
                "a single tap either repeated the knock or kept the player's movement locked");
        require(hall.knock(runner) && hall.knock(runner) && !hall.knock(runner)
                        && hall.doorAudioLevel(runner) > 0f && hall.doorAction(runner) == null,
                "two separate quick taps did not finish the three-knock input exactly once");
        checkHandContact(hall, runner, vitals, melee, gait, body, hands, 2);
        checkHandContact(hall, runner, vitals, melee, gait, body, hands, 3);
        require(hall.doorCaption() == null && hall.doorAudioLevel(runner) == 0f, "the reply overlapped the third knock");
        for (int i = 0; i < 54; i++) doorFrame(hall, runner, vitals, melee, gait, body, hands);
        require(hall.doorCue() == GrishaHall.GRISHA_RESPONSE && "Гриша: Отойди, я сру!".equals(hall.doorCaption()),
                "the apartment response did not follow the third sound");
        require(!hall.knocking() && hands[3] == 0f, "the hand was still locked after the third knock");
        runner.x = GrishaHall.CENTER_X;
        runner.z = 271.09f;
        require(!hall.nearExit(runner), "the entrance unlocked during Grisha's line");
        wait(hall, runner, vitals, melee, 288);
        require(hall.doorCue() == GrishaHall.SERYOGA_RESPONSE
                        && "Серёга: Я знаю, как его выкурить. Пойдём к Владосу.".equals(hall.doorCaption())
                        && !hall.nearExit(runner), "the recorded Seryoga reply and its subtitle must start together");
        wait(hall, runner, vitals, melee, 300);
        require(!hall.nearExit(runner) && hall.doorCue() == GrishaHall.SERYOGA_RESPONSE,
                "the entrance unlocked before the new voice recording finished");
        wait(hall, runner, vitals, melee, 95);
        require(hall.nearExit(runner) && hall.doorCaption() == null, "the entrance did not unlock after the dialogue");
        runner.grounded = false;
        require(!hall.nearExit(runner), "exit was active while the player was airborne");
    }

    private static void checkHandContact(GrishaHall hall, Runner runner, HeroVitals vitals, HeroMelee melee,
                                         GaitPose gait, float[] body, float[] hands, int expectedCue) {
        boolean liftedAndRetracted = false;
        for (int i = 0; i < 350; i++) {
            float lastX = runner.x, lastZ = runner.z;
            doorFrame(hall, runner, vitals, melee, gait, body, hands);
            require(Math.hypot(runner.x - lastX, runner.z - lastZ) < .045f
                            && hall.world.walkable(runner.x, runner.z, FLOOR), "the assisted step crossed a wall or jumped position");
            double tip = -runner.tip;
            double localZ = Math.sin(tip) * hands[1] + Math.cos(tip) * hands[2];
            double palmZ = runner.z + Math.sin(runner.heading) * hands[0] + Math.cos(runner.heading) * localZ;
            float doorFace = 264.2005f;
            if (hands[3] > .93f && palmZ - doorFace > .15f) liftedAndRetracted = true;
            if (hall.doorCue() < expectedCue) continue;
            require(liftedAndRetracted && hall.doorCue() == expectedCue && hands[3] == 1f && hands[7] == 0f
                            && palmZ - doorFace > .03f && palmZ - doorFace < .09f,
                    "a knock cue missed the raised right hand reaching the door");
            return;
        }
        throw new AssertionError("the assisted knock never reached the door");
    }

    private static void doorFrame(GrishaHall hall, Runner runner, HeroVitals vitals, HeroMelee melee,
                                  GaitPose gait, float[] body, float[] hands) {
        if (!hall.stepDoor(runner, DT)) runner.step(0f, 0f, DT);
        gait.update(hall.world, runner, DT);
        hall.step(DT, runner, vitals, melee);
        System.arraycopy(gait.uniforms, 0, body, 0, body.length);
        hall.applyKnockPose(runner, body, hands);
    }

    private static float[] hallwayView() {
        // A perspective view from the hallway looking at the north wall.
        float[] matrix = new float[16];
        matrix[0] = .91f;
        matrix[5] = 1.62f;
        matrix[10] = -1.0028f;
        matrix[11] = -1f;
        matrix[12] = -matrix[0] * GrishaHall.CENTER_X;
        matrix[13] = -matrix[5] * (FLOOR + 1.11f);
        matrix[14] = -matrix[10] * 266.50f - .0701f;
        matrix[15] = 266.50f;
        return matrix;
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
