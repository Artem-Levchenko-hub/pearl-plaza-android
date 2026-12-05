package ru.pearl.walk;

/** Offline story, local objectives, and cutscene requests for Denis's birthday. */
final class BirthdayScenario {
    static final int VLAD_APPEARANCE = 0;
    static final int MARK_APPEARANCE = 2;
    private static final float ACTOR_RANGE = 64f;
    private static final float TALK_RANGE = 2.45f;
    private static final float LEVEL_RANGE = .45f;

    // Game positions checked against World. The east park and its path use OSM 138470246 and 530097407.
    private static final float VLAD_X = -45.75f, VLAD_Z = 371.75f;
    private static final float CLINIC_X = -91.35f, CLINIC_Z = -247.50f;
    // A story prop on the south approach to the surveyed storefront, OSM r2954300.
    static final float ASHTRAY_X = 8.05f, ASHTRAY_Z = 198.62f, ASHTRAY_BOWL = .896f;
    // OSM way 258783197. The story places entrance 5 on the surveyed courtyard facade.
    private static final float GRISHA_YARD_X = -548.80f, GRISHA_YARD_Z = 271.80f;
    private static final float GRISHA_ENTRY_X = -558.25f, GRISHA_ENTRY_Z = 267.87f;
    private static final float GRISHA_BALCONY_APPROACH_X = -553.05f, GRISHA_BALCONY_APPROACH_Z = 269.12f;
    private static final float GRISHA_LANDING_X = -555.85f, GRISHA_LANDING_Z = 267.87f;
    private static final float GRISHA_LANDING_HEADING = 1.75666f;
    static final float DENIS_LANDING_HEADING = -1.15091479f;
    static final float GRISHA_VIEW_YAW = -(float) Math.PI * .5f;
    static final float GRISHA_VIEW_PITCH = .035f;
    static final float GRISHA_VIEW_DISTANCE = 3.85f;
    static final float GRISHA_VIEW_HOUR = 12f;
    static final String DENIS_ADDRESS = "Адмирала Трибуца, 10 · Подъезд 6";
    static final String SERYOGA_NOTE = "Денис, без вопросов, подойди к КБ, нужна твоя помощь. быстро.";
    // The entrance pin from Yandex Maps, outside the courtyard wall of OSM way 307078713.
    private static final float DENIS_ENTRY_X = 344.537235f, DENIS_ENTRY_Z = 166.780770f;
    // The balcony, corridor and apartment scenes use the playable outdoor approaches.
    private static final float SNAKE_X = -44f, SNAKE_Z = 367.65f;
    private static final float DENIS_ROUTE_X = -49.25f, DENIS_ROUTE_Z = 369.20f;
    static final float CANAL_POUR_X = -44.92f, CANAL_POUR_Z = 369.25f;
    static final float CANAL_POUR_YAW = .52183178f, CANAL_POUR_REACH = .65f;
    private static final String[] FRIENDS = {
            "Марк · парк", "Серёга · пепельница у КБ",
            "Артём · поликлиника", "Гриша · Черокова, 22"
    };
    // Declaration order is playback order. Bit 8 is only a tame shot at the new stage 25.
    private enum Clip {
        ARRIVAL("arrival", 5),
        VLAD_DANCE("vlad_dance", 6),
        PARK_MARK("park_mark", 7),
        MARK_BOND("mark_bond", 8),
        SERYOGA_ASH_TRAY("seryoga_ashtray", 9),
        POCKET_ROUTE("pocket_route", 10),
        CLINIC_BENCH("clinic_bench", 11),
        BAKERY_LIZA("bakery_liza", 12),
        ARTEM_WAKES("artem_wakes", 13),
        GRISHA_CALL("grisha_call", 14),
        GRISHA_WAIT("grisha_wait", 15),
        GRISHA_HALL("grisha_hall", 16),
        VLAD_AGAIN("vlad_again", 17),
        GRISHA_BALCONY("grisha_balcony", 18),
        CANAL_LIFT("canal_lift", 27),
        CANAL_BUCKET("canal_bucket", 28),
        CANAL_SNAKE("canal_snake", 19),
        DENIS_DOOR("denis_door", 29),
        DENIS_PARTY("denis_party", 20),
        ENDING_DIRECTOR("ending_director", 21),
        ENDING_FIRED("ending_fired", 22),
        EPILOGUE("epilogue", 23),
        CREDITS("credits", 24),
        POST_CREDITS("post_credits", 25);

