package ru.pearl.walk;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.DataOutputStream;
import java.nio.charset.StandardCharsets;
import java.util.HashSet;
import java.util.Set;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicLong;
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

    private static String ask(NpcEncounters encounters, float x, float z, String question) {
        String caption = askWithoutPlayback(encounters, x, z, question);
        encounters.pollSpokenReply();
        return caption;
    }

    private static String askWithoutPlayback(NpcEncounters encounters, float x, float z, String question) {
        check(encounters.hearPlayer(x, 0f, z, question), "accept: " + question);
        tick(encounters, x, z, 5);
        NpcEncounters.Speech speech = encounters.speech();
        check(speech != null, "respond: " + question);
        return speech.caption;
    }

    private static void hintBudgetFollowsTheSpeaker() {
        Floor map = new Floor();
        NpcSystem npcs = new NpcSystem(map);
        npcs.spawn(NpcSystem.Kind.HUMAN, -2f, 0f, 0f, 0);
        npcs.spawn(NpcSystem.Kind.HUMAN, 3f, 0f, 0f, 1);
        try (NpcEncounters encounters = new NpcEncounters(npcs, new NpcDialogue(() -> null, (key, request) -> null),
                map::lineClear)) {
            String first = ask(encounters, 0f, 0f, "Где найти рыбака?");
            check(first.startsWith("Мира") && first.contains("причал"), "the nearest NPC gives the actual pier clue: " + first);
            tick(encounters, 1f, 0f, 190);
            String second = ask(encounters, 1f, 0f, "А где меловой круг?");
            check(second.startsWith("Мира") && !second.contains("Decathlon"),
                    "a caption ending and a nearer passerby do not reset the current NPC's allowance: " + second);
            tick(encounters, 1f, 0f, 22);
            check(ask(encounters, 1f, 0f, "До свидания").startsWith("Мира"), "end the conversation with the same person");
            tick(encounters, 1f, 0f, 22);
            String fresh = ask(encounters, 1f, 0f, "Где меловой круг?");
            check(fresh.startsWith("Лев") && fresh.contains("Decathlon"), "a new conversation can have its own clue: " + fresh);
        }
    }

    private static void allDiscoveriesHaveLocalHints() {
        Set<EasterEggProgress.Egg> records = new HashSet<>();
        Set<String> hints = new HashSet<>();
        for (EasterEggCheckpoint checkpoint : EasterEggCheckpoint.values()) {
            check(records.add(checkpoint.egg) && hints.add(checkpoint.hint), "each clue belongs to one discovery");
            NpcAgent.Plan plan = NpcAgent.local(new NpcAgent.Context("Где искать " + checkpoint.label + "?", "", 0,
                    false, false, NpcAgent.Action.TALK));
            check(plan.action == NpcAgent.Action.HINT && plan.egg == checkpoint, "recognizes " + checkpoint.label);
        }
        check(records.size() == EasterEggProgress.Egg.values().length, "the catalogue covers every discovery");
        EasterEggCheckpoint nearPier = NpcAgent.closestUndiscovered(0, -41f, -3.65f, 349f);
        check(nearPier == EasterEggCheckpoint.FISHERMAN, "a general question prefers a nearby discovery");
        check(NpcAgent.closestUndiscovered(nearPier.egg.bit, -41f, -3.65f, 349f) != nearPier,
                "skip found discoveries for an unspecified request");
    }

    private static void onlyTheAddressedActorJumps() {
        Floor map = new Floor();
        NpcSystem npcs = new NpcSystem(map);
        npcs.spawn(NpcSystem.Kind.HUMAN, -2f, 0f, 0f, 0);
        npcs.spawn(NpcSystem.Kind.HUMAN, 3f, 0f, 0f, 1);
        NpcSystem.Actor mira = npcs.actorAt(0), lev = npcs.actorAt(1);
        try (NpcEncounters encounters = new NpcEncounters(npcs, new NpcDialogue(() -> null, (key, request) -> null),
                map::lineClear)) {
            check(ask(encounters, 0f, 0f, "Можешь прыгнуть?").contains("уговори"), "the first request causes hesitation");
            for (int i = 0; i < 24; i++) {
                npcs.step(.05f, 0f, 0f, 0f, true);
                tick(encounters, 0f, 0f, 1);
                check(Math.abs(mira.y) < .001f && Math.abs(lev.y) < .001f, "the first request leaves both on the ground");
            }
            check(ask(encounters, 0f, 0f, "Ну давай").endsWith("Ладно, смотри!"), "the same NPC accepts the second request");
            float peak = 0f;
            for (int i = 0; i < 30; i++) {
                npcs.step(.05f, 0f, 0f, 0f, true);
                tick(encounters, 0f, 0f, 1);
                peak = Math.max(peak, mira.y);
                check(Math.abs(lev.y) < .001f, "an unaddressed NPC never jumps");
            }
            check(peak > .38f && Math.abs(mira.y) < .001f, "the addressed NPC takes off and lands on the floor");
            check(NpcAgent.local(new NpcAgent.Context("Не прыгай", "", 0, false, true, NpcAgent.Action.JUMP)).action
                    != NpcAgent.Action.JUMP, "negative jump request is not a command");
            check(!NpcAgent.permitsJump("Я хочу научиться прыгать", NpcAgent.Action.JUMP)
                    && NpcAgent.permitsJump("Сумеешь оторваться от земли?", NpcAgent.Action.TALK),
                    "a remote jump needs a request directed at the resident");
        }
    }

    private static String remote(NpcEncounters encounters, String phrase, String expected) throws Exception {
        check(encounters.hearPlayer(0f, 0f, 0f, phrase), "accept an online conversation turn");
        long until = System.nanoTime() + TimeUnit.SECONDS.toNanos(2);
        do {
            tick(encounters, 0f, 0f, 1);
            NpcEncounters.Speech speech = encounters.speech();
            if (speech != null && speech.caption.contains(expected)) {
                encounters.pollSpokenReply();
                return speech.caption;
            }
            Thread.sleep(8);
        } while (System.nanoTime() < until);
        throw new AssertionError("missing approved online reply " + expected);
    }

    private static String envelope(String content) throws Exception {
        return new JSONObject().put("choices", new JSONArray().put(new JSONObject().put("finish_reason", "stop")
                .put("message", new JSONObject().put("content", content)))).toString();
    }

    private static void onlinePlansHaveContextAndCannotAddClues() throws Exception {
        Floor map = new Floor();
        NpcSystem npcs = new NpcSystem(map);
        npcs.spawn(NpcSystem.Kind.HUMAN, 3f, 0f, 0f, 0);
        AtomicLong clock = new AtomicLong();
        AtomicInteger calls = new AtomicInteger();
        AtomicReference<JSONObject> sent = new AtomicReference<>();
        AtomicReference<JSONArray> schemaActions = new AtomicReference<>();
        EasterEggProgress discoveries = new EasterEggProgress();
        discoveries.complete(EasterEggProgress.Egg.BOAT);
        NpcDialogue dialogue = new NpcDialogue(() -> "fake-npc-transport-not-a-key", (ignored, request) -> {
            try {
                JSONObject body = new JSONObject(new String(request, StandardCharsets.UTF_8));
                JSONObject text = new JSONObject(body.getJSONArray("messages").getJSONObject(1).getString("content"));
                sent.set(text);
                schemaActions.set(body.getJSONObject("response_format").getJSONObject("json_schema").getJSONObject("schema")
                        .getJSONObject("properties").getJSONObject("action").getJSONArray("enum"));
                int attempt = calls.incrementAndGet();
                if (attempt == 1) return envelope("{\"action\":\"talk\",\"egg\":\"none\",\"tone\":\"warm\","
                        + "\"line\":\"С канала тянет прохладой. Я люблю здесь гулять вечером.\"}");
                if (attempt == 2) return envelope("{\"action\":\"hint\",\"egg\":\"fisherman\",\"tone\":\"warm\",\"line\":\"\"}");
                if (attempt == 3) return envelope("{\"action\":\"hint\",\"egg\":\"chalk_circle\",\"tone\":\"warm\",\"line\":\"\"}");
                return envelope("{\"action\":\"talk\",\"egg\":\"none\",\"tone\":\"warm\","
                        + "\"line\":\"Поищи меловой круг около Decathlon.\"}");
            } catch (Exception failure) {
                throw new java.io.IOException(failure);
            }
        }, clock::get);
        try (NpcEncounters encounters = new NpcEncounters(npcs, dialogue, map::lineClear, discoveries, () -> "Найди Влада")) {
            encounters.setRemoteEnabled(true);
            check(ask(encounters, 0f, 0f, "Удиви меня чем-нибудь").contains("Я тебя слышу") && calls.get() == 0,
                    "the earlier ambient-reply permission does not transmit recognized speech");
            tick(encounters, 0f, 0f, 22);
            encounters.setRemoteEnabled(true, true);
            check(remote(encounters, "Как тут по вечерам?", "С канала тянет прохладой").startsWith("Мира"),
                    "a freeform reply becomes the addressed resident's answer");
            tick(encounters, 0f, 0f, 22);
            clock.addAndGet(TimeUnit.SECONDS.toNanos(4));
            check(remote(encounters, "Тут бывает что-то необычное", "причал").startsWith("Мира"),
                    "a provider can choose a game-owned clue for an unfamiliar turn");
            JSONObject first = sent.get();
            JSONArray eggs = first.getJSONArray("discoveries");
            check(first.getString("resident").equals("Мира") && first.getString("objective").equals("Найди Влада")
                    && first.getString("denis_said").equals("Тут бывает что-то необычное") && eggs.length() == 9,
                    "payload has the addressed resident, current objective, phrase and all nine discoveries");
            check(eggs.getJSONObject(EasterEggCheckpoint.BOAT.ordinal()).getBoolean("discovered"),
                    "payload reflects the saved discovery mask");
            check(first.getJSONArray("recent_dialogue").length() > 0
                    && !first.toString().contains(EasterEggCheckpoint.CHALK_CIRCLE.hint),
                    "a real follow-up has conversation memory without authoritative clue text");
            tick(encounters, 0f, 0f, 22);
            clock.addAndGet(TimeUnit.SECONDS.toNanos(4));
            String refused = remote(encounters, "Что-нибудь ещё", "одну подсказку");
            check(!refused.contains("Decathlon") && sent.get().getBoolean("hint_given")
                    && !schemaActions.get().toString().contains("\"hint\""), "enforce the local per-dialogue policy even on invalid plans");
            tick(encounters, 0f, 0f, 22);
            clock.addAndGet(TimeUnit.SECONDS.toNanos(4));
            check(!remote(encounters, "Расскажи мне что-нибудь ещё", "Расскажи подробнее").contains("Decathlon"),
                    "freeform text cannot carry a second clue");
            check(NpcDialogue.parsePlan(envelope("{\"action\":\"talk\",\"egg\":\"none\",\"tone\":\"warm\",\"line\":\"Привет\",\"extra\":\"Decathlon\"}")) == null,
                    "unexpected fields cannot bypass the response schema");
        }
    }

    private static void acceptedRepliesSurviveTransientCaptions() throws Exception {
        Floor map = new Floor();
        NpcSystem npcs = new NpcSystem(map);
        npcs.spawn(NpcSystem.Kind.HUMAN, 2f, 0f, 0f, 0);
        try (NpcEncounters encounters = new NpcEncounters(npcs, new NpcDialogue(() -> null, (key, body) -> null),
                map::lineClear)) {
            askWithoutPlayback(encounters, 0f, 0f, "Привет");
            tick(encounters, 0f, 0f, 24);
            askWithoutPlayback(encounters, 0f, 0f, "Кто ты?");
            tick(encounters, 0f, 0f, 140);
            check(encounters.speech() == null, "transient display has gone");
            NpcEncounters.Speech first = encounters.pollSpokenReply();
            NpcEncounters.Speech second = encounters.pollSpokenReply();
            check(first != null && first.line.equals("Привет.") && second != null && second.line.startsWith("Я Мира."),
                    "each accepted reply is delivered once in conversation order");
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
                return envelope("{\"action\":\"talk\",\"egg\":\"none\",\"tone\":\"plain\","
                        + "\"line\":\"Слоны живут в Азии и Африке. Они и правда большие.\"}");
            } catch (Exception failure) {
                throw new java.io.IOException(failure);
            }
        });
        try (NpcEncounters encounters = new NpcEncounters(npcs, dialogue, map::lineClear)) {
            encounters.setRemoteEnabled(true, true);
            check(remote(encounters, "Где живут слоны?", "Слоны живут в Азии").startsWith("Мира"),
                    "an ordinary real-world question reaches the model and the factual line is preserved");
            JSONObject request = sent.get();
            check(request.getString("resident").equals("Мира") && request.getString("routine").contains("канала")
                    && request.getString("manner").contains("внимательная"), "the model sees the resident's personal context");
        }
        check(NpcDialogue.parsePlan(envelope("{\"action\":\"talk\",\"egg\":\"none\",\"tone\":\"plain\",\"line\":\"56.\"}")) != null,
                "a numeric answer is accepted for speech");
    }

    public static void main(String[] args) throws Exception {
        hintBudgetFollowsTheSpeaker();
        allDiscoveriesHaveLocalHints();
        onlyTheAddressedActorJumps();
        onlinePlansHaveContextAndCannotAddClues();
        acceptedRepliesSurviveTransientCaptions();
        eachLiveResidentHasABiography();
        streetRepopulationCyclesThroughEveryResident();
        anOrdinaryQuestionCanMentionAnEasterEggTopic();
        check(NpcAgent.local(new NpcAgent.Context("Я здесь впервые, что интересного у вас посмотреть?", "", 0,
                false, false, NpcAgent.Action.TALK)).action == NpcAgent.Action.HINT,
                "a natural question about the district can uncover a clue without saying 'Easter egg'");
        System.out.println("NPC agents: nine grounded clues, one per conversation, consent, scoped plans and a real jump passed.");
    }
}
