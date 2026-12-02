package ru.pearl.walk;

import android.content.Context;
import org.json.JSONArray;
import org.json.JSONObject;

/** Exercises the birthday story and its film queue on the shipped collision map. */
public final class BirthdayScenarioCheck {
    private static final float DT = 1f / 60f;

    private static void require(boolean condition, String message) {
        if (!condition) throw new AssertionError(message);
    }

    private static boolean lineClear(World world, float x, float y, float z, float tx, float ty, float tz) {
        int probes = Math.max(1, (int) Math.ceil(Math.hypot(tx - x, tz - z) / .15));
        for (int sample = 1; sample <= probes; sample++) {
            float t = (float) sample / probes;
            if (world.solidAt(x + (tx - x) * t, z + (tz - z) * t, .08f, y + (ty - y) * t)) return false;
        }
        return true;
    }

    private static void stand(World world, Runner runner, float x, float z) {
        runner.x = x;
        runner.z = z;
        runner.y = world.floorNear(x, z, 0f);
        require(world.walkable(x, z, runner.y), "Story approach is inside a collision at " + x + ", " + z);
    }

    private static NpcSystem.Actor findStoryActor(NpcSystem cast, int appearance) {
        for (int slot = 0; slot < NpcSystem.CAPACITY; slot++) {
            NpcSystem.Actor actor = cast.actorAt(slot);
            if (actor != null && actor.kind == NpcSystem.Kind.STORY && actor.appearance == appearance) return actor;
        }
        throw new AssertionError("Story actor did not spawn: " + appearance);
    }

    private static void standBy(World world, Runner runner, NpcSystem.Actor actor) {
        for (int turn = 0; turn < 8; turn++) {
            float x = actor.x + (float) Math.cos(turn * Math.PI / 4) * 1.2f;
            float z = actor.z + (float) Math.sin(turn * Math.PI / 4) * 1.2f;
            float y = world.floorNear(x, z, 0f);
            if (world.walkable(x, z, y) && lineClear(world, x, y + 1.2f, z, actor.x, actor.y + 1.2f, actor.z)) {
                stand(world, runner, x, z);
                return;
            }
        }
        throw new AssertionError("Story actor has no clear place to stand nearby");
    }

    public static void main(String[] args) throws Exception {
        World world = new World(new android.content.Context());
        NpcSystem cast = new NpcSystem(new NpcSystem.Environment() {
            @Override public float floor(float x, float z) { return world.floorNear(x, z, 0f); }
            @Override public boolean canOccupy(float x, float z, float radius, float y) {
                return world.walkable(x, z, y) && !world.solidAt(x, z, radius, y + .4f);
            }
            @Override public boolean lineClear(float x, float y, float z, float tx, float ty, float tz) {
                return BirthdayScenarioCheck.lineClear(world, x, y, z, tx, ty, tz);
            }
        });
        BirthdayScenario story = new BirthdayScenario(cast);
        Runner runner = new Runner(world);
        require(story.stage().collected == 0 && story.stage() == BirthdayScenario.Stage.VLAD, "New save must start at 0/4");
        story.update(DT, runner, true);
        require(story.action(runner, true) == null && !story.interact(runner, true), "Vlad was reachable from the spawn");

        BirthdayScenario.Stage vlad = BirthdayScenario.Stage.VLAD;
        stand(world, runner, vlad.x, vlad.z);
        story.update(DT, runner, true);
        NpcSystem.Actor vladActor = findStoryActor(cast, BirthdayScenario.VLAD_APPEARANCE);
        standBy(world, runner, vladActor);
        require(story.action(runner, false) == null && !story.interact(runner, false), "Talk was allowed from a vehicle");
        runner.y += 4f;
        require(!story.interact(runner, true), "The conversation jumped between floors");
        runner.y -= 4f;
        require(story.interact(runner, true) && story.stage().collected == 0 && !story.checklist().contains("Влад"),
                "Vlad must give the park objective without joining the four friends");
        require(!story.interact(runner, true), "Vlad's interaction counted twice");

        BirthdayScenario.Stage park = BirthdayScenario.Stage.MARK;
        stand(world, runner, park.x, park.z);
        story.update(DT, runner, true);
        NpcSystem.Actor mark = findStoryActor(cast, BirthdayScenario.MARK_APPEARANCE);
        standBy(world, runner, mark);
        require(story.interact(runner, true) && story.stage() == BirthdayScenario.Stage.MARK_CHASE,
                "Calling Mark did not start the playable chase");
        take(story, "vlad_dance");
        take(story, "park_mark");
        require(story.pollClip() == null, "Calling Mark queued obsolete footage");
        checkMarkChase(world, cast, story, runner, mark);
        require(story.stage() == BirthdayScenario.Stage.SERYOGA && story.stage().collected == 1,
                "The park should open the ashtray objective at 1/4");
        checkSeatedSeryoga(story.stage());
        require(!story.interact(runner, true), "The ashtray objective completed without finding it");
        int saved = story.saveState();
        story.restoreState(-99);
        require(story.stage() == BirthdayScenario.Stage.VLAD, "An unknown save must return to the opening");
        story.restoreState(saved);
        require(story.stage() == BirthdayScenario.Stage.SERYOGA && story.stage().collected == 1,
                "Restoring the story lost a friend or repeated a scene");
        require(story.hasTamedMark() && story.pollClip() == null, "The park episode repeated or lost Mark on load");
        checkMountedSpeed(world);
        checkMountedEscalators(world);
        checkArrivalAndLegacy(story);
        checkPublishedFinales(story);
        checkGrishaAddress(world, cast, story);
        checkDenisEntrance(world, story);
        checkEarlyClinic(world, cast, story);
        story.restoreState(3);
        checkRestOfStory(world, cast, runner, story);
        checkEnding(world, runner, story, true);
        story.restoreState(BirthdayScenario.Stage.DENIS_HOME.saveCode);
        checkEnding(world, runner, story, false);
        checkQueuedCanal(world, runner, story);
        checkVladDeparture(world, cast, story);
        checkMountedPocketRoute(world, story);
        System.out.println("Birthday scenario passed: both player-driven park chases, Mark's ride, legacy saves, and both endings.");
    }

