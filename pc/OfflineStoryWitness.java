package ru.pearl.walk;

import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import org.json.JSONArray;
import org.json.JSONObject;

/** Reads the production story through the same World, Runner and NPC code as Android. */
public final class OfflineStoryWitness {
    private static final float DT = 1f / 60f;
    private final World world;
    private final RideSystem rides;
    private final NpcSystem.Environment ground;
    private final Field dialogue = field(BirthdayScenario.class, "dialogue");
    private final Field finishesWith = field(BirthdayScenario.Stage.class, "finishesWith");
    private final Class<?> clipType = finishesWith.getType();
    private final Field clipId = field(clipType, "id");
    private final Method queueClip = method(BirthdayScenario.class, "queue", clipType);
    private final Method speaker = method(BirthdayScenario.class, "speaker");

    private OfflineStoryWitness() throws Exception {
        world = new World(new android.content.Context());
        rides = new RideSystem(world);
        ground = new NpcSystem.Environment() {
            @Override public float floor(float x, float z) { return world.floorNear(x, z, 0f); }
            @Override public boolean canOccupy(float x, float z, float radius, float y) {
                return world.walkable(x, z, y) && !world.solidAt(x, z, radius, y + .4f)
                        && !rides.overlapsParked(x, z, radius);
            }
            @Override public boolean lineClear(float x, float y, float z, float tx, float ty, float tz) {
                int count = Math.max(1, (int) Math.ceil(Math.hypot(tx - x, tz - z) / .15));
                for (int i = 1; i <= count; i++) {
                    float t = (float) i / count;
                    if (world.solidAt(x + (tx - x) * t, z + (tz - z) * t, .08f, y + (ty - y) * t))
                        return false;
                }
                return true;
            }
        };
    }

    public static void main(String[] args) throws Exception {
        System.out.println(new OfflineStoryWitness().extract());
    }

    private JSONObject extract() throws Exception {
        JSONArray stages = new JSONArray();
        for (BirthdayScenario.Stage stage : BirthdayScenario.Stage.values()) stages.put(stage(stage));
        float talkRange = floatField(BirthdayScenario.class, "TALK_RANGE");
        float levelRange = floatField(BirthdayScenario.class, "LEVEL_RANGE");
        JSONObject save = saveContract();
        return object(
                "spawn", point(world.spawnX, world.floorNear(world.spawnX, world.spawnZ, 0), world.spawnZ)
                        .put("yaw", world.spawnYaw),
                "stages", stages,
                "friends", new JSONArray((String[]) field(BirthdayScenario.class, "FRIENDS").get(null)),
                "arrival", arrival(),
                "clips", save.remove("clips"),
                "sceneHandoffs", grishaHandoff(),
                "save", save,
                "cast", cast(talkRange, levelRange),
                "territories", territories(),
                "collisionRules", object("radius", floatField(World.class, "WALK_RADIUS"),
                        "step", floatField(World.class, "STEP_UP"),
                        "skin", floatField(World.class, "CONTACT_SKIN"), "cell", World.CELL,
                        "standingHeight", Runner.STANDING_HEIGHT,
                        "deckThickness", floatField(IndoorSupport.class, "THICKNESS"),
                        "edgeSkin", floatField(IndoorSupport.class, "EDGE_SKIN")),
                "collisionSamples", collisionSamples(),
                "witness", object("director", runStory(true), "fired", runStory(false)));
    }

