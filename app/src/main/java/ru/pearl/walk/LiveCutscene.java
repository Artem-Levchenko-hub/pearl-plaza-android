package ru.pearl.walk;

/** Timed direction for scenes rendered by the ordinary district camera and actors. */
final class LiveCutscene {
    enum Speaker { NONE, DENIS, VLAD, GIRL, SERYOGA, PASSERBY, ARTEM, GRISHA, LIZA, MARK, WOMAN }

    enum Shot {
        OPENING("arrival", 8.6f,
                new Cue(.8f, 4.5f, Speaker.NONE, "У Дениса день рождения. До праздника нужно собрать пятерых друзей."),
                new Cue(4.65f, 7.85f, Speaker.NONE, "Первый в списке — Влад. Он у заднего входа Плазы.")),
        VLAD_FIRST("vlad_dance", 9.2f,
                new Cue(2.25f, 4.45f, Speaker.DENIS, "Денис: Ты не знаешь, где пацаны?"),
                new Cue(4.65f, 8.15f, Speaker.VLAD, "Влад: В парке много собак. Посмотри, не затерялся ли там Марк.")),
        VLAD_RETURN("vlad_again", 8.8f,
                new Cue(1.25f, 3.2f, Speaker.DENIS, "Денис: Кто поможет выманить Гришу?"),
                new Cue(3.4f, 5.55f, Speaker.GIRL, "Подруга Влада: Помогу. Покажи, где балкон."),
                new Cue(5.75f, 7.85f, Speaker.VLAD, "Влад: Удачи, я держу ритм!")),
        MARK_MEET("park_mark", 4.3f,
                new Cue(.60f, 2.12f, Speaker.DENIS, "Денис: Марк? Это я. Иди сюда!"),
                new Cue(2.16f, 3.98f, Speaker.DENIS, "Денис: Сейчас опять рванёт. За ним!")),
        MARK_BOND("mark_bond", 5.6f,
                new Cue(.55f, 2.82f, Speaker.DENIS, "Денис: Спокойно, Марк. Видишь, я свой."),
                new Cue(2.95f, 5.05f, Speaker.DENIS, "Денис: Молодец. Поедем вместе за Серёгой.")),
        SERYOGA("seryoga_ashtray", 49.5f,
                new Cue(.80f, 2.95f, Speaker.NONE, "Улица Адмирала Трибуца, 7"),
                new Cue(3.10f, 5.40f, Speaker.SERYOGA, "Серёга: Эй! Я тут вообще-то сижу!"),
                new Cue(5.55f, 7.50f, Speaker.PASSERBY, "Прохожий: Пепельница разговаривает?.."),
                new Cue(7.80f, 10.12f, Speaker.DENIS, "Денис: Серёга? Ты куда пропал?"),
                new Cue(10.36f, 14.24f, Speaker.SERYOGA, "Серёга: Нашёл лампу. Из неё джинн вылез: «Назови одно желание»."),
                new Cue(14.44f, 16.29f, Speaker.DENIS, "Денис: И что ты пожелал?"),
                new Cue(16.48f, 20.46f, Speaker.SERYOGA, "Серёга: Я ему: «Да пошёл ты нахуй». Он переспросил: «Уверен?»"),
                new Cue(20.65f, 24.73f, Speaker.SERYOGA, "Серёга: Я кивнул. Он щёлкнул пальцами. Теперь напёрсток вместо рюмки."),
                new Cue(24.93f, 28.61f, Speaker.DENIS, "Денис: Тебе ещё повезло с тем, как он понял желание."),
                new Cue(28.83f, 30.36f, Speaker.SERYOGA, "Серёга: Ну, за удачу."),
                new Cue(31.00f, 33.30f, Speaker.DENIS, "Денис: Как тебе вернуть рост?"),
                new Cue(33.50f, 37.46f, Speaker.SERYOGA, "Серёга: Артём навайбкодит зелье. Он сейчас у поликлиники."),
                new Cue(37.66f, 41.54f, Speaker.SERYOGA, "Серёга: У него медкомиссия для военкомата. Ищи у входа, возле лавочки."),
                new Cue(41.74f, 44.85f, Speaker.DENIS, "Денис: Залезай в нагрудный карман. Вместе его найдём."),
                new Cue(45.06f, 47.97f, Speaker.SERYOGA, "Серёга: Если собьёшься с дороги, спроси меня."),
                new Cue(48.07f, 49.00f, Speaker.SERYOGA, "Серёга: Карман не застёгивай!")),
        POCKET_ROUTE("pocket_route", 6.2f, true,
                new Cue(0f, 2.2083f, Speaker.SERYOGA, "Серёга: Захвати все «ВкусВиллы» и «Ozon Fresh»."),
                new Cue(2.2083f, 3.2917f, Speaker.DENIS, "Денис: А если не захвачу?"),
                new Cue(3.2917f, 5.25f, Speaker.SERYOGA, "Серёга: Уволят. И меня из кармана вытряхнут."),
                new Cue(5.25f, 6.2f, Speaker.SERYOGA, "Серёга: Стой, я перепутал поворот.")),
        CLINIC_BENCH("clinic_bench", 5.8f, true,
                new Cue(1.0417f, 2.4167f, Speaker.DENIS, "Денис: Артём? Ты меня слышишь?"),
                new Cue(2.4167f, 3.8333f, Speaker.PASSERBY, "Медсестра: Он так всё утро лежит."),
                new Cue(3.8333f, 5.7917f, Speaker.SERYOGA, "Серёга: У Хлебника возьми хлеб. На запах проснётся.")),
        BAKERY_LIZA("bakery_liza", 6.7f, true,
                new Cue(0f, 1.25f, Speaker.DENIS, "Денис: Лиза, дай хлеб для Артёма."),
                new Cue(1.25f, 2.375f, Speaker.LIZA, "Лиза: Комплимент и танец."),
                new Cue(2.375f, 3.5833f, Speaker.DENIS, "Денис: У тебя улыбка теплее свежего хлеба!"),
                new Cue(4.4167f, 6.5833f, Speaker.LIZA, "Лиза: Держи. Мы с Артёмом вообще-то встречаемся.")),
        ARTEM_WAKES("artem_wakes", 10.9f, true,
                new Cue(0.6667f, 2.375f, Speaker.DENIS, "Денис: Артём, я хлеб принёс."),
                new Cue(3.2917f, 4.0833f, Speaker.ARTEM, "Артём: Поднимите мои сиськи."),
                new Cue(5.375f, 6.3333f, Speaker.ARTEM, "Артём: Вот. Теперь вижу."),
                new Cue(7.7083f, 9.125f, Speaker.ARTEM, "Артём: Пройду медкомиссию и навайбкодю зелье."),
                new Cue(9.125f, 10.8333f, Speaker.ARTEM, "Артём: На день рождения привезу его Серёге.")),
        GRISHA_CALL("grisha_call", 4.9f, true,
                new Cue(0f, 1.125f, Speaker.DENIS, "Денис: Гриша, ты где?"),
                new Cue(1.125f, 3.25f, Speaker.GRISHA, "Гриша: Черокова, 22. Подъезд 5, этаж 6."),
                new Cue(3.25f, 4.7917f, Speaker.SERYOGA, "Серёга: Выходи быстрее. Ветер уши раздует!")),
        GRISHA_WAIT("grisha_wait", 6.5f, true,
                new Cue(0f, 1.5f, Speaker.NONE, "15 минут спустя"),
                new Cue(1.5f, 3.1667f, Speaker.MARK, "Марк: Я отмылся. А вы всё стоите?"),
                new Cue(3.1667f, 5.25f, Speaker.PASSERBY, "Соседка: Он так всю жизнь выходит."),
                new Cue(5.25f, 6.375f, Speaker.SERYOGA, "Серёга: Идём в пятый подъезд, на шестой этаж.")),
        GRISHA_HALL("grisha_hall", 6.8f, true,
                new Cue(0f, 1.5f, Speaker.SERYOGA, "Серёга: Может, он из-за них не выходит?"),
                new Cue(1.5f, 2.625f, Speaker.DENIS, "Денис: Девушки, можно пройти?"),
                new Cue(4.1667f, 4.875f, Speaker.DENIS, "Денис: Гриш?"),
                new Cue(4.875f, 5.5f, Speaker.NONE, "[За дверью грохот]"),
                new Cue(5.5f, 6.75f, Speaker.SERYOGA, "Серёга: Кажется, нам снова к Владу.")),
        GRISHA_BALCONY("grisha_balcony", 11.25f, true,
                new Cue(0f, 1.9583f, Speaker.NONE, "Адмирала Черокова, 22 · Подъезд 5 · 6-й этаж"),
                new Cue(2.5833f, 3.8333f, Speaker.WOMAN, "Женщина: А-а-а!")),
        CANAL_LIFT("canal_lift", 7.55f, true,
                new Cue(0f, 1.5833f, Speaker.SERYOGA, "Серёга: Давай, ты же сильный."),
                new Cue(2.4583f, 3.7083f, Speaker.DENIS, "Денис: Раз… два…"),
                new Cue(5.5f, 6.3333f, Speaker.DENIS, "Денис: Да он даже не качнулся!"),
                new Cue(6.3333f, 7.5417f, Speaker.SERYOGA, "Серёга: Триста миллионов тонн. Возьми ведро.")),
        CANAL_BUCKET("canal_bucket", 7.73f, true,
                new Cue(1.125f, 2.375f, Speaker.DENIS, "Денис: Сейчас наберу воды."),
                new Cue(5.9583f, 6.7083f, Speaker.GRISHA, "Гриша: Держи ровно."),
                new Cue(6.7083f, 7.7083f, Speaker.SERYOGA, "Серёга: Теперь обратно к змею.")),
        CANAL_SNAKE("canal_snake", 6.95f, true,
                new Cue(0f, 1.2083f, Speaker.SERYOGA, "Серёга: Это Ёрмунганд. Ты сильный, подними его."),
                new Cue(1.2083f, 2.2083f, Speaker.DENIS, "Денис: Он вообще не двигается!"),
                new Cue(2.2083f, 3.375f, Speaker.MARK, "Марк: Пахнет каналом."),
                new Cue(3.375f, 4.5f, Speaker.DENIS, "Денис: Холодной воды ему!"),
                new Cue(5.4583f, 6.875f, Speaker.PASSERBY, "Рыбак: Вот теперь его на удочку можно.")),
        DENIS_DOOR("denis_door", 7.95f, true,
                new Cue(3.25f, 4.7083f, Speaker.DENIS, "Денис: Ну вот, пришли."),
                new Cue(6.3333f, 7.1667f, Speaker.MARK, "Марк: Все на месте?"),
                new Cue(7.1667f, 7.9167f, Speaker.DENIS, "Денис: Все. Заходите.")),
        DENIS_PARTY("denis_party", 6.2f, true,
                new Cue(0f, 1.7083f, Speaker.NONE, "Квартира Дениса"),
                new Cue(1.7083f, 3.4583f, Speaker.DENIS, "Денис: Все собрались. Теперь можно праздновать!"),
                new Cue(3.4583f, 5.2083f, Speaker.GRISHA, "Гриша: Я даже уши не задел в дверях."),
                new Cue(5.2083f, 6.0417f, Speaker.NONE, "Все: С днём рождения!")),
        ENDING_DIRECTOR("ending_director", 5.9f, true,
                new Cue(0f, 1.625f, Speaker.NONE, "Все территории собраны"),
                new Cue(1.625f, 3.2083f, Speaker.DENIS, "Денис: Теперь это «Яндекс Лавка». Я всё ещё директор!"),
                new Cue(3.2083f, 5.7917f, Speaker.NONE, "Хор: Мистер бизнес!")),
        ENDING_FIRED("ending_fired", 5.9f, true,
                new Cue(0f, 1.75f, Speaker.NONE, "Территории собраны не все"),
                new Cue(1.75f, 3.2083f, Speaker.DENIS, "Денис: Меня уволили. Праздничный бюджет — один батон."),
                new Cue(3.2083f, 5.7917f, Speaker.VLAD, "Влад: Зато танцы бесплатные.")),
        EPILOGUE("epilogue", 15.6f, true,
                new Cue(0.4583f, 2.9583f, Speaker.ARTEM, "Артём: Я же говорил, что навайбкодю зелье."),
                new Cue(2.9583f, 5.625f, Speaker.DENIS, "Денис: Погоди. Ты его прямо сейчас сцеживаешь?"),
                new Cue(5.625f, 7.9583f, Speaker.ARTEM, "Артём: Да. Держи, Серёга, пока свежее."),
                new Cue(10.6667f, 13.125f, Speaker.SERYOGA, "Серёга: О! Больше не надо жить в кармане."),
                new Cue(13.125f, 15.5417f, Speaker.GRISHA, "Гриша: Напёрсток-то ему оставьте.")),
        CREDITS("credits", 6.7f, true,
                new Cue(0f, 1.5f, Speaker.NONE, "Жемчужная Плаза · Собрать пацанов"),
                new Cue(1.5f, 2.7917f, Speaker.NONE, "Хор: Король свитипса!"),
                new Cue(2.7917f, 4.0417f, Speaker.NONE, "Хор: Мясная дубина!"),
                new Cue(4.0417f, 5.375f, Speaker.NONE, "Хор: Мистер бизнес!"),
                new Cue(5.375f, 6.625f, Speaker.NONE, "Денис, Влад, Марк, Серёга · Артём, Гриша и Лиза")),
        POST_CREDITS("post_credits", 5.75f, true,
                new Cue(.10f, 1.20f, Speaker.NONE, "Чуть раньше, у КБ"),
                new Cue(1.20f, 3.4583f, Speaker.SERYOGA, "Серёга: Джинна встретите — скажите «пожалуйста»."),
                new Cue(3.4583f, 5.75f, Speaker.SERYOGA, "Серёга: Ну что, до встречи во второй части!"));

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
    final Shot shot;
    private volatile float time;
    private volatile boolean skipRequested, finished;
    private volatile float skipAge = -1f;
    private float skipWeight;
    private boolean girlSpoken;
    private double cameraTurn = Double.NaN;