    private static void checkSeatedSeryoga(BirthdayScenario.Stage stage) {
        require(stage.hasSeatedSeryoga() && BirthdayScenario.Stage.VLAD.hasSeatedSeryoga()
                        && BirthdayScenario.Stage.SERYOGA_REVEAL.hasSeatedSeryoga(),
                "Seryoga must already be seated before the player starts the reveal");
        require(!BirthdayScenario.Stage.POCKET_ROUTE.hasSeatedSeryoga()
                        && !BirthdayScenario.Stage.COMPLETE.hasSeatedSeryoga(),
                "Seryoga must leave the ashtray once he moves to the pocket");
        float x = stage.x + SeryogaStaging.SEAT_X, z = stage.z + SeryogaStaging.SEAT_Z;
        require(SeryogaStaging.seatCoverage(x, z + 3f, x, z + 1.3f) < .05f
                        && SeryogaStaging.seatCoverage(x, z + 3f, x + 1f, z + 1.3f) > .99f,
                "Only a player blocking the camera ray may hide the seated face");
    }

    private static void checkMountedSpeed(World world) {
        float top = 0f;
        for (int direction = 0; direction < 8; direction++) {
            Runner rider = new Runner(world);
            float heading = direction * (float) Math.PI / 4f;
            float dx = (float) Math.sin(heading), dz = (float) -Math.cos(heading);
            for (int frame = 0; frame < 210; frame++) {
                rider.stepMounted(dx, dz, DT);
                if (rider.grounded && !rider.fallen) top = Math.max(top, rider.speed * 3.6f);
            }
        }
        require(top > 39.7f && top < 40.1f, "A full stick on clear ground must reach 40 km/h, got " + top);
        System.out.printf("Mark's mounted speed on the shipped plaza: %.2f km/h.%n", top);
    }

    private enum EscalatorRun { ASCENT, DESCENT, PASSENGER, RAIL }

    private static void checkMountedEscalators(World world) throws Exception {
        JSONArray ramps = new JSONObject(World.text(new Context(), "world.json"))
                .getJSONObject("interior").getJSONArray("ramps");
        require(ramps.length() == 12, "expected both lanes of all six Plaza escalator banks");
        RideSystem rides = new RideSystem(world);
        WaterSystem water = new WaterSystem(world, world.waterData, rides::overlapsVehicles);
        for (int lane = 0; lane < ramps.length(); lane++) {
            JSONArray ramp = ramps.getJSONArray(lane);
            rideEscalator(world, rides, water, ramp, EscalatorRun.ASCENT);
            rideEscalator(world, rides, water, ramp, EscalatorRun.DESCENT);
        }
        JSONArray west = ramps.getJSONArray(4);
        rideEscalator(world, rides, water, west, EscalatorRun.PASSENGER);
        rideEscalator(world, rides, water, west, EscalatorRun.RAIL);
        System.out.println("Mark crossed all twelve Plaza escalator lanes both ways, stayed behind the railing and carried Grisha upstairs.");
    }

    private static void rideEscalator(World world, RideSystem rides, WaterSystem water, JSONArray ramp, EscalatorRun run) {
        boolean down = run == EscalatorRun.DESCENT, passenger = run == EscalatorRun.PASSENGER;
        JSONArray from = ramp.getJSONArray(down ? 1 : 0), to = ramp.getJSONArray(down ? 0 : 1);
        float fromX = (float) from.getDouble(0), fromZ = (float) from.getDouble(1);
        float toX = (float) to.getDouble(0), toZ = (float) to.getDouble(1);
        float fromY = (float) ramp.getDouble(down ? 4 : 3), toY = (float) ramp.getDouble(down ? 3 : 4);
        float length = (float) Math.hypot(toX - fromX, toZ - fromZ);
        float ux = (toX - fromX) / length, uz = (toZ - fromZ) / length;
        // The east ground-floor approaches have a closer wall behind their entry plate.
        float startX = fromX - 1.4f * ux, startZ = fromZ - 1.4f * uz;
        float heading = (float) Math.atan2(ux, -uz);
        String route = String.format("(%.2f, %.2f) y=%.1f to (%.2f, %.2f) y=%.1f", fromX, fromZ, fromY, toX, toZ, toY);
        NpcSystem cast = new NpcSystem(new NpcSystem.Environment() {
            @Override public float floor(float x, float z) { return world.floorNear(x, z, fromY); }
            @Override public boolean canOccupy(float x, float z, float radius, float y) {
                return world.walkable(x, z, y) && !world.solidAt(x, z, radius, y + .4f);
            }
            @Override public boolean lineClear(float x, float y, float z, float tx, float ty, float tz) {
                return BirthdayScenarioCheck.lineClear(world, x, y, z, tx, ty, tz);
            }
        });
        MarkEncounter mark = new MarkEncounter(cast);
        mark.stageForHandoff(startX, startZ, heading);
        NpcSystem.Actor guest = null;
        if (passenger) {
            int id = cast.spawn(NpcSystem.Kind.STORY, startX - .93f * uz, startZ + .93f * ux,
                    heading, NpcSystem.GRISHA_APPEARANCE);
            guest = cast.find(id);
            require(guest != null, "Grisha's boarding approach is blocked");
            mark.takeGuest(guest);
        }
        Runner runner = new Runner(world);
        runner.x = startX - .78f * ux;
        runner.z = startZ - .78f * uz;
        runner.y = fromY;
        runner.heading = heading;
        require(mark.mount(runner, rides, water, passenger), "Mark could not mount on escalator approach " + route);
        boolean sawSlope = false;
        for (int i = 0; i < 1800; i++) {
            mark.stepRiding(runner, rides, water, .70f * ux, .70f * uz, DT / 2f);
            if (guest != null) mark.updateGuest(runner, rides, water, DT / 2f, false);
            sawSlope |= runner.grounded && Math.abs(runner.y - fromY) > .50f && Math.abs(runner.y - toY) > .50f;
            float beyond = (runner.x - toX) * ux + (runner.z - toZ) * uz;
            if (run == EscalatorRun.RAIL && beyond >= -length / 2f) {
                checkEscalatorRail(mark, runner, rides, water, -uz, ux);
                return;
            }
            if (beyond < 1.25f || Math.abs(runner.y - toY) > .03f || !runner.grounded) continue;
            require(sawSlope && mark.riding() && mark.actor().y == runner.y && !runner.fallen,
                    "Mark must climb the ramp and reach the landing without a jump " + route);
            require(guest == null || (guest.storyOnMark && mark.guestSeat(guest) == 1f
                            && Math.abs(guest.y - runner.y) < .12f),
                    "Grisha must stay seated and rise with Mark " + route);
            return;
        }
        throw new AssertionError(String.format("Mark stopped short of escalator landing %s at (%.4f, %.4f, %.4f)",
                route, runner.x, runner.y, runner.z));
    }