    private JSONObject stage(BirthdayScenario.Stage stage) throws Exception {
        JSONObject result = object("id", stage.name().toLowerCase(Locale.ROOT), "javaName", stage.name(),
                "code", stage.saveCode, "collected", stage.collected, "progress", stage.progress,
                "pocketSeryoga", stage.hasPocketSeryoga(), "pocketDestination", stage.hasPocketDestination(),
                "grishaCompanion", stage.hasGrishaCompanion(),
                "objective", stage.objective, "marker", stage.marker, "action", stage.action,
                "position", null, "approach", null, "trigger", null, "edges", new JSONArray(), "completion", null);
        if (stage == BirthdayScenario.Stage.MARK_NOTE) {
            BirthdayScenario story = fresh(stage.saveCode);
            require(story.readSeryogaNote(), "Mark's note did not open the KB objective");
            result.put("note", object("title", "Записка от Серёги", "text", BirthdayScenario.SERYOGA_NOTE,
                    "to", story.stage().saveCode));
        } else if (stage.phoneAction()) {
            result.put("trigger", object("kind", "anywhere", "grounded", false));
            result.put("edges", new JSONArray().put(edge(stage, true).put("when", "always")));
        } else if (stage.hasMarker()) {
            BirthdayScenario inactive = fresh(stage.saveCode);
            Runner runner = new Runner(world);
            if (stage.chasingMark()) {
                placeAtMarker(runner, stage);
                inactive.update(0f, runner, true);
                float[][] route = MarkEncounter.ROUTES[stage.chaseLeg()];
                JSONArray path = new JSONArray();
                for (float[] step : route) path.put(point(step[0], world.floor(step[0], step[1]), step[1]));
                result.put("chase", path);
            } else stand(inactive, runner, stage, false);
            NpcSystem.Actor actor = (NpcSystem.Actor) speaker.invoke(inactive);
            require(!stage.chasingMark() || actor != null, "Mark did not spawn for " + stage);
            JSONObject a = edge(stage, true), b = edge(stage, false);
            JSONArray edges = new JSONArray();
            if (a.similar(b)) edges.put(a.put("when", "always"));
            else edges.put(a.put("when", "director")).put(b.put("when", "fired"));
            result.put("position", point(stage.x, runner.y, stage.z));
            result.put("approach", approach(inactive, runner, stage.x, stage.y, stage.z,
                    stage.action != null && !stage.chasingMark()));
            result.put("trigger", object("kind", actor == null ? "marker" : "actor",
                    "appearance", actor == null ? null : actor.appearance, "grounded", true,
                    "autoApproach", inactive.approach(runner, true),
                    "radius", stage.chasingMark() ? floatField(MarkEncounter.class, "CATCH_DISTANCE")
                            : stage == BirthdayScenario.Stage.CANAL_DOUSE ? BirthdayScenario.CANAL_POUR_REACH
                            : floatField(BirthdayScenario.class, "TALK_RANGE"),
                    "levelTolerance", floatField(BirthdayScenario.class, "LEVEL_RANGE")));
            result.put("edges", edges);
        } else {
            Object closingClip = finishesWith.get(stage);
            if (closingClip != null) {
                String id = (String) clipId.get(closingClip);
                BirthdayScenario story = fresh(stage.saveCode);
                story.completeClip(id);
                require(story.stage() != stage, "Clip did not finish " + stage);
                result.put("completion", object("clip", id, "to", story.stage().saveCode));
            }
        }
        return result;
    }

    private JSONObject edge(BirthdayScenario.Stage from, boolean director) throws Exception {
        BirthdayScenario story = fresh(from.saveCode);
        Runner runner = new Runner(world);
        if (!from.phoneAction()) stand(story, runner, from, true);
        story.setDirectorEnding(director);
        require(story.interact(runner, true), "Blocked story action " + from);
        List<String> first = takeAll(story);
        // The portable story preview completes the corridor encounter through its stage action.
        if (from == BirthdayScenario.Stage.GRISHA_HALL) require(story.finishHall(), "Blocked hall completion");
        require(story.stage() != from, "Unchanged story stage " + from);
        String[] lines = (String[]) dialogue.get(story);
        int after = story.saveState();
        story.restoreState(after);
        require(story.pollClip() == null, "Claimed clips replayed in " + from);
        return object("to", story.stage().saveCode, "dialogue", lines == null ? new JSONArray() : new JSONArray(lines),
                "clips", new JSONArray(first));
    }

