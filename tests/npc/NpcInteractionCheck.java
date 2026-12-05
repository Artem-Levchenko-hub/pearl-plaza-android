package ru.pearl.walk;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.atomic.AtomicReference;
import org.json.JSONArray;
import org.json.JSONObject;

/** Drives the game's dialogue and animation handoff with a manually advanced audio clock. */
final class NpcInteractionCheck {
    private static final class Floor implements NpcSystem.Environment {
        boolean wall;

        @Override public float floor(float x, float z) { return 0f; }
        @Override public boolean canOccupy(float x, float z, float radius, float y) { return true; }
        @Override public boolean lineClear(float x, float y, float z, float tx, float ty, float tz) { return !wall; }
    }

    private static void require(boolean condition, String message) {
        if (!condition) throw new AssertionError(message);
    }

    private static void settle(NpcEncounters encounters) throws InterruptedException {
        settle(encounters, 0f, 0f);
    }

    private static void settle(NpcEncounters encounters, float x, float z) throws InterruptedException {
        long until = System.nanoTime() + TimeUnit.SECONDS.toNanos(2);
        do {
            encounters.update(.05f, x, 0f, z, 0f, true, false);
            if (!encounters.awaitingReply()) return;
            Thread.sleep(5);
        } while (System.nanoTime() < until);
        throw new AssertionError("dialogue did not complete");
    }

    public static void main(String[] args) throws Exception {
        verifyActualPlayback();
        verifyEscort();
        verifyDistrictEscort();
        verifyFleeingResidentCanReply();
        verifyGuideCanPassDenis();
        verifyGuideWaitsForAPath();
        verifyGuideWaitsForDenisToReturn();
        verifyGuideStopsBesideAnOccupiedMarker();
        verifyAutonomousApproach();
        System.out.println("NPC interaction: audio timing, wall cancellation, escort waits and arrival, and online activity motion passed.");
    }

    private static String envelope(JSONObject content) {
        return new JSONObject().put("choices", new JSONArray().put(new JSONObject()
                .put("finish_reason", "stop").put("message", new JSONObject().put("content", content.toString())))).toString();
    }

    private static void verifyDistrictEscort() throws Exception {
        NpcPlaces places = NpcPlaces.read("""
                [{"id":"apteka-one","name":"Добрая аптека","category":"pharmacy",
                  "address":"улица Катерников, 18 к1","approaches":[[0,0,12,0]]},
                 {"id":"apteka-two","name":"Добрая аптека","category":"pharmacy",
                  "address":"улица Катерников, 18 к2","approaches":[[0,0,25,0]]}]
                """);
        Floor floor = new Floor();
        NpcSystem npcs = new NpcSystem(floor);
        NpcSystem.Actor guide = npcs.find(npcs.spawn(NpcSystem.Kind.HUMAN, 0f, 0f, 0f, 0));
        float playerX = 1f, playerZ = -1f;
        AtomicReference<JSONObject> sent = new AtomicReference<>();
        NpcDialogue dialogue = new NpcDialogue(() -> "test-transport", (ignored, bytes) -> {
            JSONObject request = new JSONObject(new String(bytes, StandardCharsets.UTF_8));
            JSONObject turn = new JSONObject(request.getJSONArray("messages").getJSONObject(1).getString("content"));
            sent.set(turn);
            boolean walk = turn.getBoolean("escort_ready");
            return envelope(new JSONObject().put("action", walk ? "guide" : "talk")
                    .put("line", walk ? "Провожу, идём." : "Посмотрю, что есть на карте.")
                    .put("egg", "none").put("hint", "").put("remember", "").put("gesture", "none"));
        });
        try (NpcEncounters encounters = new NpcEncounters(npcs, dialogue, floor::lineClear,
                new EasterEggProgress(), new NpcMemory(), () -> new NpcAgent.Story(""), () -> null, places)) {
            encounters.setRemoteEnabled(true, true);
            require(encounters.hearPlayer(playerX, 0f, playerZ, "Где находится Добрая аптека?"), "district question accepted");
            settle(encounters, playerX, playerZ);
            JSONObject nearest = sent.get();
            require(nearest.getJSONObject("district_place").getString("address").endsWith("18 к1")
                    && nearest.getBoolean("point_available") && !nearest.getBoolean("escort_ready"),
                    "a question supplies the nearest verified address without starting an escort");
            NpcEncounters.Speech answer = encounters.pollSpokenReply();
            require(answer != null, "the model's location reply is spoken");
            answer.reportPlayback(1f);
            encounters.update(.05f, playerX, 0f, playerZ, 0f, true, false);
            require(npcs.guidance() == null, "a location answer alone cannot make the resident walk off");

            require(encounters.hearPlayer(playerX, 0f, playerZ, "Проводи меня туда"), "a follow-up may refer to the resolved place");
            settle(encounters, playerX, playerZ);
            require(sent.get().getBoolean("escort_ready") && sent.get().isNull("available_hint"), "only the route-checked request offers guide");
            NpcEncounters.Speech agreement = encounters.pollSpokenReply();
            require(agreement != null && npcs.guidance() != null, "the checked guide route starts while the agreement is prepared");
            agreement.reportPlayback(1f);
            encounters.update(.05f, playerX, 0f, playerZ, 0f, true, false);
            require(npcs.guidance() != null && npcs.guidance().destination.z == 12f,
                    "the real guide starts toward the same branch discussed with this resident");
            boolean arrived = false;
            for (int i = 0; i < 260; i++) {
                npcs.step(.05f, playerX, 0f, guide.z - 1.3f, true);
                NpcSystem.GuideView view = npcs.guidance();
                if (view != null && view.caption.contains("у цели")) {
                    arrived = true;
                    break;
                }
            }
            require(arrived && Math.abs(guide.z - 12f) < .7f, "the resident reaches the directory approach on foot");
            require(encounters.hearPlayer(playerX, 0f, guide.z - 1.3f,
                    "Проводи в Добрую аптеку на Катерников, 18 корпус 2"), "a different branch can be requested by address");
            settle(encounters, playerX, guide.z - 1.3f);
            require(sent.get().getJSONObject("district_place").getString("address").endsWith("18 к2")
                    && sent.get().getBoolean("escort_ready"), "the exact house and corpus override the nearer branch");
        }
    }