    private static void checkEscalatorRail(MarkEncounter mark, Runner runner, RideSystem rides, WaterSystem water,
                                           float sideX, float sideZ) {
        for (int i = 0; i < 90; i++) mark.stepRiding(runner, rides, water, 0f, 0f, DT / 2f);
        float x = runner.x, z = runner.z, height = runner.y;
        for (int i = 0; i < 180; i++) mark.stepRiding(runner, rides, water, .72f * sideX, .72f * sideZ, DT / 2f);
        float lateral = (runner.x - x) * sideX + (runner.z - z) * sideZ;
        require(lateral < .53f && Math.abs(runner.y - height) < .06f && runner.grounded && mark.riding(),
                "Mark crossed the ramp's side railing");
    }

    private static void checkMountedPocketRoute(World world, BirthdayScenario story) throws Exception {
        BirthdayScenario.Stage route = BirthdayScenario.Stage.POCKET_ROUTE;
        story.restoreState(route.saveCode);
        RideSystem rides = new RideSystem(world);
        WaterSystem water = new WaterSystem(world, world.waterData, rides::overlapsVehicles);
        Runner denis = BirthdayCheckpoint.cutsceneApproach(world, rides, water, route);
        require(denis != null && story.action(denis, true) != null && story.mountedPocketRouteAction(denis, true) == null,
                "The regular route action must still be available on foot");
        require(story.mountedPocketHint(denis, 0f, true) == null,
                "The separate mounted hint is unavailable on foot");
        for (int i = 0; i < 90 && !story.mark.riding(); i++) {
            story.mark.prepareDeparture(denis, rides, water, DT);
            story.mark.mount(denis, rides, water);
        }
        require(story.mark.riding(), "Mark must have a clear mounted approach to the route marker");
        require(story.mountedPocketRouteAction(new Runner(world), true) == null
                        && story.mountedPocketRouteAction(denis, false) == null,
                "Mounted story progress still requires the marker and a live rider");
        require(story.mountedPocketHint(denis, 0f, true) != null && story.stage() == route && story.pollClip() == null,
                "The separate navigation hint must leave the authored route interaction pending");
        require("Спросить дорогу".equals(story.mountedPocketRouteAction(denis, true)) && story.interact(denis, true),
                "The pocket route interaction should be reachable from the saddle");
        require(story.mark.riding() && story.stage() == BirthdayScenario.Stage.CLINIC_BENCH,
                "Asking for directions should advance the route without dismounting");
        take(story, "pocket_route");
        require(story.mountedPocketRouteAction(denis, true) == null && story.pollClip() == null,
                "The mounted story action should only queue the directions once");

        BirthdayScenario.Stage bench = BirthdayScenario.Stage.CLINIC_BENCH;
        denis.x = bench.x;
        denis.z = bench.z + 11f;
        denis.speed = 0f;
        require("Серёга: «Лавочка» — 11 м прямо.".equals(story.mountedPocketHint(denis, 0f, true)),
                "An idle rider should get the current destination and camera-relative direction");
        denis.speed = 4f;
        require("Серёга: «Лавочка» — 11 м позади.".equals(story.mountedPocketHint(denis, (float) Math.PI, true)),
                "A moving rider should get the same directions relative to the turned camera");
        require(story.mountedPocketHint(denis, 0f, false) == null,
                "A downed rider should not get a navigation hint");
        require(story.mark.riding() && denis.speed == 4f && story.stage() == bench && story.pollClip() == null,
                "A pocket hint should preserve speed, mount and story state");

        BirthdayScenario.Stage call = BirthdayScenario.Stage.GRISHA_CALL;
        require(!call.hasPocketDestination() && call.pocketHint(denis.x, denis.z, 0f) == null,
                "Calling Grisha should not display a destination for an objective without a marker");
        require(BirthdayScenario.Stage.CANAL_DOUSE.hasPocketDestination()
                        && BirthdayScenario.Stage.DENIS_HOME.hasPocketDestination(),
                "Late story destinations should still be eligible for pocket hints");
    }

