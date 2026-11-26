package ru.pearl.walk;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.atomic.AtomicInteger;

final class NpcSurvivalCheck {
    private static final float STEP = .05f;
    private static final int MAX_FRAME_WAIT = 360;
    private static int checks;

    private static final class Floor implements NpcSystem.Environment {
        boolean wall, confined, lowCover, restrictedLane;

        public float floor(float x, float z) { return 0f; }

        public boolean canOccupy(float x, float z, float radius, float fromY) {
            return !confined && (!restrictedLane || z > -.31f)
                    && (!lowCover || Math.abs(x) > .42f + radius || z < -.49f - radius || z > -.44f + radius);
        }

        public boolean lineClear(float x, float y, float z, float tx, float ty, float tz) {
            if (wall) return false;
            if (!lowCover || z == tz) return true;
            float t = (-.465f - z) / (tz - z);
            return t < 0f || t > 1f || y + (ty - y) * t > 1.05f || Math.abs(x + (tx - x) * t) > .42f;
        }
    }

    private static final class Damage implements NpcSystem.HeroDamage {
        int contacts, total;
        float x, z;

        public void hit(int amount, float attackerX, float attackerZ) {
            contacts++;
            total += amount;
            x = attackerX;
            z = attackerZ;
        }
    }

    private static final class Fixture {
        final Floor floor = new Floor();
        final NpcSystem npcs = new NpcSystem(floor);
        final Damage damage = new Damage();

        void step(float x, float y, float z, boolean targetable) {
            npcs.step(STEP, x, y, z, targetable, 0f, 0f, true, damage);
        }

        NpcSystem.Actor zombieWindup() {
            int id = npcs.spawn(NpcSystem.Kind.ZOMBIE, 0f, 0f, 0f, 0);
            if (id < 0) throw new AssertionError("spawn");
            NpcSystem.Actor zombie = npcs.actorAt(0);
            for (int frame = 0; frame < 90 && zombie.state != NpcSystem.State.WINDUP; frame++) {
                step(0f, 0f, -.90f, true);
            }
            check(zombie.state == NpcSystem.State.WINDUP && zombie.attackPose < 0f && damage.contacts == 0,
                    "the player sees a windup before damage");
            return zombie;
        }

        void finishWindup(NpcSystem.Actor zombie, float x, float y, float z, boolean targetable) {
            for (int frame = 0; frame < 30 && zombie.state == NpcSystem.State.WINDUP; frame++) {
                step(x, y, z, targetable);
            }
            check(zombie.state == NpcSystem.State.RECOVERY, "windup advances to bounded recovery");
        }
    }

    private static void playerContact() {
        Fixture f = new Fixture();
        NpcSystem.Actor zombie = f.zombieWindup();
        f.finishWindup(zombie, 0f, 0f, -.90f, true);
        check(f.damage.contacts == 1 && f.damage.total == 25 && f.damage.x == zombie.x && f.damage.z == zombie.z
                && zombie.attackPose > .9f, "exactly one damage call with attacker coordinates at contact");
        for (int frame = 0; frame < 11; frame++) f.step(0f, 0f, -.90f, true);
        check(f.damage.contacts == 1 && zombie.state == NpcSystem.State.RECOVERY && zombie.attackPose < .5f,
                "remaining in range during recovery does not repeat the hit");
        for (int frame = 0; frame < 40 && f.damage.contacts < 2; frame++) f.step(0f, 0f, -.90f, true);
        check(f.damage.contacts == 2, "a new windup after recovery can deliver a second contact");
    }

    private static void blocksAndCancellation() {
        Fixture wall = new Fixture();
        NpcSystem.Actor w = wall.zombieWindup();
        wall.floor.wall = true;
        wall.finishWindup(w, 0f, 0f, -.90f, true);
        check(wall.damage.contacts == 0, "a wall introduced after detection blocks contact");

        Fixture level = new Fixture();
        level.finishWindup(level.zombieWindup(), 0f, .60f, -.90f, true);
        check(level.damage.contacts == 0, "same XZ range at a different elevation does not connect");

        Fixture dodge = new Fixture();
        dodge.finishWindup(dodge.zombieWindup(), 0f, 0f, -1.35f, true);
        check(dodge.damage.contacts == 0, "a dodge beyond reach cancels impact");

        Fixture flank = new Fixture();
        flank.finishWindup(flank.zombieWindup(), 0f, 0f, .90f, true);
        check(flank.damage.contacts == 0, "a dodge behind the locked facing cancels impact");

        Fixture inactive = new Fixture();
        inactive.finishWindup(inactive.zombieWindup(), 0f, 0f, -.90f, false);
        check(inactive.damage.contacts == 0, "an inactive hero is excluded at contact");

        Fixture interrupted = new Fixture();
        NpcSystem.Actor target = interrupted.zombieWindup();
        int hit = interrupted.npcs.findRingContact(0f, 0f, -.90f, 0f, 1f, 0f, .30f);
        check(hit == target.id && interrupted.npcs.applyContact(hit, 0f, -.90f)
                && target.state == NpcSystem.State.STAGGER && target.attackPose == 0f, "player contact interrupts a pending windup");
        for (int frame = 0; frame < 11; frame++) interrupted.step(0f, 0f, -.90f, true);
        check(interrupted.damage.contacts == 0, "interrupted contact is not delivered later");
    }

