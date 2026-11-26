package ru.pearl.walk;

import java.util.Arrays;

/** Land combat layers two timed casts over the locomotion rig. */
final class HeroCombat {
    private static final int SKELETON_FLOATS = 32;
    private static final float CONTACT_STEP = 1f / 120f;
    private static final float GRIP_PITCH = -2.07f;
    private static final float IDLE_PITCH = .14f;
    private static final float IDLE_FLARE = .09f;
    private static final float IDLE_CHAIN = TideBladeMesh.REST_SPAN;
    private static final float CHAIN_PROBE_RADIUS = .045f;
    private static final float PROBE_STEP = 2f * CHAIN_PROBE_RADIUS;

    // Seconds, weight, chest pitch/yaw/roll, lead shoulder/elbow/opening,
    // then blade hinge pitch, outward flare and taut chain length in metres.
    private static final Strike CAST = new Strike(false, .24f, .401f, new float[][]{
            {0f,   0f, 0f,     0f,    0f,   .17f, .85f, .18f,   IDLE_PITCH, IDLE_FLARE, IDLE_CHAIN},
            {.17f, 1f, .10f,   .63f,  .09f,-.42f,1.12f, .43f,    .18f, .30f, .19f},
            {.23f, 1f, .03f,   .48f,  .02f, .07f,1.04f, .47f,   -.02f, .21f, .29f},
            {.39f, 1f,-.18f,  -.69f, -.12f,1.02f, .42f,-.27f,   -.75f,-.16f, .63f},
            {.50f,.91f,-.11f, -.87f, -.09f, .73f, .72f,-.37f,   -.62f,-.22f, .45f},
            {.74f, 0f, 0f,     0f,    0f,   .17f, .85f, .18f,   IDLE_PITCH, IDLE_FLARE, IDLE_CHAIN}
    });
    private static final Strike RETURN = new Strike(true, .23f, .36f, new float[][]{
            {0f,   0f, 0f,     0f,    0f,   .17f, .85f, .18f,   IDLE_PITCH, IDLE_FLARE, IDLE_CHAIN},
            {.15f, 1f, .035f,  .53f,  .14f,-.23f,1.07f, .38f,    .26f, .22f, .18f},
            {.22f, 1f,-.05f,   .43f,  .07f, .15f, .82f, .48f,   -.24f, .21f, .27f},
            {.35f, 1f,-.24f,  -.63f, -.14f, .75f, .55f,-.32f,  -1.10f,-.14f, .59f},
            {.48f,.88f,-.145f,-.81f, -.10f, .63f, .80f,-.26f,   -.84f,-.19f, .39f},
            {.69f, 0f, 0f,     0f,    0f,   .17f, .85f, .18f,   IDLE_PITCH, IDLE_FLARE, IDLE_CHAIN}
    });

    /** Tests the scene at a weapon probe in the same argument order as World.solidAt. */
    interface BladeOcclusion {
        boolean blocks(float x, float z, float radius, float y);
    }

    /** Returns whether the receiver accepted this volume on the fictional blade. */
    interface FantasyContact {
        boolean hit(float heroX, float heroY, float heroZ,
                    float bladeX, float bladeY, float bladeZ, float radius);
    }

    private static final class Strike {
        final boolean left;
        final float contactStart, contactEnd, recovery, duration;
        final float[][] keys;

        Strike(boolean left, float contactStart, float contactEnd, float[][] keys) {
            this.left = left;
            this.contactStart = contactStart;
            this.contactEnd = contactEnd;
            recovery = keys[keys.length - 2][0];
            duration = keys[keys.length - 1][0];
            this.keys = keys;
        }

        void sample(float time, float[] out) {
            int next = 1;
            while (next < keys.length - 1 && time > keys[next][0]) next++;
            float[] a = keys[next - 1], b = keys[next];
            float t = ramp(time, a[0], b[0]);
            for (int i = 1; i < out.length; i++) out[i] = mix(a[i], b[i], t);
        }
    }

    private final float[] contactPose = new float[SKELETON_FLOATS];
    private final float[] previousGait = new float[SKELETON_FLOATS];
    private final float[] contactGrip = new float[16], contactBlade = new float[16];
    private final float[] frame = new float[11];
    private Strike strike, nextStrike = CAST;
    private boolean enabled, queued, contacted, hasPrevious;
    private float elapsed, prevX, prevY, prevZ, prevHeading, prevTip;
    private int nextSample;

    void setEnabled(boolean enabled) {
        this.enabled = enabled;
        if (!enabled) cancelAttack();
    }

    boolean isEnabled() {
        return enabled;
    }

    boolean isAttacking() {
        return strike != null;
    }

    void cancelAttack() {
        strike = null;
        nextStrike = CAST;
        queued = hasPrevious = false;
    }

    boolean requestAttack(HeroInventory inventory, boolean canAttack) {
        if (!eligible(inventory, canAttack)) return false;
        if (strike != null) {
            if (queued || elapsed < strike.recovery) return false;
            queued = true;
        } else {
            startStrike();
        }
        return true;
    }