        final String id;
        final int bit;

        Clip(String id, int saveBit) {
            this.id = id;
            this.bit = 1 << saveBit;
        }
    }

    private static final Clip[] CLIPS = Clip.values();
    private static final int STAGE_MASK = (1 << 5) - 1;
    private static final int ARRIVAL_SEEN = 1 << 26;
    private static final int SAVE_FORMAT = 1 << 30;
    private static final int CLIP_MASK = (SAVE_FORMAT - 1) & ~(ARRIVAL_SEEN | STAGE_MASK);
    private static final int SAVE_MASK = SAVE_FORMAT | ARRIVAL_SEEN | CLIP_MASK | STAGE_MASK;

    enum Stage {
        VLAD(0, 0, "Найди Влада у заднего входа", "Влад", "Поговорить с Владом", VLAD_X, VLAD_Z),
        MARK(1, "Найди Марка в парке", "Позвать Марка", MarkEncounter.ROUTES[0][0]),
        MARK_CHASE(2, "Догони Марка в парке", "Поймать Марка", MarkEncounter.ROUTES[0][0]),
        MARK_CHASE_LAST(26, "Догони Марка ещё раз", "Приручить Марка", MarkEncounter.ROUTES[1][0]),
        MARK_TAME(25, 0, "Марк начинает доверять Денису", "", null,
                MarkEncounter.bondPlace()[0], MarkEncounter.bondPlace()[1], 0f, Clip.MARK_BOND),
        MARK_NOTE(29, 1, "Прочитай записку Серёги", "", null,
                MarkEncounter.bondPlace()[0], MarkEncounter.bondPlace()[1]),
        SERYOGA(3, 1, "Найди Серёгу у КБ на Трибуца, 7", "КБ · Трибуца, 7", "Заглянуть в пепельницу", ASHTRAY_X, ASHTRAY_Z),
        SERYOGA_REVEAL(27, 1, "Поговори с Серёгой", "", null, ASHTRAY_X, ASHTRAY_Z, 0f, Clip.SERYOGA_ASH_TRAY),
        POCKET_ROUTE(4, 2, "Сверь путь к поликлинике", "Путь к поликлинике", "Спросить дорогу", -10.17f, 191.00f),
        CLINIC_BENCH(5, 2, "Найди Артёма у поликлиники", "Лавочка", "Попробовать разбудить", CLINIC_X, CLINIC_Z),
        BAKERY_LIZA(6, 2, "Зайди к Лизе за хлебом", "Хлебник", "Купить хлеб у Лизы", -88.35f, 185.10f),
        ARTEM_WAKE(7, 2, "Разбуди Артёма хлебом", "Лавочка", "Поднести хлеб", CLINIC_X, CLINIC_Z),
        ARTEM_WAKING(30, 2, "Артём просыпается", "", null, CLINIC_X, CLINIC_Z, 0f, Clip.ARTEM_WAKES),
        GRISHA_CALL(8, 3, "Позвони Грише", "", "Позвонить Грише", 0f, 0f),
        GRISHA_WAIT(9, 3, "Дождись Гришу во дворе на Черокова, 22", "Двор Гриши", "Подождать", GRISHA_YARD_X, GRISHA_YARD_Z),
        GRISHA_HALL(10, 3, "Зайди в пятый подъезд", "Подъезд 5 · Черокова, 22", "Войти в подъезд",
                    GRISHA_ENTRY_X, GRISHA_ENTRY_Z),
        VLAD_AGAIN(11, 3, "Найди Владоса у Плазы и попроси помощи", "Влад", "Поговорить с Владом", VLAD_X, VLAD_Z),
        GRISHA_BALCONY(12, 3, "Отвези подругу Влада к балкону Гриши", "Балкон · 6-й этаж", "Отправить приглашение",
                       GRISHA_BALCONY_APPROACH_X, GRISHA_BALCONY_APPROACH_Z),
        DENIS_ROUTE(31, 4, "Идите до Дениса", "", null, DENIS_ROUTE_X, DENIS_ROUTE_Z),
        CANAL_SNAKE(13, 4, "Подойди к змею у канала", "Змей у канала", "Попробовать поднять", SNAKE_X, SNAKE_Z),
        CANAL_BUCKET(14, 4, "Возьми ведро с водой", "Ведро", "Взять ведро", -54f, 367.65f),
        CANAL_DOUSE(15, 4, "Полей змея холодной водой", "Змей у канала", "Полить водой", CANAL_POUR_X, CANAL_POUR_Z),
        CANAL_POUR(28, "Денис поливает змея", Clip.CANAL_SNAKE),
        DENIS_HOME(16, 4, "Пора домой на праздник", DENIS_ADDRESS, "Начать праздник", DENIS_ENTRY_X, DENIS_ENTRY_Z),
        PARTY_DIRECTOR(17, "Праздник начался", Clip.DENIS_PARTY),
        PARTY_FIRED(18, "Праздник начался", Clip.DENIS_PARTY),
        ENDING_DIRECTOR(19, "Денис остаётся директором", Clip.ENDING_DIRECTOR),
        ENDING_FIRED(20, "У Дениса новая глава", Clip.ENDING_FIRED),
        EPILOGUE(21, "Эпилог", Clip.EPILOGUE),
        CREDITS(22, "Титры", Clip.CREDITS),
        POST_CREDITS(23, "Сцена после титров", Clip.POST_CREDITS),
        COMPLETE(24, "День рождения завершён", null);

