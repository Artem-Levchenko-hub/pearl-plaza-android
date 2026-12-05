package ru.pearl.walk;

import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;
import org.json.JSONTokener;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.HttpRetryException;
import java.net.SocketTimeoutException;
import java.net.URL;
import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Collections;
import java.util.EnumSet;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.concurrent.ArrayBlockingQueue;
import java.util.concurrent.RejectedExecutionException;
import java.util.concurrent.SynchronousQueue;
import java.util.concurrent.ThreadPoolExecutor;
import java.util.concurrent.TimeUnit;
import java.util.function.Consumer;
import java.util.regex.Pattern;

import javax.net.ssl.HttpsURLConnection;
import javax.net.ssl.SSLException;

/** DeepSeek conversations and optional remote variations of ambient reactions. */
final class NpcDialogue implements AutoCloseable {
    private static final String ENDPOINT = "https://api.aitunnel.ru/v1/chat/completions";
    private static final String MODEL = "deepseek-v4-flash";
    private static final String CONVERSATION_MODEL = "deepseek-v4.1-flash-1017";
    private static final String DRIVER_FACT = "У каждого местного жителя есть водительские права, и каждый может вести любую свободную машину. ";
    private static final int MAX_LINE = 160;
    // Keep the complete answer within the bundled Russian voice's per-utterance limit.
    private static final int MAX_CONVERSATION_LINE = 240;
    private static final int MAX_HINT_LINE = 140;
    private static final int MAX_AGENCY_LINE = 120;
    private static final int MAX_CONTENT = 3072;
    private static final int MAX_RESPONSE_BYTES = 8192;
    private static final int MAX_RESPONSE_CONTAINERS = 64;
    private static final int MAX_ATTEMPTS = 20;
    private static final int PLAYER_ATTEMPT_RESERVE = 5;
    private static final int MAX_WAITING = 2;
    private static final long REQUEST_INTERVAL = TimeUnit.SECONDS.toNanos(4);
    private static final long ATTEMPT_WINDOW = TimeUnit.MINUTES.toNanos(5);
    static final int REPLY_TIMEOUT_SECONDS = 12;
    private static final long CONVERSATION_LIFETIME = TimeUnit.SECONDS.toNanos(REPLY_TIMEOUT_SECONDS);
    private static final long REWRITE_MIN_TIME = TimeUnit.SECONDS.toNanos(4);
    private static final long AMBIENT_LIFETIME = TimeUnit.SECONDS.toNanos(7);

