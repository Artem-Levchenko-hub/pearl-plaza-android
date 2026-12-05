package ru.pearl.walk;

/** An aimed dive with gravity and a continuous stop inside the hay. */
final class RoofHayLeap {
    static final float HAY_HEIGHT = 1.60f;
    private static final float GRAVITY = 9.81f, LAUNCH_UP = 2.1f, RECOVERY = .50f;
    private static final float ENTRY_PITCH = -3.02f, FULL_TURN = (float) (-2.0 * Math.PI);
    // In the entry pose the top of Denis's head leads the actor origin by 11.5 cm.
    private static final float ENTRY_HEIGHT = HAY_HEIGHT + .115f;
    private static final float BURIED_LIFT = -.78f;

    /** Time in seconds from leaving the roof. Angles use the runner's radians convention. */
    final float impactTime, settleTime, recoverTime, duration, heading, horizontalSpeed;
    final float impactX, impactZ;
    private final float startY, hayFloorY, travelX, travelZ, aimTime;
    private final float impactSpeed, cushionTime, initialVerticalAcceleration;

    static final class Sample {
        float x, y, z, vx, vy, vz, pitch, compression, impactAge;
        float spread, tuck, lift;
        boolean grounded, finished;
    }

    RoofHayLeap(float startX, float startY, float startZ, float hayX, float hayFloorY, float hayZ) {
        for (float coordinate : new float[] {startX, startY, startZ, hayX, hayFloorY, hayZ}) {
            if (Float.isNaN(coordinate) || Float.isInfinite(coordinate)) {
                throw new IllegalArgumentException("Leap positions must be finite");
            }
        }
        float drop = startY - hayFloorY - ENTRY_HEIGHT;
        if (!(drop > 0f)) throw new IllegalArgumentException("Launch must be above the hay crown");
        this.startY = startY;
        this.hayFloorY = hayFloorY;
        impactX = hayX;
        impactZ = hayZ;
        travelX = hayX - startX;
        travelZ = hayZ - startZ;

        impactSpeed = (float) Math.sqrt(LAUNCH_UP * LAUNCH_UP + 2f * GRAVITY * drop);
        impactTime = (LAUNCH_UP + impactSpeed) / GRAVITY;
        // The integral of the cushioning velocity must reach the ground under the crown.
        // In metres this is impactSpeed * T/3 + gravity * T^2/30.
        float linear = impactSpeed / 3f;
        float discriminant = linear * linear + 4f * GRAVITY * ENTRY_HEIGHT / 30f;
        cushionTime = 2f * ENTRY_HEIGHT / (linear + (float) Math.sqrt(discriminant));
        initialVerticalAcceleration = GRAVITY * cushionTime / impactSpeed;
        settleTime = impactTime + cushionTime;
        recoverTime = settleTime + .30f;
        duration = recoverTime + RECOVERY;

        // Use the push from the ledge to move over the crown, then dive straight down.
        aimTime = impactTime * .63f;
        horizontalSpeed = 3f * (float) Math.hypot(travelX, travelZ) / aimTime;
        heading = (float) Math.atan2(travelX, -travelZ);
    }

    void sample(float elapsed, Sample out) {
        float time = elapsed >= 0f ? elapsed : 0f;
        float age = time - impactTime;
        out.impactAge = age;
        out.finished = time >= duration;
        out.grounded = time >= settleTime;
        if (age < 0f) {
            float aimLeft = Math.max(0f, 1f - time / aimTime);
            float progressLeft = aimLeft * aimLeft * aimLeft;
            float horizontalRate = 3f * aimLeft * aimLeft / aimTime;
            out.x = impactX - travelX * progressLeft;
            out.y = startY + time * (LAUNCH_UP - .5f * GRAVITY * time);
            out.z = impactZ - travelZ * progressLeft;
            out.vx = travelX * horizontalRate;
            out.vy = LAUNCH_UP - GRAVITY * time;
            out.vz = travelZ * horizontalRate;
            float fall = time / impactTime;
            out.tuck = smooth((fall - .79f) / .18f);
            out.spread = smooth((fall - .035f) / .170f) * (1f - .83f * out.tuck);
            // Keep the feet close to the vault line until clear of the parapet.
            out.pitch = -.19f * smooth((fall - .028f) / .132f)
                    - 1.43f * smooth((fall - .15f) / .46f) + (ENTRY_PITCH + 1.62f) * out.tuck;
            out.lift = -.052f * out.tuck;
            out.compression = 0f;
            return;
        }

        // u crosses from contact to rest and q is the fraction of travel time left.
        // Velocity starts continuous and the vertical derivative initially matches gravity.
        float u = Math.min(1f, age / cushionTime);
        float q = 1f - u, q2 = q * q, q4 = q2 * q2;
        float verticalVelocity = q4 * (1f + (4f + initialVerticalAcceleration) * u);
        float verticalRemaining = cushionTime * remainingTravel(q, q4, initialVerticalAcceleration);
        out.x = impactX;
        out.y = hayFloorY + impactSpeed * verticalRemaining;
        out.z = impactZ;
        out.vx = 0f;
        out.vy = -impactSpeed * verticalVelocity;
        out.vz = 0f;

        float sink = smooth(u);
        float recover = smooth((time - recoverTime) / RECOVERY);
        // Stay head-first through the cushion. Turn upright only once under the surface.
        float roll = smooth((time - settleTime - .025f) / .24f);
        out.pitch = out.finished ? 0f : ENTRY_PITCH + (FULL_TURN - ENTRY_PITCH) * roll;
        out.spread = .17f * (1f - smooth(age / .105f));
        out.tuck = 1f - recover;
        out.lift = (-.052f + (BURIED_LIFT + .052f) * sink) * (1f - recover);
        out.compression = .74f * sink * (1f - recover);
    }

    private static float remainingTravel(float q, float q4, float entryAcceleration) {
        return q4 * q * ((5f + entryAcceleration) / 5f - (4f + entryAcceleration) * q / 6f);
    }

    private static float smooth(float value) {
        float t = Math.max(0f, Math.min(1f, value));
        return t * t * (3f - 2f * t);
    }
}
