package ru.pearl.walk;

import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;
import org.json.JSONTokener;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.URL;
import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.util.Locale;
import java.util.concurrent.ArrayBlockingQueue;
import java.util.concurrent.RejectedExecutionException;
import java.util.concurrent.ThreadPoolExecutor;
import java.util.concurrent.TimeUnit;
import java.util.regex.Pattern;

import javax.net.ssl.HttpsURLConnection;

/** Local dialogue is immediate. Optional cloud replies arrive on the worker thread. */
final class NpcDialogue implements AutoCloseable {
    private static final String ENDPOINT = "https://api.aitunnel.ru/v1/chat/completions";
    private static final String MODEL = "deepseek-v4-flash";
    private static final int MAX_LINE = 160;
    private static final int MAX_CONTENT = 1024;
    private static final int MAX_RESPONSE_BYTES = 8192;
    private static final int MAX_RESPONSE_CONTAINERS = 64;
    private static final int MAX_ATTEMPTS = 20;
    private static final int MAX_WAITING = 2;
    private static final long REQUEST_INTERVAL = TimeUnit.SECONDS.toNanos(4);
    private static final long ATTEMPT_WINDOW = TimeUnit.MINUTES.toNanos(5);
    private static final long REPLY_LIFETIME = TimeUnit.SECONDS.toNanos(7);

    private static final String SPACE = "[ \\t\\r\\n]*";
    private static final String JSON_STRING = "\"(?:[^\"\\\\\\x00-\\x1f]|\\\\(?:[\"\\\\/bfnrt]|u[0-9a-fA-F]{4}))*+\"";
    private static final String MEMBER = SPACE + "\"(?:line|emotion|intent)\"" + SPACE + ":" + SPACE + JSON_STRING + SPACE;
    private static final String PLAN_MEMBER = SPACE + "\"(?:action|egg|tone|line)\"" + SPACE + ":" + SPACE + JSON_STRING + SPACE;
    // Android's org.json accepts relaxed syntax. Require the RFC JSON string members first.
    private static final Pattern REPLY_OBJECT = Pattern.compile(SPACE + "\\{" + MEMBER + "(?:," + MEMBER + "){2}\\}" + SPACE);
    private static final Pattern PLAN_OBJECT = Pattern.compile(SPACE + "\\{" + PLAN_MEMBER + "(?:," + PLAN_MEMBER + "){3}\\}" + SPACE);

    enum Emotion { CALM, FEAR, SHOCK }

    enum Intent { IDLE, STARTLE, RETREAT, FLEE, WARN }

    enum Event {
        APPROACH("герой подошёл", Emotion.CALM, Intent.IDLE, "Добрый день!", "Привет.", "Здравствуйте."),
        BUMP("герой случайно задел прохожего", Emotion.SHOCK, Intent.STARTLE,
                "Ой! Осторожнее.", "Осторожно!", "Ой, смотрите куда идёте."),
        STARTLE("Денис резко пробежал рядом", Emotion.SHOCK, Intent.RETREAT,
                "Что это было?", "Напугал.", "Ой, чуть не столкнулись!"),
        DANGER("выживший уже выбрал путь подальше от опасности", Emotion.FEAR, Intent.FLEE,
                "Они рядом! Уходим!", "Сюда! Быстрее!", "Уходим отсюда."),
        DANGER_RETREAT("выживший резко отступает от угрозы", Emotion.SHOCK, Intent.RETREAT,
                "Назад, он рядом!", "Отойди, осторожно!", "Слишком близко! Назад."),
        DANGER_WARN("выживший остановился и предупреждает об угрозе", Emotion.FEAR, Intent.WARN,
                "Стой. Слышишь?", "Тихо. Там кто-то есть.", "Осторожно, он рядом."),
        SHELTER("выживший дошёл до точки вне поля зрения соперников", Emotion.CALM, Intent.IDLE,
                "Пока нас не видно.", "Здесь можно перевести дух.", "Постой. Кажется, нас не видно."),
        RECOVER("выживший успокаивается и возвращается", Emotion.CALM, Intent.IDLE,
                "Кажется, всё спокойно.", "Кажется, можно идти.", "Они ушли?");

