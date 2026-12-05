package ru.pearl.walk;

/** Timed direction for scenes rendered by the ordinary district camera and actors. */
final class LiveCutscene {
    private static final float EPILOGUE_DRINK_EXTRA = 2.368f;
    private static final int EPILOGUE_DRINK_START_MS = 8_120, EPILOGUE_DRINK_LENGTH_MS = 560;
    private static final int CANAL_LIFT_BASE_MS = 16_700, CANAL_GRISHA_START_MS = 8_960, CANAL_GRISHA_EXTRA_MS = 2_176;
    private static final float CANAL_GRISHA_EXTRA = CANAL_GRISHA_EXTRA_MS / 1000f;

    enum Speaker { NONE, DENIS, VLAD, GIRL, SERYOGA, PASSERBY, ARTEM, GRISHA, LIZA, MARK, WOMAN, HAT_VENDOR }

    enum Shot {
        OPENING("arrival", 8.6f,
                new Cue(.8f, 4.5f, Speaker.NONE, "У Дениса день рождения. Собрать четырёх друзей."),
                new Cue(4.65f, 8.44f, Speaker.NONE, "Влад у заднего входа Плазы. Он подскажет, где искать Марка.")),
        VLAD_FIRST("vlad_dance", 9.2f,
                new Cue(2.25f, 4.45f, Speaker.DENIS, "Денис: Ты не знаешь, где пацаны?"),
                new Cue(4.65f, 8.15f, Speaker.VLAD, "Влад: В парке много собак. Посмотри, не затерялся ли там Марк.")),
        VLAD_RETURN("vlad_again", 12.5f,
                new Cue(1.38f, 4.94f, Speaker.DENIS, "Денис: Влад, одолжи мне одну девушку. Надо выманить Гришу."),
                new Cue(5.07f, 7.46f, Speaker.VLAD, "Влад: Садись с Денисом, помоги ему."),
                new Cue(7.59f, 10.07f, Speaker.GIRL, "Подруга Влада: Хорошо, Денис. На Марке сяду за тобой.")),
        MARK_MEET("park_mark", 4.3f,
                new Cue(.36f, 2.15f, Speaker.DENIS, "Денис: Марк? Иди сюда!"),
                new Cue(2.24f, 4.23f, Speaker.DENIS, "Денис: Опять рванёт. За ним!")),
        MARK_BOND("mark_bond", 9.05f,
                new Cue(.33f, 2.82f, Speaker.DENIS, "Денис: Спокойно, Марк. Видишь, я свой."),
                new Cue(2.97f, 5.49f, Speaker.DENIS, "Денис: Молодец. Поедем вместе за Серёгой."),
                new Cue(5.72f, 8.91f, Speaker.MARK, "Марк: Серёга просил передать тебе записку. Держи.")),
        SERYOGA("seryoga_ashtray", 34.5f,
                new Cue(.80f, 2.95f, Speaker.NONE, "Улица Адмирала Трибуца, 7"),
                new Cue(2.98f, 5.70f, Speaker.SERYOGA, "Серёга: Ну ёбаный в рот! Я тут, блять, сижу нахуй!"),
                new Cue(5.76f, 7.71f, Speaker.PASSERBY, "Прохожий: Ебать, пепельница разговаривает."),
                new Cue(7.80f, 9.63f, Speaker.DENIS, "Денис: Серёга? Ты куда пропал?"),
                new Cue(9.80f, 13.30f, Speaker.SERYOGA, "Серёга: Да я джинна нахуй послал. Он меня и уменьшил."),
                new Cue(13.52f, 15.33f, Speaker.SERYOGA, "Серёга: Ну, за удачу."),
                new Cue(16.27f, 18.27f, Speaker.DENIS, "Денис: Как тебе вернуть рост?"),
                new Cue(18.49f, 21.99f, Speaker.SERYOGA, "Серёга: Артём навайбкодит зелье. Он у поликлиники."),
                new Cue(22.19f, 25.83f, Speaker.SERYOGA, "Серёга: У него медкомиссия. Ищи у входа, возле лавочки."),
                new Cue(26.07f, 28.87f, Speaker.DENIS, "Денис: Лезь в нагрудный карман. Вместе его найдём."),
                new Cue(29.08f, 31.74f, Speaker.SERYOGA, "Серёга: Меня спроси, если собьёшься."),
                new Cue(31.95f, 33.93f, Speaker.SERYOGA, "Серёга: Карман только не застёгивай!")),
        POCKET_ROUTE("pocket_route", 8.96f, true,
                new Cue(.06f, 2.28f, Speaker.SERYOGA, "Серёга: Захвати все «ВкусВиллы» и «Ozon Fresh»."),
                new Cue(2.35f, 3.55f, Speaker.DENIS, "Денис: А если не захвачу?"),
                new Cue(3.63f, 6.43f, Speaker.SERYOGA, "Серёга: Уволят, и меня из кармана вытряхнут."),
                new Cue(6.51f, 8.65f, Speaker.SERYOGA, "Серёга: Стой-стой-стой-стой, я перепутал поворот.")),
        CLINIC_BENCH("clinic_bench", 6.64f, true,
                new Cue(.83f, 2.52f, Speaker.DENIS, "Денис: Артём? Ты меня слышишь?"),
                new Cue(2.61f, 3.58f, Speaker.PASSERBY, "Медсестра: С утра лежит."),
                new Cue(3.65f, 6.33f, Speaker.SERYOGA, "Серёга: Возьми хлеб у Лизы. От запаха проснётся.")),
        BAKERY_LIZA("bakery_liza", 6.7f, true,
                new Cue(.75f, 2.54f, Speaker.LIZA, "Лиза: Что, Артём снова ебало топит?"),
                new Cue(2.70f, 5.47f, Speaker.DENIS, "Денис: Да он уже в сиськи сопли напускал.")),
        ARTEM_WAKES("artem_wakes", 13.2f, true,
                new Cue(0.6667f, 2.375f, Speaker.DENIS, "Денис: Артём, я хлеб принёс."),
                new Cue(2.53f, 5.03f, Speaker.ARTEM, "Артём: Поднимите мои сиськи."),
                new Cue(5.09f, 6.53f, Speaker.ARTEM, "Артём: О, вот теперь и вижу."),
                new Cue(6.85f, 10.69f, Speaker.ARTEM, "Артём: Пройду медкомиссию и навайбкодю зелье."),
                new Cue(10.81f, 13.05f, Speaker.ARTEM, "Артём: На дне рождения излечу этого пиздюшка.")),
        GRISHA_CALL("grisha_call", 8.9f,
                new Cue(.22f, 3.99f, Speaker.DENIS, "Денис: Гриш, я от поликлиники иду к тебе. Давай навстречу."),
                new Cue(4.24f, 5.97f, Speaker.GRISHA, "Гриша: Да, щас выйду. Погоди."),
                new Cue(6.26f, 8.23f, Speaker.GRISHA, "Гриша: Пятнадцать минут — и я буду.")),
        GRISHA_WAIT("grisha_wait", 7.27f, true,
                new Cue(0f, 1.5f, Speaker.NONE, "15 минут спустя"),
                new Cue(1.67f, 4.55f, Speaker.SERYOGA, "Серёга: Этот пидор, блять, как всегда опаздывает нахуй."),
                new Cue(4.79f, 6.97f, Speaker.SERYOGA, "Серёга: Пятый подъезд, шестой этаж.")),
        GRISHA_HALL("grisha_hall", 3.9f,
                new Cue(.18f, 3.68f, Speaker.SERYOGA, "Серёга: Гриша девушек до паники боится. Разъеби их.")),
        GRISHA_BALCONY("grisha_balcony", 14.1f, true,
                new Cue(0f, 1.9583f, Speaker.NONE, "Адмирала Черокова, 22 · Подъезд 5 · 6-й этаж"),
                new Cue(2.68f, 6.47f, Speaker.WOMAN, "Женщина: А-а-а!"),
                new Cue(7.72f, 9.31f, Speaker.GRISHA, "Гриша: Да ну нахуй!"),
                new Cue(12.24f, 14.10f, Speaker.GRISHA, "Гриша: Денис, ну ты что, совсем ебанутый, что ли?")),
        CANAL_LIFT("canal_lift", CANAL_LIFT_BASE_MS / 1000f + CANAL_GRISHA_EXTRA, true,
                new Cue(.18f, 4.56f, Speaker.SERYOGA, "Серёга: Это Ёрмунганд из God of War. Денис, попробуй его поднять."),
                new Cue(4.80f, 5.95f, Speaker.DENIS, "Денис: Раз… два…"),
                new Cue(6.40f, 9.06f, Speaker.SERYOGA, "Серёга: Хули ты думал? 35 тонн."),
                new Cue(9.14f, 10.91f, Speaker.GRISHA, "Гриша: Марк, ну-ка подойди, понюхай."),
                new Cue(9.95f + CANAL_GRISHA_EXTRA, 11.60f + CANAL_GRISHA_EXTRA,
                        Speaker.MARK, "Марк: Это хуй!"),
                new Cue(12.50f + CANAL_GRISHA_EXTRA, 16.34f + CANAL_GRISHA_EXTRA,
                        Speaker.SERYOGA, "Серёга: Чтобы его уменьшить, полей холодной водой. Стопроцентная тактика.")),
        CANAL_BUCKET("canal_bucket", 10.25f, true,
                new Cue(1.125f, 2.375f, Speaker.DENIS, "Денис: Сейчас наберу воды."),
                new Cue(5.78f, 6.56f, Speaker.GRISHA, "Гриша: Держи ровно."),
                new Cue(6.63f, 8.08f, Speaker.SERYOGA, "Серёга: Теперь обратно к змею.")),
        CANAL_SNAKE("canal_snake", 6.95f, true,
                new Cue(.15f, 1.68f, Speaker.SERYOGA, "Серёга: Ведро наготове?"),
                new Cue(2.11f, 3.49f, Speaker.DENIS, "Денис: Сейчас полью."),
                new Cue(5.16f, 6.88f, Speaker.PASSERBY, "Рыбак: Теперь на удочку можно.")),
        DENIS_DOOR("denis_door", 7.95f, true,
                new Cue(0f, 3.25f, Speaker.NONE, BirthdayScenario.DENIS_ADDRESS),
                new Cue(3.25f, 4.7083f, Speaker.DENIS, "Денис: Ну вот, пришли."),
                new Cue(5.80f, 6.97f, Speaker.MARK, "Марк: Все на месте?"),
                new Cue(7.04f, 7.94f, Speaker.DENIS, "Денис: Заходите.")),
        DENIS_PARTY("denis_party", 6.70f, true,
                new Cue(0f, 1.7083f, Speaker.NONE, "Квартира Дениса"),
                new Cue(1.7083f, 3.4583f, Speaker.DENIS, "Денис: Все собрались. Начинаем!"),
                new Cue(3.4583f, 5.2083f, Speaker.GRISHA, "Гриша: Я даже уши не задел в дверях."),
                new Cue(5.2083f, 6.67f, Speaker.NONE, "Все: С днём рождения!")),
        ENDING_DIRECTOR("ending_director", 14.6f, true,
                new Cue(.20f, 1.85f, Speaker.NONE, "Все территории собраны"),
                new Cue(2.15f, 5.78f, Speaker.DENIS, "Денис: Все точки наши. Я всё ещё директор «Яндекс Лавки»!")),
        ENDING_FIRED("ending_fired", 15f, true,
                new Cue(.13f, 2.30f, Speaker.NONE, "Территории собраны не все"),
                new Cue(2.34f, 5.44f, Speaker.DENIS, "Денис: Меня уволили. Из запасов батон и водка."),
                new Cue(11.14f, 14.20f, Speaker.DENIS, "Денис: Марк! Я не про это занюхивать говорил.")),
        EPILOGUE("epilogue", 15.6f + EPILOGUE_DRINK_EXTRA, true,
                new Cue(0.4583f, 2.9583f, Speaker.ARTEM, "Артём: Я же говорил, что я навайбкодю зелье."),
                new Cue(2.9583f, 5.625f, Speaker.DENIS, "Денис: Погоди. Ты его прямо сейчас сцеживаешь?"),
                new Cue(5.625f, 7.9583f, Speaker.ARTEM, "Артём: Да. Держи, Серёга, пока свежее."),
                new Cue(10.6667f + EPILOGUE_DRINK_EXTRA, 14.96f,
                        Speaker.SERYOGA, "Серёга: Да мне и в кармане заебись было."),
                new Cue(15f, 17.33f, Speaker.GRISHA, "Гриша: Да ты бы к Денису в очко залез.")),
        CREDITS("credits", 9.45f, true,
                new Cue(.10f, 2.42f, Speaker.NONE, "Жемчужная Плаза · Собрать пацанов")),
        POST_CREDITS("post_credits", 7.0f, true,
                new Cue(.10f, 1.20f, Speaker.NONE, "Чуть раньше, у КБ"),
                new Cue(1.20f, 3.86f, Speaker.SERYOGA, "Серёга: Джинна встретите? Пошлите его нахуй!"),
                new Cue(4.00f, 6.86f, Speaker.SERYOGA, "Серёга: Ну что, до встречи во второй части!")),
        HAT_SHOP("hat_shop", 11.50f,
                new Cue(.62f, 5.08f, Speaker.DENIS, "Денис: Я хочу какую-то шапку, там не въебательскую, необычную очень."),
                new Cue(5.52f, 7.74f, Speaker.HAT_VENDOR, "Продавщица: Может вам папаху?"),
                new Cue(8.31f, 10.55f, Speaker.DENIS, "Денис: По пизде себе дай, дура.")),
        CHALK_CIRCLE(ChalkCircle.SHOT_ID, ChalkCircle.DURATION,
                new Cue(ChalkCircle.LINE_START, ChalkCircle.LINE_END, Speaker.WOMAN, "Женщина: " + ChalkCircle.LINE)),
        CANAL_FISHERMAN(CanalFisherman.ID, CanalFisherman.DURATION, true,
                new Cue(CanalFisherman.LINE_START, CanalFisherman.LINE_END, Speaker.PASSERBY, CanalFisherman.CAPTION));

