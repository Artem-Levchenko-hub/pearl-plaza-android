package ru.pearl.walk;

import java.util.Arrays;

/** The five spectators share Vlad's playable location, gestures and local voice cues. */
final class VladCrowd {
    static final int COUNT = 5;
    static final int GUEST = 1;
    private static final float[] SIDE = {-2.27f, -1.22f, -.25f, 1.04f, 2.07f};
    private static final float[] BACK = {.88f, 1.13f, 1.49f, 1.17f, .53f};
    private static final int[] MODELS = {1, 3, 5, 1, 3}; // The women in pedestrians.bin.
    private static final String[] CAPTIONS = {
            "Девушка: Король свитипса!", "Девушка: Мясная дубина!", "Девушка: Мистер бизнес!",
            "Девушка: Влад, держи ритм!", "Девушка: Ещё один заход!"
    };
    private static final float LOAD_RANGE = 56f, HEAR_RANGE = 18f;
    private static final float CALL_INTERVAL = 3.45f, CALL_LENGTH = 1.8f;

    private final NpcSystem cast;
    private final int[] ids = new int[COUNT];
    private int owner = -1, speaker = -1, nextSpeaker, pending = -1;
    private float callTime, countdown;
    private volatile String caption;

    VladCrowd(NpcSystem cast) {
        this.cast = cast;
        Arrays.fill(ids, -1);
    }

    static int model(int index) { return MODELS[index]; }
    NpcSystem.Actor girl(int index) { return cast.find(ids[index]); }
    String caption() { return caption; }

    NpcSystem.Actor takeGuest() {
        NpcSystem.Actor guest = girl(GUEST);
        if (guest == null) return null;
        ids[GUEST] = -1;
        guest.storyCheer = 0f;
        if (pending == GUEST) pending = -1;
        if (speaker == GUEST) {
            speaker = -1;
            callTime = 0f;
            caption = null;
        }
        return guest;
    }

    int takeCall() {
        int call = pending;
        pending = -1;
        return call;
    }

    void update(float dt, Runner listener, NpcSystem.Actor vlad, boolean allowCalls, boolean guestAway) {
        float distance = vlad == null ? Float.POSITIVE_INFINITY : distanceSquared(listener, vlad);
        if (distance > LOAD_RANGE * LOAD_RANGE) {
            if (owner >= 0) clear();
            return;
        }
        if (owner != vlad.id) {
            clear();
            owner = vlad.id;
        }
        spawnAudience(vlad, guestAway);
        boolean audible = allowCalls && distance <= HEAR_RANGE * HEAR_RANGE && Math.abs(listener.y - vlad.y) <= .45f;
        callTime = audible ? Math.max(0f, callTime - dt) : 0f;
        if (!audible) {
            countdown = .28f;
            pending = -1;
        } else {
            countdown = Math.max(0f, countdown - dt);
            if (countdown == 0f) call(listener);
        }
        caption = speaker >= 0 && callTime > 0f ? CAPTIONS[speaker] : null;
        float gesture = Math.max(0f, Math.min(1f, Math.min(callTime / .24f, (CALL_LENGTH - callTime) / .12f)));
        for (int i = 0; i < COUNT; i++) {
            NpcSystem.Actor girl = girl(i);
            if (girl == null) continue;
            girl.storyCheer = i == speaker ? gesture : 0f;
        }
    }

    private void spawnAudience(NpcSystem.Actor vlad, boolean guestAway) {
        BirthdayScenario.Stage place = BirthdayScenario.Stage.VLAD;
        for (int i = 0; i < COUNT; i++) {
            if (i == GUEST && guestAway || girl(i) != null) continue;
            float x = place.x + SIDE[i], z = place.z + BACK[i];
            float heading = (float) Math.atan2(vlad.x - x, z - vlad.z);
            int id = cast.spawn(NpcSystem.Kind.STORY, x, z, heading, 0);
            NpcSystem.Actor girl = cast.find(id);
            if (girl != null) {
                ids[i] = id;
                girl.storySpectator = i;
            }
        }
    }

    private void call(Runner listener) {
        for (int i = 0; i < COUNT; i++) {
            int index = nextSpeaker;
            nextSpeaker = (nextSpeaker + 1) % COUNT;
            if (!cast.storyActorInReach(girl(index), listener, HEAR_RANGE)) continue;
            speaker = pending = index;
            callTime = CALL_LENGTH;
            countdown = CALL_INTERVAL;
            return;
        }
        countdown = .5f;
    }

    private void clear() {
        for (int id : ids) cast.removeStoryActor(id);
        Arrays.fill(ids, -1);
        owner = speaker = pending = -1;
        nextSpeaker = 0;
        callTime = 0f;
        countdown = .3f;
        caption = null;
    }

    private static float distanceSquared(Runner listener, NpcSystem.Actor actor) {
        float dx = listener.x - actor.x, dz = listener.z - actor.z;
        return dx * dx + dz * dz;
    }
}
