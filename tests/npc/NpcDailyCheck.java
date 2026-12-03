package ru.pearl.walk;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.DataOutputStream;
import java.util.ArrayList;
import java.util.List;

/** Exercises physical errands with the production NPC simulation and no provider. */
final class NpcDailyCheck {
    private static final float DT = .05f;

    private static final class Space implements NpcSystem.Environment {
        float barrier = Float.POSITIVE_INFINITY;
        float ceiling = Float.POSITIVE_INFINITY;
        boolean bench;

        public float floor(float x, float z) { return 0f; }
        public boolean canOccupy(float x, float z, float radius, float y) {
            return Math.abs(x - barrier) > radius + .06f && !(bench && hitsBench(x, z, radius, y + .4f));
        }
        public boolean lineClear(float x, float y, float z, float tx, float ty, float tz) {
            return Math.max(y, ty) <= ceiling && (x < barrier) == (tx < barrier);
        }
        public boolean bodyClear(float x, float y, float z, float radius) {
            return Math.abs(x - barrier) > radius + .06f && y + radius <= ceiling
                    && !(bench && hitsBench(x, z, radius, y - radius + .026f));
        }

        private static boolean hitsBench(float x, float z, float radius, float bottom) {
            float nearestX = Math.max(-.93f, Math.min(x, .93f));
            float nearestZ = Math.max(-.75f, Math.min(z, -.31f));
            return bottom <= .86f && Math.hypot(x - nearestX, z - nearestZ) < radius;
        }
    }

    private static final class Fixture {
        final Space space = new Space();
        final NpcSystem npcs;

        Fixture(NpcDailySite... sites) { npcs = new NpcSystem(space, null, sites); }

        NpcSystem.Actor spawn(NpcSystem.Kind kind, float x, float z) {
            NpcSystem.Actor actor = npcs.find(npcs.spawn(kind, x, z, 0f, 0));
            require(actor != null, "fixture spawn");
            return actor;
        }

        void step() { npcs.step(DT, 0f, 0f, -2.4f, true); }

        void choose(NpcSystem.Actor actor, NpcAgency.Action action) {
            npcs.applyAgencyDecision(actor, action, 0f, -2.4f);
        }

        void waitForClip(NpcSystem.Actor actor, NpcDailyClip clip) {
            for (int i = 0; i < 400 && actor.dailyClip != clip; i++) step();
            require(actor.dailyClip == clip, "expected clip " + clip + ", got " + actor.dailyClip);
        }
    }

    private static NpcDailySite site(NpcDailySite.Kind kind, float x, float y, float z) {
        return new NpcDailySite(kind, kind.name(), x, y, z, (float) Math.PI / 2f);
    }

    private static void require(boolean ok, String message) {
        if (!ok) throw new AssertionError(message);
    }

    private static void completesVisit(NpcDailySite.Kind kind, NpcAgency.Action action, NpcDailyClip... expected) {
        Fixture f = new Fixture(site(kind, 2.6f, 0f, 0f));
        NpcSystem.Actor actor = f.spawn(NpcSystem.Kind.HUMAN, 0f, 0f);
        require(f.npcs.dailyOptions(actor).contains(action), "reachable visit is offered " + action);
        f.choose(actor, action);
        List<NpcDailyClip> clips = new ArrayList<>();
        NpcDailyClip previous = NpcDailyClip.NONE;
        for (int frame = 0; frame < 420; frame++) {
            float x = actor.x, z = actor.z;
            f.step();
            require(Math.hypot(actor.x - x, actor.z - z) <= .063, "daily route advances through normal steps");
            if (actor.dailyClip != NpcDailyClip.NONE) {
                require(Math.hypot(actor.x - 2.6f, actor.z) <= .05 && actor.y == 0f && actor.speed == 0f,
                        "stationary clip uses the literal standing anchor");
                require(Math.abs(actor.heading - Math.PI / 2) < .065, "resident faces the authored anchor heading");
                require(actor.dailyClipTime >= 0f && actor.dailyClipTime < actor.dailyClip.duration,
                        "renderer receives seconds within the active clip");
                if (actor.dailyClip != previous) clips.add(actor.dailyClip);
            }
            previous = actor.dailyClip;
            if (!clips.isEmpty() && Math.hypot(actor.x, actor.z) <= .05) break;
        }
        require(clips.equals(List.of(expected)), "clip sequence " + clips + " for " + action);
        require(Math.hypot(actor.x, actor.z) <= .05 && actor.dailyClipTime == 0f, "resident walks back from the visit");
    }