        final int saveCode, collected;
        final String progress, objective, marker, action;
        final float x, z, y;
        private final Clip finishesWith;

        Stage(int saveCode, int collected, String objective, String marker, String action, float x, float z) {
            this(saveCode, collected, objective, marker, action, x, z, 0f, null);
        }

        Stage(int saveCode, String objective, String action, float[] point) {
            this(saveCode, 0, objective, "Марк", action, point[0], point[1]);
        }

        Stage(int saveCode, String objective, Clip finishesWith) {
            this(saveCode, FRIENDS.length, objective, "", null, 0f, 0f, 0f, finishesWith);
        }

        Stage(int saveCode, int collected, String objective, String marker, String action,
              float x, float z, float y, Clip finishesWith) {
            this.saveCode = saveCode;
            this.collected = collected;
            progress = "Собрано: " + collected + "/" + FRIENDS.length;
            this.objective = objective;
            this.marker = marker;
            this.action = action;
            this.x = x;
            this.z = z;
            this.y = y;
            this.finishesWith = finishesWith;
        }

        boolean hasMarker() { return this == DENIS_ROUTE || action != null && !phoneAction(); }
        boolean phoneAction() { return this == GRISHA_CALL; }
        boolean chasingMark() { return this == MARK_CHASE || this == MARK_CHASE_LAST; }
        int chaseLeg() { return this == MARK_CHASE_LAST ? 1 : 0; }
        boolean hasSeatedSeryoga() { return collected < POCKET_ROUTE.collected; }

        boolean hasPocketSeryoga() {
            return this == CANAL_POUR || this == ARTEM_WAKING || this == DENIS_ROUTE
                    || saveCode >= POCKET_ROUTE.saveCode && saveCode <= EPILOGUE.saveCode;
        }

        boolean hasPocketDestination() { return this != DENIS_ROUTE && hasPocketSeryoga() && hasMarker(); }

        boolean hasGrishaCompanion() {
            return this == DENIS_ROUTE || this == CANAL_POUR
                    || saveCode >= CANAL_SNAKE.saveCode && saveCode <= DENIS_HOME.saveCode;
        }

        String pocketHint(float fromX, float fromZ, float yaw) {
            if (!hasPocketDestination()) return null;
            long distance = Math.round(Math.hypot(x - fromX, z - fromZ));
            String destination = "Серёга: «" + marker + "»";
            if (distance < 3) return destination + " рядом.";

            double angle = Math.IEEEremainder(Math.atan2(x - fromX, fromZ - z) - yaw, 2 * Math.PI);
            double offset = Math.abs(angle);
            String direction = offset < Math.PI / 4 ? "прямо" : offset > 3 * Math.PI / 4 ? "позади"
                    : angle > 0 ? "справа" : "слева";
            return destination + " — " + distance + " м " + direction + ".";
        }
    }