    LiveCutscene(Shot shot, int positionMillis) {
        this.shot = shot;
        time = Math.max(0f, Math.min(shot.duration - .05f, positionMillis / 1000f));
    }

    static int resumePosition(Shot shot, int position, boolean currentTimeline) {
        if (shot == null || !currentTimeline && (shot.authored || shot == Shot.SERYOGA)) return 0;
        return position;
    }

    boolean atVlad() { return shot == Shot.VLAD_FIRST || shot == Shot.VLAD_RETURN; }
    boolean atMark() { return shot == Shot.MARK_MEET || shot == Shot.MARK_BOND; }
    boolean atSeryoga() { return shot == Shot.SERYOGA; }
    float seconds() { return time; }
    boolean allowsCrowd() { return atVlad() && !skipRequested && time < 1.35f; }
    int position() { return Math.round(time * 1000f); }
    boolean finished() { return finished; }
    boolean finishedForSave() { return finished || skipRequested; }
    void requestSkip() { skipRequested = true; }

    float fade() {
        if (!shot.authored) return 0f;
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
        else time = Math.min(shot.duration, time + dt);
    }

    void frameRendered() {
        if (time >= shot.duration || skipAge >= RETURN_SECONDS) finished = true;
    }

    float cameraWeight() {
        if (shot.authored) return 1f;
        if (skipAge >= 0f) return skipWeight * (1f - smooth(skipAge / RETURN_SECONDS));
        float t = time;
        return smooth(t / .95f) * (1f - smooth((t - (shot.duration - 1.25f)) / 1.25f));
    }