    private static void verifyActualPlayback() throws Exception {
        Floor floor = new Floor();
        NpcSystem npcs = new NpcSystem(floor);
        NpcSystem.Actor chosen = npcs.find(npcs.spawn(NpcSystem.Kind.HUMAN, -1f, 0f, 0f, 0));
        NpcSystem.Actor other = npcs.find(npcs.spawn(NpcSystem.Kind.HUMAN, 2f, 0f, 0f, 0));
        AtomicReference<JSONObject> turn = new AtomicReference<>();
        NpcDialogue dialogue = new NpcDialogue(() -> "test-transport", (key, bytes) -> {
            try {
                JSONObject request = new JSONObject(new String(bytes, StandardCharsets.UTF_8));
                turn.set(new JSONObject(request.getJSONArray("messages").getJSONObject(1).getString("content")));
                JSONObject line = new JSONObject().put("action", "talk").put("line", "Да, понимаю.")
                        .put("egg", "none").put("hint", "").put("remember", "").put("gesture", "nod");
                return envelope(line);
            } catch (Exception invalid) {
                throw new IOException(invalid);
            }
        });
        try (NpcEncounters encounters = new NpcEncounters(npcs, dialogue, floor::lineClear)) {
            encounters.setRemoteEnabled(true, true);
            require(encounters.hearPlayer(0f, 0f, 0f, "Привет, как дела?"), "a nearby actor hears the player");
            settle(encounters);
            NpcEncounters.Speech speech = encounters.pollSpokenReply();
            require(speech != null && speech.line.equals("Да, понимаю."), "provider line goes to the chosen speaker");
            require(turn.get() != null, "the player turn reached the transport");
            verifyGestures(encounters, floor, speech, chosen, other);
        }
    }

    private static void verifyGestures(NpcEncounters encounters, Floor floor,
                                       NpcEncounters.Speech speech, NpcSystem.Actor chosen,
                                       NpcSystem.Actor other) {
        encounters.update(.05f, 0f, 0f, 0f, 0f, true, false);
        require(chosen.gesture == NpcAgent.Gesture.NONE && chosen.speechEnergy == 0f,
                "waiting for audio preparation does not start the gesture or move the mouth");
        speech.reportPlayback(.35f);
        encounters.update(.05f, 0f, 0f, 0f, 0f, true, false);
        require(chosen.gesture == NpcAgent.Gesture.NOD && chosen.speechEnergy > 0f,
                "the confirmed reply nods and speaks in its actual audible window");
        require(other.gesture == NpcAgent.Gesture.NONE && other.speechEnergy == 0f,
                "the other pedestrian keeps their own animation");
        floor.wall = true;
        encounters.update(.05f, 0f, 0f, 0f, 0f, true, false);
        require(speech.cancelled && chosen.speechEnergy == 0f && chosen.gesture == NpcAgent.Gesture.NONE,
                "occlusion interrupts the line and stops the speaker animation");
    }

