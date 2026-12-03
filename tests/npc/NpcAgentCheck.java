package ru.pearl.walk;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.DataOutputStream;
import java.nio.charset.StandardCharsets;
import java.util.HashSet;
import java.util.Set;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;
import org.json.JSONArray;
import org.json.JSONObject;

/** Checks the player-facing dialogue lifecycle without microphone or account access. */
public final class NpcAgentCheck {
    private static final class Floor implements NpcSystem.Environment {
        boolean wall;
        @Override public float floor(float x, float z) { return 0f; }
        @Override public boolean canOccupy(float x, float z, float radius, float fromY) { return true; }
        @Override public boolean lineClear(float x, float y, float z, float xx, float yy, float zz) { return !wall; }
    }

    private static void check(boolean value, String description) {
        if (!value) throw new AssertionError(description);
    }

    private static void tick(NpcEncounters encounters, float x, float z, int frames) {
        for (int i = 0; i < frames; i++) encounters.update(.05f, x, 0f, z, 0f, true, false);
    }

    private static void settle(NpcEncounters encounters, float x, float z) throws Exception {
        long until = System.nanoTime() + TimeUnit.SECONDS.toNanos(2);
        do {
            tick(encounters, x, z, 1);
            if (!encounters.awaitingReply()) return;
            Thread.sleep(5);
        } while (System.nanoTime() < until);
        throw new AssertionError("pending conversation did not complete");
    }

    private static String ask(NpcEncounters encounters, float x, float z, String question) throws Exception {
        String caption = askWithoutPlayback(encounters, x, z, question);
        encounters.pollSpokenReply();
        return caption;
    }

    private static String askWithoutPlayback(NpcEncounters encounters, float x, float z, String question) throws Exception {
        check(encounters.hearPlayer(x, 0f, z, question), "accept: " + question);
        settle(encounters, x, z);
        NpcEncounters.Speech speech = encounters.speech();
        check(speech != null && speech.spoken, "speak: " + question);
        return speech.caption;
    }

    private static void hintBudgetFollowsTheSpeaker() throws Exception {
        Floor map = new Floor();
        NpcSystem npcs = new NpcSystem(map);
        npcs.spawn(NpcSystem.Kind.HUMAN, -2f, 0f, 0f, 0);
        npcs.spawn(NpcSystem.Kind.HUMAN, 3f, 0f, 0f, 1);
        AtomicInteger calls = new AtomicInteger();
        NpcDialogue dialogue = scripted(calls, request -> {
            switch (calls.get()) {
                case 1: return plan("hint", "fisherman", "Рыбака увидишь на причале у Плазы.");
                case 2: return plan("talk", "none", "Я уже поделилась одной подсказкой, Денис.");
                case 3: return plan("goodbye", "none", "Хорошей прогулки, Денис.");
                default: return plan("hint", "chalk_circle", "Ищи белый круг у Decathlon.");
            }
        });
        try (NpcEncounters encounters = new NpcEncounters(npcs, dialogue, map::lineClear)) {
            encounters.setRemoteEnabled(true, true);
            String first = ask(encounters, 0f, 0f, "Где найти рыбака?");
            check(first.startsWith("Мира") && first.endsWith("Рыбака увидишь на причале у Плазы."),
                    "the nearest NPC speaks the model's phrasing of the verified fact");
            tick(encounters, 1f, 0f, 190);
            String second = ask(encounters, 1f, 0f, "А где меловой круг?");
            check(second.startsWith("Мира") && second.endsWith("Я уже поделилась одной подсказкой, Денис."),
                    "a nearer passerby and an expired caption do not reset the established conversation");
            check(ask(encounters, 1f, 0f, "До свидания").endsWith("Хорошей прогулки, Денис."),
                    "the model writes the farewell before closing the conversation");
            String fresh = ask(encounters, 1f, 0f, "Где меловой круг?");
            check(fresh.startsWith("Лев") && fresh.contains("Decathlon") && calls.get() == 4,
                    "the next resident has a new allowance and receives a request");
        }
    }