        private static final Shot[] ALL = values();
        final String id;
        final float duration;
        final boolean authored;
        final Cue[] cues;

        Shot(String id, float duration, Cue... cues) {
            this(id, duration, false, cues);
        }

        Shot(String id, float duration, boolean authored, Cue... cues) {
            this.id = id;
            this.duration = duration;
            this.authored = authored;
            this.cues = cues;
        }

        EasterEggProgress.Egg easterEgg() {
            switch (this) {
                case HAT_SHOP: return EasterEggProgress.Egg.HAT_SHOP;
                case CHALK_CIRCLE: return EasterEggProgress.Egg.CHALK_CIRCLE;
                case CANAL_FISHERMAN: return EasterEggProgress.Egg.FISHERMAN;
                default: return null;
            }
        }

        static Shot forClip(String id) {
            for (Shot shot : ALL) if (shot.id.equals(id)) return shot;
            return null;
        }
    }

    static final class Cue {
        final float start, end;
        final Speaker speaker;
        final String caption;

        Cue(float start, float end, Speaker speaker, String caption) {
            this.start = start;
            this.end = end;
            this.speaker = speaker;
            this.caption = caption;
        }
    }

    private static final float RETURN_SECONDS = .48f;
    private static final float AUDIO_STALL_TIMEOUT = 3f;
    final Shot shot;
    private final boolean mountedPocketRoute;
    private volatile float time;
    private volatile boolean skipRequested, finished;
    private volatile float skipAge = -1f;
    private volatile boolean followsAudio, firstFrameDrawn;
    private volatile int audioPosition;
    private float audioStall;
    private float skipWeight;
    private double cameraTurn = Double.NaN;