    private static void checkVladDeparture(World world, NpcSystem cast, BirthdayScenario story) throws Exception {
        story.restoreState(BirthdayScenario.Stage.VLAD_AGAIN.saveCode);
        RideSystem rides = new RideSystem(world);
        WaterSystem water = new WaterSystem(world, world.waterData, rides::overlapsVehicles);
        Runner denis = BirthdayCheckpoint.VLAD_RETURN.approach(world, rides, water, story);
        require(denis != null, "The repeat visit has a clear approach");
        VladCrowd crowd = new VladCrowd(cast);
        story.update(DT, denis, true);
        crowd.update(DT, denis, story.vladActor(), true, false);
        NpcSystem.Actor guest = crowd.girl(VladCrowd.GUEST);
        require(guest != null && story.interact(denis, true), "The audience has a guest to take on the ride");
        take(story, "vlad_again");
        for (int i = 0; i < 144; i++) story.mark.prepareDeparture(denis, rides, water, DT);
        story.mark.takeGuest(crowd.takeGuest());
        crowd.update(DT, denis, story.vladActor(), false, true);
        require(story.mark.guest() == guest && crowd.girl(VladCrowd.GUEST) == null,
                "The chosen guest leaves the audience as the same live actor");
        for (int i = 0; i < 180 && !story.mark.riding(); i++) {
            story.mark.prepareDeparture(denis, rides, water, DT);
            story.mark.mount(denis, rides, water);
        }
        require(story.mark.riding() && guest.storyOnMark, "Both characters can board together by the plaza");
        for (int i = 0; i < 64; i++) story.mark.updateGuest(denis, rides, water, DT, false);
        require(story.mark.guestSeat(guest) == 1f && Math.abs(Math.hypot(guest.x-denis.x, guest.z-denis.z)-.64f) < .02f,
                "The rear seat remains distinct from Denis while the guest settles");
        denis.jump();
        for (int i = 0; i < 17; i++) {
            story.mark.stepRiding(denis, rides, water, 0f, 0f, DT);
            story.mark.updateGuest(denis, rides, water, DT, false);
        }
        require(!denis.grounded && Math.abs(guest.y-denis.y) < .08f, "The guest travels with Mark's jump");
        for (int i = 0; i < 85; i++) {
            story.mark.stepRiding(denis, rides, water, 0f, 0f, DT);
            story.mark.updateGuest(denis, rides, water, DT, false);
        }
        require(story.mark.dismount(denis, rides, water) && !guest.storyOnMark
                        && Math.hypot(guest.x-denis.x, guest.z-denis.z) > .75,
                "Both riders step onto separate clear ground");
        story.restoreState(story.saveState());
        story.update(DT, denis, true);
        story.mark.updateGuest(denis, rides, water, DT, true);
        require(story.stage() == BirthdayScenario.Stage.GRISHA_BALCONY && story.mark.guest() != null
                        && story.mark.guest().storySpectator == VladCrowd.GUEST,
                "Resuming the journey restores the same guest appearance and objective");
        System.out.println("Vlad's original guest boards, jumps, dismounts safely, and reappears on the saved journey.");
    }

    private static void checkMarkChase(World world, NpcSystem cast, BirthdayScenario story, Runner runner,
                                       NpcSystem.Actor mark) throws Exception {
        require(!story.interact(runner, true), "Pressing E again caught Mark without a chase");
        float startX = mark.x, startZ = mark.z;
        for (int i = 0; i < 720; i++) tick(cast, story, runner);
        require(story.stage().collected == 0 && story.action(runner, true) == null
                        && Math.hypot(mark.x - startX, mark.z - startZ) > 4f,
                "Waiting did not leave an active pursuit to play");
        float[] parkSave = story.saveMarkChase();
        story.restoreState(story.saveState());
        story.restoreMarkChase(parkSave);
        mark = story.mark.actor();
        require(mark != null && mark.x == parkSave[0] && mark.z == parkSave[1],
                "Recreating the activity reset a chase already underway");
        float first = followUntilCatch(world, cast, story, runner, mark, "Поймать Марка");
        require(story.interact(runner, true) && story.stage() == BirthdayScenario.Stage.MARK_CHASE_LAST
                        && !story.hasTamedMark() && story.saveState() == BirthdayScenario.Stage.MARK_CHASE_LAST.saveCode,
                "The first catch did not leave a second playable leg");
        require(!story.interact(runner, true) && story.pollClip() == null, "The second run could be skipped");
        float second = followUntilCatch(world, cast, story, runner, mark, "Приручить Марка");
        require(first >= 15f && second >= 17f, "The retriable pursuit did not travel across the park: " + first + ", " + second);
        require(!story.interact(runner, false) && story.interact(runner, true)
                        && story.stage() == BirthdayScenario.Stage.MARK_TAME && !story.hasTamedMark(),
                "The final catch did not initiate the in-game tame scene");
        int queued = story.saveState();
        story.completeClip("mark_bond");
        require(story.stage() == BirthdayScenario.Stage.MARK_TAME, "Unplayed tame scene was completed");
        take(story, "mark_bond");
        int savedNote = story.saveAfterCutscene("mark_bond");
        require(BirthdayScenario.savesUnreadSeryogaNote(savedNote),
                "Pausing immediately after skip must preserve the unread note before the KB objective");
        story.completeClip("mark_bond");
        require(story.hasTamedMark() && story.hasUnreadSeryogaNote() && story.pollClip() == null
                        && BirthdayScenario.SERYOGA_NOTE.equals("Денис, без вопросов, подойди к КБ, нужна твоя помощь. быстро."),
                "Finishing the tame scene must unlock Mark and hand Denis Seryoga's note");
        require(story.mark.actor() == mark, "Bonding replaced the chased actor");
        require(!story.interact(runner, true) && story.readSeryogaNote() && !story.readSeryogaNote()
                        && story.stage() == BirthdayScenario.Stage.SERYOGA,
                "Closing the note exactly once must open the KB objective");

        RideSystem rides = new RideSystem(world);
        WaterSystem water = new WaterSystem(world, world.waterData, rides::overlapsVehicles);
        standBy(world, runner, mark);
        runner.vx = runner.vz = runner.speed = 0f;
        require(story.mark.canMount(runner) && story.mark.mount(runner, rides, water),
                "No reachable mount action after bonding");
        float x = runner.x, z = runner.z;
        float dx = (float) Math.sin(runner.heading), dz = -(float) Math.cos(runner.heading);
        runner.jump(dx, dz);
        for (int i = 0; i < 20; i++) story.mark.stepRiding(runner, rides, water, dx, dz, DT);
        require(!runner.grounded && runner.y > .25f && mark.y == runner.y
                        && !story.mark.dismount(runner, rides, water),
                "Mark and Denis did not jump together or dismounted in the air");
        for (int i = 0; i < 84; i++) story.mark.stepRiding(runner, rides, water, dx, dz, DT);
        require(Math.hypot(runner.x - x, runner.z - z) > 3f && mark.x == runner.x && mark.z == runner.z,
                "Player steering did not move the mounted pair");
        for (int i = 0; i < 65; i++) story.mark.stepRiding(runner, rides, water, 0, 0, DT);
        require(story.mark.dismount(runner, rides, water) && !story.mark.riding()
                        && Math.hypot(mark.x - runner.x, mark.z - runner.z) > .9f,
                "Dismount did not place Denis safely beside Mark");
        story.restoreState(queued);
        take(story, "mark_bond");
        story.completeClip("mark_bond");
        require(story.saveState() == savedNote, "Saving during the final catch lost the unread note");
        story.restoreState(savedNote);
        require(story.hasUnreadSeryogaNote() && story.pollClip() == null && story.readSeryogaNote(),
                "An unread note must reopen after load without repeating the tame scene");
        System.out.printf("Park pursuit on shipped ground: %.1f m then %.1f m, with a mounted jump and dismount.%n", first, second);
    }

