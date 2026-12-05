package ru.pearl.walk;

import java.io.IOException;
import java.net.HttpRetryException;
import java.nio.charset.StandardCharsets;
import java.util.EnumSet;
import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;
import org.json.JSONArray;
import org.json.JSONObject;

/** Checks autonomous DeepSeek decisions through the same wire format used in the district. */
public final class NpcAgencyCheck {
    private static final NpcAgent.Story STORY = NpcAgent.Story.fromBirthday(BirthdayScenario.Stage.VLAD, false);
    private static final String PLAYER_CONTENT = "{\"action\":\"talk\",\"egg\":\"none\",\"line\":\"Сегодня тихо.\","
            + "\"hint\":\"\",\"remember\":\"\",\"gesture\":\"none\"}";

    private static List<NpcAgency.Resident> residents() {
        return List.of(
                new NpcAgency.Resident(12, NpcDialogue.Actor.MIRA, "Ищет тихий берег.", NpcAgent.Mood.CALM, 2.6f,
                        EnumSet.of(NpcAgency.Action.ROUTE, NpcAgency.Action.LOOK_AROUND, NpcAgency.Action.GREET)),
                new NpcAgency.Resident(18, NpcDialogue.Actor.LEV, "Ждёт знакомого.", NpcAgent.Mood.WARY, 2.9f,
                        EnumSet.of(NpcAgency.Action.ROUTE, NpcAgency.Action.WAIT, NpcAgency.Action.GREET)));
    }

    private static void sendsCurrentResidentState() throws Exception {
        List<NpcAgency.Resident> offered = residents();
        JSONObject request = new JSONObject(new String(NpcDialogue.activitiesBody(offered, 675), StandardCharsets.UTF_8));
        JSONObject schema = request.getJSONObject("response_format").getJSONObject("json_schema");
        JSONObject batch = new JSONObject(request.getJSONArray("messages").getJSONObject(1).getString("content"));
        JSONObject mira = batch.getJSONArray("residents").getJSONObject(0);
        check(request.getString("model").equals("deepseek-v4-flash") && schema.getString("name").equals("npc_activities"),
                "activities use the configured model and the autonomous decision schema");
        check(batch.getInt("minute") == 675 && !batch.has("birthday") && !batch.has("objective")
                && mira.getInt("id") == 12 && mira.getString("resident").equals("Мира")
                && mira.getString("activity").equals("Ищет тихий берег.") && mira.getString("mood").equals("calm")
                && Math.abs(mira.getDouble("distance_m") - 2.6) < .02,
                "a decision uses game time, actual activity and distance without plot instructions");
        check(mira.getJSONArray("allowed_actions").toList().equals(List.of("route", "look_around", "greet")),
                "the provider receives the current capabilities for each resident");
        JSONObject decisions = schema.getJSONObject("schema").getJSONObject("properties").getJSONObject("decisions");
        check(decisions.getInt("maxItems") == 2 && decisions.getJSONObject("items").getJSONObject("properties")
                .getJSONObject("id").getJSONArray("enum").toList().equals(List.of(12, 18)),
                "the response schema also bounds the batch to the offered residents");
    }