    private JSONObject saveContract() throws Exception {
        int format = intField(BirthdayScenario.class, "SAVE_FORMAT");
        int stageMask = intField(BirthdayScenario.class, "STAGE_MASK");
        int arrival = intField(BirthdayScenario.class, "ARRIVAL_SEEN");
        JSONArray clips = new JSONArray();
        Object[] entries = clipType.getEnumConstants();
        List<String> order = new ArrayList<>();
        int used = 0;
        for (Object clip : entries) {
            String id = (String) clipId.get(clip);
            int stage = browserLiveStage(id);
            int legacyStage = browserLegacyLiveStage(id);
            BirthdayScenario story = fresh(Math.max(0, stage));
            queueClip.invoke(story, clip);
            int saved = story.saveState();
            int bit = saved & ~(format | stageMask | arrival);
            require(Integer.bitCount(bit) == 1 && (bit & used) == 0, "Overlapping serialized film bits " + id);
            used |= bit;
            story.restoreState(saved);
            String expected = "grisha_hall".equals(id) ? null : id;
            require(java.util.Objects.equals(expected, story.pollClip()) && story.pollClip() == null,
                    "Bad film round trip " + id);
            clips.put(timeline(id).put("id", id).put("bit", bit)
                    .put("stage", stage < 0 ? JSONObject.NULL : stage)
                    .put("legacyStage", legacyStage < 0 ? JSONObject.NULL : legacyStage));
            order.add(id);
        }
        for (int context : new int[]{0, BirthdayScenario.Stage.MARK_CHASE.saveCode,
                BirthdayScenario.Stage.MARK_TAME.saveCode, BirthdayScenario.Stage.SERYOGA_REVEAL.saveCode,
                BirthdayScenario.Stage.POCKET_ROUTE.saveCode, BirthdayScenario.Stage.ARTEM_WAKING.saveCode,
                BirthdayScenario.Stage.GRISHA_CALL.saveCode, BirthdayScenario.Stage.DENIS_ROUTE.saveCode,
                BirthdayScenario.Stage.CANAL_SNAKE.saveCode}) {
            BirthdayScenario queued = fresh(context);
            List<String> expected = new ArrayList<>();
            for (Object clip : entries) {
                String id = (String) clipId.get(clip);
                int stage = browserLiveStage(id);
                if (stage >= 0 && stage != context && browserLegacyLiveStage(id) != context) continue;
                queueClip.invoke(queued, clip);
                if (!"grisha_hall".equals(id)) expected.add(id);
            }
            queued.restoreState(queued.saveState());
            require(takeAll(queued).equals(expected), "Restored film priority changed at " + context);
        }
        JSONArray raw = new JSONArray();
        for (int state = 0; state <= 3; state++) {
            BirthdayScenario story = fresh(state);
            require(story.saveState() == state && story.stage().saveCode == state && story.pollClip() == null,
                    "Lost legacy save " + state);
            raw.put(state);
        }
        BirthdayScenario legacyPark = fresh(format | (1 << 8) | BirthdayScenario.Stage.MARK_CHASE.saveCode);
        require(legacyPark.stage() == BirthdayScenario.Stage.MARK_CHASE && legacyPark.pollClip() == null
                && legacyPark.restorableClip("park_nastya") == null && legacyPark.restorableClip("mark_bond") == null,
                "Old Nastya media must not hijack the first chase");
        BirthdayScenario legacySeryoga = fresh(format | (1 << 9) | BirthdayScenario.Stage.POCKET_ROUTE.saveCode);
        require(legacySeryoga.stage() == BirthdayScenario.Stage.POCKET_ROUTE
                && "seryoga_ashtray".equals(legacySeryoga.restorableClip("seryoga_ashtray"))
                && "seryoga_ashtray".equals(legacySeryoga.pollClip()), "Lost old pending Seryoga reveal");
        legacySeryoga.completeClip("seryoga_ashtray");
        require(legacySeryoga.stage() == BirthdayScenario.Stage.POCKET_ROUTE && legacySeryoga.pollClip() == null,
                "Completing the old Seryoga reveal must preserve the next objective");
        return object("format", format, "stageMask", stageMask, "arrivalBit", arrival,
                "clipMask", used, "acceptedMask", format | stageMask | arrival | used,
                "queueOrder", new JSONArray(order), "legacyRawCodes", raw, "clips", clips);
    }

    private static int browserLiveStage(String id) {
        // These scenes carry an explicit save stage. Other IDs retain their previous queue contract.
        return switch (id) {
            case "park_mark" -> BirthdayScenario.Stage.MARK_CHASE.saveCode;
            case "mark_bond" -> BirthdayScenario.Stage.MARK_TAME.saveCode;
            case "seryoga_ashtray" -> BirthdayScenario.Stage.SERYOGA_REVEAL.saveCode;
            case "artem_wakes" -> BirthdayScenario.Stage.ARTEM_WAKING.saveCode;
            case "grisha_balcony" -> BirthdayScenario.Stage.DENIS_ROUTE.saveCode;
            default -> -1;
        };
    }

