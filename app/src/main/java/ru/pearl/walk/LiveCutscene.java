package ru.pearl.walk;

/** Timed direction for scenes rendered by the ordinary district camera and actors. */
final class LiveCutscene {
    enum Speaker { NONE, DENIS, VLAD, GIRL }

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
                new Cue(2.95f, 5.05f, Speaker.DENIS, "Денис: Молодец. Поедем вместе за Серёгой."));

        final String id;
        final float duration;
        final Cue[] cues;

        Shot(String id, float duration, Cue... cues) {
            this.id = id;
            this.duration = duration;
            this.cues = cues;
        }

        static Shot forClip(String id) {
            if ("arrival".equals(id)) return OPENING;
            if ("vlad_dance".equals(id)) return VLAD_FIRST;
            if ("vlad_again".equals(id)) return VLAD_RETURN;
            if ("park_mark".equals(id)) return MARK_MEET;
            if ("mark_bond".equals(id)) return MARK_BOND;
            return null;
        }
    }

    private static final class Cue {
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

    boolean atVlad() { return shot == Shot.VLAD_FIRST || shot == Shot.VLAD_RETURN; }
    boolean atMark() { return shot == Shot.MARK_MEET || shot == Shot.MARK_BOND; }
    boolean allowsCrowd() { return atVlad() && !skipRequested && time < 1.35f; }
    int position() { return Math.round(time * 1000f); }
    boolean finished() { return finished; }
    boolean finishedForSave() { return finished || skipRequested; }
    void requestSkip() { skipRequested = true; }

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