    private static void standingTasksCheckHeadroom() {
        Fixture f = new Fixture();
        NpcSystem.Actor actor = f.spawn(NpcSystem.Kind.HUMAN, 0f, 0f);
        f.space.ceiling = 2f;
        require(f.npcs.dailyOptions(actor).contains(NpcAgency.Action.PHONE), "phone fits under an ordinary ceiling");
        require(!f.npcs.dailyOptions(actor).contains(NpcAgency.Action.STRETCH), "stretch needs overhead room");
        f.choose(actor, NpcAgency.Action.PHONE);
        f.waitForClip(actor, NpcDailyClip.PHONE);
        for (int frame = 0; frame < 60; frame++) {
            f.step();
            require(actor.dailyClip == NpcDailyClip.PHONE && actor.x == 0f && actor.z == 0f, "phone clip holds its feet");
        }
        Fixture open = new Fixture();
        NpcSystem.Actor stretching = open.spawn(NpcSystem.Kind.HUMAN, 0f, 0f);
        open.choose(stretching, NpcAgency.Action.STRETCH);
        open.waitForClip(stretching, NpcDailyClip.STRETCH);
        require(stretching.speed == 0f, "stretch uses a safe stationary pose");
    }

    private static void benchUsesAccessibleFrontApproach() {
        Fixture f = new Fixture(new NpcDailySite(NpcDailySite.Kind.BENCH, "bench", 0f, 0f, 0f, (float) Math.PI));
        f.space.bench = true;
        NpcSystem.Actor a = f.spawn(NpcSystem.Kind.HUMAN, 2f, -1.2f);
        require(f.npcs.dailyOptions(a).contains(NpcAgency.Action.BENCH), "the bench permits a checked walk around its back");
        f.choose(a, NpcAgency.Action.BENCH);
        f.waitForClip(a, NpcDailyClip.BENCH_SIT);
        require(Math.hypot(a.x, a.z) < .05 && a.z > 0f, "resident reaches the seat from its open front");
    }

    private static void validatesAvailabilityAgainAtCommit() {
        Fixture f = new Fixture(site(NpcDailySite.Kind.COFFEE, 3f, 0f, 0f), site(NpcDailySite.Kind.BENCH, 2f, 1f, 2f));
        NpcSystem.Actor actor = f.spawn(NpcSystem.Kind.HUMAN, 0f, 0f);
        require(f.npcs.dailyOptions(actor).contains(NpcAgency.Action.COFFEE), "coffee starts reachable");
        require(!f.npcs.dailyOptions(actor).contains(NpcAgency.Action.BENCH), "an upper-floor slot is not offered");
        f.space.barrier = 1.25f;
        require(!f.npcs.dailyOptions(actor).contains(NpcAgency.Action.COFFEE), "a wall removes an unreachable visit");
        f.choose(actor, NpcAgency.Action.COFFEE);
        for (int frame = 0; frame < 50; frame++) {
            f.step();
            require(actor.dailyClip == NpcDailyClip.NONE && actor.x < f.space.barrier, "a stale decision cannot cross a wall");
        }
        f.space.barrier = Float.POSITIVE_INFINITY;
        f.npcs.updateResidentClock(21 * 60);
        require(!f.npcs.dailyOptions(actor).contains(NpcAgency.Action.COFFEE), "coffee closes for the evening");
        require(f.npcs.dailyOptions(actor).contains(NpcAgency.Action.PHONE), "independent standing tasks remain possible");
    }