    LiveCutscene(Shot shot, int positionMillis) {
        this(shot, positionMillis, false);
    }

    LiveCutscene(Shot shot, int positionMillis, boolean markRiding) {
        this.shot = shot;
        mountedPocketRoute = markRiding && shot == Shot.POCKET_ROUTE;
        time = Math.max(0f, Math.min(shot.duration - .05f, positionMillis / 1000f));
    }

    static final int TIMELINE_REVISION = 13;

    static int resumePosition(Shot shot, int position, int timelineRevision) {
        if (shot == null || timelineRevision == 0 && (shot.authored || shot == Shot.SERYOGA)) return 0;
        if (timelineRevision < 3 && (shot == Shot.OPENING || shot == Shot.VLAD_RETURN
                || shot == Shot.GRISHA_CALL || shot == Shot.GRISHA_HALL || shot == Shot.CANAL_LIFT)) return 0;
        if (timelineRevision < 4 && (shot == Shot.SERYOGA || shot == Shot.POCKET_ROUTE
                || shot == Shot.CLINIC_BENCH || shot == Shot.ARTEM_WAKES || shot == Shot.GRISHA_WAIT)) return 0;
        if (timelineRevision < 5 && (shot == Shot.ARTEM_WAKES || shot == Shot.DENIS_DOOR
                || shot == Shot.DENIS_PARTY)) return 0;
        if (timelineRevision < 6 && (shot == Shot.GRISHA_WAIT || shot == Shot.DENIS_DOOR)) return 0;
        if (timelineRevision < 7 && (shot == Shot.CANAL_LIFT || shot == Shot.CANAL_BUCKET
                || shot == Shot.CANAL_SNAKE || shot == Shot.DENIS_DOOR || shot == Shot.DENIS_PARTY)) return 0;
        if (timelineRevision < 8 && (shot == Shot.CANAL_LIFT || shot == Shot.POST_CREDITS)) return 0;
        if (timelineRevision < 10 && (shot == Shot.GRISHA_BALCONY || shot == Shot.ARTEM_WAKES)) return 0;
        if (timelineRevision < 11 && (shot == Shot.OPENING || shot == Shot.GRISHA_BALCONY || shot == Shot.ENDING_FIRED)) return 0;
        if (timelineRevision < 13 && shot == Shot.GRISHA_CALL) return Math.min(position, 4_130);
        if (timelineRevision < 12 && shot == Shot.CANAL_LIFT && position > CANAL_GRISHA_START_MS) {
            return Math.min(position, CANAL_LIFT_BASE_MS) + CANAL_GRISHA_EXTRA_MS;
        }
        if (timelineRevision < 9 && shot == Shot.EPILOGUE && position > EPILOGUE_DRINK_START_MS) {
            float completed = Math.min(1f, (position - EPILOGUE_DRINK_START_MS) / (float) EPILOGUE_DRINK_LENGTH_MS);
            int oldDuration = Math.round((shot.duration - EPILOGUE_DRINK_EXTRA) * 1_000f);
            return Math.min(position, oldDuration) + Math.round(EPILOGUE_DRINK_EXTRA * 1_000f * completed);
        }
        if (timelineRevision < 2) {
            switch (shot) {
                case CREDITS:
                case BAKERY_LIZA:
                case GRISHA_BALCONY:
                case ENDING_DIRECTOR:
                case ENDING_FIRED:
                    return 0;
                default:
                    break;
            }
        }
        return position;
    }