    private static void allDiscoveriesHaveVerifiedHints() {
        Set<EasterEggProgress.Egg> records = new HashSet<>();
        Set<String> hints = new HashSet<>();
        for (EasterEggCheckpoint checkpoint : EasterEggCheckpoint.values()) {
            check(records.add(checkpoint.egg) && hints.add(checkpoint.hint), "each clue belongs to one discovery");
            NpcAgent.Context context = new NpcAgent.Context("Где искать " + checkpoint.label + "?", "", 0,
                    false, false, NpcAgent.Action.TALK, java.util.List.of(), 0f, 0f, 0f);
            check(context.hint == checkpoint, "recognizes " + checkpoint.label);
        }
        check(records.size() == EasterEggProgress.Egg.values().length, "the catalogue covers every discovery");
        EasterEggCheckpoint nearPier = NpcAgent.closestUndiscovered(0, -41f, -3.65f, 349f);
        check(nearPier == EasterEggCheckpoint.FISHERMAN, "a general question prefers a nearby discovery");
        check(NpcAgent.closestUndiscovered(nearPier.egg.bit, -41f, -3.65f, 349f) != nearPier,
                "skip found discoveries for an unspecified request");
    }

    private static void onlyTheAddressedActorJumps() throws Exception {
        Floor map = new Floor();
        NpcSystem npcs = new NpcSystem(map);
        npcs.spawn(NpcSystem.Kind.HUMAN, -2f, 0f, 0f, 0);
        npcs.spawn(NpcSystem.Kind.HUMAN, 3f, 0f, 0f, 1);
        NpcSystem.Actor mira = npcs.actorAt(0), lev = npcs.actorAt(1);
        AtomicInteger calls = new AtomicInteger();
        NpcDialogue dialogue = scripted(calls, request -> {
            JSONObject turn = turn(request);
            if (calls.get() == 1) {
                check(turn.getBoolean("jump_requested") && !turn.getBoolean("hesitated"), "model sees the first request");
                return plan("jump", "none", "А зачем прыгать посреди улицы?");
            }
            if (calls.get() == 2) {
                check(turn.getBoolean("jump_requested") && turn.getBoolean("hesitated"), "model sees the confirmation");
                return plan("jump", "none", "Ну хорошо, попробую.");
            }
            check(!turn.getBoolean("jump_requested"), "the model receives no permission to jump");
            return plan("jump", "none", "Всё равно попробую.");
        });
        try (NpcEncounters encounters = new NpcEncounters(npcs, dialogue, map::lineClear)) {
            encounters.setRemoteEnabled(true, true);
            check(ask(encounters, 0f, 0f, "Можешь прыгнуть?").endsWith("А зачем прыгать посреди улицы?"),
                    "the model expresses hesitation");
            for (int i = 0; i < 24; i++) {
                npcs.step(.05f, 0f, 0f, 0f, true);
                tick(encounters, 0f, 0f, 1);
                check(Math.abs(mira.y) < .001f && Math.abs(lev.y) < .001f, "the first request leaves both on the ground");
            }
            check(ask(encounters, 0f, 0f, "Ну давай, пожалуйста.").endsWith("Ну хорошо, попробую."),
                    "the model voices the confirmation");
            float peak = 0f;
            for (int i = 0; i < 30; i++) {
                npcs.step(.05f, 0f, 0f, 0f, true);
                tick(encounters, 0f, 0f, 1);
                peak = Math.max(peak, mira.y);
                check(Math.abs(lev.y) < .001f, "an unaddressed NPC never jumps");
            }
            check(peak > .38f && Math.abs(mira.y) < .001f, "the addressed NPC takes off and lands on the floor");
            check(encounters.hearPlayer(0f, 0f, 0f, "Не прыгай"), "negative request is still sent as dialogue");
            settle(encounters, 0f, 0f);
            check(encounters.pollSpokenReply() == null && calls.get() == 3, "an unauthorized jump plan is rejected");
        }
    }

    private interface Script {
        String respond(JSONObject request) throws Exception;
    }

    private static NpcDialogue scripted(AtomicInteger calls, Script script) {
        // A fixed clock proves that back-to-back conversation turns bypass the ambient pacing.
        return new NpcDialogue(() -> "test-transport", (ignored, bytes) -> {
            try {
                JSONObject request = new JSONObject(new String(bytes, StandardCharsets.UTF_8));
                check(request.getString("model").equals("deepseek-v4-flash"), "configured DeepSeek model");
                calls.incrementAndGet();
                return script.respond(request);
            } catch (Exception failure) {
                throw new java.io.IOException(failure);
            }
        }, () -> 0L);
    }

