package ru.pearl.walk;

/** Ballistic motion from a roof and a continuous stop in a metre-scale mound of hay. */
final class RoofHayLeap {
    static final float HAY_HEIGHT = 1.60f;
    private static final float GRAVITY = 9.81f, LAUNCH_UP = 2.1f, RECOVERY = .42f;
    private static final float ENTRY_PITCH = -2.65f, FULL_TURN = (float) (-2.0 * Math.PI);

    /** Time in seconds from leaving the roof. Angles use the runner's radians convention. */
    final float impactTime, settleTime, duration, heading, horizontalSpeed;
    final float impactX, impactZ;
    private final float startX, startY, startZ, hayX, hayFloorY, hayZ;
    private final float launchVX, launchVZ, impactSpeed, cushionTime, initialVerticalAcceleration;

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
        float drop = startY - hayFloorY - HAY_HEIGHT;
        if (!(drop > 0f)) throw new IllegalArgumentException("Launch must be above the hay crown");
        this.startX = startX;
        this.startY = startY;
        this.startZ = startZ;
        this.hayX = hayX;
        this.hayFloorY = hayFloorY;
        this.hayZ = hayZ;

        impactSpeed = (float) Math.sqrt(LAUNCH_UP * LAUNCH_UP + 2f * GRAVITY * drop);
        impactTime = (LAUNCH_UP + impactSpeed) / GRAVITY;
        // The integral of the cushioning velocity must equal the pile height.
        // In metres this is impactSpeed * T/3 + gravity * T^2/30.
        float linear = impactSpeed / 3f;
        float discriminant = linear * linear + 4f * GRAVITY * HAY_HEIGHT / 30f;
        cushionTime = 2f * HAY_HEIGHT / (linear + (float) Math.sqrt(discriminant));
        initialVerticalAcceleration = GRAVITY * cushionTime / impactSpeed;
        settleTime = impactTime + cushionTime;
        duration = settleTime + RECOVERY;

        float horizontalTime = impactTime + cushionTime / 3f;
        launchVX = (hayX - startX) / horizontalTime;
        launchVZ = (hayZ - startZ) / horizontalTime;
        impactX = hayX - launchVX * cushionTime / 3f;
        impactZ = hayZ - launchVZ * cushionTime / 3f;
        horizontalSpeed = (float) Math.hypot(launchVX, launchVZ);
        heading = (float) Math.atan2(launchVX, -launchVZ);
    }

    void sample(float elapsed, Sample out) {
        float time = elapsed >= 0f ? elapsed : 0f;
        float age = time - impactTime;
        out.impactAge = age;
        out.finished = time >= duration;
        out.grounded = time >= settleTime;
        if (age < 0f) {
            out.x = startX + launchVX * time;
            out.y = startY + time * (LAUNCH_UP - .5f * GRAVITY * time);
            out.z = startZ + launchVZ * time;
            out.vx = launchVX;
            out.vy = LAUNCH_UP - GRAVITY * time;
            out.vz = launchVZ;
            float fall = time / impactTime;
            out.tuck = smooth((fall - .79f) / .18f);
            out.spread = smooth((fall - .035f) / .170f) * (1f - .83f * out.tuck);
            // Keep the feet close to the vault line until clear of the parapet.
            out.pitch = -.19f * smooth((fall - .028f) / .132f)
                    - 1.43f * smooth((fall - .15f) / .46f) - 1.03f * out.tuck;
            out.lift = -.052f * out.tuck;
            out.compression = 0f;
            return;
        }

        // u crosses from contact to rest and q is the fraction of travel time left.
        // Velocity starts continuous and the vertical derivative initially matches gravity.
        float u = Math.min(1f, age / cushionTime);
        float q = 1f - u, q2 = q * q, q4 = q2 * q2;
        float horizontalVelocity = q4 * (1f + 4f * u);
        float verticalVelocity = q4 * (1f + (4f + initialVerticalAcceleration) * u);
        float horizontalRemaining = cushionTime * remainingTravel(q, q4, 0f);
        float verticalRemaining = cushionTime * remainingTravel(q, q4, initialVerticalAcceleration);
        out.x = hayX - launchVX * horizontalRemaining;
        out.y = hayFloorY + impactSpeed * verticalRemaining;
        out.z = hayZ - launchVZ * horizontalRemaining;
        out.vx = launchVX * horizontalVelocity;
        out.vy = -impactSpeed * verticalVelocity;
        out.vz = launchVZ * horizontalVelocity;

        float crouchPeak = cushionTime * .58f;
        float recover = smooth((age - crouchPeak) / (cushionTime + RECOVERY - crouchPeak));
        // The forward motion finishes in a roll below the straw. By the time the
        // standing legs reappear, the hip pivot has come around to neutral.
        float roll = smooth((age - .028f) / (cushionTime + RECOVERY - .097f));
        out.pitch = out.finished ? 0f : ENTRY_PITCH + (FULL_TURN - ENTRY_PITCH) * roll;
        out.spread = .17f * (1f - smooth(age / .105f));
        out.tuck = 1f - smooth((age - cushionTime - .025f) / (RECOVERY - .105f));
        out.lift = -.052f * (1f - roll);
        out.compression = out.finished ? 0f : .92f * smooth(age / crouchPeak) * (1f - recover);
    }

    private static float remainingTravel(float q, float q4, float entryAcceleration) {
        return q4 * q * ((5f + entryAcceleration) / 5f - (4f + entryAcceleration) * q / 6f);
    }

    private static float smooth(float value) {
        float t = Math.max(0f, Math.min(1f, value));
        return t * t * (3f - 2f * t);
    }
}