    float walk() {
        if (shot != Shot.OPENING || skipAge >= 0f) return 0f;
        float t = time;
        return .64f * smooth((t - 1.05f) / .8f) * (1f - smooth((t - 5.35f) / .9f));
    }

    float dance() {
        float t = time;
        if (shot == Shot.VLAD_FIRST) return 1f - .96f * smooth((t - 2f) / .72f);
        return 1f - .72f * smooth((t - 1.1f) / .65f) * (1f - smooth((t - 7.55f) / .45f));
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
        return skipAge >= 0f ? 0f : span(time, 42.8f, 43.85f, 46.47f, 47.60f);
    }

    float seryogaTransfer() { return skipAge >= 0f ? 1f : smooth((time - 43.86f) / 2.53f); }

    float seryogaStartled() { return span(time, 2.93f, 3.23f, 4.04f, 5.54f); }

    float seryogaToast() { return span(time, 27.95f, 29.50f, 30.18f, 31.10f); }

    private static float span(float t, float start, float full, float release, float end) {
        return smooth((t - start) / (full - start)) * (1f - smooth((t - release) / (end - release)));
    }

    String title() { return shot == Shot.OPENING && skipAge < 0f && time < 2.6f ? "Жемчужный переполох" : null; }
    String caption() { Cue cue = currentCue(); return cue == null ? null : cue.caption; }
    Speaker speaker() { Cue cue = currentCue(); return cue == null ? Speaker.NONE : cue.speaker; }
    boolean takeGirlLine() {
        if (skipRequested || girlSpoken || speaker() != Speaker.GIRL) return false;
        girlSpoken = true;
        return true;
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
        float near = span(time, 5.8f, 9.55f, 41.35f, 43.85f);
        float reply = .66f * span(time, 24.75f, 25.18f, 27.18f, 28.08f);
        float hand = smooth((time - 41.70f) / 2.15f);
        float drift = smooth(time / 41.5f);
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