    private static JSONObject turn(JSONObject request) throws Exception {
        return new JSONObject(request.getJSONArray("messages").getJSONObject(1).getString("content"));
    }

    private static String plan(String action, String egg, String line) throws Exception {
        return envelope(new JSONObject().put("action", action).put("egg", egg).put("line", line).toString());
    }

    private static String envelope(String content) throws Exception {
        return new JSONObject().put("choices", new JSONArray().put(new JSONObject().put("finish_reason", "stop")
                .put("message", new JSONObject().put("content", content)))).toString();
    }

    private static void onlinePlansHaveContextAndCannotAddClues() throws Exception {
        Floor map = new Floor();
        NpcSystem npcs = new NpcSystem(map);
        npcs.spawn(NpcSystem.Kind.HUMAN, 3f, 0f, 0f, 0);
        AtomicInteger calls = new AtomicInteger();
        AtomicReference<JSONObject> sent = new AtomicReference<>();
        AtomicReference<JSONArray> schemaActions = new AtomicReference<>();
        EasterEggProgress discoveries = new EasterEggProgress();
        discoveries.complete(EasterEggProgress.Egg.BOAT);
        NpcDialogue dialogue = scripted(calls, request -> {
            sent.set(turn(request));
            schemaActions.set(request.getJSONObject("response_format").getJSONObject("json_schema").getJSONObject("schema")
                    .getJSONObject("properties").getJSONObject("action").getJSONArray("enum"));
            switch (calls.get()) {
                case 1: return plan("talk", "none", "С канала тянет прохладой. Я люблю здесь гулять вечером.");
                case 2: return plan("hint", "fisherman", "К рыбаку спустись на причал у канала.");
                case 3: return plan("hint", "chalk_circle", "Поищи меловой круг около Decathlon.");
                case 4: return plan("talk", "none", "Поищи меловой круг около Decathlon.");
                default: return plan("talk", "none", "Я уже подсказала, зато могу рассказать про район.");
            }
        });
        try (NpcEncounters encounters = new NpcEncounters(npcs, dialogue, map::lineClear, discoveries, () -> "Найди Влада")) {
            encounters.setRemoteEnabled(true);
            check(!encounters.hearPlayer(0f, 0f, 0f, "Удиви меня чем-нибудь") && calls.get() == 0,
                    "ambient reply permission does not transmit recognized speech");
            encounters.setRemoteEnabled(true, true);
            check(ask(encounters, 0f, 0f, "Как тут по вечерам?").endsWith("Я люблю здесь гулять вечером."),
                    "a freeform reply becomes the addressed resident's answer");
            check(ask(encounters, 0f, 0f, "Подскажи про рыбака.").endsWith("К рыбаку спустись на причал у канала."),
                    "a provider phrases the selected clue");
            JSONObject first = sent.get();
            JSONArray eggs = first.getJSONArray("discoveries");
            check(first.getString("resident").equals("Мира") && first.getString("objective").equals("Найди Влада")
                    && first.getString("denis_said").equals("Подскажи про рыбака.") && eggs.length() == 9,
                    "payload has the addressed resident, current objective, phrase and discovery states");
            check(eggs.getJSONObject(EasterEggCheckpoint.BOAT.ordinal()).getBoolean("discovered"),
                    "payload reflects the saved discovery mask");
            check(first.getJSONArray("recent_dialogue").length() == 1
                    && first.getJSONObject("available_hint").getString("fact").equals(EasterEggCheckpoint.FISHERMAN.hint)
                    && !first.toString().contains(EasterEggCheckpoint.CHALK_CIRCLE.hint),
                    "a follow-up has memory and only the authorized clue fact");
            check(encounters.hearPlayer(0f, 0f, 0f, "А меловой круг?"), "second clue request still reaches the model");
            settle(encounters, 0f, 0f);
            check(encounters.pollSpokenReply() == null && sent.get().getBoolean("hint_given")
                    && sent.get().isNull("available_hint") && !schemaActions.get().toString().contains("\"hint\"")
                    && !sent.get().getJSONArray("recent_dialogue").toString().contains("спустись на причал"),
                    "reject an extra clue and keep its fact out of the next prompt");
            check(encounters.hearPlayer(0f, 0f, 0f, "Расскажи ещё"), "ordinary follow-up reaches the model");
            settle(encounters, 0f, 0f);
            check(encounters.pollSpokenReply() == null, "reject a second clue presented as ordinary speech");
            check(ask(encounters, 0f, 0f, "Другую подсказку можно?").endsWith("зато могу рассказать про район."),
                    "a valid refusal is spoken in the model's own words");
        }
        check(NpcDialogue.parsePlan(envelope("{\"action\":\"talk\",\"egg\":\"none\",\"line\":\"Привет\",\"extra\":\"Decathlon\"}")) == null,
                "unexpected members cannot bypass the response schema");
        check(NpcDialogue.parsePlan(plan("jump", "none", "")) == null, "actions require spoken text");
        check(NpcDialogue.parsePlan(plan("talk", "none", "56.")) != null, "a numeric answer is accepted for speech");
    }