    private static int browserLegacyLiveStage(String id) {
        return switch (id) {
            case "seryoga_ashtray" -> BirthdayScenario.Stage.POCKET_ROUTE.saveCode;
            case "artem_wakes" -> BirthdayScenario.Stage.GRISHA_CALL.saveCode;
            case "grisha_balcony" -> BirthdayScenario.Stage.CANAL_SNAKE.saveCode;
            default -> -1;
        };
    }

    private static JSONObject timeline(String id) {
        LiveCutscene.Shot shot = LiveCutscene.Shot.forClip(id);
        require(shot != null && Float.isFinite(shot.duration) && shot.duration > 0f, "Missing live scene " + id);
        JSONArray cues = new JSONArray();
        for (LiveCutscene.Cue cue : shot.cues) {
            require(cue.start >= 0f && cue.end > cue.start && cue.end <= shot.duration, "Invalid cue in " + id);
            cues.put(object("start", cue.start, "end", cue.end,
                    "speaker", cue.speaker.name().toLowerCase(Locale.ROOT), "caption", cue.caption));
        }
        return object("duration", shot.duration, "cues", cues, "gameplay", new LiveCutscene(shot, 0).inGameplay());
    }

    private JSONObject arrival() {
        BirthdayScenario story = fresh(0);
        story.queueArrival();
        story.queueArrival();
        int queuedSave = story.saveState();
        story.restoreState(queuedSave);
        List<String> clips = takeAll(story);
        require(clips.size() == 1, "Arrival requested more or less than once");
        int playedSave = story.saveState();
        story.restoreState(playedSave);
        story.queueArrival();
        require(story.pollClip() == null, "Arrival replayed after save");
        return object("stage", story.stage().saveCode, "clips", new JSONArray(clips),
                "queuedSave", queuedSave, "claimedSave", playedSave);
    }

    private JSONObject grishaHandoff() {
        BirthdayScenario.Stage balcony = BirthdayScenario.Stage.GRISHA_BALCONY;
        NpcSystem cast = new NpcSystem(ground);
        BirthdayScenario story = new BirthdayScenario(cast);
        story.restoreState(balcony.saveCode);
        Runner denis = new Runner(world);
        stand(story, denis, balcony, true);
        require(story.interact(denis, true), "No handoff from the balcony approach");
        String clip = story.pollClip();
        require("grisha_balcony".equals(clip), "The balcony action did not queue its scene");
        story.completeClip(clip);
        story.update(0f, denis, true);

        JSONArray actors = new JSONArray();
        for (int slot = 0; slot < NpcSystem.CAPACITY; slot++) {
            NpcSystem.Actor actor = cast.actorAt(slot);
            if (actor != null && actor.appearance == NpcSystem.GRISHA_APPEARANCE) {
                actors.put(point(actor.x, actor.y, actor.z).put("id", "grisha")
                        .put("appearance", actor.appearance).put("yaw", actor.heading));
            }
        }
        require(actors.length() == 1, "Grisha must appear on the ground after the balcony clip");

        float yaw = BirthdayScenario.GRISHA_VIEW_YAW;
        float pitch = BirthdayScenario.GRISHA_VIEW_PITCH;
        float distance = BirthdayScenario.GRISHA_VIEW_DISTANCE;
        // Scene's stationary outdoor camera starts 1.10 m above the player's feet.
        float targetY = denis.y + 1.10f;
        float horizontal = (float) Math.cos(pitch);
        float backX = -(float) Math.sin(yaw) * horizontal;
        float backZ = (float) Math.cos(yaw) * horizontal;
        JSONArray target = new JSONArray(List.of(denis.x, targetY, denis.z));
        JSONArray eye = new JSONArray(List.of(denis.x + backX * distance,
                targetY + (float) Math.sin(pitch) * distance, denis.z + backZ * distance));
        return object(clip, object("stage", story.stage().saveCode, "actors", actors,
                "player", point(denis.x, denis.y, denis.z).put("yaw", BirthdayScenario.DENIS_LANDING_HEADING),
                "hour", BirthdayScenario.GRISHA_VIEW_HOUR,
                "view", object("eye", eye, "target", target, "yaw", yaw, "pitch", pitch, "distance", distance,
                        "fov", 56, "near", .075, "far", 350)));
    }

