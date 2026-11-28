package ru.pearl.walk;

/** Offline story events for the opening of Denis's birthday. Updated by the game loop. */
final class BirthdayScenario {
    static final int VLAD_APPEARANCE = 0;
    static final int MARK_APPEARANCE = 2;
    static final int NASTYA_APPEARANCE = 3;
    private static final float ACTOR_RANGE = 64f;
    private static final float TALK_RANGE = 2.45f;
    private static final float NASTYA_DELAY = 2.8f;

    // Game positions checked against World. The east park and its path use OSM 138470246 and 530097407.
    private static final float VLAD_X = -45.75f, VLAD_Z = 371.75f;
    private static final float PARK_X = 166.40f, PARK_Z = 382.90f;
    private static final float NASTYA_X = 169.32f, NASTYA_Z = 382.89f;
    private static final float[][] PARK_RUN = {{162.67f, 382.92f}, {162.51f, 385.47f}, {162.52f, 388.15f}};
    private static final String[] FRIENDS = {
            "Влад · задний вход Плазы", "Марк · парк", "Серёга · пепельница у КБ",
            "Артём · поликлиника", "Гриша · дом Гриши"
    };
    private static final String[] VLAD_TALK = {
            "Денис: Ты не знаешь, где пацаны?",
            "Влад: В парке много собак.",
            "Влад: Посмотри, не затерялся ли там кто-нибудь."
    };
    private static final String[] MARK_BITE = {"Денис: Ай! Марк укусил меня и снова убежал."};
    private static final String[] PARK_TALK = {
            "Настя: Что здесь происходит?",
            "Марк: Ну ты же говорила, что тебе нравятся квадроберы.",
            "Настя: Я говорила, что мне нравятся собаки, дебил.",
            "Марк: Ты закупился на свой день рождения?",
            "Марк: Сходи в магазин. Я пока отмоюсь."
    };

    enum Stage {
        VLAD(0, 0, "Найди Влада у заднего входа", "Влад", "Поговорить с Владом", VLAD_X, VLAD_Z),
        MARK(1, 1, "Найди Марка в парке", "Марк", "Прикормить", PARK_X, PARK_Z),
        NASTYA(2, 1, "Дождись Настю в парке", "Настя", "Поговорить с Настей", NASTYA_X, NASTYA_Z),
        SERYOGA(3, 2, "Пролог пройден · дальше Серёга у КБ", "", null, 0f, 0f);

        final int saveCode, collected;
        final String progress, objective, marker, action;
        final float x, z;

        Stage(int saveCode, int collected, String objective, String marker, String action, float x, float z) {
            this.saveCode = saveCode;
            this.collected = collected;
            progress = "Собрано: " + collected + "/5";
            this.objective = objective;
            this.marker = marker;
            this.action = action;
            this.x = x;
            this.z = z;
        }

        boolean hasMarker() { return action != null; }
    }

    private final NpcSystem cast;
    private volatile Stage stage = Stage.VLAD;
    private volatile String subtitle;
    private String[] dialogue;
    private int line;
    private float lineTime;
    private int vlad = -1, mark = -1, nastya = -1, parkLeg;
    private float delay;
    private boolean running;

    BirthdayScenario(NpcSystem cast) {
        this.cast = cast;
    }

    Stage stage() { return stage; }
    String subtitle() { return subtitle; }
    int saveState() { return stage.saveCode; }

    void restoreState(int saved) {
        cast.removeStoryActor(vlad);
        cast.removeStoryActor(mark);
        cast.removeStoryActor(nastya);
        vlad = mark = nastya = -1;
        parkLeg = 0;
        delay = 0f;
        running = false;
        dialogue = null;
        subtitle = null;
        stage = Stage.VLAD;
        for (Stage candidate : Stage.values()) {
            if (candidate.saveCode == saved) stage = candidate;
        }
    }

    String checklist() {
        Stage current = stage;
        StringBuilder text = new StringBuilder(current.progress);
        for (int i = 0; i < FRIENDS.length; i++) {
            text.append('\n').append(i < current.collected ? "☑ " : "☐ ").append(FRIENDS[i]);
        }
        return text.append("\n\n").append(current.objective).toString();
    }

