package ru.pearl.walk;

/** A short exchange off the path to the clinic bench. Owned by the simulation thread. */
final class ClinicConversation {
    static final String REQUEST = "Мужчина: Мне нужна роженица на восьмой-девятый месяц. Любые деньги плачу вообще.";
    static final String REFUSAL = "Медсестра: Да не, не-не. Вы чё? Нельзя.";
    static final String OFFER = "Мужчина: Блядь, даже самые большие деньги готов отдать.";
    static final String PRICE = "Медсестра: Чё, прям любые?";
    static final String CONFIRMATION = "Мужчина: Прямо вообще любые деньги заплачу.";
    static final String AGREEMENT = "Медсестра: Ладно. Я найду вам вариант.";
    static final int NURSE_APPEARANCE = 8;
    static final float MAN_X = -91.05f, MAN_Z = -244.05f;
    static final float NURSE_X = -89.75f, NURSE_Z = -244.25f;
    static final float CENTER_X = (MAN_X + NURSE_X) * .5f, CENTER_Z = (MAN_Z + NURSE_Z) * .5f;
    private static final float HEAR_RANGE = 8f, RETURN_RANGE = 13f, ACTOR_RANGE = 40f;
    private static final float PAUSE = .32f;
    // Mouth movement follows the decoded recordings at 20 samples per second.
    private static final Line[] SCRIPT = {
            new Line(REQUEST, 6.66f, false,
                    0, 0, 0, 0, 0, 0, 30, 62, 64, 71, 52, 22, 24, 51, 69, 73,
                    47, 100, 100, 52, 32, 47, 55, 51, 30, 53, 8, 10, 19, 34, 34, 0,
                    0, 0, 0, 0, 0, 0, 0, 24, 33, 92, 5, 7, 30, 73, 97, 95,
                    52, 22, 70, 71, 100, 100, 5, 1, 44, 45, 45, 44, 33, 2, 2, 19,
                    0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 23, 45, 57, 83, 91,
                    77, 50, 47, 100, 100, 92, 98, 100, 100, 34, 56, 100, 98, 67, 43, 16,
                    9, 0, 0, 34, 34, 0, 4, 0, 2, 13, 0, 0, 0, 0, 0, 17,
                    13, 100, 23, 0, 32, 32, 21, 61, 78, 43, 0, 0, 0, 0, 0, 0,
                    0, 0, 0, 0, 0, 0, 0),
            new Line(REFUSAL, 2.60f, true,
                    0, 20, 54, 100, 100, 94, 100, 100, 83, 72, 100, 92, 81, 87, 81, 64,
                    24, 9, 0, 0, 0, 0, 0, 0, 14, 46, 55, 52, 75, 68, 80, 58,
                    34, 15, 7, 1, 0, 0, 0, 0, 0, 24, 60, 98, 77, 53, 22, 63,
                    47, 11, 0, 0, 0),
            new Line(OFFER, 4.18f, false,
                    0, 0, 0, 0, 0, 0, 0, 0, 3, 6, 16, 16, 70, 13, 16, 100,
                    57, 100, 80, 56, 33, 29, 15, 46, 100, 100, 36, 64, 53, 1, 1, 85,
                    100, 97, 98, 85, 91, 91, 86, 88, 97, 90, 43, 31, 80, 100, 74, 21,
                    31, 17, 90, 92, 88, 35, 43, 100, 96, 74, 44, 63, 14, 43, 43, 4,
                    27, 69, 0, 0, 38, 14, 11, 21, 36, 14, 0, 0, 0, 0, 0, 0,
                    0, 0, 14, 0, 0),
            new Line(PRICE, 1.20f, true,
                    0, 18, 83, 80, 100, 63, 15, 13, 100, 100, 53, 56, 91, 59, 21, 31,
                    74, 46, 29, 24, 2, 0, 0, 0, 0),
            new Line(CONFIRMATION, 3.54f, false,
                    0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 89, 100, 93, 94, 83,
                    60, 31, 100, 82, 29, 32, 43, 40, 42, 100, 100, 98, 88, 100, 49, 16,
                    57, 45, 48, 28, 42, 62, 49, 39, 20, 37, 24, 11, 30, 0, 0, 7,
                    16, 9, 0, 0, 0, 9, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0,
                    0, 0, 0, 0, 0, 0, 0, 0),
            new Line(AGREEMENT, 2.53f, true,
                    0, 15, 33, 70, 100, 100, 47, 29, 30, 39, 29, 8, 1, 0, 0, 0,
                    0, 0, 0, 0, 0, 0, 15, 20, 100, 100, 97, 86, 100, 95, 56, 37,
                    65, 57, 48, 71, 48, 40, 29, 66, 51, 43, 44, 67, 51, 38, 24, 7,
                    0, 0, 0, 0)
    };