    private static void verifyEscort() throws Exception {
        String phrase = "Проводи меня к Плазе";
        NpcNavigation.Destination goal = NpcNavigation.destination(phrase, null);
        require(goal != null, "the named destination has a world point");
        Floor floor = new Floor();
        NpcSystem npcs = new NpcSystem(floor);
        float startZ = goal.z - 13f;
        NpcSystem.Actor guide = npcs.find(npcs.spawn(NpcSystem.Kind.HUMAN, goal.x, startZ, 0f, 0));
        float playerX = goal.x + 1.2f, playerZ = startZ - 1.5f;
        AtomicReference<JSONObject> sent = new AtomicReference<>();
        NpcDialogue dialogue = new NpcDialogue(() -> "test-transport", (key, bytes) -> {
            JSONObject request = new JSONObject(new String(bytes, StandardCharsets.UTF_8));
            JSONObject turn = new JSONObject(request.getJSONArray("messages").getJSONObject(1).getString("content"));
            sent.set(turn);
            boolean headingOut = turn.getBoolean("escort_ready");
            return envelope(new JSONObject().put("action", headingOut ? "guide" : "talk")
                    .put("line", headingOut ? "Пойдём, я покажу." : "Гриша тебе не расписание. Спроси у него.")
                    .put("egg", "none").put("hint", "").put("remember", "").put("gesture", "none"));
        });
        try (NpcEncounters encounters = new NpcEncounters(npcs, dialogue, floor::lineClear)) {
            encounters.setRemoteEnabled(true, true);
            require(encounters.hearPlayer(playerX, 0f, playerZ, phrase), "request accepted for the nearby guide");
            settle(encounters, playerX, playerZ);
            require(sent.get().getBoolean("escort_ready"), "a walkable route is offered to the provider");
            NpcEncounters.Speech speech = encounters.pollSpokenReply();
            require(speech != null && npcs.guidance() != null, "a ready guide can start before hearing the acknowledgement");
            speech.reportPlayback(1f);
            encounters.update(.05f, playerX, 0f, playerZ, 0f, true, false);
            require(npcs.guidance() != null && npcs.guidance().destination.label.equals(goal.label),
                    "the acknowledgement and movement use the same checked destination");
            for (int i = 0; i < 120; i++) npcs.step(.05f, playerX, 0f, playerZ, true);
            require(npcs.guidance() != null && npcs.guidance().caption.contains("ждёт")
                            && guide.z > startZ + 1f && guide.z < startZ + 3.4f,
                    "the guide walks visibly and waits before leaving Denis behind");
            require(encounters.hearPlayer(playerX, 0f, guide.z - 1.4f, "Стой, а где Гриша?"),
                    "a casual interruption is a question while walking");
            settle(encounters, playerX, guide.z - 1.4f);
            NpcEncounters.Speech answer = encounters.pollSpokenReply();
            require(answer != null && answer.line.contains("Гриша тебе не расписание")
                    && sent.get().getString("committed_destination").equals(goal.label)
                    && npcs.guidance().destination.label.equals(goal.label),
                    "the provider's reply and the committed guide route coexist");
            answer.reportPlayback(1f);
            encounters.update(.05f, playerX, 0f, guide.z - 1.4f, 0f, true, false);
            boolean arrived = false;
            for (int i = 0; i < 320; i++) {
                npcs.step(.05f, playerX, 0f, guide.z - 1.4f, true);
                if (npcs.guidance() != null && npcs.guidance().caption.contains("у цели")) {
                    arrived = Math.hypot(guide.x - goal.x, guide.z - goal.z) <= .18f;
                    break;
                }
            }
            require(arrived, "the guide reaches the real destination rather than stopping at a random waypoint");
        }
    }