    void update(float dt, Runner runner, boolean onFoot) {
        updateDialogue(dt);
        if (vlad < 0 && near(runner, VLAD_X, VLAD_Z, ACTOR_RANGE)) {
            vlad = cast.spawn(NpcSystem.Kind.STORY, VLAD_X, VLAD_Z, .9f, VLAD_APPEARANCE);
        }
        NpcSystem.Actor vladActor = cast.find(vlad);
        if (vladActor != null) {
            float dance = dialogue == VLAD_TALK ? 0f : 1f;
            vladActor.storyDance += (dance - vladActor.storyDance) * Math.min(1f, 6f * dt);
        }
        if (stage != Stage.MARK && stage != Stage.NASTYA) return;

        if (mark < 0 && near(runner, PARK_X, PARK_Z, ACTOR_RANGE)) {
            mark = cast.spawn(NpcSystem.Kind.STORY, PARK_X, PARK_Z, .2f, MARK_APPEARANCE);
        }
        NpcSystem.Actor markActor = cast.find(mark);
        if (stage == Stage.NASTYA) delay = Math.max(0f, delay - dt);
        if (markActor != null) updateMark(dt, runner, onFoot, markActor);
        if (stage == Stage.NASTYA && delay == 0f && nastya < 0 && near(runner, NASTYA_X, NASTYA_Z, ACTOR_RANGE)) {
            nastya = cast.spawn(NpcSystem.Kind.STORY, NASTYA_X, NASTYA_Z, -.6f, NASTYA_APPEARANCE);
        }
    }

    private void updateMark(float dt, Runner runner, boolean onFoot, NpcSystem.Actor actor) {
        float crouch = stage == Stage.MARK || delay > 0f ? 1f : 0f;
        actor.storyCrouch += (crouch - actor.storyCrouch) * Math.min(1f, 6f * dt);
        if (stage == Stage.MARK && onFoot && cast.storyActorInReach(actor, runner, 6f)) running = true;
        if (!running || parkLeg >= PARK_RUN.length) {
            cast.stopStoryActor(actor);
            return;
        }
        float[] goal = PARK_RUN[parkLeg];
        if (cast.moveStoryActor(actor, goal[0], goal[1], 2.25f, dt, runner)) parkLeg++;
        if (stage == Stage.NASTYA && delay == 0f) running = false;
    }

    String action(Runner runner, boolean available) {
        return speaker(runner, available) != null ? stage.action : null;
    }

    boolean interact(Runner runner, boolean available) {
        NpcSystem.Actor actor = speaker(runner, available);
        if (actor == null) return false;
        cast.faceStoryActor(actor, runner);
        switch (stage) {
            case VLAD:
                speak(VLAD_TALK);
                stage = Stage.MARK;
                break;
            case MARK:
                // Run another leg after the feeding attempt, then Nastya interrupts.
                if (parkLeg >= PARK_RUN.length) parkLeg = 0;
                running = true;
                delay = NASTYA_DELAY;
                speak(MARK_BITE);
                stage = Stage.NASTYA;
                break;
            case NASTYA:
                speak(PARK_TALK);
                stage = Stage.SERYOGA;
                break;
            default:
                return false;
        }
        return true;
    }

    private NpcSystem.Actor speaker(Runner runner, boolean available) {
        if (!available || !runner.grounded || runner.fallen || runner.climb.active()) return null;
        int id;
        switch (stage) {
            case VLAD: id = vlad; break;
            case MARK: id = mark; break;
            case NASTYA: id = nastya; break;
            default: return null;
        }
        NpcSystem.Actor actor = cast.find(id);
        return cast.storyActorInReach(actor, runner, TALK_RANGE) ? actor : null;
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
            if (dialogue == PARK_TALK) {
                cast.removeStoryActor(mark);
                cast.removeStoryActor(nastya);
                mark = nastya = -1;
            }
            dialogue = null;
            subtitle = null;
        }
    }

    private static boolean near(Runner runner, float x, float z, float range) {
        float dx = x - runner.x, dz = z - runner.z;
        return dx * dx + dz * dz <= range * range;
    }
}
