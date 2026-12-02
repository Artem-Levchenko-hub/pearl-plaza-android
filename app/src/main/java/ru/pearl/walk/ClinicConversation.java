package ru.pearl.walk;

/** A short exchange off the path to the clinic bench. Owned by the simulation thread. */
final class ClinicConversation {
    static final String REQUEST = "Мужчина: Мне нужна вот роженица, месяцев восемь-девять, девятый месяц. Вот чтобы скоро рожала.";
    static final String REFUSAL = "Медсестра: Да не-не-не, вы чё, нельзя.";
    static final String PRICE = "Медсестра: Чё, прям любые?";
    static final String AGREEMENT = "Медсестра: Ладно, я найду вам вариант.";
    static final int NURSE_APPEARANCE = 8;
    static final float MAN_X = -91.05f, MAN_Z = -244.05f;
    static final float NURSE_X = -89.75f, NURSE_Z = -244.25f;
    static final float CENTER_X = (MAN_X + NURSE_X) * .5f, CENTER_Z = (MAN_Z + NURSE_Z) * .5f;
    private static final float HEAR_RANGE = 8f, RETURN_RANGE = 13f, ACTOR_RANGE = 40f;
    private static final float PAUSE = .32f;
    // Recorded lines have mouth envelopes sampled at 20 Hz. The man has temporary speaking motion.
    private static final Line[] SCRIPT = {
            new Line(REQUEST, 6.25f, false),
            new Line(REFUSAL, 3.04f, true,
                    0,60,100,100,96,68,81,76,73,69,13,0,13,82,86,72,70,33,1,0,
                    57,70,85,68,57,7,0,0,0,30,63,100,34,100,100,100,96,60,26,0,
                    0,0,0,0,0,58,71,83,80,52,53,57,46,30,15,0,0),
            new Line("Мужчина: Ну блядь, я любые деньги отдам, любые вообще любые деньги.", 4.40f, false),
            new Line(PRICE, 1.60f, true,
                    17,84,59,100,100,60,32,3,0,0,54,100,100,93,51,41,71,66,30,41,
                    70,64,47,22,10,5,0,0),
            new Line("Мужчина: Да-да-да, любые вообще любые.", 2.88f, false),
            new Line(AGREEMENT, 2.82f, true,
                    17,71,87,100,100,100,36,48,65,64,44,17,3,0,0,0,0,0,0,0,
                    0,30,22,75,100,100,53,81,96,85,44,34,76,67,41,100,73,61,38,88,
                    76,70,65,59,41,33,26,22,6,0,1,0)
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
            if (mouthSamples.length == 0) return .32f + .55f * Math.max(0f, (float)Math.sin(28f * seconds));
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