    private void startStrike() {
        strike = nextStrike;
        nextStrike = strike == CAST ? RETURN : CAST;
        elapsed = 0f;
        nextSample = 0;
        queued = contacted = hasPrevious = false;
    }

    /** dt is simulation seconds. Position is at the feet and heading zero points along -Z. */
    void advance(float dt, HeroInventory inventory, boolean canAttack,
                 float x, float y, float z, float heading, float tip, float[] gait,
                 BladeOcclusion occlusion, FantasyContact contact) {
        if (strike == null) return;
        if (!eligible(inventory, canAttack)) {
            cancelAttack();
            return;
        }
        if (!(dt > 0f && dt < Float.POSITIVE_INFINITY)) return;

        float after = elapsed + dt;
        // Evaluate fixed-time cuts with interpolated roots and gait, even on a missed presentation.
        // A single accepted volume ends contact for the entire strike.
        if (contact != null && !contacted) {
            while (true) {
                float sampleTime = strike.contactStart + nextSample * CONTACT_STEP;
                if (sampleTime > strike.contactEnd || sampleTime > after) break;
                nextSample++;
                float t = hasPrevious ? (sampleTime - elapsed) / dt : 1f;
                if (t < 0f) continue;
                float sx = mix(prevX, x, t), sy = mix(prevY, y, t), sz = mix(prevZ, z, t);
                for (int i = 0; i < SKELETON_FLOATS; i++) contactPose[i] = mix(previousGait[i], gait[i], t);
                strike.sample(sampleTime, frame);
                blendPose(contactPose, strike);
                gripModel(contactGrip, contactPose, sx, sy, sz, mix(prevHeading, heading, t),
                        mix(prevTip, tip, t), strike.left);
                bladeModel(contactBlade, contactGrip, strike.left, true);
                if (bladeContact(occlusion, contact, sx, sy, sz)) {
                    contacted = true;
                    break;
                }
            }
        }
        elapsed = after;
        if (elapsed >= strike.duration) {
            if (queued) startStrike();
            else strike = null;
        }
        if (strike != null) {
            System.arraycopy(gait, 0, previousGait, 0, SKELETON_FLOATS);
            prevX = x;
            prevY = y;
            prevZ = z;
            prevHeading = heading;
            prevTip = tip;
            hasPrevious = true;
        }
    }

    private boolean bladeContact(BladeOcclusion occlusion, FantasyContact contact, float x, float y, float z) {
        float gx = contactGrip[12], gy = contactGrip[13], gz = contactGrip[14];
        float ex = gx + contactGrip[4] * TideBladeMesh.GRIP_EYE;
        float ey = gy + contactGrip[5] * TideBladeMesh.GRIP_EYE;
        float ez = gz + contactGrip[6] * TideBladeMesh.GRIP_EYE;
        float px = contactBlade[12], py = contactBlade[13], pz = contactBlade[14];
        float dx = px - ex, dy = py - ey, dz = pz - ez;
        float span = (float) Math.sqrt(dx * dx + dy * dy + dz * dz);
        float sag = -TideBladeMesh.CHAIN_SAG * (1f - ramp(span, TideBladeMesh.REST_SPAN, TideBladeMesh.TAUT_SPAN));
        if (occlusion.blocks(gx, gz, CHAIN_PROBE_RADIUS, gy)
                || blockedPath(occlusion, gx, gy, gz, ex, ey, ez, CHAIN_PROBE_RADIUS, 0f)
                || blockedPath(occlusion, ex, ey, ez, px, py, pz, CHAIN_PROBE_RADIUS, sag)) return false;

        // Check the cutting edge from heel to tip. A blocked section ends this pose's reach.
        float sign = strike.left ? -1f : 1f;
        for (float[] volume : TideBladeMesh.CONTACT) {
            float across = sign * volume[0], along = volume[1];
            float bx = contactBlade[12] + contactBlade[0] * across + contactBlade[4] * along;
            float by = contactBlade[13] + contactBlade[1] * across + contactBlade[5] * along;
            float bz = contactBlade[14] + contactBlade[2] * across + contactBlade[6] * along;
            float radius = volume[2];
            if (blockedPath(occlusion, px, py, pz, bx, by, bz, radius, 0f)) return false;
            if (contact.hit(x, y, z, bx, by, bz, radius)) return true;
            px = bx;
            py = by;
            pz = bz;
        }
        return false;
    }

    private static boolean blockedPath(BladeOcclusion occlusion, float ax, float ay, float az,
                                       float bx, float by, float bz, float radius, float sag) {
        float dx = bx - ax, dy = by - ay, dz = bz - az;
        float length = (float) Math.sqrt(dx * dx + dy * dy + dz * dz);
        int steps = Math.max(1, (int) Math.ceil((length + Math.abs(sag)) / PROBE_STEP));
        for (int i = 1; i <= steps; i++) {
            float t = (float) i / steps;
            float sampleY = ay + dy * t + sag * t * (1f - t);
            if (occlusion.blocks(ax + dx * t, az + dz * t, radius, sampleY)) return true;
        }
        return false;
    }