    private static void verifyAutonomousApproach() throws Exception {
        Floor floor = new Floor();
        NpcSystem npcs = new NpcSystem(floor);
        int actorId = npcs.spawn(NpcSystem.Kind.HUMAN, 3.9f, 0f, 0f, 0);
        NpcSystem.Actor actor = npcs.find(actorId);
        try (NpcDialogue dialogue = new NpcDialogue(() -> "test-transport", (key, bytes) ->
                envelope(new JSONObject().put("decisions", new JSONArray().put(new JSONObject()
                        .put("id", actorId).put("action", "approach").put("line", "")))))) {
            dialogue.setEnabled(true);
            NpcAutonomy autonomy = new NpcAutonomy(npcs, dialogue);
            for (int i = 0; i < 100; i++) {
                autonomy.update(.05f, 0f, 0f, 0f, true, 560, null,
                        (speaker, line) -> { throw new AssertionError("movement does not invent speech"); });
                if (npcs.currentActivity(actor).equals("подходит ближе к Денису")) break;
                if (i >= 40) Thread.sleep(5);
            }
            require(npcs.currentActivity(actor).equals("подходит ближе к Денису"),
                    "a DeepSeek activity decision changes the resident's behavior");
            for (int i = 0; i < 48; i++) npcs.step(.05f, 0f, 0f, 0f, true);
            require(actor.x < 2.7f && actor.x >= 1.69f, "approach respects the character's personal distance");
        }
    }

    private static void verifyGuideCanPassDenis() {
        Floor floor = new Floor();
        NpcSystem npcs = new NpcSystem(floor);
        NpcSystem.Actor actor = npcs.find(npcs.spawn(NpcSystem.Kind.HUMAN, 0f, 0f, 0f, 0));
        NpcNavigation.Destination end = new NpcNavigation.Destination("Аллея", 0f, 0f, 3.6f);
        float[] route = npcs.routeForGuide(actor, end);
        require(npcs.startGuide(actor, end, route, 0f, 1.15f), "an already planned route can start with Denis in front");
        for (int i = 0; i < 160 && actor.z < 1.85f; i++) {
            npcs.step(.05f, 0f, 0f, 1.15f, true);
            require(Math.hypot(actor.x, actor.z - 1.15f) >= .603f, "the guide keeps body clearance while passing");
        }
        require(actor.z >= 1.85f && npcs.guidance() != null, "the guide takes a clear side step and passes Denis");
        boolean reached = false;
        for (int i = 0; i < 90 && npcs.guidance() != null; i++) {
            npcs.step(.05f, 0f, 0f, 3.6f, true);
            if (npcs.guidance() != null && npcs.guidance().caption.contains("у цели")) reached = true;
        }
        require(reached, "the guide can finish beside Denis when he reaches the same point first");
    }

    private static void verifyGuideWaitsForAPath() {
        NpcSystem.Environment narrow = new NpcSystem.Environment() {
            @Override public float floor(float x, float z) { return 0f; }
            @Override public boolean canOccupy(float x, float z, float radius, float y) { return Math.abs(x) + radius < .67f; }
            @Override public boolean lineClear(float x, float y, float z, float tx, float ty, float tz) { return true; }
        };
        NpcSystem npcs = new NpcSystem(narrow);
        NpcSystem.Actor guide = npcs.find(npcs.spawn(NpcSystem.Kind.HUMAN, 0f, 0f, 0f, 0));
        NpcNavigation.Destination end = new NpcNavigation.Destination("Двор", 0f, 0f, 8f);
        require(npcs.startGuide(guide, end, npcs.routeForGuide(guide, end), 0f, -1.4f), "The clear corridor accepts the escort");
        for (int i = 0; i < 20; i++) npcs.step(.05f, 0f, 0f, guide.z - 1.4f, true);
        int crossing = npcs.spawn(NpcSystem.Kind.STORY, 0f, 4f, 0f, 0);
        require(crossing >= 0, "Place a bystander in the corridor after the escort starts");
        for (int i = 0; i < 160; i++) {
            npcs.step(.05f, 0f, 0f, guide.z - 1.4f, true);
            require(guide.z <= 3.405f, "The guide keeps clearance from the bystander");
        }
        require(npcs.guideListener() == guide && npcs.guidance().caption.contains("ждёт свободного прохода"),
                "A guide waits when a temporary blockage lasts beyond the old cancellation time");
        npcs.removeStoryActor(crossing);
        for (int i = 0; i < 120 && !npcs.guidance().caption.contains("у цели"); i++) {
            npcs.step(.05f, 0f, 0f, guide.z - 1.4f, true);
        }
        require(npcs.guidance().caption.contains("у цели") && guide.z >= 7.82f,
                "The guide continues to the same destination when the corridor clears");
    }