    private static final class Line {
        final String caption;
        final float duration;
        final boolean nurse;
        final int[] mouthSamples;

        Line(String caption, float duration, boolean nurse, int... mouthSamples) {
            this.caption = caption;
            this.duration = duration;
            this.nurse = nurse;
            this.mouthSamples = mouthSamples;
        }

        float mouth(float seconds) {
            float at = seconds * 20f;
            int i = (int) at;
            if (i >= mouthSamples.length - 1) return 0f;
            return (mouthSamples[i] + (mouthSamples[i + 1] - mouthSamples[i]) * (at - i)) * .01f;
        }
    }

    private final NpcSystem cast;
    private int manId = -1, nurseId = -1, speakerId = -1;
    private boolean heardThisVisit, completed;
    private float time = -1f, spawnDelay, jaw, nod;
    private volatile String subtitle;

    ClinicConversation(NpcSystem cast) { this.cast = cast; }

    String caption() { return subtitle; }
    boolean speaking(int id) { return speakerId == id; }
    float jaw() { return jaw; }
    float nod() { return nod; }

    boolean pollCompleted() {
        boolean result = completed;
        completed = false;
        return result;
    }

    void update(float elapsed, Runner runner, boolean listen) {
        float dx = runner.x - CENTER_X, dz = runner.z - CENTER_Z;
        float distanceSquared = dx * dx + dz * dz;
        if (distanceSquared > RETURN_RANGE * RETURN_RANGE) heardThisVisit = false;
        if (distanceSquared > ACTOR_RANGE * ACTOR_RANGE) {
            hide();
            return;
        }
        spawnDelay = Math.max(0f, spawnDelay - elapsed);
        NpcSystem.Actor man = cast.find(manId), nurse = cast.find(nurseId);
        if ((man == null || nurse == null) && spawnDelay == 0f) {
            spawnDelay = .40f;
            if (man == null) man = cast.find(manId = cast.spawn(NpcSystem.Kind.STORY, MAN_X, MAN_Z,
                    facing(MAN_X, MAN_Z, NURSE_X, NURSE_Z), 4));
            if (nurse == null) nurse = cast.find(nurseId = cast.spawn(NpcSystem.Kind.STORY, NURSE_X, NURSE_Z,
                    facing(NURSE_X, NURSE_Z, MAN_X, MAN_Z), NURSE_APPEARANCE));
        }
        if (man != null) man.storyCheer = 0f;
        if (nurse != null) nurse.storyCheer = 0f;
        if (man == null || nurse == null || man.reactingToImpact() || nurse.reactingToImpact()) {
            time = -1f;
            clearLine();
            return;
        }
        man.heading = facing(man.x, man.z, nurse.x, nurse.z);
        nurse.heading = facing(nurse.x, nurse.z, man.x, man.z);
        if (!listen || distanceSquared > (HEAR_RANGE + 1f) * (HEAR_RANGE + 1f)
                || !(cast.storyActorInReach(man, runner, HEAR_RANGE) || cast.storyActorInReach(nurse, runner, HEAR_RANGE))) {
            time = -1f;
            clearLine();
            return;
        }
        if (!heardThisVisit) {
            heardThisVisit = true;
            time = 0f;
        } else if (time >= 0f) {
            time += elapsed;
        }
        if (time < 0f) return;
        float local = time;
        for (Line line : SCRIPT) {
            if (local < 0f) {
                clearLine();
                return;
            }
            if (local < line.duration) {
                speak(line.nurse ? nurse : man, line.caption, local, line.duration, line.mouth(local));
                return;
            }
            local -= line.duration + PAUSE;
        }
        clearLine();
        time = -1f;
        completed = true;
    }

    void hide() {
        cast.removeStoryActor(manId);
        cast.removeStoryActor(nurseId);
        manId = nurseId = -1;
        time = -1f;
        spawnDelay = 0f;
        clearLine();
    }

    void resetVisit() {
        hide();
        heardThisVisit = completed = false;
    }

    private void clearLine() {
        speakerId = -1;
        jaw = nod = 0f;
        subtitle = null;
    }

    private void speak(NpcSystem.Actor actor, String line, float local, float duration, float mouth) {
        float ease = Math.min(1f, Math.min(local, duration - local) * 5f);
        actor.storyCheer = ease * (.19f + .13f * (float)Math.sin(local * 4.9f));
        speakerId = actor.id;
        jaw = ease * mouth;
        nod = ease * (.018f + .051f * (float)Math.sin(local * 5.8f));
        subtitle = line;
    }

    private static float facing(float x, float z, float towardX, float towardZ) {
        return (float)Math.atan2(towardX - x, z - towardZ);
    }
}