    private static void rejectsActionsOutsideTheOfferedCapabilities() throws Exception {
        List<NpcAgency.Resident> offered = residents();
        List<NpcAgency.Decision> accepted = NpcDialogue.parseActivities(activities(
                decision(12, "greet", "Добрый день, Денис."), decision(18, "wait", "")), offered);
        check(accepted.size() == 2 && accepted.get(0).id == 12 && accepted.get(0).action == NpcAgency.Action.GREET
                && accepted.get(0).line.equals("Добрый день, Денис.") && accepted.get(1).action == NpcAgency.Action.WAIT,
                "valid choices and the provider's exact greeting survive parsing");
        check(NpcDialogue.parseActivities(activities(decision(12, "wait", "")), offered).isEmpty(),
                "a capability of another resident cannot authorize an action");
        check(NpcDialogue.parseActivities(activities(decision(99, "route", "")), offered).isEmpty(), "unknown resident id");
        check(NpcDialogue.parseActivities(activities(decision(12, "route", ""), decision(12, "look_around", "")), offered).isEmpty(),
                "each resident gets at most one decision");
        check(NpcDialogue.parseActivities(activities(decision(12, "greet", "Привет."), decision(18, "greet", "Добрый день.")), offered).isEmpty(),
                "each batch gets at most one voice line");
        check(NpcDialogue.parseActivities(activities(decision(12, "route", "Привет.")), offered).isEmpty(), "route must be silent");
        check(NpcDialogue.parseActivities(activities(decision(12, "greet", "")), offered).isEmpty(), "greet requires spoken Russian");
        check(NpcDialogue.parseActivities(activities(decision(12, "greet", "Hi, Denis.")), offered).isEmpty(), "greet stays in Russian");
        check(NpcDialogue.parseActivities(activities(decision(12, "greet", "Денис, найди Марка в парке.")), offered).isEmpty(),
                "an autonomous greeting cannot suggest a story objective");
        check(NpcDialogue.parseActivities(envelope("{decisions:[{id:12,action:'route',line:''}]}"), offered).isEmpty(),
                "relaxed JSON cannot bypass the protocol");
    }

    private static void dailyTasksUseTheCurrentResidentsOffer() throws Exception {
        List<NpcAgency.Resident> offered = List.of(
                new NpcAgency.Resident(12, NpcDialogue.Actor.MIRA, "Гуляет у Плазы.", NpcAgent.Mood.CALM, 4f,
                        EnumSet.of(NpcAgency.Action.ROUTE, NpcAgency.Action.COFFEE, NpcAgency.Action.BENCH, NpcAgency.Action.PHONE),
                        NpcAgency.Action.READ_SIGN),
                new NpcAgency.Resident(18, NpcDialogue.Actor.PASHA, "Закончил пробежку.", NpcAgent.Mood.CALM, 8f,
                        EnumSet.of(NpcAgency.Action.ROUTE, NpcAgency.Action.STRETCH, NpcAgency.Action.MEET, NpcAgency.Action.READ_SIGN)));

        JSONObject request = new JSONObject(new String(NpcDialogue.activitiesBody(offered, 735), StandardCharsets.UTF_8));
        JSONObject payload = new JSONObject(request.getJSONArray("messages").getJSONObject(1).getString("content"));
        JSONArray residents = payload.getJSONArray("residents");
        List<String> miraActions = List.of("coffee", "bench", "phone");
        List<String> pashaActions = List.of("stretch", "meet", "read_sign");
        check(residents.getJSONObject(0).getJSONArray("allowed_actions").toList()
                        .equals(List.of("route", "coffee", "bench", "phone"))
                && residents.getJSONObject(1).getJSONArray("allowed_actions").toList()
                        .equals(List.of("route", "stretch", "meet", "read_sign")),
                "the genuine DeepSeek payload gives each resident only currently available daily tasks");
        check(residents.getJSONObject(0).getString("previous_daily_choice").equals("read_sign")
                && !residents.getJSONObject(1).has("previous_daily_choice"),
                "the recent choice is context and does not become an offer");
        JSONObject miraSites = residents.getJSONObject(0).getJSONObject("daily_sites");
        JSONObject pashaSites = residents.getJSONObject(1).getJSONObject("daily_sites");
        check(miraSites.length() == 2 && miraSites.getString("coffee").equals(NpcDailySite.COFFEE.label)
                && miraSites.getString("bench").equals(NpcDailySite.BENCH.label)
                && pashaSites.length() == 1 && pashaSites.getString("read_sign").equals(NpcDailySite.SIGN.label),
                "the same request provides actual world labels for the offered venues only");
        for (String action : miraActions) {
            check(NpcDialogue.parseActivities(activities(decision(12, action, "")), offered).size() == 1
                    && NpcDialogue.parseActivities(activities(decision(18, action, "")), offered).isEmpty(),
                    "Mira's offered action only works for her: " + action);
        }
        for (String action : pashaActions) {
            check(NpcDialogue.parseActivities(activities(decision(18, action, "")), offered).size() == 1
                    && NpcDialogue.parseActivities(activities(decision(12, action, "")), offered).isEmpty(),
                    "Pasha's offered action only works for him: " + action);
        }
        check(NpcDialogue.parseActivities(activities(decision(12, "coffee", "Уже выпила кофе.")), offered).isEmpty(),
                "a daily activity can never claim success through the greeting field");
    }