    private static void siteIsReservedBeforeTheFirstStep() {
        Fixture f = new Fixture(site(NpcDailySite.Kind.BENCH, 3f, 0f, 0f));
        NpcSystem.Actor a = f.spawn(NpcSystem.Kind.HUMAN, 0f, 0f);
        NpcSystem.Actor b = f.spawn(NpcSystem.Kind.HUMAN, 0f, 2.8f);
        require(f.npcs.dailyOptions(a).contains(NpcAgency.Action.BENCH) && f.npcs.dailyOptions(b).contains(NpcAgency.Action.BENCH),
                "both residents start able to visit");
        f.choose(a, NpcAgency.Action.BENCH);
        require(!f.npcs.dailyOptions(b).contains(NpcAgency.Action.BENCH), "first commitment reserves the sole seat");
        f.choose(b, NpcAgency.Action.BENCH);
        require(!f.npcs.currentActivity(b).equals("идёт к скамье"), "stale competing decision does not reserve the seat");
        f.waitForClip(a, NpcDailyClip.BENCH_SIT);
        require(b.dailyClip == NpcDailyClip.NONE, "only one resident occupies the seat");
    }

    private static void obstructionDuringTravelSendsTheResidentBack() {
        Fixture f = new Fixture(site(NpcDailySite.Kind.SIGN, 3f, 0f, 0f));
        NpcSystem.Actor a = f.spawn(NpcSystem.Kind.HUMAN, 0f, 0f);
        f.choose(a, NpcAgency.Action.READ_SIGN);
        for (int i = 0; i < 16; i++) f.step();
        require(a.x > .25f, "visit has already started walking");
        f.space.barrier = 1.65f;
        boolean returned = false;
        for (int i = 0; i < 180; i++) {
            f.step();
            require(a.x < f.space.barrier - NpcSystem.RADIUS && a.dailyClip == NpcDailyClip.NONE,
                    "a new obstacle prevents passing or starting the clip");
            if (Math.hypot(a.x, a.z) < .05f) {
                returned = true;
                break;
            }
        }
        require(returned, "interrupted resident returns through the still-open part of the route");
    }

    private static void neighborsMeetAndFaceEachOther() {
        Fixture f = new Fixture();
        NpcSystem.Actor a = f.spawn(NpcSystem.Kind.HUMAN, 0f, 0f);
        NpcSystem.Actor b = f.spawn(NpcSystem.Kind.HUMAN, 3.5f, 0f);
        require(f.npcs.dailyOptions(a).contains(NpcAgency.Action.MEET), "nearby available resident offers a meeting");
        f.choose(a, NpcAgency.Action.MEET);
        require(f.npcs.dailyOptions(b).isEmpty(), "meeting reserves the other resident as well");
        f.waitForClip(a, NpcDailyClip.NEIGHBOR_WAVE);
        require(a.x > 2f && Math.abs(b.x - a.x - 1.12f) < .05f, "one resident approaches conversational distance");
        require(b.x == 3.5f && b.dailyClip == NpcDailyClip.NEIGHBOR_WAVE && b.dailyClipTime == a.dailyClipTime,
                "both residents wave together while the neighbor holds their place");
        require(Math.abs(a.heading - Math.PI / 2) < .09 && Math.abs(b.heading + Math.PI / 2) < .09,
                "both residents turn toward the other person");
        require(a.speechEnergy == 0f && b.speechEnergy == 0f, "neighbor meeting is a physical gesture");
        f.npcs.respondToPlayerTone(a, a.x, a.y, a.z - 1f, NpcAgent.PlayerTone.THREAT);
        require(a.dailyClip == NpcDailyClip.NONE && b.dailyClip == NpcDailyClip.NONE, "a threat immediately breaks both poses");
    }

    private static void physicalDangerAndPlayerDepartureStopAClip() {
        Fixture rival = new Fixture();
        NpcSystem.Actor actor = rival.spawn(NpcSystem.Kind.HUMAN, 0f, 0f);
        rival.choose(actor, NpcAgency.Action.PHONE);
        rival.waitForClip(actor, NpcDailyClip.PHONE);
        rival.spawn(NpcSystem.Kind.RIVAL, 3f, 0f);
        for (int frame = 0; frame < 6; frame++) rival.step();
        require(actor.dailyClip == NpcDailyClip.NONE && !actor.readyToTalk(), "rival sensing takes priority over the phone");

        Fixture impact = new Fixture();
        NpcSystem.Actor hit = impact.spawn(NpcSystem.Kind.HUMAN, 0f, 0f);
        impact.choose(hit, NpcAgency.Action.STRETCH);
        impact.waitForClip(hit, NpcDailyClip.STRETCH);
        impact.npcs.vehicleSweep(0f, 0f, 3f, 0f, 0f, 0f, -3f, 0f, .92f, 1.65f, .12f);
        require(hit.reactingToImpact() && hit.dailyClip == NpcDailyClip.NONE, "vehicle impact clears the clip immediately");

        Fixture departure = new Fixture();
        NpcSystem.Actor leaving = departure.spawn(NpcSystem.Kind.HUMAN, 0f, 0f);
        departure.choose(leaving, NpcAgency.Action.PHONE);
        departure.waitForClip(leaving, NpcDailyClip.PHONE);
        for (int frame = 0; frame < 28; frame++) departure.npcs.step(DT, 0f, 0f, -16f, true);
        require(leaving.dailyClip == NpcDailyClip.NONE, "the local scene ends if the player leaves the area");
    }