    private static void acceptedRepliesSurviveTransientCaptions() throws Exception {
        Floor map = new Floor();
        NpcSystem npcs = new NpcSystem(map);
        npcs.spawn(NpcSystem.Kind.HUMAN, 2f, 0f, 0f, 0);
        AtomicInteger calls = new AtomicInteger();
        NpcDialogue dialogue = scripted(calls, request -> plan("talk", "none",
                calls.get() == 1 ? "Здравствуй, Денис." : "Меня зовут Мира."));
        try (NpcEncounters encounters = new NpcEncounters(npcs, dialogue, map::lineClear)) {
            encounters.setRemoteEnabled(true, true);
            askWithoutPlayback(encounters, 0f, 0f, "Привет");
            askWithoutPlayback(encounters, 0f, 0f, "Кто ты?");
            tick(encounters, 0f, 0f, 140);
            check(encounters.speech() == null, "transient display has gone");
            NpcEncounters.Speech first = encounters.pollSpokenReply();
            NpcEncounters.Speech second = encounters.pollSpokenReply();
            check(first != null && first.line.equals("Здравствуй, Денис.")
                    && second != null && second.line.equals("Меня зовут Мира."),
                    "each provider answer is delivered once in conversation order");
            check(encounters.pollSpokenReply() == null, "no duplicate playback after captions expire");
        }
    }

    private static void eachLiveResidentHasABiography() throws Exception {
        Floor map = new Floor();
        NpcSystem npcs = new NpcSystem(map);
        Set<String> names = new HashSet<>();
        Set<String> routines = new HashSet<>();
        check(NpcDialogue.Actor.values().length == 13 && NpcSystem.MAX_HUMANS == 13, "thirteen resident profiles");
        for (int i = 0; i < NpcSystem.MAX_HUMANS; i++) {
            NpcSystem.Actor actor = npcs.find(npcs.spawn(NpcSystem.Kind.HUMAN, i * 3f, 0f, 0f, 0));
            check(actor != null, "same-model resident " + i + " can spawn");
            NpcDialogue.Actor character = NpcDialogue.Actor.forIndex(actor.dialoguePersona);
            check(names.add(character.displayName()) && routines.add(character.routine), "identity is unique even with the same model");
        }
    }

    private static void streetRepopulationCyclesThroughEveryResident() throws Exception {
        NpcSystem npcs = new NpcSystem(new Floor());
        ByteArrayOutputStream data = new ByteArrayOutputStream();
        try (DataOutputStream route = new DataOutputStream(data)) {
            route.writeInt(0x4e505231);
            route.writeShort(1);
            route.writeByte(2);
            route.writeFloat(-10f);
            route.writeFloat(0f);
            route.writeFloat(10f);
            route.writeFloat(0f);
        }
        npcs.loadStreetRoutes(new ByteArrayInputStream(data.toByteArray()));

        Set<NpcDialogue.Actor> visited = new HashSet<>();
        for (int visit = 0; visit < 13; visit++) {
            for (int frame = 0; frame < 8; frame++) npcs.step(.1f, 0f, 0f, 22f, true);
            NpcSystem.Actor resident = npcs.actorAt(0);
            check(resident != null, "the same street repopulates on each visit");
            NpcDialogue.Actor profile = NpcDialogue.Actor.forIndex(resident.dialoguePersona);
            check(visited.add(profile), "the street should use all thirteen residents before repeating " + profile);
            npcs.step(.1f, 0f, 0f, 22f, true);
            check(NpcDialogue.Actor.forIndex(resident.dialoguePersona) == profile, "a live resident keeps their identity");
            for (int frame = 0; frame < 8; frame++) npcs.step(.1f, 0f, 0f, 180f, true);
            check(npcs.actorAt(0) == null, "a resident outside the street streaming range is recycled");
        }
    }