    private static void mobilityChoicesBelongToTheOfferedResident() throws Exception {
        List<NpcAgency.Resident> offered = List.of(
                new NpcAgency.Resident(12, NpcDialogue.Actor.MIRA, "У парковки.", NpcAgent.Mood.CALM, 4f,
                        EnumSet.of(NpcAgency.Action.DRIVE_CAR, NpcAgency.Action.RIDE_MOTORCYCLE, NpcAgency.Action.RIDE_BIKE)),
                new NpcAgency.Resident(18, NpcDialogue.Actor.PASHA, "Идёт на набережную.", NpcAgent.Mood.CALM, 8f,
                        EnumSet.of(NpcAgency.Action.RIDE_SCOOTER, NpcAgency.Action.SWIM, NpcAgency.Action.PADDLE)));
        JSONObject request = new JSONObject(new String(NpcDialogue.activitiesBody(offered, 735), StandardCharsets.UTF_8));
        JSONObject payload = new JSONObject(request.getJSONArray("messages").getJSONObject(1).getString("content"));
        check(resident(payload, 12).getJSONArray("allowed_actions").toList().equals(List.of("drive_car", "ride_motorcycle", "ride_bike"))
                && resident(payload, 18).getJSONArray("allowed_actions").toList().equals(List.of("ride_scooter", "swim", "paddle")),
                "the mobility fixture uses only the ride and water permissions supplied by the engine");
        for (String action : List.of("drive_car", "ride_motorcycle", "ride_bike")) {
            check(NpcDialogue.parseActivities(activities(decision(12, action, "")), offered).size() == 1
                    && NpcDialogue.parseActivities(activities(decision(18, action, "")), offered).isEmpty(),
                    "transport permission belongs to its resident: " + action);
        }
        for (String action : List.of("ride_scooter", "swim", "paddle")) {
            check(NpcDialogue.parseActivities(activities(decision(18, action, "")), offered).size() == 1
                    && NpcDialogue.parseActivities(activities(decision(12, action, "")), offered).isEmpty(),
                    "transport permission belongs to its resident: " + action);
        }
        check(NpcDialogue.parseActivities(activities(decision(18, "ride_boat", "")), offered).isEmpty()
                && NpcDialogue.parseActivities(activities(decision(18, "paddle", "Я уже плыву.")), offered).isEmpty(),
                "a boat is unavailable and a mobility decision never supplies narration");
    }

    private static void dailyTasksStayWithinTheResidentsReach() throws Exception {
        NpcSystem npcs = new NpcSystem(new NpcSystem.Environment() {
            @Override public float floor(float x, float z) { return 0f; }
            @Override public boolean canOccupy(float x, float z, float radius, float y) { return true; }
            @Override public boolean lineClear(float x, float y, float z, float xx, float yy, float zz) { return true; }
        });
        NpcSystem.Actor near = npcs.find(npcs.spawn(NpcSystem.Kind.HUMAN, 3f, 0f, 0f, 0));
        NpcSystem.Actor far = npcs.find(npcs.spawn(NpcSystem.Kind.HUMAN, 15f, 0f, 0f, 1));
        CountDownLatch sent = new CountDownLatch(1), release = new CountDownLatch(1);
        AtomicReference<JSONObject> firstBatch = new AtomicReference<>(), nextBatch = new AtomicReference<>();
        String proposed = activities(decision(near.id, "phone", ""));
        try (NpcDialogue dialogue = new NpcDialogue(() -> "test-transport", (ignored, bytes) -> {
            JSONObject request = new JSONObject(new String(bytes, StandardCharsets.UTF_8));
            JSONObject payload = new JSONObject(request.getJSONArray("messages").getJSONObject(1).getString("content"));
            if (firstBatch.compareAndSet(null, payload)) {
                sent.countDown();
                awaitTransport(release);
            } else nextBatch.set(payload);
            return proposed;
        })) {
            dialogue.setEnabled(true);
            NpcAutonomy autonomy = new NpcAutonomy(npcs, dialogue);
            autonomy.update(2.1f, 0f, 0f, 0f, true, 735, BirthdayScenario.Stage.VLAD, (actor, line) -> {});
            try {
                check(sent.await(2, TimeUnit.SECONDS), "the running district offers decisions to nearby residents");
                check(resident(firstBatch.get(), near.id).getJSONArray("allowed_actions").toList().contains("phone"),
                        "a nearby resident can check their phone");
                List<Object> distantActions = resident(firstBatch.get(), far.id).getJSONArray("allowed_actions").toList();
                check(distantActions.contains("route") && !distantActions.contains("phone"),
                        "the ordinary route stays available when the resident is too far away for daily work");
                near.x = 13f;
            } finally {
                release.countDown();
            }
            for (int step = 0; step < 210 && nextBatch.get() == null; step++) {
                autonomy.update(.20f, 0f, 0f, 0f, true, 735, BirthdayScenario.Stage.VLAD, (actor, line) -> {});
                Thread.sleep(3);
            }
            check(nextBatch.get() != null && !resident(nextBatch.get(), near.id).has("previous_daily_choice"),
                    "a daily decision is discarded if the resident crosses the distance limit before it returns");
        }
    }