    boolean atVlad() { return shot == Shot.VLAD_FIRST || shot == Shot.VLAD_RETURN; }
    boolean atMark() { return shot == Shot.MARK_MEET || shot == Shot.MARK_BOND; }
    boolean atSeryoga() { return shot == Shot.SERYOGA; }
    boolean atHatShop() { return shot == Shot.HAT_SHOP; }
    boolean poursWater() { return shot == Shot.CANAL_SNAKE; }
    boolean inGameplay() { return mountedPocketRoute || poursWater() || shot == Shot.GRISHA_CALL || shot == Shot.GRISHA_HALL; }
    float seconds() { return time; }
    boolean allowsCrowd() { return atVlad() && !skipRequested && time < 1.35f; }
    int position() { return Math.round(time * 1000f); }
    boolean finished() { return finished; }
    boolean finishedForSave() { return finished || skipRequested; }
    void requestSkip() { skipRequested = true; }

    void followAudio() {
        audioPosition = position();
        followsAudio = true;
    }

    boolean followsAudio() { return followsAudio; }
    boolean readyToStartAudio() { return !followsAudio || firstFrameDrawn; }
    void setAudioPosition(int position) { audioPosition = position; }
    void continueWithoutAudio() { followsAudio = false; }

    float fade() {
        if (!shot.authored || inGameplay()) return 0f;
        if (skipAge >= 0f) return smooth(skipAge / RETURN_SECONDS);
        float entrance = 1f - smooth(time / .22f);
        float exit = shot == Shot.GRISHA_BALCONY ? 0f : smooth((time - shot.duration + .30f) / .30f);
        return Math.max(entrance, exit);
    }

