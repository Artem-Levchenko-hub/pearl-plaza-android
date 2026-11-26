package ru.pearl.walk;

/** Retargets a short supported fence crossing onto the same rig as GaitPose. */
final class FenceClimbPose {
    private static final float HIP_REST_Y = .90f;
    private static final float WRIST_HALF_SPAN = .196f;
    private static final float PALM_SURFACE_OFFSET = .016f;

    final float[] uniforms = new float[GaitPose.VECTORS * 4];
    /** Left and right local palm targets, each followed by its IK blend weight. */
    final float[] hands = new float[8];

    private float previousTime = Float.POSITIVE_INFINITY;
    private float takeoffY;
    private float leadSide;
    private float nearRailZ;
    private float supportReach = -1;

    /** Reset between crossings. The shader needs only the two zero weights. */
    void clearHands() {
        hands[3] = hands[7] = 0;
        previousTime = Float.POSITIVE_INFINITY;
    }

    /**
     * Time starts while the actor is still on the approach floor. Heading is
     * perpendicular to the rail by the time the palms plant. Coordinates match uActor.
     */
    void update(float time, float[] gait, float actorX, float actorY, float actorZ, float heading,
                float railX, float railTopY, float railZ, float landingY) {
        float t = time >= 0 ? Math.min(time, 1) : 0;
        if (t < previousTime || t == 0) {
            takeoffY = actorY;
            leadSide = gait[2] <= gait[6] ? 1 : -1;
            supportReach = -1;
        }
        // Finish the approach step before holding its support height for the lift.
        if (t <= .16f) takeoffY = actorY;
        previousTime = t;
        System.arraycopy(gait, 0, uniforms, 0, uniforms.length);
        hands[3] = hands[7] = 0;
        float weight = ease(t, 0, .15f) * (1 - ease(t, .893f, 1));
        if (weight == 0) return;

        float cs = (float) Math.cos(heading);
        float sn = (float) Math.sin(heading);
        float dx = railX - actorX, dz = railZ - actorZ;
        float railLocalX = cs * dx + sn * dz;
        float railLocalZ = -sn * dx + cs * dz;
        if (t <= .48f) nearRailZ = railLocalZ; // Near stance before travel across the rail.

        float load = pulse(t, .04f, .20f, .39f);
        float brace = pulse(t, .07f, .278f, .49f);
        float supportLoad = ease(t, .31f, .408f) * (1 - ease(t, .52f, .675f));
        float transfer = pulse(t, .365f, .58f, .815f);
        float settle = pulse(t, .74f, .88f, 1);
        float launchHip = takeoffY + HIP_REST_Y - .205f * load;
        float crossingHip = railTopY + .245f + .055f * transfer
                + 0.059f * pulse(t, .546f, .662f, .777f);
        float landingHip = landingY + .70f + .20f * ease(t, .855f, 1);
        float hipWorldY = mix(mix(launchHip, crossingHip, ease(t, .16f, .48f)),
                landingHip, ease(t, .665f, .895f));

        // Retarget the visible hips independently of the collision pivot below them.
        blend(8, leadSide * (-.026f * load + .059f * transfer - .031f * settle), weight);
        blend(9, hipWorldY - actorY - HIP_REST_Y, weight);
        uniforms[9] += (landingY - actorY) * ease(t, .875f, .90f) * (1 - weight);
        blend(10, -.061f * brace + .043f * settle, weight);
        blend(11, leadSide * (-.04f * brace + .22f * transfer - .035f * settle), weight);
        float lean = -.13f - .72f * brace - .45f * transfer - .58f * supportLoad - .22f * settle;
        float yaw = leadSide * (.08f * brace - .28f * transfer + .08f * settle);
        float roll = leadSide * (-.07f * brace - .13f * transfer + .225f * supportLoad - .075f * settle);
        blend(12, lean, weight);
        blend(13, yaw, weight);
        blend(14, roll, weight);
        blend(15, 0, weight);
        blend(19, -.70f * yaw, weight);
        blend(23, -.66f * roll, weight);
        blend(28, leadSide * (.045f * brace + .11f * transfer + .07f * settle), weight);
        blend(29, -.40f * lean, weight);
        blend(30, .016f * brace + .035f * transfer - .024f * settle, weight);
        blend(31, 0, weight);

        placeFoot(0, 1, t, weight, settle, railLocalX, railLocalZ, actorY, railTopY, landingY);
        placeFoot(1, -1, t, weight, settle, railLocalX, railLocalZ, actorY, railTopY, landingY);
        balanceArm(16, 1, brace, transfer, settle, weight);
        balanceArm(20, -1, brace, transfer, settle, weight);
        targetHand(0, 1, t, railLocalX, railTopY + PALM_SURFACE_OFFSET - actorY, railLocalZ);
        targetHand(4, -1, t, railLocalX, railTopY + PALM_SURFACE_OFFSET - actorY, railLocalZ);
    }

