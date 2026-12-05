package ru.pearl.walk;

/** Native rider contact targets in the motorcycle meshes' metre coordinates. */
final class MotorcycleRig {
    static final float BEARING_Y = .89f, BEARING_Z = -.495f, RAKE = .40f;
    static final float PEG_AXIS_Y = .391f, PEG_Z = .23f;
    private static final float PEG_X = .231f, PEG_SURFACE_Y = .412f;
    private static final float BALL_FROM_ANKLE = .065f, SHOE_HALF_WIDTH = .044f;
    private static final float SOLE = FootPlacement.sole(0f), LEG_REACH = .790f;

    static float gripX(boolean sport) { return sport ? .302f : .328f; }
    static float gripY(boolean sport) { return sport ? .925f : 1.010f; }
    static float gripZ(boolean sport) { return sport ? -.525f : -.402f; }

    static float roll(RideSystem.Vehicle bike) {
        return bike.lean + bike.crossfall + .101f * supportWeight(bike.groundSpeed());
    }

    static void pose(RideSystem.Vehicle bike, World world, float[] out) {
        boolean sport = bike.model == RideSystem.Model.SPORT_MOTORCYCLE;
        float speed = bike.groundSpeed();
        float support = supportWeight(speed);
        float roll = roll(bike), pitch = bike.grade + bike.pitch;
        float bankSin = sin(roll), bankCos = cos(roll), pitchSin = sin(pitch), pitchCos = cos(pitch);
        BikeRig.bodyPoint(out, 8, -.023f * support, .926f - .033f * support,
                (sport ? .275f : .279f) - .012f * support, roll, pitch);
        out[9] -= .90f;
        // The hero's chest rotates pitch, yaw, then roll. Resolve those angles
        // from the chassis transform so the shoulders follow the same bank and grade.
        float bodyYaw = (float) Math.asin(pitchSin * bankSin);
        float bodyRoll = (float) Math.atan2(pitchCos * bankSin, bankCos);
        float tuck = (sport ? -.76f : -.55f) - .13f * Math.min(1f, speed / bike.kind.topSpeed) + .025f * support;
        out[11] = out[13] = bodyYaw;
        out[12] = tuck + (float) Math.atan2(pitchSin * bankCos, pitchCos);
        out[14] = out[28] = bodyRoll;
        out[19] = bike.steer * .33f;
        out[23] = -.56f * bodyRoll;
        out[26] = roll;
        out[27] = pitch;
        out[29] = -.65f * out[12];

        float steerSin = sin(bike.steer), steerCos = cos(bike.steer);
        float rakeSin = sin(RAKE), rakeCos = cos(RAKE);
        float gripY = gripY(sport) + .030f - BEARING_Y;
        float gripZ = gripZ(sport) + .021f - BEARING_Z;
        float up = gripY * rakeCos + gripZ * rakeSin;
        float forward = -gripY * rakeSin + gripZ * rakeCos;
        for (int i = 0; i < 2; i++) {
            float side = i == 0 ? 1f : -1f, grip = side * gripX(sport);
            float handX = grip * steerCos - forward * steerSin;
            float handZ = grip * steerSin + forward * steerCos;
            BikeRig.bodyPoint(out, 16 + i * 4, handX, BEARING_Y + up * rakeCos - handZ * rakeSin,
                    BEARING_Z + up * rakeSin + handZ * rakeCos, roll, pitch);

            int foot = i * 4;
            float shoePitch = sport ? -.13f : -.065f;
            float shoeSin = sin(shoePitch), shoeCos = cos(shoePitch);
            float y = PEG_SURFACE_Y + SOLE * shoeCos - BALL_FROM_ANKLE * shoeSin;
            float z = PEG_Z + SOLE * shoeSin + BALL_FROM_ANKLE * shoeCos;
            BikeRig.bodyPoint(out, foot, side * PEG_X, y, z, roll, pitch);
            out[foot + 3] = shoePitch;
        }
        if (support > 0f) plantLeftFoot(bike, world, out, support, roll, pitch);
    }

    private static void plantLeftFoot(RideSystem.Vehicle bike, World world, float[] out,
                                      float blend, float roll, float pitch) {
        float x = -.374f, z = .253f;
        float c = cos(bike.heading), s = sin(bike.heading);
        float floor = FootPlacement.groundWorld(world, bike.x + c * x - s * z,
                bike.z + s * x + c * z, bike.heading, bike.y) - bike.y;
        // Counter-pitch keeps the planted shoe level. Account for the small
        // height difference across its sole as the rider holds the bank.
        float sinPitch = sin(pitch), cosPitch = cos(pitch), cosRoll = cos(roll);
        float across = cosPitch * sin(roll);
        float vertical = cosPitch * cosRoll * cosPitch + sinPitch * sinPitch;
        float along = cosPitch * sinPitch * (cosRoll - 1f);
        float sole = SHOE_HALF_WIDTH * Math.abs(across) + SOLE * vertical
                + Math.max(.168f * along, -.054f * along);
        out[4] += (x - out[4]) * blend;
        out[5] += (floor + sole - out[5]) * blend;
        out[6] += (z - out[6]) * blend;
        out[7] += (-pitch - out[7]) * blend;

        // At a step or sloped shoulder, keep the stock leg bones within reach.
        float hipX = -.098f * cos(out[11]);
        float dx = out[4] - (out[8] + hipX * cos(out[28]));
        float dz = out[6] - (out[10] - .098f * sin(out[11]));
        float hip = .90f + out[9] + hipX * sin(out[28]);
        float reach = (float) Math.sqrt(Math.max(0f, LEG_REACH * LEG_REACH - dx * dx - dz * dz));
        float shortage = Math.max(0f, hip - out[5] - reach);
        float settle = Math.min(shortage, .032f * blend);
        out[9] -= settle;
        out[5] += shortage - settle;
    }

    private static float supportWeight(float speed) {
        float t = Math.max(0f, Math.min(1f, (1.23f - speed) / 1.08f));
        return t * t * (3f - 2f * t);
    }

    private static float cos(float angle) { return (float) Math.cos(angle); }
    private static float sin(float angle) { return (float) Math.sin(angle); }
}