    private JSONObject cast(float talkRange, float levelRange) throws Exception {
        float standX = NpcSystem.ARTEM_STAND_X, standZ = NpcSystem.ARTEM_STAND_Z;
        BirthdayStageData wake = BirthdayStageData.read(
                new android.content.Context().getAssets().open("story/artem_wakes.bin"));
        BirthdayStageData.Npc sleeping = artemIn(wake.sample(0f));
        float[] pose = sleeping.pose, extra = sleeping.extra;
        JSONObject asleep = point(pose[0], pose[1], pose[2]).put("pose", new JSONArray(pose))
                .put("palette", new JSONArray(sleeping.palette)).put("spread", extra[0])
                .put("lookPitch", extra[1]).put("roll", extra[2]).put("scale", extra[3]).put("headLift", extra[4]);
        JSONArray wakePoses = new JSONArray();
        for (int frame = 0; frame < wake.frameCount; ++frame) {
            BirthdayStageData.Npc poseSample = artemIn(wake.sample(frame / (float) wake.hz));
            wakePoses.put(new JSONArray().put(new JSONArray(poseSample.pose)).put(new JSONArray(poseSample.extra)));
        }
        return object("scope", floatField(BirthdayScenario.class, "ACTOR_RANGE"),
                "markChase", object("pace", 3.65f, "paceIncrement", .20f, "latePace", 2.2f,
                        "slowFactor", .68f, "slowRange", 7f, "waitRange", 10.8f, "levelTolerance", .65f),
                "artem", object("appearance", NpcSystem.ARTEM_APPEARANCE,
                        "asleep", asleep, "wake", object("hz", wake.hz, "poses", wakePoses),
                        "awake", point(standX, world.floorNear(standX, standZ, 0f), standZ)
                                .put("yaw", NpcSystem.ARTEM_STAND_HEADING)),
                "talkRadius", talkRange, "levelTolerance", levelRange);
    }

    private static BirthdayStageData.Npc artemIn(BirthdayStageData.Frame frame) {
        for (int i = 0; i < frame.npcCount; ++i)
            if (frame.npcs[i].model == 2) return frame.npcs[i];
        throw new IllegalStateException("Artem is missing from his wake choreography");
    }

    private JSONObject territories() throws Exception {
        Class<?> state = TerritorySystem.class;
        JSONArray sites = new JSONArray(), required = new JSONArray();
        for (int i = 0; i < TerritorySystem.count(); i++) {
            TerritorySystem.Site site = TerritorySystem.site(i);
            if (site.countsForBirthday) required.put(i);
            sites.put(object("id", i, "name", site.name, "colorArgb", Integer.toUnsignedLong(site.color),
                    "position", point(site.x, world.floorNear(site.x, site.z, 0f), site.z),
                    "paint", point(site.paintX, world.floorNear(site.paintX, site.paintZ, 0f), site.paintZ),
                    "countsForBirthday", site.countsForBirthday));
        }
        float[] guardX = (float[]) field(CourierTerritories.class, "GUARD_X").get(null);
        float[] guardZ = (float[]) field(CourierTerritories.class, "GUARD_Z").get(null);
        JSONArray offsets = new JSONArray();
        for (int i = 0; i < guardX.length; i++) offsets.put(object("x", guardX[i], "z", guardZ[i]));
        return object("sites", sites, "requiredSites", required, "guardsPerSite", TerritorySystem.GUARDS,
                "guardOffsets", offsets, "activeRange", TerritorySystem.ACTIVE_RANGE,
                "interactRange", TerritorySystem.INTERACT_RANGE, "capturedName", TerritorySystem.CAPTURED_NAME,
                "capturedColorArgb", Integer.toUnsignedLong(TerritorySystem.CAPTURED_COLOR),
                "paintSeconds", floatField(state, "PAINT_SECONDS"),
                "save", object("siteMask", intField(state, "SITE_MASK"), "siteBits", intField(state, "SITE_BITS"),
                        "defeatedMask", intField(state, "DEFEATED"), "hasPaintBit", intField(state, "HAS_PAINT"),
                        "claimedBit", intField(state, "CLAIMED")));
    }