    void advance(float dt) {
        if (skipRequested && skipAge < 0f) {
            skipWeight = cameraWeight();
            skipAge = 0f;
        }
        if (skipAge >= 0f) skipAge += dt;
        else if (followsAudio) {
            float played = Math.min(shot.duration, audioPosition / 1000f);
            if (played > time) {
                time = played;
                audioStall = 0f;
            } else if ((audioStall += Math.min(dt, .25f)) >= AUDIO_STALL_TIMEOUT) continueWithoutAudio();
        } else time = Math.min(shot.duration, time + dt);
    }

    void frameRendered() {
        if (followsAudio) firstFrameDrawn = true;
        if (time >= shot.duration || skipAge >= RETURN_SECONDS) finished = true;
    }

    float cameraWeight() {
        if (inGameplay()) return 0f;
        if (shot.authored) return 1f;
        if (skipAge >= 0f) return skipWeight * (1f - smooth(skipAge / RETURN_SECONDS));
        float t = time;
        float entrance = shot == Shot.SERYOGA ? 1f : smooth(t / .95f);
        float exitDuration = shot == Shot.MARK_BOND ? .50f : 1.25f;
        return entrance * (1f - smooth((t - (shot.duration - exitDuration)) / exitDuration));
    }

    float walk() {
        if (shot != Shot.OPENING || skipAge >= 0f) return 0f;
        float t = time;
        return .64f * smooth((t - 1.05f) / .8f) * (1f - smooth((t - 5.35f) / .9f));
    }