    private static void tick(NpcSystem cast, BirthdayScenario story, Runner runner) {
        story.update(DT, runner, true);
        cast.step(DT, runner.x, runner.y, runner.z, true);
    }

    private static float followUntilCatch(World world, NpcSystem cast, BirthdayScenario story, Runner runner,
                                          NpcSystem.Actor mark, String action) {
        float before = runner.travel;
        for (int i = 0; i < 4800; i++) {
            if (action.equals(story.action(runner, true))) return runner.travel - before;
            float dx = mark.x - runner.x, dz = mark.z - runner.z;
            float distance = (float) Math.hypot(dx, dz);
            float pace = Math.min(1f, Math.max(0f, distance - .58f) * 1.25f);
            if (distance > .01f) runner.step(dx / distance * pace, dz / distance * pace, DT);
            tick(cast, story, runner);
            require(world.walkable(mark.x, mark.z, mark.y), "The chase ran through an obstacle");
        }
        throw new AssertionError("Cannot catch Mark at " + mark.x + ", " + mark.z + " from " + runner.x + ", " + runner.z);
    }

    private static void checkArrivalAndLegacy(BirthdayScenario story) {
        for (int old = 0; old <= 3; old++) {
            story.restoreState(old);
            require(story.stage().saveCode == old && story.saveState() == old && story.pollClip() == null
                            && !story.hasUnreadSeryogaNote(),
                    "Legacy save " + old + " was not restored exactly");
        }
        story.restoreState(0x44000102);
        require(story.stage() == BirthdayScenario.Stage.MARK_CHASE && story.pollClip() == null
                        && story.restorableClip("park_nastya") == null,
                "The retired park clip was restored from a legacy queue");
        story.restoreState(0);
        story.queueArrival();
        story.queueArrival();
        story.restoreState(story.saveState());
        take(story, "arrival");
        story.completeClip("arrival");
        story.restoreState(story.saveState());
        story.queueArrival();
        require(story.pollClip() == null, "Arrival resumed as a duplicate request");

        // These are serialized 0.7.0 values, independent of the current clip enum.
        story.restoreState(0x44000020);
        story.queueArrival();
        require(story.saveState() == 0x44000020, "The 0.7.0 arrival queue changed on load");
        take(story, "arrival");
        require(story.saveState() == 0x44000000, "The 0.7.0 arrival flag moved");
        story.restoreState(0x44000000);
        story.queueArrival();
        require(story.pollClip() == null, "An already viewed 0.7.0 arrival replayed");
    }

    private static void checkPublishedFinales(BirthdayScenario story) {
        for (boolean director : new boolean[]{true, false}) {
            int published = director ? 0x47b00011 : 0x47d00012;
            story.restoreState(published);
            require(story.saveState() == published, "A 0.7.0 finale queue changed on load");
            finishEnding(story, director);
        }
    }