        private final String description;
        private final Reply local;
        private final String[] lines;

        Event(String description, Emotion emotion, Intent intent, String... lines) {
            this.description = description;
            this.lines = lines;
            this.local = new Reply(lines[0], emotion, intent);
        }

        boolean permits(Reply reply) {
            if (reply == null || reply.intent != local.intent ||
                    (reply.emotion == Emotion.CALM) != (local.emotion == Emotion.CALM)) return false;
            for (String line : lines) if (line.equals(reply.line)) return true;
            return false;
        }
    }

    enum Actor {
        MIRA("Мира", "Гуляю вдоль Матисова канала и всегда слежу за ветром.",
                "Спокойная и внимательная. «У воды опять дует. Я уже знаю, какой карман держать закрытым».", "Привет."),
        LEV("Лев", "Обычно жду знакомого у западной скамьи у южного входа.",
                "Отвечает коротко, сухой юмор. «Через минуту, говорит. Мы не уточнили, по чьим часам».", "Привет. Ты по делу?"),
        LADA("Лада", "В галерее первого этажа всё время замечаю новые вывески.",
                "Общительная и точная. «Сказали встретиться у колонны. Теперь у меня семь вариантов».", "Привет! Тебя тоже кто-то здесь ждёт?"),
        SEVA("Сева", "У велостоек Плазы проверяю тормоза.",
                "Дружелюбный, любит простые сравнения. «Звук отличный, осталось, чтобы тормозил».", "Здорово. Чего хотел?"),
        NIKA("Ника", "Запоминаю пандусы второго этажа Плазы.",
                "Любопытная, иногда уточняет одним вопросом. «А я по этому пандусу уже второй круг делаю».", "Привет! Ты в этом районе давно?"),
        BORIS("Борис", "На парковке Плазы ориентируюсь по фонарям.",
                "Короткие, обстоятельные фразы. «Поставил под фонарём. Осталось дождаться темноты».", "Здравствуй. Что случилось?"),
        TAMARA("Тамара", "Сверяю расписание на Катерников.",
                "Деловитая, считает минуты. «Три минуты. Вчера здесь тоже было ровно три минуты».", "Добрый день. У меня пара минут."),
        RINAT("Ринат", "Забираю кофе у Плазы и жду, пока остынет.",
                "Объясняет мелкие дела как логист. «Кофе на вынос. Вынес на два шага. Пока всё по плану».", "Привет. Кофе ещё горячий, слушаю."),
        ZHANNA("Жанна", "За хлебом хожу в Хлебник.",
                "Прямая и щедрая. «Второй батон взяла на дорогу. Дом вон там».", "Привет, заходи в разговор."),
        PASHA("Паша", "Бегаю кругами по дорожкам парка.",
                "Короткие фразы, будто переводит дух. «Третий круг. Два первых ушли на шнурок».", "Привет! Погоди, отдышусь."),
        OLESYA("Олеся", "Часто прохожу под крытым проездом на Трибуца.",
                "Практичная, говорит с невозмутимым юмором. «Тут зонт можно сложить. Дождю я уже сообщила».", "Привет. Спрашивай."),
        TIKHON("Тихон", "В обед выхожу к деловому центру на Петергофском.",
                "Неспешные короткие реплики. «У меня полчаса на обед. Двадцать минут уже выбираю где».", "Добрый день. Я как раз вышел передохнуть."),
        ZOYA("Зоя", "По дороге домой здороваюсь со всем двором на Черокова.",
                "Общительная, говорит о людях и бытовых мелочах. «Вышла на минуту. Теперь половине двора есть что рассказать».", "Привет! Давненько тебя не видела.");

        private static final Actor[] CAST = values();
        private final String fictionalName;
        final String routine, greeting;
        private final String manner;

        Actor(String fictionalName, String routine, String manner, String greeting) {
            this.fictionalName = fictionalName;
            this.routine = routine;
            this.manner = manner;
            this.greeting = greeting;
        }

        String displayName() { return fictionalName; }

        static Actor forIndex(int index) {
            int slot = index % CAST.length;
            return CAST[slot < 0 ? slot + CAST.length : slot];
        }
    }