    private static void goesOffStreetAndResumesTheSameRoute() throws Exception {
        float sidewalkZ = 453f;
        Fixture f = new Fixture(site(NpcDailySite.Kind.COFFEE, -43f, 0f, 448f));
        ByteArrayOutputStream data = new ByteArrayOutputStream();
        try (DataOutputStream out = new DataOutputStream(data)) {
            out.writeInt(0x4e505231);
            out.writeShort(1);
            out.writeByte(2);
            out.writeFloat(-54f);
            out.writeFloat(sidewalkZ);
            out.writeFloat(-33f);
            out.writeFloat(sidewalkZ);
        }
        f.npcs.loadStreetRoutes(new ByteArrayInputStream(data.toByteArray()));
        f.npcs.step(DT, -50f, 0f, 425f, true);
        NpcSystem.Actor resident = null;
        for (int i = 0; i < NpcSystem.CAPACITY; i++) {
            NpcSystem.Actor candidate = f.npcs.actorAt(i);
            if (candidate != null && candidate.z == sidewalkZ) resident = candidate;
        }
        require(resident != null, "synthetic street resident spawned");
        float startX = resident.x, heroX = -46f, heroZ = 449.5f;
        f.npcs.applyAgencyDecision(resident, NpcAgency.Action.COFFEE, heroX, heroZ);
        boolean sawCoffee = false, returned = false;
        for (int frame = 0; frame < 650; frame++) {
            f.npcs.step(DT, heroX, 0f, heroZ, true);
            sawCoffee |= resident.dailyClip == NpcDailyClip.COFFEE_SIP && resident.z < 448.1f;
            if (sawCoffee && Math.hypot(resident.x - startX, resident.z - sidewalkZ) < .055f) {
                returned = true;
                break;
            }
        }
        require(sawCoffee && returned, "street resident walks off-strip to the counter and back to the own route");
        for (int frame = 0; frame < 120; frame++) f.npcs.step(DT, heroX, 0f, heroZ, true);
        require(Math.abs(resident.x - startX) > .3f && Math.abs(resident.z - sidewalkZ) <= .055f,
                "after the visit the resident uses the original sidewalk");
    }

    public static void main(String[] args) throws Exception {
        completesVisit(NpcDailySite.Kind.COFFEE, NpcAgency.Action.COFFEE, NpcDailyClip.COFFEE_PICKUP, NpcDailyClip.COFFEE_SIP);
        completesVisit(NpcDailySite.Kind.BENCH, NpcAgency.Action.BENCH, NpcDailyClip.BENCH_SIT, NpcDailyClip.BENCH_REST,
                NpcDailyClip.BENCH_RISE);
        completesVisit(NpcDailySite.Kind.SIGN, NpcAgency.Action.READ_SIGN, NpcDailyClip.READ_SIGN);
        standingTasksCheckHeadroom();
        benchUsesAccessibleFrontApproach();
        validatesAvailabilityAgainAtCommit();
        siteIsReservedBeforeTheFirstStep();
        obstructionDuringTravelSendsTheResidentBack();
        neighborsMeetAndFaceEachOther();
        physicalDangerAndPlayerDepartureStopAClip();
        goesOffStreetAndResumesTheSameRoute();
        System.out.println("NPC daily visits, standing tasks, neighbor encounter, contention, cancellation and street return passed.");
    }
}