    private JSONObject runStory(boolean director) throws Exception {
        TerritorySystem territory = new TerritorySystem();
        float paintDuration = floatField(TerritorySystem.class, "PAINT_SECONDS");
        for (int i = 0; i < TerritorySystem.count(); i++) {
            if (TerritorySystem.site(i).countsForBirthday != director) continue;
            for (int guard = 0; guard < TerritorySystem.GUARDS; guard++) territory.defeat(i, guard);
            require(territory.pickUpPaint(i) && territory.paint(i, true, paintDuration), "Couldn't capture " + i);
        }
        require(territory.hasBirthdayTerritories() == director, "Birthday society fork");
        BirthdayScenario story = fresh(0);
        Runner runner = new Runner(world);
        JSONArray actions = new JSONArray(), clips = new JSONArray();
        story.queueArrival();
        playPending(story, clips);
        for (int count = 0; story.stage().hasMarker() || story.stage().phoneAction(); count++) {
            require(count < BirthdayScenario.Stage.values().length, "Cyclic birthday action route");
            BirthdayScenario.Stage from = story.stage();
            if (!from.phoneAction()) {
                stand(story, runner, from, true);
                NpcSystem.Actor chased = from.chasingMark() ? story.mark.actor() : null;
                if (chased == null) approach(story, runner, from.x, from.y, from.z, from.action != null);
                else approach(story, runner, chased.x, chased.y, chased.z, true);
                runner.grounded = false;
                require(!story.interact(runner, true), "Action while airborne " + from);
                runner.grounded = true;
            }
            require(!story.interact(runner, false), "Action from vehicle " + from);
            story.setDirectorEnding(territory.hasBirthdayTerritories());
            require(story.interact(runner, true), "Ending witness cannot use " + from);
            actions.put(from.saveCode);
            playPending(story, clips);
            if (story.hasUnreadSeryogaNote()) require(story.readSeryogaNote(), "The note did not advance to KB");
            if (from == BirthdayScenario.Stage.GRISHA_HALL) require(story.finishHall(), "Corridor objective did not clear");
        }
        require(story.stage().collected == 4 && finishesWith.get(story.stage()) == null,
                "Birthday ended before the credits were complete");
        return object("actions", actions, "clips", clips, "final", story.stage().saveCode,
                "finalSave", story.saveState(), "territorySave", territory.snapshot());
    }

    private void playPending(BirthdayScenario story, JSONArray events) {
        String clip;
        while ((clip = story.pollClip()) != null) {
            events.put(clip);
            int saved = story.saveState();
            story.restoreState(saved);
            require(story.saveState() == saved, "Saved media request changed during a round trip");
            story.completeClip(clip);
            int after = story.saveState();
            story.completeClip(clip);
            require(story.saveState() == after, "Duplicate film completion changed the stage");
        }
    }

    private JSONArray collisionSamples() {
        JSONArray points = new JSONArray();
        for (BirthdayScenario.Stage stage : BirthdayScenario.Stage.values())
            if (stage.hasMarker()) points.put(collisionSample(stage.x, stage.z));
        for (float x : new float[]{-81, -74, -62, -49, -38, -28, -18})
            for (float z : new float[]{180, 240, 328, 344, 352, 358.3f, 360.8f, 361.4f, 366, 371.75f})
                points.put(collisionSample(x, z));
        points.put(collisionSample(-53f, 518f));
        points.put(collisionSample(-48f, 440f));
        points.put(collisionSample(-48f, 450f));
        points.put(collisionSample(-72f, 465.3f));
        points.put(collisionSample(-48f, 465.3f));
        points.put(collisionSample(900f, 900f));
        return points;
    }

    private JSONObject collisionSample(float x, float z) {
        boolean indoors = world.interiorAt(x, z);
        JSONObject sample = point(x, world.floor(x, z), z).put("terrain", GroundRelief.height(x, z))
                .put("walkable", world.walkable(x, z)).put("indoors", indoors);
        if (indoors) {
            JSONArray levels = new JSONArray();
            for (float hint : new float[]{0f, 5.1f, 10.2f}) {
                float support = world.floorNear(x, z, hint);
                levels.put(object("hint", hint, "y", Float.isInfinite(support) ? null : support));
            }
            sample.put("levels", levels);
        }
        return sample;
    }

    private void placeAtMarker(Runner runner, BirthdayScenario.Stage stage) {
        runner.x = stage.x;
        runner.z = stage.z;
        runner.y = world.floorNear(stage.x, stage.z, stage.y);
        runner.vx = runner.vy = runner.vz = runner.speed = 0f;
        runner.grounded = true;
        require(Math.abs(runner.y - stage.y) < .20f && world.walkable(runner.x, runner.z, runner.y),
                "Marker is not on walkable ground " + stage);
    }