    private static void verifyGuideWaitsForDenisToReturn() {
        NpcSystem npcs = new NpcSystem(new Floor());
        NpcSystem.Actor guide = npcs.find(npcs.spawn(NpcSystem.Kind.HUMAN, 0f, 0f, 0f, 0));
        NpcNavigation.Destination end = new NpcNavigation.Destination("Аллея", 0f, 0f, 8f);
        require(npcs.startGuide(guide, end, npcs.routeForGuide(guide, end), 0f, -1.4f), "The nearby guide starts walking");
        for (int i = 0; i < 20; i++) npcs.step(.05f, 0f, 0f, guide.z - 1.4f, true);
        float waitedAt = guide.z;
        for (int i = 0; i < 170; i++) npcs.step(.05f, 0f, 0f, -17f, true);
        require(npcs.guideListener() == guide && npcs.guidance().caption.contains("ждёт тебя") && guide.z == waitedAt,
                "A guide waits in place when Denis takes a longer detour");
        for (int i = 0; i < 150 && !npcs.guidance().caption.contains("у цели"); i++) {
            npcs.step(.05f, 0f, 0f, guide.z - 1.4f, true);
        }
        require(npcs.guidance().caption.contains("у цели") && guide.z >= 7.82f,
                "The original escort resumes when Denis catches up");
    }

    private static void verifyGuideStopsBesideAnOccupiedMarker() {
        Floor floor = new Floor();
        NpcSystem npcs = new NpcSystem(floor);
        NpcSystem.Actor escort = npcs.find(npcs.spawn(NpcSystem.Kind.HUMAN, 0f, 0f, 0f, 0));
        NpcSystem.Actor vlad = npcs.find(npcs.spawn(NpcSystem.Kind.STORY, 4f, 0f, 0f, 0));
        require(escort != null && vlad != null, "place both characters on the same walkable path");
        NpcNavigation.Destination marker = new NpcNavigation.Destination("Влад", vlad.x, vlad.y, vlad.z);
        float[] route = npcs.routeForGuide(escort, marker);
        require(npcs.startGuide(escort, marker, route, -1.15f, 0f),
                "a guide can start even when the destination marker is occupied by the story actor");
        for (int i = 0; i < 200 && (npcs.guidance() == null || !npcs.guidance().caption.contains("у цели")); i++) {
            npcs.step(.05f, escort.x - 1.15f, 0f, escort.z, true);
        }
        float separation = (float)Math.hypot(vlad.x - escort.x, vlad.z - escort.z);
        require(npcs.guidance() != null && npcs.guidance().caption.contains("у цели")
                        && separation >= .60f && separation <= 1.35f,
                "the guide stops within talking distance of Vlad");
        require(npcs.guidance().destination.x == vlad.x, "the map keeps Vlad's actual location");
    }

    private static void verifyFleeingResidentCanReply() throws Exception {
        Floor floor = new Floor();
        NpcSystem npcs = new NpcSystem(floor);
        NpcSystem.Actor actor = npcs.find(npcs.spawn(NpcSystem.Kind.HUMAN, 3.2f, 0f, 0f, 0));
        CountDownLatch response = new CountDownLatch(1);
        NpcDialogue dialogue = new NpcDialogue(() -> "test-transport", (key, bytes) -> {
            try {
                if (!response.await(2, TimeUnit.SECONDS)) throw new IOException("no test response");
                return envelope(new JSONObject().put("action", "talk").put("line", "Оставь меня!")
                        .put("egg", "none").put("hint", "").put("remember", "").put("gesture", "none"));
            } catch (InterruptedException stopped) {
                Thread.currentThread().interrupt();
                throw new IOException(stopped);
            }
        });
        try (NpcEncounters encounters = new NpcEncounters(npcs, dialogue, floor::lineClear)) {
            encounters.setRemoteEnabled(true, true);
            require(encounters.hearPlayer(0f, 0f, 0f, "Я тебя ударю"), "the threat initially reaches the resident");
            for (int i = 0; i < 34; i++) {
                npcs.step(.05f, 0f, 0f, 0f, true);
                encounters.update(.05f, 0f, 0f, 0f, 0f, true, false);
            }
            require(Math.hypot(actor.x, actor.z) > 5f && encounters.awaitingReply(),
                    "a fleeing resident can deliver one pending shout beyond the player's speaking range");
            response.countDown();
            settle(encounters);
            NpcEncounters.Speech speech = encounters.pollSpokenReply();
            require(speech != null && speech.mood == NpcAgent.Mood.SCARED && !speech.cancelled,
                    "the live return still belongs to the frightened resident");
            require(!encounters.hearPlayer(0f, 0f, 0f, "Привет"), "ordinary speech still has the original audible range");
        } finally {
            response.countDown();
        }
    }
}