    private boolean eligible(HeroInventory inventory, boolean canAttack) {
        return enabled && canAttack && inventory.isEquipped();
    }

    float movementScale() {
        if (strike == null) return 1f;
        float plant = ramp(elapsed, .025f, strike.contactStart - .055f);
        float release = ramp(elapsed, strike.contactEnd, strike.duration);
        return 1f - .70f * plant * (1f - release);
    }

    /** Leaves the pelvis and feet solved by GaitPose and keeps both palms on the same rig. */
    void applyPose(float[] gait, float[] pose, boolean holdingItem) {
        if (gait != pose) System.arraycopy(gait, 0, pose, 0, SKELETON_FLOATS);
        if (!enabled || !holdingItem) return;
        if (strike != null) strike.sample(elapsed, frame);
        blendPose(pose, strike);
    }

    private void blendPose(float[] pose, Strike current) {
        carryArm(pose, 16, 1f);
        carryArm(pose, 20, -1f);
        if (current == null) return;

        float side = current.left ? -1f : 1f;
        float lead = frame[1];
        float lean = frame[2], yaw = side * frame[3], roll = side * frame[4];
        pose[12] += lean;
        pose[13] += yaw;
        pose[14] += roll;
        pose[19] -= .58f * yaw;
        pose[23] -= .50f * roll;
        pose[29] -= .36f * lean;
        int arm = current.left ? 20 : 16, guard = current.left ? 16 : 20;
        pose[arm] = mix(pose[arm], frame[5], lead);
        pose[arm + 1] = mix(pose[arm + 1], frame[6], lead);
        pose[arm + 2] = mix(pose[arm + 2], side * frame[7], lead);
        pose[guard] = mix(pose[guard], -.27f, .78f * lead);
        pose[guard + 1] = mix(pose[guard + 1], .57f, .78f * lead);
        pose[guard + 2] = mix(pose[guard + 2], -side * .40f, .78f * lead);
    }

    private static void carryArm(float[] pose, int arm, float side) {
        pose[arm] = mix(pose[arm], .17f, .68f);
        pose[arm + 1] = mix(pose[arm + 1], .85f, .78f);
        pose[arm + 2] = mix(pose[arm + 2], side * .18f, .78f);
    }

    void heldModels(float[] rightGrip, float[] rightBlade, float[] leftGrip, float[] leftBlade,
                    float[] pose, float x, float y, float z, float heading, float tip) {
        gripModel(rightGrip, pose, x, y, z, heading, tip, false);
        gripModel(leftGrip, pose, x, y, z, heading, tip, true);
        if (strike != null) strike.sample(elapsed, frame);
        bladeModel(rightBlade, rightGrip, false, strike == CAST);
        bladeModel(leftBlade, leftGrip, true, strike == RETURN);
    }

    /** Same palm as the forearm skinning in world.vert, in column-major order. */
    private static void gripModel(float[] out, float[] pose, float x, float y, float z,
                                  float heading, float tip, boolean left) {
        int arm = left ? 20 : 16;
        float side = left ? -1f : 1f;
        float pitch = pose[arm], opening = pose[arm + 2];
        float sin = (float) Math.sin(pitch), cos = (float) Math.cos(pitch);
        float openSin = (float) Math.sin(opening), openCos = (float) Math.cos(opening);
        float elbowLocalY = -.36f * cos + .002f * sin;
        float elbowX = .180f * side + .067f * side * openCos - elbowLocalY * openSin;
        float elbowY = 1.465f + .067f * side * openSin + elbowLocalY * openCos;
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
        rotate(out, 1, 2, pitch + pose[arm + 1]);
        translate(out, side * .006f, -.274f, -.045f);
        rotate(out, 1, 2, GRIP_PITCH);
        rotate(out, 0, 2, -.16f * side);
    }

    private void bladeModel(float[] out, float[] grip, boolean left, boolean leading) {
        float side = left ? -1f : 1f;
        System.arraycopy(grip, 0, out, 0, out.length);
        translate(out, 0, TideBladeMesh.GRIP_EYE, 0);
        rotate(out, 0, 1, -side * (leading ? frame[9] : IDLE_FLARE));
        rotate(out, 1, 2, leading ? frame[8] : IDLE_PITCH);
        rotate(out, 0, 2, side * (-.19f + (leading ? .29f * frame[1] : 0f)));
        translate(out, 0, leading ? frame[10] : IDLE_CHAIN, 0);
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

    private static float mix(float from, float to, float weight) {
        return from + (to - from) * weight;
    }

    private static float ramp(float time, float start, float end) {
        float t = Math.max(0f, Math.min(1f, (time - start) / (end - start)));
        return t * t * (3f - 2f * t);
    }
}