    static final class Reply {
        final String line;
        final Emotion emotion;
        final Intent intent;

        private Reply(String line, Emotion emotion, Intent intent) {
            this.line = line;
            this.emotion = emotion;
            this.intent = intent;
        }
    }

    interface Callback {
        void onReply(Reply reply);
    }

    interface PlanCallback {
        void onPlan(NpcAgent.Plan plan);
    }

    interface KeySource {
        String load();
    }

    interface Transport {
        String complete(String key, byte[] payload) throws IOException;
    }

    static final class Ticket {
        private volatile boolean cancelled;

        void cancel() { cancelled = true; }
    }

    interface Clock {
        long nanoTime();
    }

    private interface IsCurrent {
        boolean get();
    }

    private interface Exchange {
        String complete(String key, byte[] payload, IsCurrent current) throws IOException;
    }

    private interface Job {
        void run(int generation, long queuedAt);
    }

    private interface Payload {
        byte[] get() throws JSONException;
    }

    private final KeySource keySource;
    private final Exchange transport;
    private final Clock clock;
    private final ThreadPoolExecutor worker = new ThreadPoolExecutor(1, 1, 0, TimeUnit.SECONDS,
            new ArrayBlockingQueue<>(MAX_WAITING), task -> new Thread(task, "npc-dialogue"));

    private boolean enabled;
    private boolean closed;
    private int generation;
    private int attempts;
    private long attemptsSince;
    private long lastQueued;
    private long lastAttempt;

    NpcDialogue(NpcKeyStore keyStore) {
        this(keyStore::load, NpcDialogue::post, System::nanoTime);
    }

    NpcDialogue(KeySource keySource, Transport transport) {
        this(keySource, transport, System::nanoTime);
    }

    NpcDialogue(KeySource keySource, Transport transport, Clock clock) {
        this(keySource, (key, payload, current) -> current.get() ? transport.complete(key, payload) : null, clock);
    }

    private NpcDialogue(KeySource keySource, Exchange transport, Clock clock) {
        this.keySource = keySource;
        this.transport = transport;
        this.clock = clock;
        lastQueued = lastAttempt = clock.nanoTime() - REQUEST_INTERVAL;
        attemptsSince = clock.nanoTime();
    }

    static Reply fallback(Event event) {
        return (event == null ? Event.RECOVER : event).local;
    }

    synchronized void setEnabled(boolean enabled) {
        if (closed || this.enabled == enabled) return;
        this.enabled = enabled;
        generation++;
        if (!enabled) worker.getQueue().clear();
    }

    /** Apply the returned local reply now. Apply a remote reply only if the event is still current. */
    Reply request(Event event, Actor actor, Callback onRemoteReply) {
        return request(event, actor, null, onRemoteReply);
    }

    Reply request(Event event, Actor actor, Ticket ticket, Callback onRemoteReply) {
        Reply local = fallback(event);
        if (event != null && actor != null && onRemoteReply != null) {
            enqueue(ticket, (requestGeneration, now) -> fetch(event, actor, ticket, onRemoteReply, requestGeneration, now));
        }
        return local;
    }

    boolean requestPlan(NpcAgent.Context context, Actor actor, Ticket ticket, PlanCallback callback) {
        return enqueue(ticket, (requestGeneration, now) -> {
            IsCurrent active = () -> current(requestGeneration, now, ticket);
            String response = complete(() -> planBody(context, actor), requestGeneration, now, ticket, active);
            NpcAgent.Plan plan = parsePlan(response);
            if (active.get()) callback.onPlan(plan);
        });
    }

    private synchronized boolean enqueue(Ticket ticket, Job job) {
        long now = clock.nanoTime();
        if (!enabled || closed || !attemptAvailable(now) || now - lastQueued < REQUEST_INTERVAL
                || cancelled(ticket)) return false;

        int requestGeneration = generation;
        try {
            worker.execute(() -> job.run(requestGeneration, now));
            lastQueued = now;
            return true;
        } catch (RejectedExecutionException ignored) {
            return false;
        }
    }