    private static void unreachableNearTarget() {
        Fixture cover = new Fixture();
        cover.floor.lowCover = true;
        cover.npcs.spawn(NpcSystem.Kind.ZOMBIE, 0f, 0f, 0f, 0);
        NpcSystem.Actor zombie = cover.npcs.actorAt(0);
        boolean triedSide = false;
        for (int frame = 0; frame < 160 && !triedSide; frame++) {
            cover.step(0f, 0f, -.83f, true);
            triedSide = Math.abs(zombie.x) > .32f;
        }
        check(triedSide && cover.damage.contacts == 0, "a visible target across low cover can trigger a detour without a strike");

        Fixture differentLevel = new Fixture();
        differentLevel.npcs.spawn(NpcSystem.Kind.ZOMBIE, 0f, 0f, 0f, 0);
        differentLevel.npcs.spawn(NpcSystem.Kind.HUMAN, 0f, -.92f, 0f, 0);
        differentLevel.floor.confined = true;
        NpcSystem.Actor local = differentLevel.npcs.actorAt(1);
        for (int frame = 0; frame < 95 && local.health() == 100; frame++) differentLevel.step(0f, .80f, -.72f, true);
        check(local.health() == 75 && differentLevel.damage.contacts == 0,
                "a closer visible character on a different level cannot hold off a valid target");

        Fixture twoTargets = new Fixture();
        twoTargets.floor.lowCover = true;
        twoTargets.npcs.spawn(NpcSystem.Kind.ZOMBIE, 0f, 0f, 0f, 0);
        twoTargets.npcs.spawn(NpcSystem.Kind.HUMAN, 0f, -.83f, 0f, 0);
        twoTargets.floor.confined = true;
        NpcSystem.Actor pursuer = twoTargets.npcs.actorAt(0);
        NpcSystem.Actor protectedPerson = twoTargets.npcs.actorAt(1);
        for (int frame = 0; frame < 150 && twoTargets.damage.contacts == 0; frame++) {
            twoTargets.step(1.55f, 0f, -.26f, true);
            if (pursuer.state == NpcSystem.State.SEARCH) {
                twoTargets.floor.confined = false;
                twoTargets.floor.restrictedLane = true;
            }
        }
        check(twoTargets.damage.contacts == 1 && protectedPerson.health() == 100,
                "backoff stays on the obstructed target while a nearby alternative is selected");
    }

    private static void survivorsAndSelection() {
        Fixture f = new Fixture();
        f.npcs.spawn(NpcSystem.Kind.HUMAN, 0f, -.72f, 0f, 0);
        f.npcs.spawn(NpcSystem.Kind.HUMAN, .63f, -.66f, 0f, 1);
        f.npcs.spawn(NpcSystem.Kind.ZOMBIE, 0f, 0f, 0f, 0);
        f.floor.confined = true;
        NpcSystem.Actor first = f.npcs.actorAt(0);
        NpcSystem.Actor second = f.npcs.actorAt(1);
        NpcSystem.Actor zombie = f.npcs.actorAt(2);
        for (int frame = 0; frame < 90 && first.health() == 100; frame++) f.step(0f, 0f, 20f, false);
        check(first.health() == 75 && first.livingHuman() && second.health() == 100
                && (first.state == NpcSystem.State.STARTLED || first.state == NpcSystem.State.HOLD),
                "a visible survivor takes damage and reacts when the hero is unavailable");
        int healthAfterHit = first.health();
        for (int frame = 0; frame < 10; frame++) f.step(0f, 0f, 20f, false);
        check(first.health() == healthAfterHit && zombie.state == NpcSystem.State.RECOVERY,
                "a survivor also receives one hit per attack cycle");
        for (int frame = 0; frame < MAX_FRAME_WAIT && first.health() > 0; frame++) f.step(0f, 0f, 20f, false);
        check(first.health() == 0 && !first.livingHuman()
                && (first.state == NpcSystem.State.FALL || first.state == NpcSystem.State.DOWN),
                "at zero health the survivor leaves active behavior immediately");
        for (int frame = 0; frame < MAX_FRAME_WAIT && second.health() == 100; frame++) f.step(0f, 0f, 20f, false);
        check(second.health() == 75 && first.health() == 0 && f.damage.contacts == 0,
                "a living survivor is selected ahead of the closer inactive one");
    }

