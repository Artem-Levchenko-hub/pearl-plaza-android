package ru.pearl.walk;

import java.util.Arrays;

/** A single committed resonator animation over the contact-driven walking rig. */
final class HeroCombat {
    private static final float RELEASE = .28f;
    private static final float CONTACT_START = .37f;
    private static final float CONTACT_STEP = .02f;
    private static final int CONTACT_SAMPLES = 7;
    private static final float FOLLOW_THROUGH = .64f;
    private static final float DURATION = 1.10f;
    private static final float IDLE = -1f;
    private static final int SKELETON_FLOATS = 32;
    private static final float GRIP_PITCH = (float) Math.toRadians(-130);
    private static final float GRIP_YAW = (float) Math.toRadians(-24);
    static final float RING_CENTER_Y = .494f;
    static final float RING_MAJOR_RADIUS = .119f;
    static final float RING_TUBE_RADIUS = .027f;
    private static final float RING_RADIUS = RING_MAJOR_RADIUS + RING_TUBE_RADIUS;

    /** Return true once an eligible fictional target accepted the current sphere contact. */
    interface FantasyContact {
        boolean hit(float heroX, float heroY, float heroZ,
                    float ringX, float ringY, float ringZ, float ringRadius);
    }

    private final float[] contactPose = new float[SKELETON_FLOATS], contactModel = new float[16];
    private boolean enabled;
    private float elapsed = IDLE;
    private int nextContactSample;

    void setEnabled(boolean enabled) {
        this.enabled = enabled;
        if (!enabled) cancelAttack();
    }

    boolean isEnabled() {
        return enabled;
    }

    boolean isAttacking() {
        return elapsed != IDLE;
    }

    void cancelAttack() {
        elapsed = IDLE;
    }

    boolean requestAttack(HeroInventory inventory, boolean canAttack) {
        if (isAttacking() || !eligible(inventory, canAttack)) return false;
        elapsed = 0;
        nextContactSample = 0;
        return true;
    }

    /** dt is simulation seconds. Position is at the feet and heading 0 points along -Z. */
    void advance(float dt, HeroInventory inventory, boolean canAttack,
                 float x, float y, float z, float heading, float tip, float[] gait, FantasyContact contact) {
        if (!isAttacking()) return;
        if (!eligible(inventory, canAttack)) {
            cancelAttack();
            return;
        }
        if (!(dt > 0 && dt < Float.POSITIVE_INFINITY)) return;
        float after = elapsed + dt;
        elapsed = after < DURATION ? after : IDLE;
        // Visit the short arc at fixed times even if a slow frame crosses it.
        // Stop at the first accepted contact to keep retries from registering twice.
        while (nextContactSample < CONTACT_SAMPLES) {
            float sampleTime = CONTACT_START + nextContactSample * CONTACT_STEP;
            if (sampleTime > after) break;
            nextContactSample++;
            if (contact == null) continue;
            System.arraycopy(gait, 0, contactPose, 0, SKELETON_FLOATS);
            blendPose(contactPose, sampleTime);
            heldModel(contactModel, contactPose, x, y, z, heading, tip);
            float ringX = contactModel[12] + contactModel[4] * RING_CENTER_Y;
            float ringY = contactModel[13] + contactModel[5] * RING_CENTER_Y;
            float ringZ = contactModel[14] + contactModel[6] * RING_CENTER_Y;
            if (contact.hit(x, y, z, ringX, ringY, ringZ, RING_RADIUS)) {
                nextContactSample = CONTACT_SAMPLES;
            }
        }
    }

    private boolean eligible(HeroInventory inventory, boolean canAttack) {
        return enabled && canAttack && inventory.isEquipped();
    }

    float movementScale() {
        if (!isAttacking()) return 1f;
        float load = ramp(elapsed, .035f, .21f);
        float unload = ramp(elapsed, .55f, DURATION);
        return 1f - .72f * load * (1f - unload);
    }

    /** Produces the same 8 vec4s as GaitPose, leaving pelvis and feet solved by it. */
    void applyPose(float[] gait, float[] pose, boolean holdingItem) {
        if (gait != pose) System.arraycopy(gait, 0, pose, 0, SKELETON_FLOATS);
        if (enabled && holdingItem) blendPose(pose, elapsed);
    }