    private final NpcSystem cast;
    final MarkEncounter mark;
    private volatile Stage stage = Stage.VLAD;
    private volatile String subtitle;
    private String[] dialogue;
    private int line;
    private float lineTime;
    private int vlad = -1, grisha = -1, artem = -1;
    private int pendingClips;
    private boolean arrivalSeen, directorEnding;

    BirthdayScenario(NpcSystem cast) {
        this.cast = cast;
        mark = new MarkEncounter(cast);
    }

    Stage stage() { return stage; }
    String subtitle() { return subtitle; }
    NpcSystem.Actor vladActor() { return cast.find(vlad); }
    NpcSystem.Actor grishaActor() { return cast.find(grisha); }
    boolean hasTamedMark() { return stage.collected >= 1; }
    boolean hasUnreadSeryogaNote() { return stage == Stage.MARK_NOTE; }

    static boolean savesUnreadSeryogaNote(int saved) {
        return (saved & STAGE_MASK) == Stage.MARK_NOTE.saveCode;
    }

    synchronized boolean readSeryogaNote() {
        if (!hasUnreadSeryogaNote()) return false;
        advance(Stage.SERYOGA, null);
        return true;
    }

    synchronized String restorableClip(String id) {
        if (Clip.ARTEM_WAKES.id.equals(id)) {
            if (stage == Stage.GRISHA_CALL) stage = Stage.ARTEM_WAKING;
            if (stage != Stage.ARTEM_WAKING) return null;
        }
        if (Clip.GRISHA_BALCONY.id.equals(id) && stage == Stage.CANAL_SNAKE) stage = Stage.DENIS_ROUTE;
        if ((Clip.PARK_MARK.id.equals(id) && stage != Stage.MARK_CHASE)
                || (Clip.MARK_BOND.id.equals(id) && stage != Stage.MARK_TAME)
                || (Clip.SERYOGA_ASH_TRAY.id.equals(id) && stage != Stage.SERYOGA_REVEAL && stage != Stage.POCKET_ROUTE)
                || Clip.GRISHA_HALL.id.equals(id))
            return null;
        for (Clip clip : CLIPS) if (clip.id.equals(id)) return id;
        return null;
    }

    synchronized int saveState() {
        int state = pendingClips | (arrivalSeen ? ARRIVAL_SEEN : 0);
        return state == 0 ? stage.saveCode : SAVE_FORMAT | state | stage.saveCode;
    }

    synchronized int saveAfterCutscene(String clip) {
        int state = saveState();
        return (state & ~STAGE_MASK) | stageAfterCutscene(clip).saveCode;
    }

    synchronized float[] saveMarkChase() {
        return stage.chasingMark() ? mark.snapshotChase() : null;
    }

    synchronized void restoreMarkChase(float[] saved) {
        if (stage.chasingMark()) mark.restoreChase(saved, stage.chaseLeg());
    }

    synchronized void restoreState(int saved) {
        cast.removeStoryActor(vlad);
        mark.reset();
        cast.removeStoryActor(grisha);
        cast.removeStoryActor(artem);
        vlad = grisha = artem = -1;
        dialogue = null;
        subtitle = null;
        pendingClips = 0;
        arrivalSeen = directorEnding = false;
        stage = Stage.VLAD;
        boolean hasClipState = (saved & SAVE_FORMAT) != 0;
        if (hasClipState && (saved & ~SAVE_MASK) != 0) return;
        int code = hasClipState ? saved & STAGE_MASK : saved;
        for (Stage candidate : Stage.values()) {
            if (candidate.saveCode != code) continue;
            stage = candidate;
            if (hasClipState) {
                pendingClips = saved & CLIP_MASK & ~Clip.GRISHA_HALL.bit;
                if (candidate != Stage.MARK_TAME) pendingClips &= ~Clip.MARK_BOND.bit;
                if (candidate != Stage.MARK_CHASE) pendingClips &= ~Clip.PARK_MARK.bit;
                if (candidate != Stage.SERYOGA_REVEAL && candidate != Stage.POCKET_ROUTE)
                    pendingClips &= ~Clip.SERYOGA_ASH_TRAY.bit;
                if (candidate == Stage.GRISHA_CALL && (pendingClips & Clip.ARTEM_WAKES.bit) != 0)
                    stage = Stage.ARTEM_WAKING;
                if (stage != Stage.ARTEM_WAKING) pendingClips &= ~Clip.ARTEM_WAKES.bit;
                if (candidate == Stage.CANAL_SNAKE && (pendingClips & Clip.GRISHA_BALCONY.bit) != 0)
                    stage = Stage.DENIS_ROUTE;
                arrivalSeen = (saved & ARRIVAL_SEEN) != 0;
            }
            return;
        }
    }