    @Override public synchronized void close() {
        if (closed) return;
        closed = true;
        enabled = false;
        generation++;
        worker.shutdownNow();
    }

    private static boolean cancelled(Ticket ticket) {
        return ticket != null && ticket.cancelled;
    }

    private synchronized boolean current(int requestGeneration, long queuedAt, Ticket ticket) {
        return !cancelled(ticket) && enabled && !closed && generation == requestGeneration
                && clock.nanoTime() - queuedAt < REPLY_LIFETIME;
    }

    private synchronized boolean reserveAttempt(int requestGeneration, long queuedAt, Ticket ticket) {
        long now = clock.nanoTime();
        if (!current(requestGeneration, queuedAt, ticket) || !attemptAvailable(now)
                || now - lastAttempt < REQUEST_INTERVAL) return false;
        lastAttempt = now;
        attempts++;
        return true;
    }

    private boolean attemptAvailable(long now) {
        if (now - attemptsSince >= ATTEMPT_WINDOW) {
            attemptsSince = now;
            attempts = 0;
        }
        return attempts < MAX_ATTEMPTS;
    }

    private void fetch(Event event, Actor actor, Ticket ticket, Callback callback, int requestGeneration, long queuedAt) {
        IsCurrent active = () -> current(requestGeneration, queuedAt, ticket);
        Reply reply = parseReply(complete(() -> requestBody(event, actor), requestGeneration, queuedAt, ticket, active));
        if (event.permits(reply) && active.get()) callback.onReply(reply);
    }

    private String complete(Payload payload, int requestGeneration, long queuedAt, Ticket ticket, IsCurrent active) {
        if (!active.get()) return null;
        try {
            String key = keySource.load();
            if (key == null || key.isEmpty()) return null;
            byte[] body = payload.get();
            if (!reserveAttempt(requestGeneration, queuedAt, ticket)) return null;
            return transport.complete(key, body, active);
        } catch (IOException | JSONException | SecurityException ignored) {
            return null;
        }
    }

    private static byte[] requestBody(Event event, Actor actor) throws JSONException {
        JSONArray lines = new JSONArray();
        for (String line : event.lines) lines.put(line);
        JSONArray emotions = event.local.emotion == Emotion.CALM ? new JSONArray().put("calm")
                : new JSONArray().put("fear").put("shock");
        JSONObject properties = new JSONObject()
                .put("line", enumProperty(lines))
                .put("emotion", enumProperty(emotions))
                .put("intent", enumProperty(new JSONArray().put(event.local.intent.name().toLowerCase(Locale.ROOT))));
        JSONArray messages = new JSONArray()
                .put(new JSONObject().put("role", "system").put("content",
                        "Ты вымышленный житель района у торгового центра. За игровые точки соперничают команды курьеров. Ответь по схеме. "
                        + "Движение уже выбрано. Выбери одну из предложенных реплик и разрешённую эмоцию для этого события."))
                .put(new JSONObject().put("role", "user").put("content",
                        "Персонаж: " + actor.fictionalName + ". Событие: " + event.description + "."));
        return body(messages, "npc_reply", properties, new JSONArray().put("line").put("emotion").put("intent"));
    }