    private static void anOrdinaryQuestionCanMentionAnEasterEggTopic() throws Exception {
        Floor map = new Floor();
        NpcSystem npcs = new NpcSystem(map);
        npcs.spawn(NpcSystem.Kind.HUMAN, 2f, 0f, 0f, 5);
        AtomicReference<JSONObject> sent = new AtomicReference<>();
        NpcDialogue dialogue = new NpcDialogue(() -> "test-transport", (ignored, bytes) -> {
            try {
                JSONObject body = new JSONObject(new String(bytes, StandardCharsets.UTF_8));
                sent.set(new JSONObject(body.getJSONArray("messages").getJSONObject(1).getString("content")));
                return envelope("{\"action\":\"talk\",\"egg\":\"none\","
                        + "\"line\":\"Слоны живут в Азии и Африке. Они и правда большие.\"}");
            } catch (Exception failure) {
                throw new java.io.IOException(failure);
            }
        });
        try (NpcEncounters encounters = new NpcEncounters(npcs, dialogue, map::lineClear)) {
            encounters.setRemoteEnabled(true, true);
            check(ask(encounters, 0f, 0f, "Где живут слоны?").endsWith("Слоны живут в Азии и Африке. Они и правда большие."),
                    "an ordinary real-world question reaches the model and the factual line is preserved");
            JSONObject request = sent.get();
            check(request.getString("resident").equals("Мира") && request.getString("routine").contains("канала")
                    && request.getString("manner").contains("внимательная"), "the model sees the resident's personal context");
        }
    }

    public static void main(String[] args) throws Exception {
        onlyProviderTextIsSpoken();
        hintBudgetFollowsTheSpeaker();
        allDiscoveriesHaveVerifiedHints();
        onlyTheAddressedActorJumps();
        onlinePlansHaveContextAndCannotAddClues();
        acceptedRepliesSurviveTransientCaptions();
        eachLiveResidentHasABiography();
        streetRepopulationCyclesThroughEveryResident();
        anOrdinaryQuestionCanMentionAnEasterEggTopic();
        System.out.println("NPC agents: provider-only speech, grounded clues, memory, permission and a physical jump passed.");
    }

    private static void onlyProviderTextIsSpoken() throws Exception {
        Floor map = new Floor();
        NpcSystem npcs = new NpcSystem(map);
        npcs.spawn(NpcSystem.Kind.HUMAN, 2f, 0f, 0f, 0);
        AtomicInteger calls = new AtomicInteger();
        NpcDialogue dialogue = new NpcDialogue(() -> "test-transport", (ignored, bytes) -> {
            calls.incrementAndGet();
            return null;
        });
        try (NpcEncounters encounters = new NpcEncounters(npcs, dialogue, map::lineClear)) {
            encounters.hearPlayer(0f, 0f, 0f, "Привет!");
            tick(encounters, 0f, 0f, 20);
            check(encounters.pollSpokenReply() == null, "disconnected chat may not invent a reply");
            check(calls.get() == 0 && encounters.voiceStatus().contains("Подключите"),
                    "disconnected chat shows a status without transmitting the player's words");
            encounters.setRemoteEnabled(true, true);
            check(encounters.hearPlayer(0f, 0f, 0f, "Привет!"), "accept a live request with network enabled");
            check(encounters.awaitingReply() && !encounters.hearPlayer(0f, 0f, 0f, "Повтор"),
                    "a pending turn rejects a duplicate utterance");
            settle(encounters, 0f, 0f);
            check(encounters.pollSpokenReply() == null && calls.get() == 1
                    && encounters.voiceStatus().contains("не ответил"), "a transport failure stays a status");
        }
    }
}