    synchronized void queueArrival() {
        if (stage != Stage.VLAD || arrivalSeen) return;
        arrivalSeen = true;
        queue(Clip.ARRIVAL);
    }

    synchronized String pollClip() {
        if (pendingClips == 0) return null;
        for (Clip next : CLIPS) {
            if ((pendingClips & next.bit) == 0) continue;
            pendingClips &= ~next.bit;
            return next.id;
        }
        return null;
    }

    synchronized void completeClip(String id) {
        stage = stageAfterCutscene(id);
    }

    private Stage stageAfterCutscene(String id) {
        Clip expected = stage.finishesWith;
        if (expected == null || !expected.id.equals(id) || (pendingClips & expected.bit) != 0) return stage;
        switch (stage) {
            case MARK_TAME: return Stage.MARK_NOTE;
            case SERYOGA_REVEAL: return Stage.POCKET_ROUTE;
            case ARTEM_WAKING: return Stage.GRISHA_CALL;
            case CANAL_POUR: return Stage.DENIS_HOME;
            case PARTY_DIRECTOR: return Stage.ENDING_DIRECTOR;
            case PARTY_FIRED: return Stage.ENDING_FIRED;
            case ENDING_DIRECTOR:
            case ENDING_FIRED: return Stage.EPILOGUE;
            case EPILOGUE: return Stage.CREDITS;
            case CREDITS: return Stage.POST_CREDITS;
            case POST_CREDITS: return Stage.COMPLETE;
            default: return stage;
        }
    }

    synchronized void setDirectorEnding(boolean selected) {
        directorEnding = selected;
    }

    private void queue(Clip clip) {
        pendingClips |= clip.bit;
    }

    String checklist() {
        Stage current = stage;
        StringBuilder text = new StringBuilder(current.progress);
        for (int i = 0; i < FRIENDS.length; i++) {
            text.append('\n').append(i < current.collected ? "☑ " : "☐ ").append(FRIENDS[i]);
        }
        return text.append("\n\n").append(current.objective).toString();
    }

    synchronized void update(float dt, Runner runner, boolean onFoot) {
        update(dt, runner, onFoot, 1f);
    }

    synchronized void update(float dt, Runner runner, boolean onFoot, float vladDance) {
        updateDialogue(dt);
        updateArtem(runner);
        if (vlad < 0 && near(runner, VLAD_X, VLAD_Z, ACTOR_RANGE)) {
            vlad = cast.spawn(NpcSystem.Kind.STORY, VLAD_X, VLAD_Z, .9f, VLAD_APPEARANCE);
        }
        NpcSystem.Actor vladActor = vladActor();
        if (vladActor != null) {
            vladActor.storyDance += (vladDance - vladActor.storyDance) * Math.min(1f, 6f * dt);
        }
        if (stage == Stage.MARK) mark.waitAtPark(runner, MarkEncounter.ROUTES[0][0]);
        else if (stage.chasingMark()) mark.pursue(dt, runner, stage.chaseLeg(), onFoot);
        else if (stage == Stage.MARK_TAME) mark.bond(runner);
        else if (hasTamedMark()) mark.follow(dt, runner, onFoot);
        NpcSystem.Actor passenger = mark.guest();
        if (grisha < 0 && stage.hasGrishaCompanion() && (passenger == null || passenger.appearance != NpcSystem.GRISHA_APPEARANCE)
                && near(runner, GRISHA_LANDING_X, GRISHA_LANDING_Z, ACTOR_RANGE)) {
            grisha = cast.spawn(NpcSystem.Kind.STORY, GRISHA_LANDING_X, GRISHA_LANDING_Z,
                                GRISHA_LANDING_HEADING, NpcSystem.GRISHA_APPEARANCE);
        }
    }