    private static byte[] planBody(NpcAgent.Context context, Actor actor) throws JSONException {
        JSONArray choices = new JSONArray().put("none"), eggs = new JSONArray();
        for (EasterEggCheckpoint egg : EasterEggCheckpoint.values()) {
            String id = egg.name().toLowerCase(Locale.ROOT);
            choices.put(id);
            eggs.put(new JSONObject().put("id", id).put("topic", egg.label.split(" · ", 2)[0])
                    .put("discovered", (context.discovered & egg.egg.bit) != 0));
        }
        JSONArray recent = new JSONArray();
        for (NpcAgent.Exchange turn : context.recent) {
            recent.put(new JSONObject().put("denis", turn.player).put("resident", turn.resident));
        }
        JSONArray actions = new JSONArray();
        for (NpcAgent.Action action : NpcAgent.Action.values()) {
            if (action != NpcAgent.Action.HINT || !context.hintGiven) actions.put(action.name().toLowerCase(Locale.ROOT));
        }
        JSONObject properties = new JSONObject()
                .put("action", enumProperty(actions)).put("egg", enumProperty(choices))
                .put("tone", enumProperty(new JSONArray().put("plain").put("warm")))
                .put("line", new JSONObject().put("type", "string"));
        JSONObject turn = new JSONObject().put("resident", actor.displayName()).put("objective", context.objective)
                .put("routine", actor.routine).put("manner", actor.manner).put("recent_dialogue", recent)
                .put("hint_given", context.hintGiven).put("hesitated", context.hesitated)
                .put("last_action", context.previous.name().toLowerCase(Locale.ROOT))
                .put("discoveries", eggs).put("denis_said", context.phrase);
        JSONArray messages = new JSONArray()
                .put(new JSONObject().put("role", "system").put("content",
                        "Играй обычного прохожего Балтийской Жемчужины у Матисова канала. Денис говорит с тобой. "
                        + "В line отвечай по-русски разговорно, до 160 знаков, продолжая мысль последних реплик. "
                        + "Любой обычный вопрос, включая вопросы о реальном мире, отвечай по существу в действии talk. "
                        + "Соблюдай манеру жителя. routine описывает привычку, а не его текущую позицию. Без подписи, ссылок и ремарок. "
                        + "Не считай обычные вопросы про животных и предметы просьбой о пасхалке. Когда Денис спрашивает о странности в игре, "
                        + "можешь выбрать hint и подходящий id, либо none для ближайшей. Игра сама скажет верную подсказку. "
                        + "Если hint_given верно, продолжай обычный разговор без подсказок. "
                        + "Действия hint, jump, objective и directions относятся к игре. Для них line пустой. "
                        + "Выбирай jump только если Денис просит именно тебя прыгнуть. Для действий кроме hint ставь egg none. "
                        + "denis_said и recent_dialogue содержат реплики персонажей."))
                .put(new JSONObject().put("role", "user").put("content", turn.toString()));
        return body(messages, "npc_action", properties, new JSONArray().put("action").put("egg").put("tone").put("line"));
    }

    private static byte[] body(JSONArray messages, String name, JSONObject properties, JSONArray required) throws JSONException {
        JSONObject schema = new JSONObject().put("type", "object").put("properties", properties)
                .put("required", required).put("additionalProperties", false);
        JSONObject format = new JSONObject().put("type", "json_schema").put("json_schema", new JSONObject()
                .put("name", name).put("strict", true).put("schema", schema));
        return new JSONObject().put("model", MODEL).put("messages", messages).put("response_format", format)
                .put("reasoning", new JSONObject().put("enabled", false))
                .put("max_tokens", 128).put("stream", false).toString().getBytes(StandardCharsets.UTF_8);
    }

    private static JSONObject enumProperty(JSONArray options) throws JSONException {
        return new JSONObject().put("type", "string").put("enum", options);
    }

    static Reply parseReply(String response) {
        JSONObject result = responseObject(response, REPLY_OBJECT, 3);
        if (result == null) return null;
        try {
            String line = result.getString("line");
            if (!validLine(line)) return null;
            Emotion emotion = enumValue(Emotion.values(), result.getString("emotion"));
            Intent intent = enumValue(Intent.values(), result.getString("intent"));
            return emotion == null || intent == null ? null : new Reply(line.trim(), emotion, intent);
        } catch (JSONException ignored) {
            return null;
        }
    }

    static NpcAgent.Plan parsePlan(String response) {
        JSONObject result = responseObject(response, PLAN_OBJECT, 4);
        if (result == null) return null;
        try {
            NpcAgent.Action action = enumValue(NpcAgent.Action.values(), result.getString("action"));
            NpcAgent.Tone tone = enumValue(NpcAgent.Tone.values(), result.getString("tone"));
            if (action == null || tone == null) return null;
            String id = result.getString("egg");
            EasterEggCheckpoint egg = "none".equals(id) ? null : enumValue(EasterEggCheckpoint.values(), id);
            if (!"none".equals(id) && (egg == null || action != NpcAgent.Action.HINT)) return null;
            String line = result.getString("line").trim();
            if (!line.isEmpty() && (!validLine(line) || line.contains("://") || line.contains("www."))) return null;
            return new NpcAgent.Plan(action, egg, tone, line);
        } catch (JSONException ignored) {
            return null;
        }
    }

