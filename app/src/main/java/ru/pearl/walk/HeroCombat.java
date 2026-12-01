package ru.pearl.walk;

import java.util.Arrays;

/** Two alternating chain casts over the grounded locomotion rig. */
final class HeroCombat {
    private static final int SKELETON_FLOATS = 32;
    private static final float CONTACT_STEP = 1f / 120f;
    private static final float GRIP_PITCH = -2.07f;
    private static final float IDLE_GRIP_TURN = -2.47f;
    private static final float IDLE_BEARING = 2.63f, IDLE_ELEVATION = -.82f, IDLE_ROLL = .24f;
    private static final float IDLE_CHAIN = TideBladeMesh.REST_SPAN;
    private static final float CHAIN_PROBE_RADIUS = .045f;
    private static final float PROBE_STEP = 2f * CHAIN_PROBE_RADIUS;

    // Seconds, weight, chest pitch/yaw/roll, lead shoulder/elbow/opening,
    // then cast bearing, elevation, payout in metres and blend from the loose carry.
    private static final Strike CAST = new Strike(false, .190f, .443f, new float[][]{
            {0f,   0f, 0f,    0f,    0f,   .17f, .85f, .18f,   1.22f, .12f, IDLE_CHAIN, 0f},
            {.115f,.96f,.09f, .73f,  .13f,-.56f, 1.19f,.60f,   1.61f, .23f, .46f, .74f},
            {.190f,1f, -.11f, .63f,  .17f, .12f, 1.06f,.71f,   1.36f, .26f, .93f, 1f},
            {.255f,1f, -.13f, .28f,  .09f, .73f, .64f, .45f,    .61f, .16f, 1.33f, 1f},
            {.319f,1f, -.06f,-.29f, -.09f, .90f, .35f, .07f,   -.18f, .07f, 1.48f, 1f},
            {.389f,1f,  .04f,-.79f, -.17f, .67f, .37f,-.31f,   -.98f, .06f, 1.43f, 1f},
            {.468f,.92f,.115f,-1.04f,-.18f,.44f, .69f,-.51f,  -1.48f,-.14f, 1.08f, .96f},
            {.565f,.56f,.08f,-.65f, -.08f, .18f, .96f,-.20f,  -1.69f,-.38f, .49f, .46f},
            {.682f,0f, 0f,    0f,    0f,   .17f, .85f, .18f,  -1.82f,-.48f, IDLE_CHAIN, 0f}
    });
    private static final Strike RETURN = new Strike(true, .166f, .410f, new float[][]{
            {0f,   0f, 0f,    0f,    0f,   .17f, .85f, .18f,   1.20f,-.20f, IDLE_CHAIN, 0f},
            {.104f,.95f,.14f, .62f,  .16f,-.49f, .99f, .59f,   1.47f,-.26f, .47f, .73f},
            {.166f,1f,  .17f, .50f,  .14f, .12f, .82f, .66f,   1.31f,-.26f, .85f, 1f},
            {.229f,1f,  .12f, .17f,  .06f, .67f, .48f, .41f,    .65f,-.22f, 1.27f, 1f},
            {.287f,1f,  .03f,-.35f, -.11f, .83f, .32f, .04f,   -.13f,-.15f, 1.47f, 1f},
            {.359f,1f, -.08f,-.77f, -.19f, .79f, .45f,-.34f,   -.94f, .02f, 1.36f, 1f},
            {.435f,.90f,-.12f,-.93f,-.13f, .60f, .68f,-.47f,  -1.47f, .25f, 1.04f, .93f},
            {.525f,.50f,-.06f,-.58f,-.06f, .30f, .96f,-.20f,  -1.67f, .38f, .48f, .41f},
            {.652f,0f, 0f,    0f,    0f,   .17f, .85f, .18f,  -1.81f, .31f, IDLE_CHAIN, 0f}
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
        final float[][] keys, tangents;

        Strike(boolean left, float contactStart, float contactEnd, float[][] keys) {
            this.left = left;
            this.contactStart = contactStart;
            this.contactEnd = contactEnd;
            recovery = contactEnd - .09f;
            duration = keys[keys.length - 1][0];
            this.keys = keys;
            tangents = new float[keys.length][keys[0].length];
            for (int i = 1; i < keys.length - 1; i++) {
                for (int j = 1; j < keys[i].length; j++) {
                    float before = (keys[i][j] - keys[i - 1][j]) / (keys[i][0] - keys[i - 1][0]);
                    float after = (keys[i + 1][j] - keys[i][j]) / (keys[i + 1][0] - keys[i][0]);
                    if (before * after > 0f) tangents[i][j] = 2f * before * after / (before + after);
                }
            }
        }

        void sample(float time, float[] out) {
            int next = 1;
            while (next < keys.length - 1 && time > keys[next][0]) next++;
            float[] a = keys[next - 1], b = keys[next];
            float interval = b[0] - a[0];
            float t = (time - a[0]) / interval;
            float smooth = t * t * (3f - 2f * t);
            float outgoing = t * (1f - t) * (1f - t) * interval;
            float incoming = -t * t * (1f - t) * interval;
            for (int i = 1; i < out.length; i++) {
                out[i] = mix(a[i], b[i], smooth)
                        + outgoing * tangents[next - 1][i] + incoming * tangents[next][i];
            }
        }
    }

    private final float[] contactPose = new float[SKELETON_FLOATS];
    private final float[] previousGait = new float[SKELETON_FLOATS];
    private final float[] contactGrip = new float[16], contactBlade = new float[16];
    private final float[] frame = new float[12];
    final BladeTrail trail = new BladeTrail();
    private Strike strike, nextStrike = CAST;
    private boolean enabled, queued, contacted, hasPrevious;
    private int sweepCue;
    private boolean contactCue;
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
        sweepCue = 0;
        contactCue = false;
        trail.clear();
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

    int takeSweepCue() {
        int cue = sweepCue;
        sweepCue = 0;
        return cue;
    }

    boolean takeContactCue() {
        boolean cue = contactCue;
        contactCue = false;
        return cue;
    }

    float heat() {
        if (strike == null) return 0f;
        return ramp(elapsed, strike.contactStart - .09f, strike.contactStart)
                * (1f - ramp(elapsed, strike.contactEnd, strike.duration));
    }

    /** dt is simulation seconds. Position is at the feet and heading zero points along -Z. */
    void advance(float dt, HeroInventory inventory, boolean canAttack,
                 float x, float y, float z, float heading, float tip, float[] gait,
                 BladeOcclusion occlusion, FantasyContact contact) {
        if (!eligible(inventory, canAttack)) {
            if (strike != null || !trail.empty()) cancelAttack();
            return;
        }
        if (!(dt > 0f && dt < Float.POSITIVE_INFINITY)) return;
        trail.advance(dt);
        if (strike == null) return;

        float after = elapsed + dt;
        // Both the cutting edge and its ribbon use the same fixed-time poses.
        while (true) {
            float sampleTime = strike.contactStart + nextSample * CONTACT_STEP;
            if (sampleTime > strike.contactEnd || sampleTime > after) break;
            if (nextSample++ == 0) sweepCue = strike.left ? 2 : 1;
            float t = hasPrevious ? (sampleTime - elapsed) / dt : 1f;
            if (t < 0f) continue;
            float sx = mix(prevX, x, t), sy = mix(prevY, y, t), sz = mix(prevZ, z, t);
            float facing = mixAngle(prevHeading, heading, t);
            for (int i = 0; i < SKELETON_FLOATS; i++) contactPose[i] = mix(previousGait[i], gait[i], t);
            strike.sample(sampleTime, frame);
            blendPose(contactPose, strike);
            weaponModels(contactGrip, contactBlade, contactPose, sx, sy, sz, facing,
                    mix(prevTip, tip, t), strike.left, true);
            if (bladeClear(occlusion, contact, sx, sy, sz)) {
                trail.append(contactBlade, strike.left, after - sampleTime);
            } else trail.breakRibbon();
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

    private boolean bladeClear(BladeOcclusion occlusion, FantasyContact contact, float x, float y, float z) {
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
        boolean clear = true;
        for (float[] volume : TideBladeMesh.CONTACT) {
            float across = sign * volume[0], along = volume[1];
            float bx = contactBlade[12] + contactBlade[0] * across + contactBlade[4] * along;
            float by = contactBlade[13] + contactBlade[1] * across + contactBlade[5] * along;
            float bz = contactBlade[14] + contactBlade[2] * across + contactBlade[6] * along;
            float radius = volume[2];
            if (blockedPath(occlusion, px, py, pz, bx, by, bz, radius, 0f)) {
                clear = false;
                break;
            }
            offerContact(contact, x, y, z, bx, by, bz, radius);
            px = bx;
            py = by;
            pz = bz;
        }
        // An opponent inside the blade's radius can still meet the moving chain.
        if (contact != null) {
            int links = Math.max(1, (int) Math.ceil(span / .16f));
            for (int i = 1; i <= links; i++) {
                float t = (i - .5f) / links;
                offerContact(contact, x, y, z, ex + dx * t, ey + dy * t + sag * t * (1f - t),
                        ez + dz * t, CHAIN_PROBE_RADIUS);
            }
        }
        return clear;
    }

    private void offerContact(FantasyContact contact, float x, float y, float z,
                              float bx, float by, float bz, float radius) {
        // NPCs in stagger or fall reject repeat contacts.
        if (contact != null && contact.hit(x, y, z, bx, by, bz, radius) && !contacted) {
            contacted = contactCue = true;
        }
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
        float plant = ramp(elapsed, .025f, strike.contactStart - .040f);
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
        if (strike != null) strike.sample(elapsed, frame);
        weaponModels(rightGrip, rightBlade, pose, x, y, z, heading, tip, false, strike == CAST);
        weaponModels(leftGrip, leftBlade, pose, x, y, z, heading, tip, true, strike == RETURN);
    }

    private void weaponModels(float[] grip, float[] blade, float[] pose, float x, float y, float z,
                              float heading, float tip, boolean left, boolean leading) {
        float side = left ? -1f : 1f;
        float cast = leading ? frame[11] : 0f;
        gripModel(grip, pose, x, y, z, heading, tip, left);
        // Bring the chain eye under the unchanged palm while the weapon hangs at the hip.
        if (cast < 1f) rotate(grip, 1, 2, IDLE_GRIP_TURN * (1f - cast));
        System.arraycopy(grip, 0, blade, 0, blade.length);
        translate(blade, 0, TideBladeMesh.GRIP_EYE, 0);
        if (cast == 1f) {
            bladeAxes(blade, heading + side * frame[8], frame[9], side * .48f);
        } else {
            bladeAxes(blade, heading + side * IDLE_BEARING, IDLE_ELEVATION, side * IDLE_ROLL);
            if (cast > 0f) aimBlade(blade, heading + side * frame[8], frame[9], side * .48f, cast);
        }
        translate(blade, 0, leading ? frame[10] : IDLE_CHAIN, 0);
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

    private static void aimBlade(float[] model, float bearing, float elevation, float roll, float blend) {
        float carryBearing = (float) Math.atan2(model[4], -model[6]);
        float carryElevation = (float) Math.asin(Math.max(-1f, Math.min(1f, model[5])));
        float carrySin = (float) Math.sin(carryBearing), carryCos = (float) Math.cos(carryBearing);
        float carryRoll = (float) Math.atan2(
                -model[0] * carrySin * model[5] + model[1] * Math.cos(carryElevation)
                        + model[2] * carryCos * model[5],
                model[0] * carryCos + model[2] * carrySin);
        bladeAxes(model, mixAngle(carryBearing, bearing, blend), mix(carryElevation, elevation, blend),
                mixAngle(carryRoll, roll, blend));
    }

    private static void bladeAxes(float[] model, float yaw, float pitch, float roll) {
        float sinYaw = (float) Math.sin(yaw), cosYaw = (float) Math.cos(yaw);
        float sinPitch = (float) Math.sin(pitch), cosPitch = (float) Math.cos(pitch);
        setAxis(model, 0, cosYaw, 0f, sinYaw);
        setAxis(model, 4, sinYaw * cosPitch, sinPitch, -cosYaw * cosPitch);
        setAxis(model, 8, -sinYaw * sinPitch, cosPitch, cosYaw * sinPitch);
        rotate(model, 0, 2, roll);
    }

    private static void setAxis(float[] model, int index, float x, float y, float z) {
        model[index] = x;
        model[index + 1] = y;
        model[index + 2] = z;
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

    private static float mixAngle(float from, float to, float weight) {
        float delta = to - from;
        return from + (float) Math.atan2(Math.sin(delta), Math.cos(delta)) * weight;
    }

    private static float ramp(float time, float start, float end) {
        float t = Math.max(0f, Math.min(1f, (time - start) / (end - start)));
        return t * t * (3f - 2f * t);
    }
}
