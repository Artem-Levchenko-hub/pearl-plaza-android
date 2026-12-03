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
        JSONObject request = new JSONObject(new String(NpcDialogue.activitiesBody(offered, 675, STORY), StandardCharsets.UTF_8));
        JSONObject schema = request.getJSONObject("response_format").getJSONObject("json_schema");
        JSONObject batch = new JSONObject(request.getJSONArray("messages").getJSONObject(1).getString("content"));
        JSONObject mira = batch.getJSONArray("residents").getJSONObject(0);
        check(request.getString("model").equals("deepseek-v4-flash") && schema.getString("name").equals("npc_activities"),
                "activities use the configured model and the autonomous decision schema");
        check(batch.getInt("minute") == 675 && batch.getJSONObject("birthday").getString("stage").equals("vlad")
                && mira.getInt("id") == 12 && mira.getString("resident").equals("Мира")
                && mira.getString("activity").equals("Ищет тихий берег.") && mira.getString("mood").equals("calm")
                && Math.abs(mira.getDouble("distance_m") - 2.6) < .02,
                "a decision uses game time, story state and the resident's actual activity and distance");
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
        check(NpcDialogue.parseActivities(envelope("{decisions:[{id:12,action:'route',line:''}]}"), offered).isEmpty(),
                "relaxed JSON cannot bypass the protocol");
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
            check(dialogue.requestActivities(residents(), 675, STORY, new NpcDialogue.Ticket(), result -> {
                activity.set(result);
                activityDone.countDown();
            }), "start one background request");
            try {
                check(started.await(2, TimeUnit.SECONDS), "background request reaches the transport");
                check(!dialogue.requestActivities(residents(), 675, STORY, new NpcDialogue.Ticket(), result -> {}),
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
            check(dialogue.requestActivities(residents(), 675, STORY, ticket, result -> {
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
            for (int i = 0; i < 19; i++) {
                CountDownLatch answered = new CountDownLatch(1);
                check(dialogue.requestPlan(context, NpcDialogue.Actor.MIRA, null, plan -> answered.countDown())
                        && answered.await(2, TimeUnit.SECONDS), "normal turns use the configured attempt window");
            }
            CountDownLatch answered = new CountDownLatch(1);
            check(dialogue.requestActivities(residents(), 675, STORY, null, decisions -> answered.countDown())
                    && answered.await(2, TimeUnit.SECONDS), "the last remaining attempt can carry agency decisions");
            check(attempts.get() == 20 && !dialogue.requestPlan(context, NpcDialogue.Actor.MIRA, null, plan -> {}),
                    "the agency attempt counts toward the same twenty-request ceiling");
        }
    }

    private static NpcAgent.Context conversation() {
        return new NpcAgent.Context("Как здесь сегодня?", STORY, 0, false, false,
                NpcAgent.Action.TALK, new NpcMemory().recall(NpcDialogue.Actor.MIRA), null);
    }

    private static boolean isActivity(byte[] body) {
        return new JSONObject(new String(body, StandardCharsets.UTF_8)).getJSONObject("response_format")
                .getJSONObject("json_schema").getString("name").equals("npc_activities");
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
        playerAnswerCanFinishDuringAnActivityRequest();
        providerFailureCompletesWithoutInventedChoices();
        agencyUsesTheExistingAttemptBudget();
        System.out.println("NPC agency: grounded choices, strict replies, background isolation, failures and shared budget passed.");
    }
}