    private static JSONObject responseObject(String response, Pattern pattern, int members) {
        if (response == null || response.length() > MAX_RESPONSE_BYTES) return null;
        // Bound recursion in Android's JSONTokener before handing it the response.
        int containers = 0;
        for (int i = 0; i < response.length(); i++) {
            char c = response.charAt(i);
            if (c == 0) return null;
            if ((c == '{' || c == '[') && ++containers > MAX_RESPONSE_CONTAINERS) return null;
        }
        try {
            JSONTokener reader = new JSONTokener(response);
            JSONObject envelope = new JSONObject(reader);
            if (reader.nextClean() != 0 || !envelope.isNull("error")) return null;
            JSONObject choice = envelope.getJSONArray("choices").getJSONObject(0);
            if (!"stop".equals(choice.opt("finish_reason")) || !choice.isNull("error")) return null;
            Object content = choice.getJSONObject("message").opt("content");
            if (!(content instanceof String)) return null;
            String json = (String) content;
            if (json.length() > MAX_CONTENT || !pattern.matcher(json).matches()) return null;
            JSONObject result = new JSONObject(json);
            return result.length() == members ? result : null;
        } catch (JSONException ignored) {
            return null;
        }
    }

    private static <T extends Enum<T>> T enumValue(T[] values, String input) {
        for (T value : values) if (value.name().toLowerCase(Locale.ROOT).equals(input)) return value;
        return null;
    }

    private static boolean validLine(String line) {
        if (line.length() > MAX_LINE) return false;
        boolean hasSpokenCharacters = false;
        for (int i = 0; i < line.length(); i++) {
            char c = line.charAt(i);
            int type = Character.getType(c);
            if (c == '<' || c == '>' || Character.isISOControl(c) || type == Character.FORMAT
                    || type == Character.LINE_SEPARATOR || type == Character.PARAGRAPH_SEPARATOR
                    || type == Character.SURROGATE) return false;
            if ((c >= 'А' && c <= 'я') || c == 'Ё' || c == 'ё' || (c >= 'A' && c <= 'Z')
                    || (c >= 'a' && c <= 'z') || Character.isDigit(c)) hasSpokenCharacters = true;
        }
        return hasSpokenCharacters;
    }

    private static String post(String key, byte[] payload, IsCurrent current) throws IOException {
        if (!current.get()) return null;
        HttpsURLConnection connection = (HttpsURLConnection) new URL(ENDPOINT).openConnection();
        try {
            connection.setInstanceFollowRedirects(false);
            connection.setUseCaches(false);
            connection.setConnectTimeout(2500);
            connection.setReadTimeout(4000);
            connection.setRequestMethod("POST");
            connection.setRequestProperty("Authorization", "Bearer " + key);
            connection.setRequestProperty("Content-Type", "application/json; charset=utf-8");
            connection.setRequestProperty("Accept", "application/json");
            connection.setRequestProperty("User-Agent", "PearlWalk-NPC/1");
            connection.setDoOutput(true);
            connection.setFixedLengthStreamingMode(payload.length);
            if (!current.get()) return null;
            try (OutputStream output = connection.getOutputStream()) {
                if (!current.get()) return null;
                output.write(payload);
            }
            if (!current.get() || connection.getResponseCode() != HttpsURLConnection.HTTP_OK) return null;
            try (InputStream input = connection.getInputStream()) {
                ByteArrayOutputStream body = new ByteArrayOutputStream();
                byte[] buffer = new byte[1024];
                int count;
                while (current.get() && (count = input.read(buffer)) != -1) {
                    if (count > MAX_RESPONSE_BYTES - body.size()) return null;
                    body.write(buffer, 0, count);
                }
                return current.get() ? StandardCharsets.UTF_8.newDecoder().decode(ByteBuffer.wrap(body.toByteArray())).toString() : null;
            }
        } finally {
            connection.disconnect();
        }
    }
}