    private static JSONObject resident(JSONObject payload, int id) {
        JSONArray residents = payload.getJSONArray("residents");
        for (int i = 0; i < residents.length(); i++) {
            JSONObject resident = residents.getJSONObject(i);
            if (resident.getInt("id") == id) return resident;
        }
        throw new AssertionError("Missing offered resident " + id);
    }

    private static void playerAnswerCanFinishDuringAnActivityRequest() throws Exception {
        CountDownLatch started = new CountDownLatch(1);
        CountDownLatch release = new CountDownLatch(1);
        CountDownLatch playerDone = new CountDownLatch(1);
        CountDownLatch activityDone = new CountDownLatch(1);
        AtomicReference<NpcAgent.Plan> player = new AtomicReference<>();
        AtomicReference<List<NpcAgency.Decision>> activity = new AtomicReference<>();
        String activityResponse = activities(decision(12, "look_around", ""));
        String playerResponse = envelope(PLAYER_CONTENT);
        try (NpcDialogue dialogue = new NpcDialogue(() -> "test-transport", (ignored, bytes) -> {
            if (!isActivity(bytes)) return playerResponse;
            started.countDown();
            awaitTransport(release);
            return activityResponse;
        })) {
            dialogue.setEnabled(true);
            check(dialogue.requestActivities(residents(), 675, new NpcDialogue.Ticket(), result -> {
                activity.set(result);
                activityDone.countDown();
            }), "start one background request");
            try {
                check(started.await(2, TimeUnit.SECONDS), "background request reaches the transport");
                check(!dialogue.requestActivities(residents(), 675, new NpcDialogue.Ticket(), result -> {}),
                        "a second activity is never queued behind a running one");
                check(dialogue.requestPlan(conversation(), NpcDialogue.Actor.MIRA, new NpcDialogue.Ticket(), plan -> {
                    player.set(plan);
                    playerDone.countDown();
                }), "accept the player turn during an independent request");
                check(playerDone.await(2, TimeUnit.SECONDS) && player.get() != null && player.get().line.equals("Сегодня тихо."),
                        "player speech reaches delivery while the autonomous response is still pending");
            } finally {
                release.countDown();
            }
            check(activityDone.await(2, TimeUnit.SECONDS) && activity.get().size() == 1, "deliver the eventual background result");
        }
    }

    private static void providerFailureCompletesWithoutInventedChoices() throws Exception {
        CountDownLatch completed = new CountDownLatch(1);
        NpcDialogue.Ticket ticket = new NpcDialogue.Ticket();
        AtomicReference<List<NpcAgency.Decision>> delivered = new AtomicReference<>();
        try (NpcDialogue dialogue = new NpcDialogue(() -> "test-transport", (ignored, bytes) -> {
            throw new HttpRetryException("AITunnel", 402);
        })) {
            dialogue.setEnabled(true);
            check(dialogue.requestActivities(residents(), 675, ticket, result -> {
                delivered.set(result);
                completed.countDown();
            }), "submit a background request that will fail");
            check(completed.await(2, TimeUnit.SECONDS) && delivered.get().isEmpty(), "provider failure completes with no movement or speech");
            check(ticket.failure != null && ticket.failure.contains("402"), "the shared provider failure is recorded on the ticket");
        }
    }