    private static void freshSelectionFavorsHealthySurvivor() {
        Fixture f = new Fixture();
        f.npcs.spawn(NpcSystem.Kind.HUMAN, 0f, -.80f, 0f, 0);
        f.npcs.spawn(NpcSystem.Kind.ZOMBIE, 0f, 0f, 0f, 0);
        f.floor.confined = true;
        NpcSystem.Actor injured = f.npcs.actorAt(0);
        for (int frame = 0; frame < 90 && injured.health() == 100; frame++) f.step(0f, 0f, 20f, false);
        check(injured.health() == 75, "the first survivor is injured before fresh target selection");

        f.npcs.clearZombies();
        f.floor.confined = false;
        f.npcs.spawn(NpcSystem.Kind.HUMAN, .64f, -.62f, 0f, 1);
        f.npcs.spawn(NpcSystem.Kind.ZOMBIE, 0f, 0f, 0f, 0);
        f.floor.confined = true;
        NpcSystem.Actor healthy = f.npcs.actorAt(1);
        for (int frame = 0; frame < 95 && healthy.health() == 100 && injured.health() == 75; frame++)
            f.step(0f, 0f, 20f, false);
        check(healthy.health() == 75 && injured.health() == 75,
                "a fresh target selection favors a healthy survivor at comparable distance");
    }

    private static void stickyChoiceAndNoBystanderHit() {
        Fixture f = new Fixture();
        NpcSystem.Actor zombie = f.zombieWindup();
        f.npcs.spawn(NpcSystem.Kind.HUMAN, .68f, -.61f, 0f, 0);
        f.floor.confined = true;
        NpcSystem.Actor bystander = f.npcs.actorAt(1);
        f.finishWindup(zombie, 0f, 0f, -3f, true);
        check(f.damage.contacts == 0 && bystander.health() == 100, "a locked swing cannot switch to an available bystander");

        Fixture stable = new Fixture();
        stable.npcs.spawn(NpcSystem.Kind.ZOMBIE, 0f, 0f, 0f, 0);
        stable.npcs.spawn(NpcSystem.Kind.HUMAN, .63f, -.65f, 0f, 1);
        stable.floor.confined = true;
        NpcSystem.Actor attacker = stable.npcs.actorAt(0);
        for (int frame = 0; frame < 15 && attacker.state != NpcSystem.State.ALERT; frame++)
            stable.step(0f, 0f, -.78f, true);
        check(attacker.state == NpcSystem.State.ALERT, "zombie acquired the initially nearer hero");
        for (int frame = 0; frame < 55 && stable.damage.contacts == 0; frame++)
            stable.step(0f, 0f, -.98f, true);
        check(stable.damage.contacts == 1 && stable.npcs.actorAt(1).health() == 100,
                "slightly closer new candidate does not cause target hopping");
    }

    private static void voiceResponses() {
        Floor map = new Floor();
        NpcSystem npcs = new NpcSystem(map);
        npcs.spawn(NpcSystem.Kind.ZOMBIE, 0f, 1.2f, 0f, 0);
        AtomicInteger requests = new AtomicInteger();
        AtomicInteger clockReads = new AtomicInteger();
        NpcDialogue dialogue = new NpcDialogue(() -> "mock", (ignored, payload) -> {
            requests.incrementAndGet();
            return null;
        }, () -> clockReads.incrementAndGet());
        try (NpcEncounters encounters = new NpcEncounters(npcs, dialogue, map::lineClear)) {
            encounters.setRemoteEnabled(true);
            int idleReads = clockReads.get();
            check(!encounters.hasVoiceListener(0f, 0f, 0f), "a zombie cannot be the voice listener");
            npcs.spawn(NpcSystem.Kind.HUMAN, 4.2f, 0f, 0f, 1);
            npcs.spawn(NpcSystem.Kind.HUMAN, -3.1f, 0f, 0f, 0);
            check(encounters.hasVoiceListener(0f, 0f, 0f) && !encounters.hasVoiceListener(0f, 1.3f, 0f)
                    && !encounters.hasVoiceListener(0f, 0f, -6f), "voice listener requires a living NPC within five metres on the same level");
            map.wall = true;
            check(!encounters.hasVoiceListener(0f, 0f, 0f)
                    && !encounters.hearPlayer(0f, 0f, 0f, "Привет"), "wall suppresses voice acceptance");
            map.wall = false;
            String privateMarker = "МЕТКА_ТОЛЬКО_В_ТЕСТЕ";
            check(encounters.hearPlayer(0f, 0f, 0f, "Привет " + privateMarker)
                    && !encounters.hearPlayer(0f, 0f, 0f, "Повтор"), "one locally classified utterance populates a bounded queue");
            List<String> captions = new ArrayList<>();
            for (int frame = 0; frame < 100; frame++) {
                encounters.update(STEP, 0f, 0f, 0f, 0f, true, false);
                NpcEncounters.Speech line = encounters.speech();
                if (line != null && !captions.contains(line.caption)) captions.add(line.caption);
            }
            check(captions.size() == 2 && captions.get(0).startsWith("Мира") && captions.get(1).startsWith("Лев")
                    && captions.get(0).endsWith("Привет.") && captions.get(1).endsWith("Здравствуй.")
                    && !captions.toString().contains(privateMarker) && clockReads.get() == idleReads && requests.get() == 0,
                    "nearer and farther listeners answer with different local lines and no network requests");
        }
    }