    private void stand(BirthdayScenario story, Runner runner, BirthdayScenario.Stage stage, boolean followLive) {
        placeAtMarker(runner, stage);
        boolean chase = stage.chasingMark();
        if (chase) approach(story, runner, stage.x, stage.y, stage.z, false);
        story.update(0f, runner, followLive);
        if (stage.action == null) return;
        int ticks = chase ? 3600 : 360;
        for (int i = 0; i < ticks && story.action(runner, true) == null; i++) {
            if (chase) followMark(story, runner);
            story.update(DT, runner, followLive);
        }
        require(story.action(runner, true) != null, "No reachable prompt " + stage);
    }

    private void followMark(BirthdayScenario story, Runner runner) {
        NpcSystem.Actor actor = story.mark.actor();
        if (actor == null) return;
        float oldX = runner.x, oldZ = runner.z;
        float dx = actor.x - oldX, dz = actor.z - oldZ;
        float distance = (float) Math.hypot(dx, dz);
        float strength = distance > 1.15f ? Math.min(1f, (distance - 1.15f) / .7f) / distance : 0f;
        runner.stepOnFoot(dx * strength, dz * strength, 0f, 1f, DT);
        rides.guardWalker(runner, oldX, oldZ);
    }

    private JSONObject approach(BirthdayScenario story, Runner runner, float targetX, float targetY, float targetZ,
                                boolean requireAction) {
        float[] distances = story.stage() == BirthdayScenario.Stage.CANAL_DOUSE
                ? new float[]{.45f} : new float[]{1.35f, 1.10f, 1.65f};
        for (float distance : distances) {
            for (int i = 0; i < 16; i++) {
                double angle = i * Math.PI / 8;
                float x = targetX - (float) Math.sin(angle) * distance;
                float z = targetZ + (float) Math.cos(angle) * distance;
                float y = world.floorNear(x, z, targetY);
                if (Math.abs(y - targetY) > .30f || !world.walkable(x, z, y)
                        || world.solidAt(x, z, NpcSystem.RADIUS, y + .4f)
                        || rides.overlapsParked(x, z, NpcSystem.RADIUS)) continue;
                runner.x = x;
                runner.y = y;
                runner.z = z;
                if (!requireAction || story.action(runner, true) != null) return point(x, y, z);
            }
        }
        throw new IllegalStateException("No World-checked approach within 1.7 m of " + targetX + ", " + targetZ);
    }

    private BirthdayScenario fresh(int state) {
        BirthdayScenario scenario = new BirthdayScenario(new NpcSystem(ground));
        scenario.restoreState(state);
        return scenario;
    }

    private static List<String> takeAll(BirthdayScenario story) {
        List<String> clips = new ArrayList<>();
        String clip;
        while ((clip = story.pollClip()) != null) clips.add(clip);
        return clips;
    }

    private static JSONObject point(float x, float y, float z) { return object("x", x, "y", y, "z", z); }

    private static JSONObject object(Object... entries) {
        JSONObject result = new JSONObject();
        for (int i = 0; i < entries.length; i += 2)
            result.put((String) entries[i], entries[i + 1] == null ? JSONObject.NULL : entries[i + 1]);
        return result;
    }

    private static Field field(Class<?> type, String name) {
        try {
            Field result = type.getDeclaredField(name);
            result.setAccessible(true);
            return result;
        } catch (ReflectiveOperationException error) {
            throw new IllegalStateException("Missing Java field " + type.getSimpleName() + "." + name, error);
        }
    }

    private static Method method(Class<?> type, String name, Class<?>... arguments) {
        try {
            Method result = type.getDeclaredMethod(name, arguments);
            result.setAccessible(true);
            return result;
        } catch (ReflectiveOperationException error) {
            throw new IllegalStateException("Missing Java method " + type.getSimpleName() + "." + name, error);
        }
    }

    private static int intField(Class<?> type, String name) throws Exception { return field(type, name).getInt(null); }
    private static float floatField(Class<?> type, String name) throws Exception { return field(type, name).getFloat(null); }

    private static void require(boolean condition, String message) {
        if (!condition) throw new IllegalStateException(message);
    }
}