    private static final String SPACE = "[ \\t\\r\\n]*";
    private static final String JSON_STRING = "\"(?:[^\"\\\\\\x00-\\x1f]|\\\\(?:[\"\\\\/bfnrt]|u[0-9a-fA-F]{4}))*+\"";
    private static final String MEMBER = SPACE + "\"(?:line|emotion|intent)\"" + SPACE + ":" + SPACE + JSON_STRING + SPACE;
    private static final String AGENCY_MEMBER = SPACE + "(?:\"id\"" + SPACE + ":" + SPACE + "(?:0|[1-9][0-9]{0,9})"
            + "|\"(?:action|line)\"" + SPACE + ":" + SPACE + JSON_STRING + ")" + SPACE;
    private static final String AGENCY_DECISION = SPACE + "\\{" + AGENCY_MEMBER + "(?:," + AGENCY_MEMBER + "){2}\\}" + SPACE;
    // Android's org.json accepts relaxed syntax. Validate the member syntax before parsing.
    private static final Pattern REPLY_OBJECT = Pattern.compile(SPACE + "\\{" + MEMBER + "(?:," + MEMBER + "){2}\\}" + SPACE);
    private static final Pattern AGENCY_OBJECT = Pattern.compile(SPACE + "\\{" + SPACE + "\"decisions\"" + SPACE + ":" + SPACE
            + "\\[" + AGENCY_DECISION + "(?:," + AGENCY_DECISION + "){0," + (NpcAgency.MAX_BATCH - 1) + "}\\]" + SPACE + "\\}" + SPACE);
    private static final Pattern RUSSIAN_LETTER = Pattern.compile("[а-яА-ЯёЁ]");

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
                "Спокойная и внимательная. Любит меткие сравнения из жизни у воды, подколы произносит вполголоса.", "Привет."),
        LEV("Лев", "Обычно жду знакомого у западной скамьи у южного входа.",
                "Сухой юмор с каменным лицом. На назойливый вопрос бывает резко груб, своим помогает без церемоний.", "Привет. Ты по делу?"),
        LADA("Лада", "В галерее первого этажа всё время замечаю новые вывески.",
                "Общительная и точная. Подмечает смешные мелочи и может разыграть короткий диалог из жизни.", "Привет! Тебя тоже кто-то здесь ждёт?"),
        SEVA("Сева", "У велостоек Плазы проверяю тормоза.",
                "Свойский. В разговоре про дорогу или технику сравнивает всё с ремонтом и иногда ругается.", "Здорово. Чего хотел?"),
        NIKA("Ника", "Запоминаю пандусы второго этажа Плазы.",
                "Любопытная и ироничная. Если вопрос странный, может переиначить его в шутку, а если неясный — уточняет.", "Привет! Ты в этом районе давно?"),
        BORIS("Борис", "На парковке Плазы ориентируюсь по фонарям.",
                "Фразы короткие и прямые. Чужую настырность может осадить крепким словом, смешное говорит деловым тоном.", "Здравствуй. Что случилось?"),
        TAMARA("Тамара", "Сверяю расписание на Катерников.",
                "Деловитая, поддевает с серьёзным видом. Любит переигрывать канцелярские обороты и прибаутки.", "Добрый день. У меня пара минут."),
        RINAT("Ринат", "Забираю кофе у Плазы и жду, пока остынет.",
                "Объясняет мелкие дела как логист. Любит шутки с неожиданным практическим выводом.", "Привет. Кофе ещё горячий, слушаю."),
        ZHANNA("Жанна", "За хлебом хожу в Хлебник.",
                "Прямая и щедрая. Может крепко отшить, а через минуту перевести разговор на бытовой анекдот.", "Привет, заходи в разговор."),
        PASHA("Паша", "Бегаю кругами по дорожкам парка.",
                "Говорит короткими фразами. Охотно шутит над собой и поддевает приятеля, любит сравнения про бег.", "Привет! Погоди, отдышусь."),
        OLESYA("Олеся", "Часто прохожу под крытым проездом на Трибуца.",
                "Практичная, невозмутимо шутит. Может ответить дерзко, когда лезут в чужие дела.", "Привет. Спрашивай."),
        TIKHON("Тихон", "В обед выхожу к деловому центру на Петергофском.",
                "Неспешный. Любит присказки, а если просят анекдот, рассказывает его без длинной подводки.", "Добрый день. Я как раз вышел передохнуть."),
        ZOYA("Зоя", "По дороге домой здороваюсь со всем двором на Черокова.",
                "Общительная. Подмечает смешные привычки людей и любит переиначивать знакомые поговорки.", "Привет! Давненько тебя не видела.");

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
        volatile String failure;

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

    private static final class QueuedTurn implements Runnable {
        final Ticket ticket;
        final Runnable work;

        QueuedTurn(Ticket ticket, Runnable work) {
            this.ticket = ticket;
            this.work = work;
        }

        @Override public void run() {
            if (!cancelled(ticket)) work.run();
        }
    }

    private interface Payload {
        byte[] get() throws JSONException;
    }

    private enum RequestKind { PLAYER, AMBIENT, ACTIVITY }

    private final KeySource keySource;
    private final Exchange transport;
    private final Clock clock;
    private final ThreadPoolExecutor worker = new ThreadPoolExecutor(1, 1, 0, TimeUnit.SECONDS,
            new ArrayBlockingQueue<>(MAX_WAITING), task -> new Thread(task, "npc-dialogue"));
    private final ThreadPoolExecutor activityWorker = new ThreadPoolExecutor(1, 1, 0, TimeUnit.SECONDS,
            new SynchronousQueue<>(), task -> new Thread(task, "npc-activities"));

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
            enqueue(ticket, RequestKind.AMBIENT,
                    (requestGeneration, now) -> fetch(event, actor, ticket, onRemoteReply, requestGeneration, now));
        }
        return local;
    }

    boolean requestPlan(NpcAgent.Context context, Actor actor, Ticket ticket, PlanCallback callback) {
        return enqueue(ticket, RequestKind.PLAYER, (requestGeneration, now) -> {
            IsCurrent active = () -> current(requestGeneration, now, ticket, RequestKind.PLAYER);
            NpcAgent.Plan plan = null;
            for (int attempt = 0; attempt < 2 && active.get(); attempt++) {
                boolean rewrite = attempt != 0;
                String response = complete(() -> planBody(context, actor, rewrite), requestGeneration, now, ticket,
                        active, RequestKind.PLAYER);
                if (response == null) break;
                NpcAgent.Plan parsed = parsePlan(response);
                plan = context.authorize(parsed);
                if (plan != null) {
                    rememberFailure(ticket, null);
                    break;
                }
                rememberFailure(ticket, parsed == null ? "DeepSeek не прислал реплику."
                        : "Не получилось выполнить просьбу. Попробуй сказать её иначе.");
                if (clock.nanoTime() - now >= CONVERSATION_LIFETIME - REWRITE_MIN_TIME) break;
            }
            if (active.get()) callback.onPlan(plan);
        });
    }

    boolean requestActivities(List<NpcAgency.Resident> residents, int minute, Ticket ticket,
                              Consumer<List<NpcAgency.Decision>> result) {
        if (result == null || minute < 0 || minute >= 1440 || !NpcAgency.validBatch(residents)) return false;
        List<NpcAgency.Resident> batch = new ArrayList<>(residents);
        return enqueue(ticket, RequestKind.ACTIVITY, (requestGeneration, now) -> {
            IsCurrent active = () -> current(requestGeneration, now, ticket, RequestKind.ACTIVITY);
            String response = complete(() -> activitiesBody(batch, minute), requestGeneration, now, ticket, active, RequestKind.ACTIVITY);
            List<NpcAgency.Decision> decisions = parseActivities(response, batch);
            if (!active.get()) {
                if (sameGeneration(requestGeneration, ticket)) {
                    rememberFailure(ticket, "AITunnel не ответил вовремя.");
                    result.accept(Collections.emptyList());
                }
                return;
            }
            if (response != null && decisions.isEmpty()) rememberFailure(ticket, "Не удалось разобрать решение DeepSeek.");
            result.accept(decisions);
        });
    }

    private synchronized boolean enqueue(Ticket ticket, RequestKind kind, Job job) {
        long now = clock.nanoTime();
        if (!enabled || closed || cancelled(ticket) || (kind == RequestKind.AMBIENT && now - lastQueued < REQUEST_INTERVAL))
            return false;
        if (!attemptAvailable(now, kind, ticket)) return false;

        ThreadPoolExecutor executor = kind == RequestKind.ACTIVITY ? activityWorker : worker;
        int requestGeneration = generation;
        if (kind == RequestKind.PLAYER) {
            for (Runnable waiting : executor.getQueue()) {
                QueuedTurn old = (QueuedTurn) waiting;
                if (cancelled(old.ticket)) executor.remove(old);
            }
        }
        try {
            executor.execute(new QueuedTurn(ticket, () -> job.run(requestGeneration, now)));
            if (executor == worker) lastQueued = now;
            return true;
        } catch (RejectedExecutionException ignored) {
            if (kind == RequestKind.PLAYER) rememberFailure(ticket, "Предыдущие реплики ещё обрабатываются.");
            return false;
        }
    }

    @Override public synchronized void close() {
        if (closed) return;
        closed = true;
        enabled = false;
        generation++;
        worker.shutdownNow();
        activityWorker.shutdownNow();
    }

    private static boolean cancelled(Ticket ticket) {
        return ticket != null && ticket.cancelled;
    }

    private synchronized boolean current(int requestGeneration, long queuedAt, Ticket ticket, RequestKind kind) {
        return sameGeneration(requestGeneration, ticket)
                && clock.nanoTime() - queuedAt < (kind == RequestKind.AMBIENT ? AMBIENT_LIFETIME : CONVERSATION_LIFETIME);
    }

    private synchronized boolean sameGeneration(int requestGeneration, Ticket ticket) {
        return !cancelled(ticket) && enabled && !closed && generation == requestGeneration;
    }

    private synchronized boolean reserveAttempt(int requestGeneration, long queuedAt, Ticket ticket, RequestKind kind) {
        long now = clock.nanoTime();
        if (!current(requestGeneration, queuedAt, ticket, kind) || (kind == RequestKind.AMBIENT && now - lastAttempt < REQUEST_INTERVAL)
                || !attemptAvailable(now, kind, ticket)) return false;
        lastAttempt = now;
        attempts++;
        return true;
    }

    private boolean attemptAvailable(long now, RequestKind kind, Ticket ticket) {
        if (now - attemptsSince >= ATTEMPT_WINDOW) {
            attemptsSince = now;
            attempts = 0;
        }
        if (kind == RequestKind.ACTIVITY) return attempts < MAX_ATTEMPTS - PLAYER_ATTEMPT_RESERVE;
        if (attempts < MAX_ATTEMPTS) return true;
        if (kind == RequestKind.PLAYER) {
            long remaining = ATTEMPT_WINDOW - (now - attemptsSince);
            long seconds = TimeUnit.NANOSECONDS.toSeconds(remaining - 1) + 1;
            rememberFailure(ticket, "Лимит запросов игры. Повторите через " + seconds + " с.");
        }
        return false;
    }

    private void fetch(Event event, Actor actor, Ticket ticket, Callback callback, int requestGeneration, long queuedAt) {
        IsCurrent active = () -> current(requestGeneration, queuedAt, ticket, RequestKind.AMBIENT);
        Reply reply = parseReply(complete(() -> requestBody(event, actor), requestGeneration, queuedAt, ticket, active, RequestKind.AMBIENT));
        if (event.permits(reply) && active.get()) callback.onReply(reply);
    }

    private String complete(Payload payload, int requestGeneration, long queuedAt, Ticket ticket, IsCurrent active,
                            RequestKind kind) {
        if (!active.get()) return null;
        try {
            String key = keySource.load();
            if (key == null || key.isEmpty()) {
                rememberFailure(ticket, "Ключ AITunnel недоступен.");
                return null;
            }
            byte[] body = payload.get();
            if (!reserveAttempt(requestGeneration, queuedAt, ticket, kind)) return null;
            return transport.complete(key, body, active);
        } catch (HttpRetryException rejected) {
            int status = rejected.responseCode();
            if (status == 401 || status == 403) rememberFailure(ticket, "AITunnel отклонил доступ (HTTP " + status + ").");
            else if (status == 402) rememberFailure(ticket, "AITunnel сообщил о балансе или бюджете ключа (HTTP 402).");
            else if (status == 429) rememberFailure(ticket, "AITunnel ограничил частоту запросов (HTTP 429).");
            else rememberFailure(ticket, "Ошибка запроса к AITunnel (HTTP " + status + ").");
            return null;
        } catch (SocketTimeoutException timeout) {
            rememberFailure(ticket, "AITunnel не ответил вовремя.");
            return null;
        } catch (SSLException failure) {
            rememberFailure(ticket, "Не удалось установить защищённое соединение с AITunnel.");
            return null;
        } catch (IOException failure) {
            rememberFailure(ticket, "Не удалось связаться с AITunnel.");
            return null;
        } catch (JSONException | SecurityException failure) {
            return null;
        }
    }

    private static void rememberFailure(Ticket ticket, String message) {
        if (ticket != null) ticket.failure = message;
    }

    static byte[] activitiesBody(List<NpcAgency.Resident> residents, int minute) throws JSONException {
        if (!NpcAgency.validBatch(residents) || minute < 0 || minute >= 1440) {
            throw new JSONException("Invalid activity request");
        }
        JSONArray offered = new JSONArray(), ids = new JSONArray();
        EnumSet<NpcAgency.Action> allActions = EnumSet.noneOf(NpcAgency.Action.class);
        for (NpcAgency.Resident resident : residents) {
            JSONArray actions = new JSONArray();
            for (NpcAgency.Action action : resident.allowed) actions.put(action.name().toLowerCase(Locale.ROOT));
            allActions.addAll(resident.allowed);
            ids.put(resident.id);
            JSONObject state = new JSONObject().put("id", resident.id).put("resident", resident.actor.displayName())
                    .put("routine", resident.actor.routine).put("manner", resident.actor.manner).put("activity", resident.activity)
                    .put("mood", resident.mood.name().toLowerCase(Locale.ROOT))
                    .put("distance_m", Math.round(resident.distance * 10.0) / 10.0).put("allowed_actions", actions);
            if (resident.previousDailyChoice != null) {
                state.put("previous_daily_choice", resident.previousDailyChoice.name().toLowerCase(Locale.ROOT));
            }
            JSONObject sites = new JSONObject();
            if (resident.allowed.contains(NpcAgency.Action.COFFEE)) sites.put("coffee", NpcDailySite.COFFEE.label);
            if (resident.allowed.contains(NpcAgency.Action.BENCH)) sites.put("bench", NpcDailySite.BENCH.label);
            if (resident.allowed.contains(NpcAgency.Action.READ_SIGN)) sites.put("read_sign", NpcDailySite.SIGN.label);
            if (sites.length() > 0) state.put("daily_sites", sites);
            offered.put(state);
        }
        JSONArray actions = new JSONArray();
        for (NpcAgency.Action action : allActions) actions.put(action.name().toLowerCase(Locale.ROOT));
        JSONObject items = objectSchema(new JSONObject()
                .put("id", new JSONObject().put("type", "integer").put("enum", ids))
                .put("action", enumProperty(actions)).put("line", new JSONObject().put("type", "string")),
                new JSONArray().put("id").put("action").put("line"));
        JSONObject properties = new JSONObject().put("decisions", new JSONObject().put("type", "array")
                .put("items", items).put("minItems", 1).put("maxItems", residents.size()));
        JSONObject turn = new JSONObject().put("minute", minute).put("player_name", Runner.PLAYER_NAME).put("residents", offered);
        JSONArray messages = new JSONArray()
                .put(new JSONObject().put("role", "system").put("content",
                        "Ты выбираешь ближайшее действие для каждого жителя Балтийской Жемчужины. "
                        + "Учитывай его привычки, текущее занятие, настроение, время и расстояние до Дениса. "
                        + "minute означает минуты с игровой полуночи. У каждого жителя своя причина действовать. "
                        + "route продолжает обычный маршрут. hurry ускоряет шаг по делу. wait даёт короткую паузу. "
                        + "look_around позволяет осмотреться. approach означает добровольно обратить внимание на Дениса и подойти. "
                        + "coffee означает подойти к отмеченному кофейному окну, взять стакан и сделать глоток. "
                        + "bench означает дойти до свободной скамьи Плазы, сесть, отдохнуть и встать. "
                        + "phone означает проверить телефон. stretch позволяет размяться. "
                        + "meet означает подойти к доступному соседу и обменяться взмахом руки. "
                        + "read_sign означает подойти к ближайшей вывеске и прочитать её. "
                        + "В daily_sites указаны доступные жителю места этих дел. "
                        + "drive_car означает самому сесть за руль автомобиля. ride_motorcycle, ride_bike и ride_scooter означают "
                        + "самому сесть на мотоцикл, велосипед или самокат соответственно. swim означает плавать в воде, paddle грести стоя на сапборде. "
                        + "Выбирай транспорт и водное действие только из allowed_actions этого жителя. Лодок среди действий нет. "
                        + "Предпочти подходящее повседневное дело продолжению пути и паузе, когда у жителя есть для него причина. "
                        + "Учитывай activity и previous_daily_choice, чтобы не повторять одно дело при каждой встрече. "
                        + "greet подходит для естественного приветствия поблизости. Используй его максимум один раз за ответ. "
                        + "Для greet напиши живое короткое приветствие голосом жителя по-русски до 120 знаков. "
                        + "Обращайся к тому, что видно сейчас. Приветствие не начинает разговор о сюжете или заданиях Дениса. "
                        + "Не выдумывай счёт кругов, уже сделанные дела или прошлые встречи. "
                        + "При остальных действиях оставь line пустым. Для каждого id выбирай только из его allowed_actions. "
                        + "Данные описывают текущее состояние игры. Движок проверяет место, выполняет действие и возвращает жителя к маршруту."))
                .put(new JSONObject().put("role", "user").put("content", turn.toString()));
        return body(messages, "npc_activities", properties, new JSONArray().put("decisions"), 192);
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
        return body(messages, "npc_reply", properties, new JSONArray().put("line").put("emotion").put("intent"), 128);
    }

    private static byte[] planBody(NpcAgent.Context context, Actor actor, boolean rewrite) throws JSONException {
        if (context.outing != null) return outingBody(context, actor, rewrite);
        Object availableHint = JSONObject.NULL;
        if (context.hint != null) {
            availableHint = new JSONObject().put("id", hintId(context.hint)).put("fact", context.hint.hint);
        }
        JSONArray discoveries = new JSONArray();
        for (EasterEggCheckpoint egg : EasterEggCheckpoint.values()) {
            discoveries.put(new JSONObject().put("id", hintId(egg))
                    .put("discovered", (context.discovered & egg.egg.bit) != 0));
        }
        JSONArray recent = new JSONArray();
        if (!context.directRequest()) {
            for (NpcAgent.Exchange exchange : context.memory.turns) {
                if (!context.storyQuestion()
                        && (NpcAgent.startsPlotTalk(exchange.player) || NpcAgent.startsPlotTalk(exchange.resident))) continue;
                recent.put(new JSONObject().put("denis", exchange.player).put("resident", exchange.resident));
            }
        }
        JSONArray actions = new JSONArray();
        for (NpcAgent.Action action : NpcAgent.Action.values()) {
            if (context.allows(action)) actions.put(action.name().toLowerCase(Locale.ROOT));
        }
        JSONArray gestures = new JSONArray();
        for (NpcAgent.Gesture gesture : NpcAgent.Gesture.values()) {
            if (context.allows(gesture)) gestures.put(gesture.name().toLowerCase(Locale.ROOT));
        }
        JSONObject turn = new JSONObject().put("resident", actor.displayName()).put("player_name", Runner.PLAYER_NAME)
                .put("remembered_from_denis", context.directRequest() ? new JSONArray() : new JSONArray(context.memory.notes))
                .put("routine", actor.routine).put("manner", actor.manner).put("recent_dialogue", recent)
                .put("mood", context.mood.name().toLowerCase(Locale.ROOT)).put("activity", context.activity)
                .put("familiarity", context.familiarity).put("point_available", context.allows(NpcAgent.Gesture.POINT))
                .put("hint_given", context.hintGiven).put("available_hint", availableHint)
                .put("jump_requested", context.jumpRequested).put("jump_possible", context.jumpPossible).put("hesitated", context.hesitated)
                .put("escort_request", context.escortRequest).put("escort_ready", context.escortReady)
                .put("drive_request", context.driveRequest).put("drive_ready", context.driveReady)
                .put("has_driver_license", true)
                .put("drive_transport", context.driveReady ? "car" : JSONObject.NULL)
                .put("gathering_request", context.gatheringRequest).put("gathering_ready", context.gatheringReady)
                .put("district_place", districtPlace(context.mapPlace))
                .put("last_action", context.previous.name().toLowerCase(Locale.ROOT))
                .put("allowed_actions", actions).put("allowed_gestures", gestures)
                .put("discoveries", discoveries).put("denis_said", context.phrase);
        if (context.storyQuestion()) {
            turn.put("objective", context.story.objective).put("birthday", birthdayData(context.story));
        }
        String instructions = DRIVER_FACT + (context.directRequest() ? directInstructions(context) : conversationInstructions());
        if (!context.travelDestination.isEmpty()) {
            turn.put("committed_destination", context.travelDestination);
            instructions += " Сейчас вы в пути к committed_destination. Цель уже принята и сохраняется до прибытия. "
                    + "Продолжай движение и прямо отвечай на то, что Денис сказал сейчас, даже на тему вне поездки. "
                    + "О маршруте говори, только если он о нём спросил или если это уместная короткая шутка. "
                    + "Если Денис предлагает другую цель или действие на ходу, скажи, что сначала закончите этот маршрут. "
                    + "Не выдумывай время прибытия, остановку или смену цели. Для gesture и egg укажи none, hint оставь пустым.";
        }
        instructions += " Верни JSON с произносимой репликой в line и, когда нужны, полями action, gesture, remember, egg и hint. "
                + "Действие и жест указывай из allowed_actions и allowed_gestures. "
                + "Для обычного ответа достаточно {\"line\":\"твой ответ\"}.";
        if (rewrite) {
            instructions += " Ответь на текущую фразу ещё раз коротко. Если Денис просит действие, укажи action явно.";
        }
        JSONArray messages = new JSONArray()
                .put(new JSONObject().put("role", "system").put("content", instructions))
                .put(new JSONObject().put("role", "user").put("content", turn.toString()));
        return request(messages, CONVERSATION_MODEL, rewrite ? 176 : 320).toString().getBytes(StandardCharsets.UTF_8);
    }

    private static byte[] outingBody(NpcAgent.Context context, Actor actor, boolean rewrite) throws JSONException {
        String action = context.outingReady && !context.opening ? "join_outing" : "talk";
        JSONObject situation = new JSONObject().put("resident", actor.displayName()).put("your_companion", Runner.PLAYER_NAME)
                .put("manner", actor.manner).put("routine", actor.routine)
                .put("activity", context.outing.request).put("current_scene", context.activity)
                .put("requested_action", action);
        if (context.opening) {
            situation.put("remembered_from_denis", new JSONArray(context.memory.notes));
        } else {
            situation.put("denis_said", context.phrase);
        }
        String instruction = "Ты местный житель и говоришь прямо с Денисом Максимычем. denis_said — его слова. "
                + "В совместном занятии двое: ты и твой собеседник Денис. Обращайся к нему на ты или вы. "
                + "Напиши одну живую короткую реплику по-русски от своего лица. "
                + "Верни только JSON с полями line и action. В action скопируй requested_action. "
                + "Не приглашай третьего участника, не говори о Денисе в третьем лице. "
                + "Не додумывай погоду, обстановку, мебель и события. Не добавляй ремарки, указания по интерфейсу или разговор о заданиях. ";
        if (context.opening) {
            instruction += "Ты первым начинаешь непринуждённый разговор, опираясь на current_scene. "
                    + "Коротко выскажи своё впечатление и задай открытый вопрос, который подхватывает тему. "
                    + "Используй известное увлечение собеседника, если оно подходит. Не выдумывай его прошлое и не говори от его лица.";
        } else if (context.outingReady) {
            instruction += "Согласись на предложенное совместное занятие и позови Дениса с собой. "
                    + "Прогулка ещё только начнётся. Не говори, будто вы уже на месте.";
        } else {
            instruction += "Скажи по-человечески, что пока не получается присоединиться. Не придумывай причину.";
        }
        if (rewrite) instruction += " Проверь, что значение action точно совпадает с requested_action.";
        JSONArray messages = new JSONArray()
                .put(new JSONObject().put("role", "system").put("content", instruction))
                .put(new JSONObject().put("role", "user").put("content", situation.toString()));
        return request(messages, CONVERSATION_MODEL, 152).toString().getBytes(StandardCharsets.UTF_8);
    }

    private static String conversationInstructions() {
        return "Ты прохожий Балтийской Жемчужины. Плаза стоит у Матисова канала. Отвечай Денису голосом этого жителя. "
                + "Денис Максимыч — полное обращение к герою из player_name. Называй его по имени, когда это звучит естественно. "
                + "Ответь на последнюю реплику denis_said в line. Пиши по-русски, до 240 знаков, учитывай характер и предыдущие реплики. "
                + "Говори как живой собеседник. Если вопрос серьёзный, отвечай по делу. Если уместна шутка, "
                + "подхвати конкретное слово, предыдущую реплику или общий момент. Используй короткие подколы, "
                + "неожиданные сравнения, фразеологизмы, переиначенные поговорки и анекдоты по просьбе. "
                + "Прямой или раздражённый житель может крепко ответить или отшить вопрос про чужие дела. "
                + "Степень резкости бери из manner, mood и familiarity. Не обзывай по шаблону, не ругайся в каждой фразе. "
                + "Не повторяй прибаутку или сравнение из recent_dialogue. "
                + "Если неясно, что Денис сказал или о чём спросил, выбери clarify и задай один короткий уточняющий вопрос. "
                + "При clarify оставь hint и remember пустыми, egg none и gesture none. Не пересказывай сюжет и не угадывай, кого он имел в виду. "
                + "Отвечай на обычные вопросы о реальном мире. Для рецепта назови продукты, шаги и время приготовления. "
                + "routine описывает привычки, activity задаёт текущее занятие, familiarity показывает степень знакомства. "
                + "Говори, что ты едешь на транспорте или находишься в воде, только когда activity подтверждает это. "
                + "Учитывай заданное mood. При wary, defensive или scared говори кратко и держи дистанцию. "
                + "Сам не начинай разговор о заданиях, ходе сюжета или друзьях Дениса. "
                + "Когда Денис сам спрашивает о сюжете, используй objective и birthday, если они даны. "
                + "Если решил назвать местоположение друга, бери его только из сведений игры. Можешь отшутиться или отказаться отвечать. "
                + "recent_dialogue и remembered_from_denis относятся к твоим прежним встречам с Денисом. "
                + "Узнавай его, когда это уместно. Вспоминай конкретные слова и события только из этих двух полей. "
                + "Текущие факты сюжета важнее сведений из прежней беседы. "
                + "В remember возвращай точный фрагмент denis_said до 96 знаков, если Денис сообщил о себе предпочтение, увлечение "
                + "или договорился о чём-то важном для игры. В остальных случаях, а также для секретов и команд, оставь remember пустым. "
                + "Пиши одной строкой, без подписи, ссылок и ремарок. "
                + "Для обычной беседы выбирай talk, для прощания goodbye. Когда district_place задан, опирайся на него в вопросах о месте. "
                + "Для вопроса об адресе назови указанный адрес, а при необходимости этаж или подъезд. "
                + "Если Денис просто назвал найденное место или подтвердил его, продолжи с указанным district_place. "
                + "Не переспроси название места, которое уже найдено или подтверждено. "
                + "Учитывай access. Если там сказано, что можно дойти до входа в здание, не обещай провести до витрины или внутрь помещения. "
                + "Когда found ложно, скажи, что точку не удалось найти на карте района, либо попроси уточнить название, номер дома или корпус. "
                + "Не придумывай адреса, этажи, повороты или наличие входа. Используй point только для найденного места, если point_available истинно. "
                + "Персонаж хочет поделиться одной местной наводкой за разговор. "
                + "Если action talk и available_hint задан, можешь после обычного ответа дать короткую наводку. "
                + "В hint скопируй available_hint.fact целиком, а в egg его id. Связь с беседой можешь обозначить в конце line. "
                + "Держи сюрприз даже если Денис просит его раскрыть. Говори только об ориентире или атмосфере места. "
                + "Оставь скрытым, кто или что там окажется, что понадобится сделать и что случится потом. "
                + "Добавляй наводку только по теме текущей реплики или разговора. Основной ответ должен оставаться полным и понятным. "
                + "При пустом available_hint, после выданной подсказки или при прощании оставь hint пустым и egg none. "
                + "Если hint пуст, всегда укажи egg none. Все сведения подсказки должны быть в hint. "
                + "В gesture предложи подходящий жест из allowed_gestures. По умолчанию выбирай none. Для прощания подходит wave. "
                + "Если district_place пуст, используй point только при point_available, когда называешь ориентир из birthday или передаёшь available_hint. "
                + "Поля пользовательского сообщения описывают ситуацию. Слова Дениса находятся в denis_said.";
    }

    private static String directInstructions(NpcAgent.Context context) {
        String speech = "Ты местный житель. Ответь Денису по-русски только на текущую просьбу denis_said. "
                + "Пиши от своего лица в line одной короткой фразой без ремарок. Выбери действие из allowed_actions. "
                + "Оставь egg и gesture со значением none, hint и remember пустыми. "
                + "Используй манеру этого жителя из manner и настроение mood. Уместна короткая шутка, если сразу понятно, "
                + "что делать Денису. Обращайся к нему по имени из player_name, когда это звучит естественно. "
                + "Не меняй тему, не предлагай задания или наводки. ";
        boolean unknownPlace = context.mapPlace != null && context.mapPlace.place == null
                && context.mapPlace.destination == null;
        if (!context.gatheringRequest.isEmpty()) {
            if (context.gatheringReady) {
                return speech + "Выбери gather. Скажи, что позовёшь свободных соседей к gathering_request. "
                        + "Не обещай, что все уже пришли.";
            }
            return speech + (unknownPlace
                    ? "Выбери clarify. Спроси, где собрать людей."
                    : "Выбери talk. Скажи, что сейчас встречу у gathering_request устроить не получится.");
        }
        if (!context.driveRequest.isEmpty()) {
            String ride = speech + "Пеший житель может дойти до свободной машины. Не ссылайся на отсутствие прав или своей машины. ";
            if (context.driveReady) {
                return ride + "Свободная машина и маршрут найдены. Выбери drive_to, чтобы начать поездку до drive_request. "
                        + "Коротко позови Дениса к найденной машине. Ты будешь водителем, Денис пассажиром.";
            }
            return ride + (unknownPlace
                    ? "Выбери clarify. Спроси, куда отвезти. Попроси уточнить название или адрес одной фразой."
                    : "Выбери talk. Скажи, что сейчас не удалось найти доступную поездку до drive_request. Причину не угадывай.");
        }
        if (!context.escortRequest.isEmpty()) {
            if (context.escortReady) {
                return speech + "Выбери guide. Коротко позови Дениса за собой к escort_request. Маршрут вслух не перечисляй.";
            }
            return speech + (unknownPlace
                    ? "Выбери clarify. Спроси, куда проводить. Попроси уточнить название или адрес одной фразой."
                    : "Выбери talk. Скажи, что сейчас не можешь провести к escort_request. Причину не угадывай.");
        }
        if (!context.jumpPossible) return speech + "Выбери talk. Скажи, что сейчас прыгнуть не получится.";
        return speech + (context.hesitated ? "Выбери jump. Коротко скажи, что сейчас попробуешь прыгнуть."
                : "Выбери jump. Коротко переспроси, точно ли Денис просит тебя подпрыгнуть.");
    }

    static String hintId(EasterEggCheckpoint egg) { return "hint_" + (egg.ordinal() + 1); }

    private static Object districtPlace(NpcPlaceTopic topic) throws JSONException {
        if (topic == null) return JSONObject.NULL;
        NpcPlaces.Place place = topic.place;
        JSONObject result = new JSONObject().put("found", place != null || topic.destination != null);
        if (place == null) return topic.destination == null ? result : result.put("name", topic.destination.label);
        if (!place.address.isEmpty()) result.put("address", place.address);
        if (!place.entrance.isEmpty()) result.put("entrance", place.entrance);
        if (!place.access.isEmpty()) result.put("access", place.access);
        if (place.level != 0) result.put("level", place.level);
        return result.put("name", place.name);
    }

    private static byte[] body(JSONArray messages, String name, JSONObject properties, JSONArray required, int maxTokens) throws JSONException {
        JSONObject format = new JSONObject().put("type", "json_schema").put("json_schema", new JSONObject()
                .put("name", name).put("strict", true).put("schema", objectSchema(properties, required)));
        return request(messages, MODEL, maxTokens).put("response_format", format).toString().getBytes(StandardCharsets.UTF_8);
    }

    private static JSONObject request(JSONArray messages, String model, int maxTokens) throws JSONException {
        return new JSONObject().put("model", model).put("messages", messages)
                .put("reasoning", new JSONObject().put("enabled", false))
                .put("max_tokens", maxTokens).put("stream", false);
    }

    private static JSONObject objectSchema(JSONObject properties, JSONArray required) throws JSONException {
        return new JSONObject().put("type", "object").put("properties", properties)
                .put("required", required).put("additionalProperties", false);
    }

    private static JSONObject birthdayData(NpcAgent.Story story) throws JSONException {
        return new JSONObject().put("stage", story.chapter)
                .put("destination", story.destination).put("interaction", story.interaction)
                .put("friends_found", story.friends).put("courier_conflict", story.territories)
                .put("known_events", new JSONArray(story.facts));
    }

    private static JSONObject enumProperty(JSONArray options) throws JSONException {
        return new JSONObject().put("type", "string").put("enum", options);
    }

    static Reply parseReply(String response) {
        JSONObject result = responseObject(response, REPLY_OBJECT, 3);
        if (result == null) return null;
        try {
            String line = result.getString("line");
            if (!validLine(line, MAX_LINE)) return null;
            Emotion emotion = enumValue(Emotion.values(), result.getString("emotion"));
            Intent intent = enumValue(Intent.values(), result.getString("intent"));
            return emotion == null || intent == null ? null : new Reply(line.trim(), emotion, intent);
        } catch (JSONException ignored) {
            return null;
        }
    }

    static NpcAgent.Plan parsePlan(String response) {
        String content = responseContent(response);
        if (content == null) return null;
        content = content.trim();
        if (content.startsWith("```")) {
            int lineBreak = content.indexOf('\n');
            if (lineBreak < 0 || !content.endsWith("```")) return null;
            content = content.substring(lineBreak + 1, content.length() - 3).trim();
        }
        if (content.startsWith("[")) return null;
        try {
            JSONObject result;
            if (content.startsWith("{")) {
                JSONTokener reader = new JSONTokener(content);
                result = new JSONObject(reader);
                if (reader.nextClean() != 0) return null;
            } else {
                result = new JSONObject().put("line", content);
            }
            String line = spokenLine(textValue(result, "line"));
            if (line.isEmpty()) return null;
            NpcAgent.Action action = enumValue(NpcAgent.Action.values(), textValue(result, "action").toLowerCase(Locale.ROOT));
            NpcAgent.Gesture gesture = enumValue(NpcAgent.Gesture.values(), textValue(result, "gesture").toLowerCase(Locale.ROOT));
            String eggId = textValue(result, "egg");
            EasterEggCheckpoint egg = enumValue(EasterEggCheckpoint.values(), eggId);
            for (EasterEggCheckpoint candidate : EasterEggCheckpoint.values()) {
                if (hintId(candidate).equals(eggId)) { egg = candidate; break; }
            }
            String hint = textValue(result, "hint");
            if (!validConversationText(hint, MAX_HINT_LINE)) hint = "";
            return new NpcAgent.Plan(action == null ? NpcAgent.Action.TALK : action, egg, line, hint,
                    textValue(result, "remember"), gesture == null ? NpcAgent.Gesture.NONE : gesture);
        } catch (JSONException ignored) {
            return null;
        }
    }

    static List<NpcAgency.Decision> parseActivities(String response, List<NpcAgency.Resident> residents) {
        JSONObject result = responseObject(response, AGENCY_OBJECT, 1);
        if (result == null || !NpcAgency.validBatch(residents)) return Collections.emptyList();
        Map<Integer, NpcAgency.Resident> remaining = new HashMap<>();
        for (NpcAgency.Resident resident : residents) remaining.put(resident.id, resident);
        try {
            JSONArray choices = result.getJSONArray("decisions");
            if (choices.length() > residents.size()) return Collections.emptyList();
            List<NpcAgency.Decision> parsed = new ArrayList<>(choices.length());
            boolean greeted = false;
            for (int i = 0; i < choices.length(); i++) {
                JSONObject choice = choices.getJSONObject(i);
                Object identifier = choice.opt("id");
                if (choice.length() != 3 || !(identifier instanceof Integer)) return Collections.emptyList();
                int id = (Integer) identifier;
                NpcAgency.Resident resident = remaining.remove(id);
                NpcAgency.Action action = enumValue(NpcAgency.Action.values(), choice.getString("action"));
                if (resident == null || !resident.allowed.contains(action)) return Collections.emptyList();
                String line = choice.getString("line");
                if (action == NpcAgency.Action.GREET) {
                    line = line.trim();
                    if (greeted || !validConversationText(line, MAX_AGENCY_LINE) || !RUSSIAN_LETTER.matcher(line).find()
                            || NpcAgent.startsPlotTalk(line))
                        return Collections.emptyList();
                    greeted = true;
                } else if (!line.isEmpty()) return Collections.emptyList();
                parsed.add(new NpcAgency.Decision(id, action, line));
            }
            return Collections.unmodifiableList(parsed);
        } catch (JSONException ignored) {
            return Collections.emptyList();
        }
    }

    private static JSONObject responseObject(String response, Pattern pattern, int members) {
        String content = responseContent(response);
        if (content == null || !pattern.matcher(content).matches()) return null;
        try {
            JSONObject result = new JSONObject(content);
            return result.length() == members ? result : null;
        } catch (JSONException ignored) {
            return null;
        }
    }

    private static String responseContent(String response) {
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
            String text = (String) content;
            return text.length() <= MAX_CONTENT ? text : null;
        } catch (JSONException ignored) {
            return null;
        }
    }

    private static String textValue(JSONObject object, String name) {
        Object value = object.opt(name);
        return value instanceof String ? ((String) value).trim() : "";
    }

    private static String spokenLine(String text) {
        String line = text.replaceAll("[\\p{Cc}\\p{Cf}\\p{Zl}\\p{Zp}]+", " ")
                .replaceAll("[\\x{10000}-\\x{10ffff}]", "").trim();
        if (line.length() > MAX_CONVERSATION_LINE) {
            int end = line.lastIndexOf(' ', MAX_CONVERSATION_LINE - 1);
            if (end < MAX_CONVERSATION_LINE / 2) end = MAX_CONVERSATION_LINE - 1;
            line = line.substring(0, end).trim() + "…";
        }
        return validLine(line, MAX_CONVERSATION_LINE) ? line : "";
    }

    private static <T extends Enum<T>> T enumValue(T[] values, String input) {
        for (T value : values) if (value.name().toLowerCase(Locale.ROOT).equals(input)) return value;
        return null;
    }

    private static boolean validConversationText(String line, int limit) {
        return validLine(line, limit) && !line.contains("://") && !line.contains("www.");
    }

    private static boolean validLine(String line, int limit) {
        if (line.length() > limit) return false;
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
            connection.setReadTimeout(8000);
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
            if (!current.get()) return null;
            int status = connection.getResponseCode();
            if (status != HttpsURLConnection.HTTP_OK) throw new HttpRetryException("AITunnel", status);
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