    private void updateArtem(Runner runner) {
        boolean resting = stage.collected < 3;
        if (!resting && stage != Stage.GRISHA_CALL) {
            if (artem >= 0) cast.removeStoryActor(artem);
            artem = -1;
            return;
        }
        NpcSystem.Actor current = cast.find(artem);
        if (current != null) {
            if (current.storyAsleep == resting) return;
            cast.removeStoryActor(artem);
        }
        artem = -1;
        if (near(runner, CLINIC_X, CLINIC_Z, ACTOR_RANGE)) {
            float x = resting ? NpcSystem.ARTEM_SLEEP_X : NpcSystem.ARTEM_STAND_X;
            float z = resting ? NpcSystem.ARTEM_SLEEP_Z : NpcSystem.ARTEM_STAND_Z;
            float heading = resting ? 0f : NpcSystem.ARTEM_STAND_HEADING;
            artem = cast.spawn(NpcSystem.Kind.STORY, x, z, heading, NpcSystem.ARTEM_APPEARANCE);
            NpcSystem.Actor spawned = cast.find(artem);
            if (spawned != null) spawned.storyAsleep = resting;
        }
    }

    synchronized boolean approach(Runner runner, boolean available) {
        return (stage == Stage.DENIS_ROUTE || stage == Stage.CANAL_SNAKE) && interact(runner, available);
    }

    synchronized String action(Runner runner, boolean available) {
        return canInteract(runner, available) ? stage.action : null;
    }

    synchronized String mountedPocketRouteAction(Runner runner, boolean available) {
        return mark.riding() && stage == Stage.POCKET_ROUTE && canInteract(runner, available) ? stage.action : null;
    }

    String mountedPocketHint(Runner runner, float yaw, boolean available) {
        return available && mark.riding() ? stage.pocketHint(runner.x, runner.z, yaw) : null;
    }

    synchronized boolean interact(Runner runner, boolean available) {
        if (!canInteract(runner, available)) return false;
        NpcSystem.Actor actor = speaker();
        if (actor != null) cast.faceStoryActor(actor, runner);
        switch (stage) {
            case VLAD:
                advance(Stage.MARK, Clip.VLAD_DANCE);
                break;
            case MARK:
                advance(Stage.MARK_CHASE, Clip.PARK_MARK);
                break;
            case MARK_CHASE:
                mark.startNextRun();
                advance(Stage.MARK_CHASE_LAST, null, "Денис: Вывернулся! Догоню тебя на повороте.");
                break;
            case MARK_CHASE_LAST:
                mark.bond(runner);
                advance(Stage.MARK_TAME, Clip.MARK_BOND);
                break;
            case SERYOGA:
                advance(Stage.SERYOGA_REVEAL, Clip.SERYOGA_ASH_TRAY);
                break;
            case POCKET_ROUTE:
                advance(Stage.CLINIC_BENCH, Clip.POCKET_ROUTE,
                        "Серёга: Справа пепельница. Я там сидел.",
                        "Серёга: Возьми все ВкусВиллы и Ozon Fresh, чтобы остаться директором.");
                break;
            case CLINIC_BENCH:
                advance(Stage.BAKERY_LIZA, Clip.CLINIC_BENCH,
                        "Денис: Артём, просыпайся!",
                        "Серёга: Так не встанет. Возьми хлеб у Лизы.");
                break;
            case BAKERY_LIZA:
                advance(Stage.ARTEM_WAKE, Clip.BAKERY_LIZA);
                break;
            case ARTEM_WAKE:
                advance(Stage.ARTEM_WAKING, Clip.ARTEM_WAKES);
                break;
            case GRISHA_CALL:
                advance(Stage.GRISHA_WAIT, Clip.GRISHA_CALL);
                break;
            case GRISHA_WAIT:
                advance(Stage.GRISHA_HALL, Clip.GRISHA_WAIT,
                        "Прошло ещё пятнадцать минут.",
                        "Денис: Пойду постучу.");
                break;
            case GRISHA_HALL:
                dialogue = null;
                subtitle = null;
                queue(Clip.GRISHA_HALL);
                break;
            case VLAD_AGAIN:
                advance(Stage.GRISHA_BALCONY, Clip.VLAD_AGAIN);
                break;
            case GRISHA_BALCONY:
                advance(Stage.DENIS_ROUTE, Clip.GRISHA_BALCONY,
                        "Гриша: Вот что значит летать на ушах!",
                        "Денис: Все в сборе. Поехали ко мне.");
                break;
            case DENIS_ROUTE:
                advance(Stage.CANAL_SNAKE, null);
                break;
            case CANAL_SNAKE:
                advance(Stage.CANAL_BUCKET, Clip.CANAL_LIFT);
                break;
            case CANAL_BUCKET:
                advance(Stage.CANAL_DOUSE, Clip.CANAL_BUCKET, "Денис набрал холодную воду.");
                break;
            case CANAL_DOUSE:
                advance(Stage.CANAL_POUR, Clip.CANAL_SNAKE);
                break;
            case DENIS_HOME:
                advance(directorEnding ? Stage.PARTY_DIRECTOR : Stage.PARTY_FIRED, Clip.DENIS_DOOR);
                queue(Clip.DENIS_PARTY);
                queue(directorEnding ? Clip.ENDING_DIRECTOR : Clip.ENDING_FIRED);
                queue(Clip.EPILOGUE);
                queue(Clip.CREDITS);
                queue(Clip.POST_CREDITS);
                break;
            default:
                return false;
        }
        return true;
    }

