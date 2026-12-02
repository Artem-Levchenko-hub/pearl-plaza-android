package ru.pearl.walk;

/** Local blocking for the ashtray close-up, relative to its baked sidewalk support. */
final class SeryogaStaging {
    private static final float X = BirthdayScenario.ASHTRAY_X, Z = BirthdayScenario.ASHTRAY_Z;
    static final float SEAT_X = -.034f, SEAT_Z = -.047f, SEAT_HEADING = 2.61f;
    static final float PASSER_X = -.72f, PASSER_Z = -.090f, PASSER_HEADING = (float) (Math.PI / 2.0);
    static final float CIGARETTE_LENGTH = .109f;
    private static final float CONTACT_X = -.154f, CONTACT_Z = .116f;

    int passerId = -1;
    boolean cigaretteVisible;
    float headPitch;
    float gripX, gripY, gripZ, tipX, tipY, tipZ, axisX, axisY, ember, armWeight, time;

    void clear() {
        passerId = -1;
        cigaretteVisible = false;
        armWeight = ember = headPitch = 0f;
    }

    void sample(float t, float floor) {
        time = t;
        cigaretteVisible = true;
        float lower = ease(.25f, 2.42f, t);
        float surprise = ease(2.98f, 3.27f, t) * (1f - ease(4.32f, 5.35f, t));
        float press = ease(5.49f, 5.78f, t);
        float release = ease(6.01f, 6.26f, t);
        float pitch = mix(mix(.36f, .97f, lower), .018f, release);
        tipX = X + mix(mix(-.305f, CONTACT_X, lower) - .033f * surprise, CONTACT_X, press);
        tipZ = Z + CONTACT_Z;
        axisX = (float) Math.cos(pitch);
        axisY = -(float) Math.sin(pitch);
        // Both the char cap and the wider paper ring can touch the flat bowl as it settles.
        float lowerEdge = Math.max(.0054f * axisX, .0064f * axisX + .009f * axisY);
        tipY = floor + mix(mix(1.279f, 1.029f, lower) + .055f * surprise,
                BirthdayScenario.ASHTRAY_BOWL + lowerEdge, press);
        gripX = tipX - CIGARETTE_LENGTH * axisX;
        gripY = tipY - CIGARETTE_LENGTH * axisY;
        gripZ = tipZ;
        ember = 1f - ease(5.76f, 5.85f, t);
        armWeight = 1f - ease(6.01f, 6.46f, t);
    }

    void gesture(NpcSystem.Actor actor, float startled, boolean speaking) {
        float lowering = ease(.25f, 2.30f, time);
        float straightening = ease(6f, 6.70f, time);
        actor.storyCrouch = (.20f + .29f * lowering) * (1f - straightening) - .19f * startled;
        actor.storyCheer = speaking ? .45f * straightening : .41f * startled;
        actor.lookYaw = .22f * straightening;
        headPitch = -(.04f + .23f * lowering) * (1f - straightening) + .27f * startled;
        if (speaking) headPitch += .027f * (float) Math.sin(12f * time);
    }

    void camera(float t, float floor, float[] view) {
        float legacy = ease(7.76f, 10.00f, t);
        if (legacy == 1f) return;
        float reaction = ease(4.35f, 5.64f, t);
        float drift = ease(0f, 4.35f, t);
        float x = mix(.325f + .037f * drift, .86f, reaction);
        float y = mix(1.319f, 1.663f, reaction);
        float z = mix(.655f + .035f * drift, 1.49f, reaction);
        view[0] = mix(X + x, view[0], legacy);
        view[1] = mix(floor + y, view[1], legacy);
        view[2] = mix(Z + z, view[2], legacy);
        view[3] = mix(X + mix(-.048f, -.32f, reaction), view[3], legacy);
        view[4] = mix(floor + mix(1.012f, 1.293f, reaction), view[4], legacy);
        view[5] = mix(Z + .014f, view[5], legacy);
    }

    /** Clear a shoulder from the face when the player started in the camera's ray. */
    float heroCoverage(float eyeX, float eyeZ, float heroX, float heroZ) {
        if (time >= 10f) return 1f;
        return mix(seatCoverage(eyeX, eyeZ, heroX, heroZ), 1f, ease(8.8f, 10f, time));
    }

    static float seatCoverage(float eyeX, float eyeZ, float heroX, float heroZ) {
        float rayX = X + SEAT_X - eyeX, rayZ = Z + SEAT_Z - eyeZ;
        float length = (float) Math.hypot(rayX, rayZ);
        if (length <= .001f) return 1f;
        float offsetX = heroX - eyeX, offsetZ = heroZ - eyeZ;
        float along = (offsetX * rayX + offsetZ * rayZ) / length;
        if (along < -.1f || along >= length) return 1f;
        float sideways = Math.abs(offsetX * rayZ - offsetZ * rayX) / length;
        return ease(.245f, .39f, sideways);
    }

    static float ease(float start, float end, float value) {
        float p = Math.max(0f, Math.min(1f, (value - start) / (end - start)));
        return p * p * (3f - 2f * p);
    }

    private static float mix(float from, float to, float weight) {
        return from + (to - from) * weight;
    }
}