    private static void agencyUsesTheExistingAttemptBudget() throws Exception {
        AtomicInteger attempts = new AtomicInteger();
        String activityResponse = activities(decision(12, "route", ""));
        String playerResponse = envelope(PLAYER_CONTENT);
        try (NpcDialogue dialogue = new NpcDialogue(() -> "test-transport", (ignored, bytes) -> {
            attempts.incrementAndGet();
            return isActivity(bytes) ? activityResponse : playerResponse;
        }, () -> 0L)) {
            dialogue.setEnabled(true);
            NpcAgent.Context context = conversation();
            for (int i = 0; i < 20; i++) {
                if (i == 15) {
                    check(!dialogue.requestActivities(residents(), 675, null, decisions -> {}),
                            "background activities cannot take the remaining player budget");
                }
                CountDownLatch answered = new CountDownLatch(1);
                check(dialogue.requestPlan(context, NpcDialogue.Actor.MIRA, null, plan -> answered.countDown())
                        && answered.await(2, TimeUnit.SECONDS), "normal turns use the configured attempt window");
            }
            NpcDialogue.Ticket limited = new NpcDialogue.Ticket();
            check(attempts.get() == 20 && !dialogue.requestPlan(context, NpcDialogue.Actor.MIRA, limited, plan -> {}),
                    "the 21st attempt is denied locally without reaching the provider");
            check(limited.failure != null && limited.failure.contains("игры") && limited.failure.contains("300 с"),
                    "a local limit gives the remaining wait rather than blaming the provider");
        }
    }

    private static NpcAgent.Context conversation() {
        return new NpcAgent.Context("Как здесь сегодня?", STORY, 0, false, false,
                NpcAgent.Action.TALK, new NpcMemory().recall(NpcDialogue.Actor.MIRA), null);
    }

    private static boolean isActivity(byte[] body) {
        JSONObject format = new JSONObject(new String(body, StandardCharsets.UTF_8)).optJSONObject("response_format");
        return format != null && format.getJSONObject("json_schema").getString("name").equals("npc_activities");
    }

    private static void awaitTransport(CountDownLatch latch) throws IOException {
        try {
            if (!latch.await(5, TimeUnit.SECONDS)) throw new IOException("Test transport was not released");
        } catch (InterruptedException interrupted) {
            Thread.currentThread().interrupt();
            throw new IOException(interrupted);
        }
    }

    private static JSONObject decision(int id, String action, String line) throws Exception {
        return new JSONObject().put("id", id).put("action", action).put("line", line);
    }

    private static String activities(JSONObject... choices) throws Exception {
        JSONArray decisions = new JSONArray();
        for (JSONObject choice : choices) decisions.put(choice);
        return envelope(new JSONObject().put("decisions", decisions).toString());
    }

    private static String envelope(String content) throws Exception {
        return new JSONObject().put("choices", new JSONArray().put(new JSONObject().put("finish_reason", "stop")
                .put("message", new JSONObject().put("content", content)))).toString();
    }

    private static void check(boolean value, String explanation) {
        if (!value) throw new AssertionError(explanation);
    }

    public static void main(String[] args) throws Exception {
        sendsCurrentResidentState();
        rejectsActionsOutsideTheOfferedCapabilities();
        dailyTasksUseTheCurrentResidentsOffer();
        mobilityChoicesBelongToTheOfferedResident();
        dailyTasksStayWithinTheResidentsReach();
        playerAnswerCanFinishDuringAnActivityRequest();
        providerFailureCompletesWithoutInventedChoices();
        agencyUsesTheExistingAttemptBudget();
        System.out.println("NPC agency: grounded choices, strict replies, background isolation, failures and shared budget passed.");
    }
}