    private static void checkGrishaAddress(World world, NpcSystem cast, BirthdayScenario story) throws Exception {
        RideSystem rides = new RideSystem(world);
        WaterSystem water = new WaterSystem(world, world.waterData, rides::overlapsVehicles);
        Runner runner = new Runner(world);
        // OSM 800523639 from the east side of the courtyard of house 22.
        stand(world, runner, -465f, 274.48f);
        require(world.solidAt(-560.2f, 267.87f, .10f, 1.2f),
                "The selected facade of Cherokova 22 has no baked wall");
        BirthdayScenario.Stage[] stops = {
                BirthdayScenario.Stage.GRISHA_WAIT, BirthdayScenario.Stage.GRISHA_HALL,
                BirthdayScenario.Stage.GRISHA_BALCONY
        };
        String[] clips = {"grisha_wait", "grisha_hall", "grisha_balcony"};
        require(stops[0].objective.contains("Черокова, 22") && stops[1].marker.contains("Подъезд 5")
                        && stops[2].marker.contains("6-й этаж"),
                "The playable objectives lost Grisha's address, entrance or floor");
        for (int i = 0; i < stops.length; i++) {
            BirthdayScenario.Stage stop = stops[i];
            int saved = 0x44000000 | stop.saveCode;
            story.restoreState(saved);
            require(story.saveState() == saved, "The move broke older saves at " + stop);
            walkToGrisha(runner, rides, water, stop);
            story.update(DT, runner, true);
            require(stop.action.equals(story.action(runner, true)) && story.interact(runner, true),
                    "Grisha's action was blocked at " + stop);
            take(story, clips[i]);
            if (stop == BirthdayScenario.Stage.GRISHA_HALL) {
                require(story.stage() == stop, "The hallway advice must leave the fight objective active");
                require(story.finishHall(), "The completed hallway encounter must restore the plaza objective");
            }
        }
        BirthdayScenario.Stage route = BirthdayScenario.Stage.DENIS_ROUTE;
        require(story.stage() == route && route.collected == 4 && route.objective.equals("Идите до Дениса")
                        && route.marker.isEmpty() && route.action == null && route.hasMarker()
                        && !route.hasPocketDestination() && route.hasGrishaCompanion()
                        && !story.approach(runner, true),
                "The landing must open a separate ride towards Denis");
        story.completeClip("grisha_balcony");
        story.update(DT, runner, true);
        NpcSystem.Actor grisha = findStoryActor(cast, NpcSystem.GRISHA_APPEARANCE);
        require(Math.hypot(grisha.x + 555.85f, grisha.z - 267.87f) < .01f && Math.abs(grisha.y) < .01f,
                "Grisha must appear on the intended courtyard landing");
        require(!world.solidAt(grisha.x, grisha.z, .43f, grisha.y + .4f)
                        && !rides.overlapsParked(grisha.x, grisha.z, .43f)
                        && !water.blocksFenceClimb(grisha.x, grisha.z, .43f),
                "The landing is blocked by the facade, parked vehicles or water");
        LiveCutscene.Shot balcony = LiveCutscene.Shot.GRISHA_BALCONY;
        BirthdayStageData.Frame handoff = BirthdayStageData.read(new android.content.Context().getAssets()
                .open("story/grisha_balcony.bin")).sample(balcony.duration);
        require(handoff.dogCount == 1, "The landing must stage the same Mark who waited in the scene");
        float[] dogPose = handoff.dogs[0].pose;
        story.mark.stageForHandoff(dogPose[0], dogPose[2], dogPose[3]);
        require(!story.mark.mount(runner, rides, water, true),
                "A ride intended for two must wait for Grisha to reach Mark");
        runner.heading = BirthdayScenario.DENIS_LANDING_HEADING;
        for (int frame = 0; frame < 180 && !story.mark.riding(); frame++) {
            NpcSystem.Actor mark = story.mark.actor();
            float dx = mark.x - runner.x, dz = mark.z - runner.z;
            float distance = (float) Math.hypot(dx, dz);
            if (distance > 1.40f) {
                float x = runner.x, z = runner.z;
                runner.step(dx * .32f / distance, dz * .32f / distance, DT);
                rides.guardWalker(runner, x, z);
            }
            story.update(DT, runner, true);
            story.mark.updateGrishaGuest(runner, rides, water, DT, true, story.grishaActor());
            story.mark.mount(runner, rides, water, true);
        }
        require(story.mark.riding() && story.mark.guest() == grisha && grisha.storyOnMark,
                "The same landed Grisha must board Mark with Denis");
        for (int frame = 0; frame < 64; frame++) {
            story.mark.stepRiding(runner, rides, water, .35f, -.12f, DT);
            story.mark.updateGrishaGuest(runner, rides, water, DT, false, story.grishaActor());
        }
        require(story.mark.guestSeat(grisha) == 1f
                        && Math.abs(Math.hypot(grisha.x - runner.x, grisha.z - runner.z) - .64f) < .02f,
                "Moving Mark must keep Grisha on the rear saddle");
        runner.speed = 0f;
        require(story.mark.dismount(runner, rides, water) && story.mark.guest() == grisha && !grisha.storyOnMark
                        && world.walkable(grisha.x, grisha.z, grisha.y),
                "Grisha must dismount on supporting ground and remain a companion");

        story.restoreState(13);
        require(story.stage() == BirthdayScenario.Stage.CANAL_SNAKE && story.pollClip() == null
                        && story.stage().hasGrishaCompanion(),
                "Already-started canal saves must keep the canal progress");
        stand(world, runner, route.x, route.z);
        story.mark.updateGrishaGuest(runner, rides, water, DT, true, story.grishaActor());
        require(story.mark.guest() != null && story.mark.guest().appearance == NpcSystem.GRISHA_APPEARANCE,
                "A canal save must restore Grisha without replaying the landing");
        require("grisha_balcony".equals(story.restorableClip("grisha_balcony")) && story.stage() == route,
                "An older active balcony cutscene must resume into the ride");
        System.out.println("Grisha keeps his landing actor through boarding, movement and dismount; canal saves retain their stage.");
    }

    private static void walkToGrisha(Runner runner, RideSystem rides, WaterSystem water, BirthdayScenario.Stage stop) {
        for (int tick = 0; tick < 3600; tick++) {
            float dx = stop.x - runner.x, dz = stop.z - runner.z;
            float distance = (float) Math.hypot(dx, dz);
            if (distance < .16f && runner.grounded && Math.abs(runner.y - stop.y) < .1f) return;
            float scale = Math.min(.75f, .14f + .65f * distance) / Math.max(.001f, distance);
            float oldX = runner.x, oldZ = runner.z;
            require(!water.step(runner, dx * scale, dz * scale, DT),
                    "The route towards " + stop + " entered the water");
            runner.step(dx * scale, dz * scale, DT);
            rides.guardWalker(runner, oldX, oldZ);
        }
        throw new AssertionError("The east footway cannot reach " + stop);
    }