    private static void threatsTakePriorityAndInactiveIsSilent() {
        Fixture f = new Fixture();
        f.npcs.spawn(NpcSystem.Kind.HUMAN, 0f, -.82f, 0f, 0);
        f.floor.confined = true;
        NpcSystem.Actor person = f.npcs.actorAt(0);
        try (NpcEncounters encounters = new NpcEncounters(f.npcs,
                new NpcDialogue(() -> null, (ignored, payload) -> null), f.floor::lineClear)) {
            check(encounters.hearPlayer(0f, 0f, 0f, "Привет"), "voice starts before there is a threat");
            encounters.update(STEP, 0f, 0f, 0f, 0f, true, true);
            check(encounters.speech().caption.endsWith("Привет."), "locally queued reply shows while calm");
            f.floor.confined = false;
            f.npcs.spawn(NpcSystem.Kind.ZOMBIE, 0f, 0f, 0f, 0);
            f.floor.confined = true;
            boolean warned = false;
            for (int frame = 0; frame < 18; frame++) {
                f.step(0f, 0f, 2.5f, false);
                encounters.update(STEP, 0f, 0f, 2.5f, 0f, true, true);
                NpcEncounters.Speech line = encounters.speech();
                warned |= line != null && !line.caption.endsWith("Привет.") && line.emotion != NpcDialogue.Emotion.CALM;
            }
            check(warned && (person.state == NpcSystem.State.STARTLED || person.state == NpcSystem.State.HOLD),
                    "a threat dismisses local chatter and keeps the danger reaction");
            for (int frame = 0; frame < MAX_FRAME_WAIT && person.livingHuman(); frame++) {
                f.step(0f, 0f, 2.5f, false);
                encounters.update(STEP, 0f, 0f, 2.5f, 0f, true, true);
            }
            check(!person.livingHuman() && encounters.speech() == null && !encounters.hasVoiceListener(0f, 0f, 2.5f)
                    && !encounters.hearPlayer(0f, 0f, 2.5f, "Помоги"), "inactive survivor immediately leaves speech and microphone eligibility");
        }
    }

    private static void legacyCaller() {
        NpcSystem n = new NpcSystem(new Floor());
        n.spawn(NpcSystem.Kind.ZOMBIE, 0f, 0f, 0f, 0);
        n.spawn(NpcSystem.Kind.HUMAN, .65f, -.68f, 0f, 0);
        for (int frame = 0; frame < 160; frame++) n.step(STEP, 0f, 0f, -.90f, true);
        NpcSystem.Actor zombie = n.actorAt(0);
        check(zombie.state != NpcSystem.State.WINDUP && zombie.state != NpcSystem.State.RECOVERY
                && n.actorAt(1).health() == 100, "original step overload retains the no-damage simulation");
    }

    private static void check(boolean condition, String message) {
        if (!condition) throw new AssertionError(message);
        checks++;
    }

    public static void main(String[] args) {
        playerContact();
        blocksAndCancellation();
        unreachableNearTarget();
        survivorsAndSelection();
        freshSelectionFavorsHealthySurvivor();
        stickyChoiceAndNoBystanderHit();
        voiceResponses();
        threatsTakePriorityAndInactiveIsSilent();
        legacyCaller();
        System.out.println("NPC survival: " + checks + " checks passed");
    }
}