    float dance() {
        float t = time;
        if (shot == Shot.VLAD_FIRST) return 1f - .96f * smooth((t - 2f) / .72f);
        return 1f - .72f * smooth((t - 1.1f) / .65f) * (1f - smooth((t - 9.8f) / .45f));
    }

    float markTrust() {
        float trust = smooth((time - 2.12f) / 1.88f);
        return skipAge < 0f ? trust : mix(trust, 1f, smooth(skipAge / RETURN_SECONDS));
    }

    float markPet() {
        if (shot != Shot.MARK_BOND || skipAge >= 0f) return 0f;
        float t = time;
        return smooth((t - .6f) / .75f) * (1f - smooth((t - 2.42f) / .70f));
    }

    float seryogaApproach() {
        return skipAge >= 0f ? 0f : .64f * span(time, 5.80f, 6.35f, 9.70f, 10.30f);
    }

    float seryogaReach() {
        return skipAge >= 0f ? 0f : span(time, 27.05f, 28.00f, 30.53f, 31.60f);
    }

    float seryogaTransfer() { return skipAge >= 0f ? 1f : smooth((time - 28.12f) / 2.78f); }

    float seryogaStartled() { return span(time, 2.93f, 3.23f, 4.19f, 5.70f); }

    float seryogaToast() { return span(time, 13.54f, 15.04f, 15.32f, 16.12f); }

    private static float span(float t, float start, float full, float release, float end) {
        return smooth((t - start) / (full - start)) * (1f - smooth((t - release) / (end - release)));
    }

    String title() { return shot == Shot.OPENING && skipAge < 0f && time < 2.6f ? "Жемчужный переполох" : null; }
    String caption() { Cue cue = currentCue(); return cue == null ? null : cue.caption; }
    Speaker speaker() { Cue cue = currentCue(); return cue == null ? Speaker.NONE : cue.speaker; }

    // RMS envelope of Liza's recording in 50 ms windows, placed at 718 ms in the mix.
    private static final byte[] LIZA_JAW = {
            0, 2, 67, 87, 90, 90, 81, 20, 2, 15, 50, 33, 22, 0, 22, 47, 28, 43, 28,
            27, 25, 22, 90, 90, 75, 75, 19, 0, 53, 37, 3, 9, 6, 0, 0, 0, 0
    };

    float lizaJaw() {
        if (shot != Shot.BAKERY_LIZA) return 0f;
        float sample = (time - .718f) * 20f;
        if (sample < 0f || sample >= LIZA_JAW.length - 1) return 0f;
        int at = (int) sample;
        return (LIZA_JAW[at] + (LIZA_JAW[at + 1] - LIZA_JAW[at]) * (sample - at)) * .01f;
    }
    private Cue currentCue() {
        if (skipAge >= 0f) return null;
        float t = time;
        for (Cue cue : shot.cues) {
            if (t >= cue.start && t < cue.end) return cue;
        }
        return null;
    }

    /** Eye then target in world coordinates, relative to the scene's actor. */
    void composition(float x, float y, float z, float[] view) {
        float drift = smooth(time / shot.duration);
        if (shot == Shot.OPENING) {
            view[0] = x - 1.45f - .65f * drift;
            view[1] = y + 1.9f + .33f * drift;
            view[2] = z + 4.48f;
            view[3] = x + .18f;
            view[4] = y + 1.46f + .28f * drift;
            view[5] = z - 2.8f;
        } else {
            view[0] = x - 1.65f + .88f * drift;
            view[1] = y + 2.16f - .23f * drift;
            view[2] = z - 5.62f + .5f * drift;
            view[3] = x - (shot == Shot.VLAD_RETURN ? .58f : .24f);
            view[4] = y + 1.03f;
            view[5] = z + .56f;
        }
    }