    private static void checkRestOfStory(World world, NpcSystem cast, Runner runner, BirthdayScenario story) {
        require(!story.stage().hasPocketSeryoga() && story.stage().pocketHint(runner.x, runner.z, 0) == null,
                "Seryoga was in the pocket before being found");
        reach(world, runner, story, BirthdayScenario.Stage.SERYOGA);
        require(story.stage().collected == 1 && !story.stage().hasPocketSeryoga(),
                "Seryoga must still be in the ashtray as the live conversation starts");
        story.restoreState(story.saveState());
        take(story, "seryoga_ashtray");
        int afterSkip = story.saveAfterCutscene("seryoga_ashtray");
        require((afterSkip & 31) == BirthdayScenario.Stage.POCKET_ROUTE.saveCode,
                "Saving during a skip must record Seryoga in Denis's pocket");
        story.completeClip("seryoga_ashtray");
        require(story.stage().collected == 2, "Pocket navigator did not count as 2/4");
        story.restoreState(story.saveState());
        BirthdayScenario.Stage route = story.stage();
        require(route.hasPocketSeryoga() && route.pocketHint(route.x, route.z + 11, 0).endsWith("11 м прямо."),
                "The saved pocket navigator did not give the distance and direction to the next goal");
        require(route.pocketHint(route.x - 6, route.z, 0).endsWith("6 м справа.")
                        && route.pocketHint(route.x + 6, route.z, 0).endsWith("6 м слева.")
                        && route.pocketHint(route.x, route.z + 11, (float) Math.PI).endsWith("11 м позади."),
                "The navigator did not take the camera direction into account");
        require(story.pollClip() == null, "Seryoga's scene replayed after saving in the pocket stage");
        reach(world, runner, story, BirthdayScenario.Stage.POCKET_ROUTE);
        take(story, "pocket_route");
        reach(world, runner, story, BirthdayScenario.Stage.CLINIC_BENCH);
        take(story, "clinic_bench");
        require(story.stage().collected == 2, "Sleeping Artem was counted before the bread");
        reach(world, runner, story, BirthdayScenario.Stage.BAKERY_LIZA);
        take(story, "bakery_liza");
        story.restoreState(story.saveState());
        reach(world, runner, story, BirthdayScenario.Stage.ARTEM_WAKE);
        story.update(0f, runner, true);
        NpcSystem.Actor asleep = findStoryActor(cast, NpcSystem.ARTEM_APPEARANCE);
        require(story.stage() == BirthdayScenario.Stage.ARTEM_WAKING && story.stage().collected == 2
                        && story.stage().hasPocketSeryoga() && asleep.storyAsleep
                        && asleep.x == NpcSystem.ARTEM_SLEEP_X && asleep.z == NpcSystem.ARTEM_SLEEP_Z,
                "The bread scene must begin with Artem asleep on the bench");
        story.completeClip("artem_wakes");
        require(story.stage() == BirthdayScenario.Stage.ARTEM_WAKING, "Queued wake scene completed before playback");
        take(story, "artem_wakes");
        int afterWake = story.saveAfterCutscene("artem_wakes");
        story.completeClip("artem_wakes");
        story.update(0f, runner, true);
        NpcSystem.Actor awake = findStoryActor(cast, NpcSystem.ARTEM_APPEARANCE);
        require(story.saveState() == afterWake && story.stage().collected == 3 && !awake.storyAsleep
                        && awake.x == NpcSystem.ARTEM_STAND_X && awake.z == NpcSystem.ARTEM_STAND_Z,
                "Finished or skipped wake scene must leave Artem standing and count him as 3/4");
        story.restoreState(0x40002008);
        require(story.stage() == BirthdayScenario.Stage.ARTEM_WAKING, "Legacy queued wake must still play");
        take(story, "artem_wakes");
        story.completeClip("artem_wakes");
        require(story.stage() == BirthdayScenario.Stage.GRISHA_CALL, "Legacy queued wake lost the phone objective");
        story.restoreState(BirthdayScenario.Stage.GRISHA_CALL.saveCode);
        require("artem_wakes".equals(story.restorableClip("artem_wakes"))
                        && story.stage() == BirthdayScenario.Stage.ARTEM_WAKING,
                "Legacy active wake must resume before the phone objective");
        story.restoreState(afterWake);
        Runner calling = new Runner(world);
        calling.grounded = false;
        require(!story.stage().hasMarker() && "Позвонить Грише".equals(story.action(calling, true))
                        && story.interact(calling, true), "The call must work away from the clinic while Denis moves");
        take(story, "grisha_call");
        reach(world, runner, story, BirthdayScenario.Stage.GRISHA_WAIT);
        take(story, "grisha_wait");
        reach(world, runner, story, BirthdayScenario.Stage.GRISHA_HALL);
        take(story, "grisha_hall");
        require(story.stage() == BirthdayScenario.Stage.GRISHA_HALL && story.finishHall(),
                "The encounter, not the spoken line, opens the next objective");
        require(story.stage().objective.equals("Найди Владоса у Плазы и попроси помощи") && story.subtitle() == null,
                "The courtyard objective revealed the idea or repeated the in-hall dialogue");
        story.restoreState(story.saveState());
        require(story.stage() == BirthdayScenario.Stage.VLAD_AGAIN && story.pollClip() == null,
                "An older save on the way to Vlad replayed the hallway");
        reach(world, runner, story, BirthdayScenario.Stage.VLAD_AGAIN);
        take(story, "vlad_again");
        reach(world, runner, story, BirthdayScenario.Stage.GRISHA_BALCONY);
        take(story, "grisha_balcony");
        require(story.stage().collected == 4, "The balcony scene did not count Grisha");
        reach(world, runner, story, BirthdayScenario.Stage.DENIS_ROUTE);
        reach(world, runner, story, BirthdayScenario.Stage.CANAL_SNAKE);
        story.restoreState(story.saveState());
        take(story, "canal_lift");
        require(story.pollClip() == null, "Collecting the bucket was skipped");
        reach(world, runner, story, BirthdayScenario.Stage.CANAL_BUCKET);
        story.restoreState(story.saveState());
        take(story, "canal_bucket");
        require(story.pollClip() == null, "Using the bucket was skipped");
        require(!story.approach(runner, true), "Approaching with the bucket must not pour it");
        reach(world, runner, story, BirthdayScenario.Stage.CANAL_DOUSE);
        take(story, "canal_snake");
        require(story.stage().saveCode == 28 && story.stage().hasPocketSeryoga()
                        && story.action(runner, true) == null,
                "The pour is a single gameplay action with Seryoga still in the pocket");
        story.restoreState(story.saveState());
        story.completeClip("canal_snake");
        require(story.stage() == BirthdayScenario.Stage.DENIS_HOME,
                "The home objective follows the completed pour, including after loading the action");
        require(story.checklist().contains("Собрано: 4/4"), "Checklist dropped a friend");
    }

    private static void checkEarlyClinic(World world, NpcSystem cast, BirthdayScenario story) {
        Runner runner = new Runner(world);
        BirthdayScenario.Stage clinic = BirthdayScenario.Stage.CLINIC_BENCH;
        stand(world, runner, clinic.x, clinic.z);
        for (BirthdayScenario.Stage stage : BirthdayScenario.Stage.values()) {
            if (stage.collected >= 3) continue;
            story.restoreState(stage.saveCode);
            story.update(DT, runner, true);
            NpcSystem.Actor artem = findStoryActor(cast, NpcSystem.ARTEM_APPEARANCE);
            require(artem.storyAsleep && Math.hypot(artem.x - NpcSystem.ARTEM_SLEEP_X,
                    artem.z - NpcSystem.ARTEM_SLEEP_Z) < .015,
                    "An early visit must find Artem sleeping on the bench: " + stage);
        }
    }