    private boolean canInteract(Runner runner, boolean available) {
        if (stage.phoneAction()) return available;
        if (!available || !runner.grounded || runner.fallen || runner.climb.active() || !stage.hasMarker()) return false;
        switch (stage) {
            case VLAD:
            case MARK:
            case VLAD_AGAIN:
                return cast.storyActorInReach(speaker(), runner, TALK_RANGE);
            case MARK_CHASE:
            case MARK_CHASE_LAST:
                return mark.canCatch(runner, stage.chaseLeg());
            default:
                return markerInReach(runner, stage);
        }
    }

    synchronized boolean finishHall() {
        if (stage != Stage.GRISHA_HALL) return false;
        pendingClips &= ~Clip.GRISHA_HALL.bit;
        advance(Stage.VLAD_AGAIN, null);
        return true;
    }

    private NpcSystem.Actor speaker() {
        switch (stage) {
            case VLAD:
            case VLAD_AGAIN: return cast.find(vlad);
            case MARK:
            case MARK_CHASE:
            case MARK_CHASE_LAST: return mark.actor();
            default: return null;
        }
    }

    private static boolean markerInReach(Runner runner, Stage target) {
        float range = target == Stage.CANAL_DOUSE ? CANAL_POUR_REACH : TALK_RANGE;
        if (!near(runner, target.x, target.z, range)) return false;
        World world = runner.world;
        float floor = world.floorNear(target.x, target.z, target.y);
        if (Math.abs(floor - runner.y) > LEVEL_RANGE || !world.walkable(target.x, target.z, floor)
                || !world.walkable(runner.x, runner.z, runner.y)) return false;
        float dx = target.x - runner.x, dz = target.z - runner.z;
        int probes = Math.max(1, (int) Math.ceil(Math.hypot(dx, dz) / .15));
        for (int i = 1; i <= probes; i++) {
            float t = (float) i / probes;
            float y = runner.y + (floor - runner.y) * t + .6f;
            if (world.solidAt(runner.x + dx * t, runner.z + dz * t, .08f, y)) return false;
        }
        return true;
    }

    private void advance(Stage next, Clip clip, String... lines) {
        if (lines.length > 0) speak(lines);
        if (clip != null) queue(clip);
        stage = next;
    }

    private void speak(String[] spoken) {
        dialogue = spoken;
        line = 0;
        showLine();
    }

    private void showLine() {
        subtitle = dialogue[line];
        lineTime = Math.max(2f, subtitle.length() * .062f);
    }

    private void updateDialogue(float dt) {
        if (dialogue == null) return;
        lineTime -= dt;
        if (lineTime > 0f) return;
        if (++line < dialogue.length) showLine();
        else {
            dialogue = null;
            subtitle = null;
        }
    }

    private static boolean near(Runner runner, float x, float z, float range) {
        float dx = x - runner.x, dz = z - runner.z;
        return dx * dx + dz * dz <= range * range;
    }
}