    private static void blendPose(float[] pose, float time) {
        float load = ramp(time, 0, RELEASE);
        float torso = ramp(time, RELEASE, .51f);
        float extend = ramp(time, RELEASE + .025f, .46f);
        float carry = ramp(time, .38f, FOLLOW_THROUGH);
        float settle = 1f - ramp(time, FOLLOW_THROUGH, DURATION);

        float lean = (-.10f * load + .24f * torso) * settle;
        float yaw = (.68f * load - 1.50f * torso) * settle;
        float roll = (.14f * load - .23f * torso) * settle;
        pose[12] += lean;
        pose[13] += yaw;
        pose[14] += roll;
        // The torso leads the arm. Both keep moving through the contact sample.
        pose[16] = blend(pose[16], .23f, .90f) + (-.49f * load + 1.16f * extend - .20f * carry) * settle;
        pose[17] = blend(pose[17], .95f, .90f) + (.28f * load - .90f * extend + .41f * carry) * settle;
        pose[18] = blend(pose[18], .22f, .90f) + (.27f * load - .34f * extend - .05f * carry) * settle;
        pose[20] += (.11f * load + .19f * torso) * settle;
        pose[21] += (.37f * load - .23f * torso) * settle;
        pose[22] -= (.13f * load - .07f * torso) * settle;
        pose[19] -= yaw * .58f;
        pose[23] -= roll * .50f;
        pose[29] -= lean * .34f;
    }

    /** Same right palm in world.vert for rendering and contact, in column-major order. */
    static void heldModel(float[] out, float[] pose, float x, float y, float z,
                          float heading, float tip) {
        float pitch = pose[16], opening = pose[18];
        float sin = (float) Math.sin(pitch), cos = (float) Math.cos(pitch);
        float openSin = (float) Math.sin(opening), openCos = (float) Math.cos(opening);
        float elbowLocalY = -.36f * cos + .002f * sin;
        float elbowX = .180f + .067f * openCos - elbowLocalY * openSin;
        float elbowY = 1.465f + .067f * openSin + elbowLocalY * openCos;
        float elbowZ = -.36f * sin - .002f * cos;

        float tipSin = (float) Math.sin(tip);
        float lift = Math.max(0, .13f * tipSin - .10f) + .065f * tipSin * (1 - pose[31]);
        Arrays.fill(out, 0f);
        out[0] = out[5] = out[10] = out[15] = 1f;
        translate(out, x, y + lift, z);
        rotate(out, 0, 2, heading);
        rotate(out, 1, 2, tip);
        translate(out, pose[8], .90f + pose[9] + pose[30], pose[10]);
        rotate(out, 0, 1, pose[14]);
        rotate(out, 0, 2, pose[13]);
        rotate(out, 1, 2, pose[12]);
        translate(out, elbowX, elbowY - .90f, elbowZ);
        rotate(out, 0, 1, opening);
        rotate(out, 1, 2, pitch + pose[17]);
        translate(out, .253f - .247f, .831f - 1.105f, -.047f + .002f);
        rotate(out, 1, 2, GRIP_PITCH);
        rotate(out, 0, 2, GRIP_YAW);
    }

    private static void translate(float[] m, float x, float y, float z) {
        for (int i = 0; i < 3; i++) m[12 + i] += m[i] * x + m[4 + i] * y + m[8 + i] * z;
    }

    private static void rotate(float[] m, int axisA, int axisB, float angle) {
        float sin = (float) Math.sin(angle), cos = (float) Math.cos(angle);
        int a = 4 * axisA, b = 4 * axisB;
        for (int i = 0; i < 3; i++) {
            float first = m[a + i], second = m[b + i];
            m[a + i] = cos * first + sin * second;
            m[b + i] = cos * second - sin * first;
        }
    }

    private static float blend(float from, float to, float weight) {
        return from + (to - from) * weight;
    }

    private static float ramp(float time, float start, float end) {
        float t = Math.max(0f, Math.min(1f, (time - start) / (end - start)));
        return t * t * (3f - 2f * t);
    }
}