    private static void checkQueuedCanal(World world, Runner runner, BirthdayScenario story) {
        story.restoreState(0x4404000d); // 0.7.0 at the canal, with the balcony video still queued.
        reach(world, runner, story, BirthdayScenario.Stage.DENIS_ROUTE);
        reach(world, runner, story, BirthdayScenario.Stage.CANAL_SNAKE);
        reach(world, runner, story, BirthdayScenario.Stage.CANAL_BUCKET);
        reach(world, runner, story, BirthdayScenario.Stage.CANAL_DOUSE);
        require(story.saveState() == 0x5c0c001c, "Canal clips or the arrival flag use the wrong save bits");
        story.restoreState(story.saveState());
        take(story, "grisha_balcony");
        take(story, "canal_lift");
        take(story, "canal_bucket");
        take(story, "canal_snake");
        story.completeClip("canal_snake");
        require(story.pollClip() == null, "Canal clips were duplicated after load");
    }

    private static void checkDenisEntrance(World world, BirthdayScenario story) throws Exception {
        BirthdayScenario.Stage home = BirthdayScenario.Stage.DENIS_HOME;
        require(home.marker.equals("Адмирала Трибуца, 10 · Подъезд 6")
                        && Math.hypot(home.x - 344.537235f, home.z - 166.78077f) < .01f,
                "Denis's marker did not land on the mapped entrance 6");
        require(world.solidAt(345.25f, home.z, .1f, 1.2f), "The baked east wing must wall off the apartment");
        Runner approach = new Runner(world);
        stand(world, approach, 337f, 166.806f);
        RideSystem rides = new RideSystem(world);
        WaterSystem water = new WaterSystem(world, world.waterData, rides::overlapsVehicles);
        for (int tick = 0; approach.x < 342.90f && tick < 360; tick++) {
            float x = approach.x, z = approach.z;
            require(!water.step(approach, .60f, -.002f, DT), "Courtyard approach entered water");
            approach.step(.60f, -.002f, DT);
            rides.guardWalker(approach, x, z);
        }
        story.restoreState(0x44000010);
        require(story.saveState() == 0x44000010 && approach.x >= 342.90f
                        && approach.grounded && Math.abs(approach.y) < .05f
                        && home.action.equals(story.action(approach, true)),
                "The original home save cannot open the party from the new courtyard");
    }

    private static void checkEnding(World world, Runner runner, BirthdayScenario story, boolean director) {
        story.setDirectorEnding(director);
        reach(world, runner, story, BirthdayScenario.Stage.DENIS_HOME);
        int saved = story.saveState();
        require((saved & 0x20000000) != 0, "The door film changed the save layout");
        story.restoreState(saved);
        BirthdayScenario.Stage party = director ? BirthdayScenario.Stage.PARTY_DIRECTOR : BirthdayScenario.Stage.PARTY_FIRED;
        require(story.stage() == party, "The door did not preserve the selected branch");
        take(story, "denis_door");
        story.restoreState(story.saveState()); // UI keeps the active clip separately.
        story.completeClip("denis_door");
        require(story.stage() == party, "The door ended the party before it played");
        finishEnding(story, director);
        require(story.action(runner, true) == null, "The birthday replayed after the ending");
    }

    private static void finishEnding(BirthdayScenario story, boolean director) {
        take(story, "denis_party");
        story.restoreState(story.saveState()); // UI keeps the active clip separately.
        story.completeClip("denis_party");
        story.completeClip("denis_party");
        require(story.stage() == (director ? BirthdayScenario.Stage.ENDING_DIRECTOR
                                          : BirthdayScenario.Stage.ENDING_FIRED), "Ending branch changed");
        String ending = director ? "ending_director" : "ending_fired";
        take(story, ending);
        require((story.saveAfterCutscene(ending) & 31) == BirthdayScenario.Stage.EPILOGUE.saveCode,
                "Saving during the skip hands off to the shared epilogue");
        story.completeClip(ending);
        require(story.stage().hasPocketSeryoga(), "Seryoga disappeared before the epilogue");
        for (String clip : new String[]{"epilogue", "credits", "post_credits"}) {
            take(story, clip);
            int skip = story.saveAfterCutscene(clip) & 31;
            story.completeClip(clip);
            require(story.stage().saveCode == skip, "Skipping and finishing disagree for " + clip);
            require(!story.stage().hasPocketSeryoga(), "Seryoga stayed miniature after the epilogue");
        }
        require(story.stage() == BirthdayScenario.Stage.COMPLETE && story.pollClip() == null,
                "The finale did not terminate without duplicates");
    }

    private static void reach(World world, Runner runner, BirthdayScenario story, BirthdayScenario.Stage expected) {
        require(story.stage() == expected && expected.hasMarker(), "Missing objective " + expected);
        runner.x = expected.x;
        runner.z = expected.z;
        runner.y = world.floorNear(expected.x, expected.z, expected.y);
        require(world.walkable(runner.x, runner.z, runner.y) && Math.abs(runner.y - expected.y) < .2f,
                "Marker has no supporting ground: " + expected);
        story.update(DT, runner, true);
        require(story.action(runner, false) == null, "Marker usable from a vehicle: " + expected);
        runner.grounded = false;
        require(!story.interact(runner, true), "Airborne interaction: " + expected);
        runner.grounded = true;
        runner.y += 3f;
        require(!story.interact(runner, true), "Interaction through another floor: " + expected);
        runner.y -= 3f;
        require(java.util.Objects.equals(story.action(runner, true), expected.action), "Blocked action: " + expected);
        if (expected == BirthdayScenario.Stage.CANAL_SNAKE || expected == BirthdayScenario.Stage.DENIS_ROUTE) {
            runner.x += 8f;
            require(!story.approach(runner, true), "Approach triggered from too far away: " + expected);
            runner.x -= 8f;
            require(!story.approach(runner, false) && story.approach(runner, true) && !story.approach(runner, true),
                    "The approach should start exactly once when grounded: " + expected);
        } else {
            require(story.interact(runner, true), "Blocked action: " + expected);
        }
    }

    private static void take(BirthdayScenario story, String expected) {
        String actual = story.pollClip();
        require(expected.equals(actual), "Film order expected " + expected + ", got " + actual);
    }
}
