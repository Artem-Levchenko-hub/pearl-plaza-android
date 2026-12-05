package ru.pearl.walk;

import java.io.DataInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.util.Arrays;

/** Follows the jacket's authored impulse curve in the actor's local coordinates. */
final class ArtemMotion {
    static final String ASSET = "artem-jacket-motion.bin";
    private static final int HZ = 60;
    private static final float STEP = 1f / HZ;
    private static final float LIFT_METRES = .063f;
    private static final float OPPOSING_FOLD = .32f;

    private final float[] response, leftHistory, rightHistory;
    private int cursor;
    private float lastTime = Float.NaN, remainder;
    private float previousLeft, previousRight, sampledLeft, sampledRight;
    float left, right;

    ArtemMotion(float[] response) {
        this.response = response;
        leftHistory = new float[response.length];
        rightHistory = new float[response.length];
    }

    /** ACM1 stores one signed, normalized sample per frame of the Blender action. */
    static float[] readResponse(InputStream source) throws IOException {
        try (DataInputStream data = new DataInputStream(source)) {
            if (data.readInt() != 0x41434D31 || data.readUnsignedByte() != HZ)
                throw new IOException("Unsupported Artem jacket motion format");
            int count = data.readUnsignedByte();
            if (count < 3 || count > 2 * HZ) throw new IOException("Invalid Artem jacket response length");
            float[] response = new float[count];
            for (int i = 0; i < count; i++) response[i] = data.readShort() / 32767f;
            if (response[0] != 0f || response[count - 1] != 0f || data.read() != -1)
                throw new IOException("Invalid Artem jacket response ends");
            return response;
        }
    }

    void reset() {
        Arrays.fill(leftHistory, 0f);
        Arrays.fill(rightHistory, 0f);
        lastTime = Float.NaN;
        remainder = left = right = 0f;
        cursor = 0;
    }

    void sample(float time, float clockPeriod, float[] pose, float armSpread) {
        // Flat resting poses hold the jacket's neutral shape against the support.
        if (pose[26] < .40f) {
            if (Float.isFinite(lastTime)) reset();
            return;
        }
        float step = .56f * (pose[9] - pose[13]);
        float bounce = .96f * pose[1] - 1.90f * pose[5] + .19f * armSpread;
        float driveLeft = arm(pose, 16) - step + bounce;
        float driveRight = arm(pose, 20) + step + bounce;
        float dt = time - lastTime;
        if (dt < 0f && clockPeriod > 0f && lastTime > clockPeriod - .48f && time < .48f)
            dt += clockPeriod;
        if (!Float.isFinite(dt) || dt < 0f || dt > .48f) {
            reset();
            previousLeft = sampledLeft = driveLeft;
            previousRight = sampledRight = driveRight;
            lastTime = time;
            return;
        }
        if (dt == 0f) return;
        lastTime = time;
        remainder += dt;
        while (remainder + .000001f >= STEP) {
            remainder -= STEP;
            float fraction = Math.max(0f, Math.min(1f, 1f - remainder / dt));
            float nextLeft = previousLeft + (driveLeft - previousLeft) * fraction;
            float nextRight = previousRight + (driveRight - previousRight) * fraction;
            leftHistory[cursor] = nextLeft - sampledLeft;
            rightHistory[cursor] = nextRight - sampledRight;
            sampledLeft = nextLeft;
            sampledRight = nextRight;
            if (++cursor == response.length) cursor = 0;
        }
        remainder = Math.max(0f, remainder);
        previousLeft = driveLeft;
        previousRight = driveRight;

        float phase = remainder / STEP, followLeft = 0f, followRight = 0f;
        int index = cursor;
        for (int age = 0; age < response.length - 1; age++) {
            if (--index < 0) index = response.length - 1;
            float weight = response[age] + (response[age + 1] - response[age]) * phase;
            followLeft += leftHistory[index] * weight;
            followRight += rightHistory[index] * weight;
        }
        left = lift(followLeft - OPPOSING_FOLD * followRight);
        right = lift(followRight - OPPOSING_FOLD * followLeft);
    }

    private static float arm(float[] pose, int at) {
        return .59f * pose[at + 1] + .34f * (1f - pose[at])
                + .22f * pose[at + 3] + .13f * (1f - pose[at + 2]);
    }

    private static float lift(float value) {
        return LIFT_METRES * Math.max(-1f, Math.min(1f, value));
    }
}
