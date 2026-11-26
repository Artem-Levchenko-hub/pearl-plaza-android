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
    private static final String MODEL = "deepseek-v4.1-flash";
    private static final int MAX_LINE = 120;
    private static final int MAX_CONTENT = 1024;
    private static final int MAX_RESPONSE_BYTES = 8192;
    private static final int MAX_RESPONSE_CONTAINERS = 64;
    private static final int MAX_ATTEMPTS = 20;
    private static final int MAX_WAITING = 2;
    private static final long REQUEST_INTERVAL = TimeUnit.SECONDS.toNanos(4);
    private static final long REPLY_LIFETIME = TimeUnit.SECONDS.toNanos(7);

    private static final String SPACE = "[ \\t\\r\\n]*";
    private static final String JSON_STRING = "\"(?:[^\"\\\\\\x00-\\x1f]|\\\\(?:[\"\\\\/bfnrt]|u[0-9a-fA-F]{4}))*+\"";
    private static final String MEMBER = SPACE + "\"(?:line|emotion|intent)\"" + SPACE + ":" + SPACE + JSON_STRING + SPACE;
    // Android's org.json accepts relaxed syntax. Require three RFC JSON string members first.
    private static final Pattern REPLY_OBJECT = Pattern.compile(SPACE + "\\{" + MEMBER + "(?:," + MEMBER + "){2}\\}" + SPACE);

    enum Emotion { CALM, FEAR, SHOCK }

    enum Intent { IDLE, STARTLE, RETREAT, FLEE, WARN }

    enum Event {
        APPROACH("герой подошёл", "Добрый день!", Emotion.CALM, Intent.IDLE),
        BUMP("герой случайно задел прохожего", "Ой! Осторожнее.", Emotion.SHOCK, Intent.STARTLE),
        STARTLE("прохожий услышал внезапный громкий звук", "Что это было?", Emotion.SHOCK, Intent.RETREAT),
        PANIC("прохожий сильно испугался громкого звука", "Лучше отойду отсюда.", Emotion.FEAR, Intent.FLEE),
        DANGER("прохожий заметил зомби рядом с укрытием", "Они рядом! Уходим!", Emotion.FEAR, Intent.FLEE),
        SHELTER("выживший заметил Дениса у входа в укрытие", "Денис, здесь пока тихо.", Emotion.CALM, Intent.IDLE),
        RECOVER("прохожий успокаивается", "Кажется, всё спокойно.", Emotion.CALM, Intent.IDLE);

        private final String description;
        private final Reply local;

        Event(String description, String line, Emotion emotion, Intent intent) {
            this.description = description;
            this.local = new Reply(line, emotion, intent);
        }
    }

    enum Actor {
        MIRA("Мира"), LEV("Лев"), LADA("Лада"), SEVA("Сева"), NIKA("Ника");

        private static final Actor[] CAST = values();
        private final String fictionalName;

        Actor(String fictionalName) {
            this.fictionalName = fictionalName;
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

    interface KeySource {
        String load();
    }

    interface Transport {
        String complete(String key, byte[] payload) throws IOException;
    }

    private final KeySource keySource;
    private final Transport transport;
    private final ThreadPoolExecutor worker = new ThreadPoolExecutor(1, 1, 0, TimeUnit.SECONDS,
            new ArrayBlockingQueue<>(MAX_WAITING), task -> new Thread(task, "npc-dialogue"));

    private boolean enabled;
    private boolean closed;
    private int generation;
    private int attempts;
    private long lastQueued = System.nanoTime() - REQUEST_INTERVAL;
    private long lastAttempt = lastQueued;

    NpcDialogue(NpcKeyStore keyStore) {
        this(keyStore::load, NpcDialogue::post);
    }

    NpcDialogue(KeySource keySource, Transport transport) {
        this.keySource = keySource;
        this.transport = transport;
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
    synchronized Reply request(Event event, Actor actor, Callback onRemoteReply) {
        Reply local = fallback(event);
        long now = System.nanoTime();
        if (!enabled || closed || attempts >= MAX_ATTEMPTS || now - lastQueued < REQUEST_INTERVAL
                || event == null || actor == null || onRemoteReply == null) return local;

        int requestGeneration = generation;
        try {
            worker.execute(() -> fetch(event, actor, onRemoteReply, requestGeneration, now));
            lastQueued = now;
        } catch (RejectedExecutionException ignored) {
            // The bounded queue is full. The local reply still takes effect.
        }
        return local;
    }

    @Override public synchronized void close() {
        if (closed) return;
        closed = true;
        enabled = false;
        generation++;
        worker.shutdownNow();
    }

    private synchronized boolean current(int requestGeneration, long queuedAt) {
        return enabled && !closed && generation == requestGeneration
                && System.nanoTime() - queuedAt < REPLY_LIFETIME;
    }

    private synchronized boolean reserveAttempt(int requestGeneration, long queuedAt) {
        long now = System.nanoTime();
        if (!current(requestGeneration, queuedAt) || attempts >= MAX_ATTEMPTS
                || now - lastAttempt < REQUEST_INTERVAL) return false;
        lastAttempt = now;
        attempts++;
        return true;
    }

    private void fetch(Event event, Actor actor, Callback callback, int requestGeneration, long queuedAt) {
        if (!current(requestGeneration, queuedAt)) return;
        Reply reply;
        try {
            String key = keySource.load();
            if (key == null) return;
            byte[] payload = requestBody(event, actor);
            if (!reserveAttempt(requestGeneration, queuedAt)) return;
            reply = parseReply(transport.complete(key, payload));
        } catch (IOException | JSONException | SecurityException ignored) {
            return;
        }
        if (reply != null && current(requestGeneration, queuedAt)) callback.onReply(reply);
    }

    private static byte[] requestBody(Event event, Actor actor) throws JSONException {
        JSONObject properties = new JSONObject()
                .put("line", new JSONObject().put("type", "string").put("description", "Одна короткая фраза на русском"))
                .put("emotion", enumProperty(Emotion.values()))
                .put("intent", enumProperty(Intent.values()));
        JSONObject schema = new JSONObject().put("type", "object").put("properties", properties)
                .put("required", new JSONArray().put("line").put("emotion").put("intent"))
                .put("additionalProperties", false);
        JSONObject format = new JSONObject().put("type", "json_schema").put("json_schema", new JSONObject()
                .put("name", "npc_reply").put("strict", true).put("schema", schema));
        JSONArray messages = new JSONArray()
                .put(new JSONObject().put("role", "system").put("content",
                        "Ты вымышленный выживший в районе у торгового центра. В игровом мире появились зомби. Ответь по схеме. "
                        + "Реплика по-русски, максимум 120 знаков, одной строкой, без угроз, брани и ссылок. "
                        + "Выбери эмоцию и намерение, подходящие событию. flee означает отойти в безопасное место."))
                .put(new JSONObject().put("role", "user").put("content",
                        "Персонаж: " + actor.fictionalName + ". Событие: " + event.description + "."));
        return new JSONObject().put("model", MODEL).put("messages", messages).put("response_format", format)
                .put("reasoning", new JSONObject().put("enabled", false))
                .put("max_tokens", 96).put("stream", false).toString().getBytes(StandardCharsets.UTF_8);
    }

    private static JSONObject enumProperty(Enum<?>[] options) throws JSONException {
        JSONArray values = new JSONArray();
        for (Enum<?> option : options) values.put(option.name().toLowerCase(Locale.ROOT));
        return new JSONObject().put("type", "string").put("enum", values);
    }

    static Reply parseReply(String response) {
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
            if (json.length() > MAX_CONTENT || !REPLY_OBJECT.matcher(json).matches()) return null;
            JSONObject result = new JSONObject(json);
            if (result.length() != 3) return null;
            String line = result.getString("line");
            if (!validLine(line)) return null;
            Emotion emotion = enumValue(Emotion.values(), result.getString("emotion"));
            Intent intent = enumValue(Intent.values(), result.getString("intent"));
            return emotion == null || intent == null ? null : new Reply(line.trim(), emotion, intent);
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
        boolean hasRussianLetter = false;
        for (int i = 0; i < line.length(); i++) {
            char c = line.charAt(i);
            int type = Character.getType(c);
            if (c == '<' || c == '>' || Character.isISOControl(c) || type == Character.FORMAT
                    || type == Character.LINE_SEPARATOR || type == Character.PARAGRAPH_SEPARATOR
                    || type == Character.SURROGATE) return false;
            if ((c >= 'А' && c <= 'я') || c == 'Ё' || c == 'ё') hasRussianLetter = true;
        }
        return hasRussianLetter;
    }

    private static String post(String key, byte[] payload) throws IOException {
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
            try (OutputStream output = connection.getOutputStream()) {
                output.write(payload);
            }
            if (connection.getResponseCode() != HttpsURLConnection.HTTP_OK) return null;
            try (InputStream input = connection.getInputStream()) {
                ByteArrayOutputStream body = new ByteArrayOutputStream();
                byte[] buffer = new byte[1024];
                long start = System.nanoTime();
                int count;
                while ((count = input.read(buffer)) != -1) {
                    if (count > MAX_RESPONSE_BYTES - body.size() || System.nanoTime() - start >= REPLY_LIFETIME) return null;
                    body.write(buffer, 0, count);
                }
                return StandardCharsets.UTF_8.newDecoder().decode(ByteBuffer.wrap(body.toByteArray())).toString();
            }
        } finally {
            connection.disconnect();
        }
    }
}
