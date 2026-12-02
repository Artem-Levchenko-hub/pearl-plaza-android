package ru.pearl.walk;

/** A short exchange off the path to the clinic bench. Owned by the simulation thread. */
final class ClinicConversation {
    static final String REQUEST = "Мужчина: Мне нужна вот роженица, месяцев восемь-девять, девятый месяц. Вот чтобы скоро рожала.";
    static final String REPLY = "Медсестра: У нас поликлиника. По этому вопросу вам в роддом.";
    static final int NURSE_APPEARANCE = 8;
    static final float MAN_X = -91.05f, MAN_Z = -244.05f;
    static final float NURSE_X = -89.75f, NURSE_Z = -244.25f;
    private static final float REQUEST_SECONDS = 6.25f, REPLY_START = 6.63f, REPLY_SECONDS = 3.80f;
    private static final float HEAR_RANGE = 8f, RETURN_RANGE = 13f, ACTOR_RANGE = 40f;
    // Mouth envelope of clinic_nurse_reply at 20 samples per second.
    private static final byte[] REPLY_JAW = {
            1,74,60,100,100,100,64,0,80,97,81,48,6,48,63,61,68,52,25,13,
            0,29,47,29,10,0,0,0,0,0,0,0,99,100,100,87,75,4,50,66,60,79,
            44,100,22,2,30,82,96,59,62,32,85,38,74,85,62,56,40,96,100,33,
            12,9,50,43,29,24,15,3,0
    };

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
        float dx = runner.x - (MAN_X + NURSE_X) * .5f, dz = runner.z - (MAN_Z + NURSE_Z) * .5f;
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
        if (time >= 0f && time < REQUEST_SECONDS) {
            float syllable = .32f + .55f * Math.max(0f, (float)Math.sin(28f * time));
            speak(man, REQUEST, time, REQUEST_SECONDS, syllable);
        } else if (time >= REPLY_START && time < REPLY_START + REPLY_SECONDS) {
            float local = time - REPLY_START;
            speak(nurse, REPLY, local, REPLY_SECONDS, replyJaw(local));
        } else {
            clearLine();
            if (time >= REPLY_START + REPLY_SECONDS) {
                time = -1f;
                completed = true;
            }
        }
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

    private static float replyJaw(float seconds) {
        float position = seconds * 20f;
        int i = (int) position;
        if (i >= REPLY_JAW.length - 1) return 0f;
        return (REPLY_JAW[i] + (REPLY_JAW[i + 1] - REPLY_JAW[i]) * (position - i)) * .01f;
    }

    private static float facing(float x, float z, float towardX, float towardZ) {
        return (float)Math.atan2(towardX - x, z - towardZ);
    }
}
