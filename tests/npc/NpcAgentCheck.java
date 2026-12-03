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
        EasterEggProgress discoveries = discoveriesExcept(EasterEggProgress.Egg.FISHERMAN);
        AtomicInteger calls = new AtomicInteger();
        NpcDialogue dialogue = scripted(calls, request -> {
            JSONObject context = turn(request);
            switch (calls.get()) {
                case 1:
                    check(context.getJSONObject("available_hint").getString("id").equals("fisherman"), "assign the only remaining hint");
                    return plan("talk", "fisherman", "Тут тихо утром.", "Если пойдёшь гулять, поговори с рыбаком на причале.");
                case 2:
                    check(context.isNull("available_hint") && context.getBoolean("hint_given"), "same speaker already gave a hint");
                    return plan("talk", "none", "У меня на районе есть любимая лавочка.");
                case 3: return plan("goodbye", "none", "Хорошей прогулки, Денис.");
                default:
                    check(context.getJSONObject("available_hint").getString("id").equals("fisherman"), "new speaker has an allowance");
                    return plan("talk", "fisherman", "Привет, Денис!", "У канала поговори с рыбаком.");
            }
        });
        try (NpcEncounters encounters = new NpcEncounters(npcs, dialogue, map::lineClear, discoveries, () -> "")) {
            encounters.setRemoteEnabled(true, true);
            String first = ask(encounters, 0f, 0f, "Как тут утром?");
            check(first.startsWith("Мира") && first.endsWith("Тут тихо утром."), "the ordinary reply stays intact");
            NpcEncounters.Speech firstHint = encounters.pollSpokenReply();
            check(firstHint != null && firstHint.line.endsWith("рыбаком на причале."), "the hint follows the reply");
            encounters.pollSpokenReply();
            tick(encounters, 1f, 0f, 190);
            String second = ask(encounters, 1f, 0f, "А тебе тут нравится?");
            check(second.startsWith("Мира") && second.endsWith("есть любимая лавочка."),
                    "a nearer passerby and an expired caption do not reset the established conversation");
            check(encounters.pollSpokenReply() == null, "no more than one hint per conversation");
            check(ask(encounters, 1f, 0f, "До свидания").endsWith("Хорошей прогулки, Денис."),
                    "the model writes the farewell before closing the conversation");
            String fresh = ask(encounters, 1f, 0f, "Привет.");
            NpcEncounters.Speech freshHint = encounters.pollSpokenReply();
            check(fresh.startsWith("Лев") && freshHint != null && freshHint.caption.startsWith("Лев") && calls.get() == 4,
                    "the next resident gets a new allowance");
        }
    }

    private static EasterEggProgress discoveriesExcept(EasterEggProgress.Egg remaining) {
        EasterEggProgress progress = new EasterEggProgress();
        for (EasterEggProgress.Egg egg : EasterEggProgress.Egg.values()) {
            if (egg != remaining) progress.complete(egg);
        }
        return progress;
    }

    private static void randomHintIsGroundedAndSticky() {
        Set<EasterEggProgress.Egg> records = new HashSet<>();
        Set<String> hints = new HashSet<>();
        java.util.Random random = new java.util.Random(547L);
        for (EasterEggCheckpoint checkpoint : EasterEggCheckpoint.values()) {
            check(records.add(checkpoint.egg) && hints.add(checkpoint.hint), "each clue belongs to one discovery");
            check(NpcAgent.pickHint(null, discoveriesExcept(checkpoint.egg).mask(), random) == checkpoint,
                    "draw the single available fact for " + checkpoint.label);
        }
        check(records.size() == EasterEggProgress.Egg.values().length, "the catalogue covers every discovery");
        Set<EasterEggCheckpoint> draw = new HashSet<>();
        for (int i = 0; i < 100; i++) draw.add(NpcAgent.pickHint(null, 0, random));
        check(draw.size() == records.size(), "seeded draws reach each possible clue");
        EasterEggCheckpoint selected = NpcAgent.pickHint(null, 0, random);
        check(NpcAgent.pickHint(selected, 0, random) == selected, "keep the assigned clue while it is undiscovered");
        check(NpcAgent.pickHint(selected, selected.egg.bit, random) != selected, "replace a clue completed during a conversation");
        check(NpcAgent.pickHint(null, discoveriesExcept(null).mask(), random) == null, "an exhausted catalogue has no clue");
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
        return plan(action, egg, line, "");
    }

    private static String plan(String action, String egg, String line, String hint) throws Exception {
        return plan(action, egg, line, hint, "");
    }

    private static String plan(String action, String egg, String line, String hint, String remember) throws Exception {
        return envelope(new JSONObject().put("action", action).put("egg", egg)
                .put("line", line).put("hint", hint).put("remember", remember).toString());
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
        AtomicReference<JSONArray> schemaEggs = new AtomicReference<>();
        EasterEggProgress discoveries = discoveriesExcept(EasterEggProgress.Egg.FISHERMAN);
        String firstReply = "С канала тянет прохладой. Я люблю здесь гулять вечером.";
        String firstHint = "Раз уж о прогулках, к рыбаку спустись на причал у канала.";
        NpcDialogue dialogue = scripted(calls, request -> {
            sent.set(turn(request));
            schemaEggs.set(request.getJSONObject("response_format").getJSONObject("json_schema").getJSONObject("schema")
                    .getJSONObject("properties").getJSONObject("egg").getJSONArray("enum"));
            switch (calls.get()) {
                case 1: return plan("talk", "none", firstReply);
                case 2: return plan("talk", "fisherman", "У канала приятно гулять и днём.", firstHint);
                case 3: return plan("talk", "chalk_circle", "Пожалуй, на сегодня хватит советов.", "Поищи меловой круг около Decathlon.");
                case 4: return plan("talk", "none", "Поищи меловой круг около Decathlon.");
                default: return plan("talk", "none", "Я уже подсказала, зато могу рассказать про район.");
            }
        });
        try (NpcEncounters encounters = new NpcEncounters(npcs, dialogue, map::lineClear, discoveries, () -> "Найди Влада")) {
            encounters.setRemoteEnabled(true);
            check(!encounters.hearPlayer(0f, 0f, 0f, "Удиви меня чем-нибудь") && calls.get() == 0,
                    "ambient reply permission does not transmit recognized speech");
            encounters.setRemoteEnabled(true, true);
            check(ask(encounters, 0f, 0f, "Как тут по вечерам?").endsWith(firstReply),
                    "a freeform reply does not require an immediate hint");
            String assignment = sent.get().getJSONObject("available_hint").getString("id");
            check(encounters.pollSpokenReply() == null, "no hint has been delivered if the model leaves it empty");
            check(ask(encounters, 0f, 0f, "А что делать на прогулке днём?").endsWith("У канала приятно гулять и днём."),
                    "the model answers the follow-up before bringing up the clue");
            NpcEncounters.Speech aside = encounters.pollSpokenReply();
            check(aside != null && aside.line.equals(firstHint), "the model can naturally introduce the assigned clue later");
            JSONObject first = sent.get();
            JSONArray eggs = first.getJSONArray("discoveries");
            check(first.getString("resident").equals("Мира") && first.getString("objective").equals("Найди Влада")
                    && first.getString("denis_said").equals("А что делать на прогулке днём?") && eggs.length() == 9,
                    "payload has the addressed resident, current objective, phrase and discovery states");
            check(eggs.getJSONObject(EasterEggCheckpoint.BOAT.ordinal()).getBoolean("discovered"),
                    "payload reflects the saved discovery mask");
            check(first.getJSONArray("recent_dialogue").length() == 1
                    && first.getJSONObject("available_hint").getString("id").equals(assignment)
                    && first.getJSONObject("available_hint").getString("fact").equals(EasterEggCheckpoint.FISHERMAN.hint)
                    && !first.toString().contains(EasterEggCheckpoint.CHALK_CIRCLE.hint),
                    "a follow-up has memory and the same authorized clue");
            check(ask(encounters, 0f, 0f, "А меловой круг?").endsWith("на сегодня хватит советов."),
                    "a valid ordinary reply survives an extra unapproved hint");
            check(encounters.pollSpokenReply() == null && sent.get().getBoolean("hint_given")
                    && sent.get().isNull("available_hint") && schemaEggs.get().length() == 1
                    && !sent.get().getJSONArray("recent_dialogue").toString().contains("к рыбаку спустись"),
                    "do not deliver a second hint or include the first hint in subsequent prompts");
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
                return plan("talk", "none", "Слоны живут в Азии и Африке. Они и правда большие.");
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

    private static void recipeComesBeforeTheOptionalHint() throws Exception {
        Floor map = new Floor();
        NpcSystem npcs = new NpcSystem(map);
        npcs.spawn(NpcSystem.Kind.HUMAN, 2f, 0f, 0f, 0);
        EasterEggProgress discoveries = discoveriesExcept(EasterEggProgress.Egg.BOAT);
        String recipe = "Обжарь лук и перец, добавь чеснок, зиру и паприку. Влей банку томатов, посоли и туши 10 минут. "
                + "Сделай три лунки, разбей в них яйца и накрой на 5–7 минут, пока белок схватится. Подавай с хлебом.";
        String hint = "После такого завтрака я бы прогулялась к каналу у Плазы. Там можно сесть в лодку с попутчицей.";
        AtomicInteger calls = new AtomicInteger();
        NpcDialogue dialogue = scripted(calls, request -> {
            check("boat".equals(turn(request).getJSONObject("available_hint").getString("id")),
                    "the model gets the remaining undiscovered encounter");
            return plan("talk", "boat", recipe, hint);
        });
        try (NpcEncounters encounters = new NpcEncounters(npcs, dialogue, map::lineClear, discoveries, () -> "")) {
            encounters.setRemoteEnabled(true, true);
            askWithoutPlayback(encounters, 0f, 0f, "Как приготовить шакшуку?");
            NpcEncounters.Speech first = encounters.pollSpokenReply();
            NpcEncounters.Speech second = encounters.pollSpokenReply();
            check(first != null && first.line.equals(recipe), "read the complete recipe first");
            check(second != null && second.line.equals(hint) && second.actor == first.actor,
                    "the same resident then voices the contextual hint");
            check(calls.get() == 1 && encounters.pollSpokenReply() == null, "one request with one optional hint");
        }
    }

    private static void remembersAConversationAfterWalkingAway() throws Exception {
        Floor map = new Floor();
        NpcSystem npcs = new NpcSystem(map);
        npcs.spawn(NpcSystem.Kind.HUMAN, 2f, 0f, 0f, 0);
        AtomicReference<JSONObject> last = new AtomicReference<>();
        AtomicReference<NpcAgent.Story> stage = new AtomicReference<>(
                NpcAgent.Story.fromBirthday(BirthdayScenario.Stage.VLAD, false));
        AtomicInteger calls = new AtomicInteger();
        NpcDialogue dialogue = scripted(calls, request -> {
            last.set(turn(request));
            String note = calls.get() == 1 ? "Я люблю велопрогулки." : "";
            return plan("talk", "none", "Поняла.", "", note);
        });
        try (NpcEncounters encounters = new NpcEncounters(npcs, dialogue, map::lineClear,
                new EasterEggProgress(), new NpcMemory(), stage::get)) {
            encounters.setRemoteEnabled(true, true);
            ask(encounters, 0f, 0f, "Я люблю велопрогулки.");
            JSONObject first = last.get().getJSONObject("birthday");
            check(first.getInt("friends_found") == 0 && first.getJSONArray("known_events").length() == 0,
                    "the initial stage does not reveal encounters that have not happened");
            tick(encounters, 12f, 0f, 5);
            stage.set(NpcAgent.Story.fromBirthday(BirthdayScenario.Stage.CLINIC_BENCH, true));
            ask(encounters, 0f, 0f, "Помнишь, чем я увлекаюсь?");
            JSONObject second = last.get();
            JSONArray history = second.getJSONArray("recent_dialogue");
            check(history.length() == 1 && history.getJSONObject(0).getString("denis").equals("Я люблю велопрогулки."),
                    "a resident remembers the previous meeting after Denis walks away");
            check(second.getJSONArray("remembered_from_denis").getString(0).equals("Я люблю велопрогулки."),
                    "the person receives their own durable note about Denis");
            JSONObject chapter = second.getJSONObject("birthday");
            check(chapter.getString("stage").equals("clinic_bench") && chapter.getInt("friends_found") == 2
                    && chapter.getString("interaction").equals("Попробовать разбудить")
                    && chapter.getJSONArray("known_events").getString(1).contains("нагрудном кармане"),
                    "the sent stage, actionable landmark and story facts come from the current game");
            check(!chapter.toString().contains("Артём уже проснулся"), "future events are not supplied to the model");
        }
    }

    private static void savedMemoryIsBoundedAndPrivateToOneResident() {
        java.util.Map<String, String> saved = new java.util.HashMap<>();
        NpcMemory memory = new NpcMemory(saved::get, saved::put);
        NpcDialogue.Actor mira = NpcDialogue.Actor.MIRA;
        NpcDialogue.Actor lev = NpcDialogue.Actor.LEV;
        String preference = "Я люблю велопрогулки.";
        memory.remember(mira, preference, new NpcAgent.Plan(NpcAgent.Action.TALK, null, "Поняла.", "", preference));
        for (int i = 0; i < 8; i++) {
            memory.remember(mira, "Следующая тема " + i, new NpcAgent.Plan(NpcAgent.Action.TALK, null, "Хорошо.", "", ""));
        }
        memory.remember(lev, "Мне нравится прогулка утром.",
                new NpcAgent.Plan(NpcAgent.Action.TALK, null, "Понял.", "", "Я живу на крыше."));
        NpcMemory restored = new NpcMemory(saved::get, saved::put);
        check(restored.recall(mira).turns.size() == 6 && restored.recall(mira).notes.equals(java.util.List.of(preference)),
                "remember important player words across reloads after older turns roll off");
        check(restored.recall(lev).turns.size() == 1 && restored.recall(lev).notes.isEmpty(),
                "profiles stay separate and invented notes are dropped");
        saved.put(mira.name(), "{invalid");
        check(new NpcMemory(saved::get, saved::put).recall(mira).turns.isEmpty(), "recover from a corrupt memory entry");
    }

    private static void providerFailureIsAStatusAndDoesNotBecomeMemory() throws Exception {
        Floor map = new Floor();
        NpcSystem npcs = new NpcSystem(map);
        npcs.spawn(NpcSystem.Kind.HUMAN, 2f, 0f, 0f, 0);
        NpcMemory memory = new NpcMemory();
        NpcDialogue dialogue = new NpcDialogue(() -> "test-transport", (ignored, bytes) -> {
            throw new java.net.HttpRetryException("AITunnel", 402);
        });
        try (NpcEncounters encounters = new NpcEncounters(npcs, dialogue, map::lineClear,
                new EasterEggProgress(), memory, () -> new NpcAgent.Story(""))) {
            encounters.setRemoteEnabled(true, true);
            check(encounters.hearPlayer(0f, 0f, 0f, "Привет."), "request accepted");
            settle(encounters, 0f, 0f);
            check(encounters.pollSpokenReply() == null && encounters.voiceStatus().contains("HTTP 402"),
                    "a provider rejection appears only as a diagnostic");
            check(memory.recall(NpcDialogue.Actor.MIRA).turns.isEmpty(), "failed requests are not remembered");
        }
    }

    public static void main(String[] args) throws Exception {
        remembersAConversationAfterWalkingAway();
        savedMemoryIsBoundedAndPrivateToOneResident();
        providerFailureIsAStatusAndDoesNotBecomeMemory();
        recipeComesBeforeTheOptionalHint();
        onlyProviderTextIsSpoken();
        hintBudgetFollowsTheSpeaker();
        randomHintIsGroundedAndSticky();
        onlyTheAddressedActorJumps();
        onlinePlansHaveContextAndCannotAddClues();
        acceptedRepliesSurviveTransientCaptions();
        eachLiveResidentHasABiography();
        streetRepopulationCyclesThroughEveryResident();
        anOrdinaryQuestionCanMentionAnEasterEggTopic();
        System.out.println("NPC agents: open-topic replies, random sticky clues, two-part speech, memory, permission and a physical jump passed.");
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