    private void placeFoot(int leg, float side, float t, float weight, float settle,
                           float railX, float railZ, float actorY, float railTopY, float landingY) {
        boolean leading = side == leadSide;
        // First gather the feet under the hands, then sweep across on staggered arcs.
        float forward = leading
                ? mix(nearRailZ - .08f, -.155f, ease(t, .345f, .52f)) + .625f * ease(t, .399f, .645f)
                : -.47f + .24f * ease(t, .32f, .62f) + .61f * ease(t, .567f, .876f);
        float rise = leading ? ease(t, .152f, .425f)
                : .43f * ease(t, .205f, .365f) + .57f * ease(t, .425f, .624f);
        float descent = leading ? ease(t, .625f, .893f) : ease(t, .706f, .956f);
        float soleY = mix(mix(takeoffY, railTopY + (leading ? .195f : .199f), rise),
                landingY, descent);
        float tuck = leading ? pulse(t, .19f, .425f, .69f) : pulse(t, .27f, .55f, .80f);
        float push = leading ? pulse(t, .09f, .179f, .265f) : pulse(t, .16f, .271f, .37f);
        float pitch = (.315f * tuck - .27f * push) * (1 - descent);
        float yaw = side * (.043f + .12f * tuck - .07f * settle);
        float pivot = FootPlacement.roll(pitch);
        int ankle = leg * 4;
        float width = (leading ? .119f : .145f) + .028f * tuck
                + (leading ? .084f : .042f) * pulse(t, .227f, .392f, .548f)
                + (leading ? .121f : .139f) * pulse(t, .55f, .748f, .929f);
        blend(ankle, railX + side * width - (float) Math.sin(yaw) * pivot, weight);
        blend(ankle + 1, soleY - actorY + FootPlacement.sole(pitch), weight);
        // Keep the recovered gait on the landing floor as the collision pivot settles.
        uniforms[ankle + 1] += (landingY - actorY) * descent * (1 - weight);
        blend(ankle + 2, railZ - forward + (float) Math.cos(yaw) * pivot, weight);
        blend(ankle + 3, pitch, weight);
        blend(24 + leg, yaw, weight);
        // Bend to the side while the body is still below the bar.
        float kneeOut = (leading ? .97f : .93f)
                * ease(t, .085f, .18f)
                * (1 - (leading ? ease(t, 0.649f, 0.755f) : ease(t, .715f, .908f)));
        float driveKnee = (leading ? .12f : .17f) * pulse(t, .421f, .525f, .573f);
        blend(26 + leg, driveKnee - kneeOut, weight);
    }

    private void balanceArm(int arm, float side, float brace, float transfer, float settle,
                            float weight) {
        float lead = leadSide * side;
        blend(arm, .82f * brace + (.58f + .22f * lead) * transfer + .27f * settle, weight);
        blend(arm + 1, .20f + 1.55f * brace + (.77f + .24f * lead) * transfer + .98f * settle,
                weight);
        blend(arm + 2, side * (.05f + .05f * brace + .34f * transfer + .18f * settle), weight);
    }

    private void targetHand(int at, float side, float t, float railX, float railY, float railZ) {
        boolean support = side != leadSide;
        float delay = support ? .018f : 0;
        float release = support ? ease(t, .527f, .617f) : ease(t, .350f, .448f);
        float contact = ease(t, .075f + delay, .177f + delay) * (1 - release);
        if (contact == 0) return;
        float x = railX + side * WRIST_HALF_SPAN;
        // Same shoulder rotations as world.vert, after the gait-to-climb blend.
        float shoulderX = side * .180f;
        float y = .565f * (float) Math.cos(uniforms[12]);
        float z = .565f * (float) Math.sin(uniforms[12]);
        float yawCos = (float) Math.cos(uniforms[13]), yawSin = (float) Math.sin(uniforms[13]);
        float rollCos = (float) Math.cos(uniforms[14]), rollSin = (float) Math.sin(uniforms[14]);
        float turnedX = shoulderX * yawCos - z * yawSin;
        float sx = uniforms[8] + turnedX * rollCos - y * rollSin;
        float sy = HIP_REST_Y + uniforms[9] + uniforms[30] + turnedX * rollSin + y * rollCos;
        float sz = uniforms[10] + shoulderX * yawSin + z * yawCos;
        float dx = x - sx, dy = railY - sy, dz = railZ - sz;
        float reach = (float) Math.sqrt(dx * dx + dy * dy + dz * dz);
        // The arms let go before the hop would stretch either link.
        float withinReach = ease(reach, .101f, .145f) * (1 - ease(reach, .594f, .643f));
        if (support && t >= .20f) {
            // Once the plant begins to release, do not grab the rail again.
            if (supportReach >= 0) {
                supportReach = Math.min(supportReach, withinReach);
                withinReach = supportReach;
            } else if (withinReach >= .995f) {
                supportReach = withinReach;
            }
        }
        hands[at] = x;
        hands[at + 1] = railY;
        hands[at + 2] = railZ;
        hands[at + 3] = contact * withinReach;
    }

    private void blend(int index, float to, float weight) {
        uniforms[index] = mix(uniforms[index], to, weight);
    }

    private static float mix(float a, float b, float weight) {
        return a + (b - a) * weight;
    }

    private static float ease(float t, float from, float to) {
        float x = Math.max(0, Math.min(1, (t - from) / (to - from)));
        return x * x * (3 - 2 * x);
    }

    private static float pulse(float t, float from, float peak, float to) {
        return ease(t, from, peak) * (1 - ease(t, peak, to));
    }
}