    void composeMark(float x, float y, float z, float denisX, float denisZ, float[] view) {
        float dx = denisX - x, dz = denisZ - z;
        float separation = Math.max(.20f, (float) Math.hypot(dx, dz));
        float drift = smooth(time / shot.duration);
        float distance = 3.36f + .30f * drift;
        float threeQuarter = (shot == Shot.MARK_BOND ? -.74f : .65f) + .30f * drift;
        view[3] = x + dx * .48f;
        view[4] = y + (shot == Shot.MARK_BOND ? 1.05f : .92f);
        view[5] = z + dz * .48f;
        // A view from the side keeps the rider and Mark's head separate in the frame.
        view[0] = view[3] + (dz * distance + dx * threeQuarter) / separation;
        view[1] = y + 1.49f + .22f * drift;
        view[2] = view[5] + (-dx * distance + dz * threeQuarter) / separation;
    }

    void composeSeryoga(float x, float y, float z, float denisX, float denisY, float denisZ, float[] view) {
        float near = span(time, 5.8f, 9.55f, 25.78f, 28.12f);
        float reply = .66f * span(time, 16.18f, 16.61f, 17.96f, 18.43f);
        float hand = smooth((time - 26.04f) / 2.08f);
        float drift = smooth(time / 25.8f);
        // Establish the entrance from the public walk, then hold on the eyes above the rim.
        view[0] = mix(x + 2.52f, x + .16f + .07f * drift, near);
        view[1] = mix(y + 1.78f, y + ASHTRAY_EYE + .103f, near);
        view[2] = mix(z + 4.85f, z + .43f - .027f * drift, near);
        view[3] = mix(x - 1.35f, x + .012f, near);
        view[4] = mix(y + 1.92f, y + ASHTRAY_EYE, near);
        view[5] = mix(z - .87f, z, near);
        // Bring Denis's face and the transfer to the pocket into the same shot.
        float twoShot = Math.max(reply, hand);
        view[0] = mix(view[0], x + 1.72f, twoShot);
        view[1] = mix(view[1], y + 1.53f, twoShot);
        view[2] = mix(view[2], z + mix(1.60f, -.65f, hand), twoShot);
        view[3] = mix(view[3], (x + denisX) * .5f, twoShot);
        view[4] = mix(view[4], (y + denisY) * .5f + 1.18f + .13f * reply, twoShot);
        view[5] = mix(view[5], (z + denisZ) * .5f, twoShot);
    }

    private static final float ASHTRAY_EYE = BirthdayScenario.ASHTRAY_BOWL + .176f;

    /** Travels around the subjects even if the two viewpoints face opposite ways. */
    void blendView(float[] view, float weight, float eyeX, float eyeY, float eyeZ,
                   float targetX, float targetY, float targetZ) {
        float fromX = eyeX - targetX, fromZ = eyeZ - targetZ;
        float toX = view[0] - view[3], toZ = view[2] - view[5];
        double start = Math.atan2(fromX, fromZ);
        double fullTurn = 2 * Math.PI;
        double turn = Math.IEEEremainder(Math.atan2(toX, toZ) - start, fullTurn);
        // Crossing a half-turn while the shot drifts must keep the same side of the orbit.
        if (Double.isFinite(cameraTurn)) turn += fullTurn * Math.rint((cameraTurn - turn) / fullTurn);
        cameraTurn = turn;
        double angle = start + turn * weight;
        float radius = mix((float) Math.hypot(fromX, fromZ), (float) Math.hypot(toX, toZ), weight);
        float lift = mix(eyeY - targetY, view[1] - view[4], weight);
        view[3] = mix(targetX, view[3], weight);
        view[4] = mix(targetY, view[4], weight);
        view[5] = mix(targetZ, view[5], weight);
        view[0] = view[3] + radius * (float) Math.sin(angle);
        view[1] = view[4] + lift;
        view[2] = view[5] + radius * (float) Math.cos(angle);
    }

    private static float mix(float from, float to, float t) { return from + (to - from) * t; }

    private static float smooth(float t) {
        t = Math.max(0f, Math.min(1f, t));
        return t * t * (3f - 2f * t);
    }
}
