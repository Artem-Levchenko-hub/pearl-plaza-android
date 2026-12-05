package ru.pearl.walk;

import java.util.Arrays;

/** Retargets player contact poses onto the resident mesh's twelve rigid parts. */
final class NpcTravelPose {
    private static final float HIP = .875f, KNEE = .485f, ANKLE = .112f;
    private static final float SHOULDER = 1.395f, ELBOW = 1.112f, PALM = .850f, PALM_DEPTH = .018f;
    private static final float HIP_SIDE = .089f, SHOULDER_SIDE = .196f;
    private static final float PLAYER_HIP = .90f;

    final float[] parts = new float[NpcRagdoll.TRANSFORM_FLOATS];
    private final float[] land = new float[32];
    private final Basis world = new Basis(), hips = new Basis(), chest = new Basis();
    private final Basis segment = new Basis(), forearm = new Basis();
    private final Point origin = new Point(), pelvis = new Point(), shoulder = new Point();
    private final Point root = new Point(), joint = new Point(), contact = new Point();
    private final Point direction = new Point(), pole = new Point(), work = new Point();
    private final Point rightPalm = new Point(), leftPalm = new Point();
    private float height, width;

    void vehicle(RideSystem.Vehicle vehicle, float[] rig, float height, float width) {
        this.height = height;
        this.width = width;
        world.identity();
        origin.set(0f, 0f, 0f);
        boolean car = vehicle.kind == RideSystem.Kind.CAR;
        if (car) {
            // Match the opaque chassis in ride.vert, including its raised roll pivot.
            float pivot = .42f;
            origin.y = -pivot;
            origin.rotateZ(vehicle.lean).rotateX(vehicle.pitch).y += pivot;
            origin.rotateZ(vehicle.crossfall).rotateX(vehicle.grade);
            world.rotateZ(vehicle.lean).rotateX(vehicle.pitch).rotateZ(vehicle.crossfall).rotateX(vehicle.grade);
        }
        orientWorld(vehicle.x, vehicle.y, vehicle.z, vehicle.heading);
        pelvis.set(rig[8], PLAYER_HIP + rig[9], rig[10]);
        hips.euler(0f, car ? 0f : rig[11], car ? 0f : rig[28]);
        float tuck = vehicle.kind == RideSystem.Kind.MOTORCYCLE ? -.055f : 0f;
        float turn = car ? vehicle.steer : 0f;
        chest.euler(car ? .02f : rig[12] + tuck, car ? .09f * turn : rig[13], car ? 0f : rig[14]);
        upperBody(car ? 0f : rig[29], car ? .33f * turn : rig[19], car ? -.025f * turn : rig[23], 0f);
        for (int side = 1; side >= -1; side -= 2) {
            int at = side == 1 ? 0 : 4;
            leg(side, rig, at, car ? 0f : rig[26], car ? 0f : rig[27]);
            if (car) steeringGrip(vehicle, side);
            else contact.set(rig[16 + at], rig[17 + at], rig[18 + at]);
            armToContact(side);
        }
    }

    void water(WaterSystem water, Runner runner, SwimPose animation, float dt, float[] standing,
               float height, float width) {
        this.height = height;
        this.width = width;
        Arrays.fill(land, 0f);
        land[9] = (HIP - standing[5]) * height - PLAYER_HIP;
        land[12] = angle(standing, 6);
        for (int side = 1; side >= -1; side -= 2) {
            int at = side == 1 ? 0 : 4;
            int leg = side == 1 ? 12 : 8, arm = side == 1 ? 20 : 16;
            land[at] = side * HIP_SIDE * width;
            land[at + 1] = (HIP - standing[5] - (HIP - KNEE) * standing[leg]
                    - (KNEE - ANKLE) * standing[leg + 2]) * height;
            land[at + 2] = -((HIP - KNEE) * standing[leg + 1] + (KNEE - ANKLE) * standing[leg + 3]) * width;
            land[16 + at] = angle(standing, arm);
            land[17 + at] = angle(standing, arm + 2) - land[16 + at];
        }
        animation.update(water, runner, dt, land);
        float[] rig = animation.uniforms;
        float pitch = animation.pitch();
        world.identity().rotateX(pitch);
        origin.set(0f, -PLAYER_HIP, 0f).rotateX(pitch).y += PLAYER_HIP + animation.lift()
                + .047f * water.swimWeight();
        orientWorld(runner.x, runner.y, runner.z, runner.heading);
        pelvis.set(rig[8], PLAYER_HIP + rig[9], rig[10]);
        hips.euler(0f, rig[11], rig[28]);
        chest.euler(rig[12], rig[13], rig[14]);
        upperBody(rig[29], rig[19], rig[23], rig[30]);
        for (int side = 1; side >= -1; side -= 2) {
            int at = side == 1 ? 0 : 4;
            leg(side, rig, at, 0f, 0f);
            freeArm(side, rig[16 + at], rig[17 + at], rig[18 + at], rig[30]);
        }
    }

    /** Uses both solved palms, with the blade beyond the lower right hand. */
    void paddle() {
        segment.x.set(rightPalm).subtract(leftPalm).unit();
        if (Math.abs(segment.x.z) < .98f) segment.y.set(0f, 0f, 1f);
        else segment.y.set(0f, 1f, 0f);
        segment.y.addScaled(segment.x, -segment.y.dot(segment.x));
        segment.y.unit();
        segment.z.cross(segment.x, segment.y);
        root.set(rightPalm).addScaled(leftPalm, 1f).scale(.5f);
        write(0, segment, root, 0f, 0f, 0f, 1f, 1f);
    }

    private void orientWorld(float x, float y, float z, float heading) {
        world.rotateY(heading);
        origin.rotateY(heading).add(x, y, z);
    }

    private void upperBody(float headPitch, float headYaw, float headRoll, float lift) {
        root.set(pelvis);
        root.y += lift;
        write(0, chest, root, 0f, HIP, 0f);
        locate(root, 0f, 1.52f, -.014f, chest, lift);
        segment.euler(headPitch, headYaw, headRoll).apply(chest);
        write(11, segment, root, 0f, 1.52f, -.014f);
    }

    private void leg(int side, float[] rig, int at, float shoeRoll, float shoeGrade) {
        int part = side < 0 ? 1 : 4;
        float x = side * HIP_SIDE;
        locate(root, x, HIP, 0f, hips, 0f);
        contact.set(rig[at], rig[at + 1], rig[at + 2]);
        pole.set(.10f * side, 0f, -1f).apply(hips);
        bend(root, contact, (HIP - KNEE) * height, (KNEE - ANKLE) * height);
        segment.bone(root, joint, hips.x, (HIP - KNEE) * height);
        write(part, segment, root, x, HIP, 0f);
        segment.bone(joint, contact, hips.x, (KNEE - ANKLE) * height);
        write(part + 1, segment, joint, x, KNEE, 0f);
        segment.euler(rig[at + 3], rig[24 + at / 4], shoeRoll).rotateX(shoeGrade);
        write(part + 2, segment, contact, x, ANKLE, 0f);
    }

    private void steeringGrip(RideSystem.Vehicle vehicle, int side) {
        // Clock positions on the authored wheel. Its rim is tilted 0.487 radians.
        float angle = (side > 0 ? .45f : (float) Math.PI - .45f) - vehicle.steer * 3.4f;
        float height = sin(angle);
        contact.set(-.37f + .18f * cos(angle), 1.018f + vehicle.model.seatHeight + .157f * height,
                -.54f - .083f * height);
    }

    private void armToContact(int side) {
        int part = side < 0 ? 7 : 9;
        float x = side * SHOULDER_SIDE;
        locate(shoulder, x, SHOULDER, 0f, chest, 0f);
        pole.set(side * .43f, -.91f, .28f).apply(hips);
        float upper = (SHOULDER - ELBOW) * height;
        float lower = (float) Math.hypot((ELBOW - PALM) * height, PALM_DEPTH * width);
        bend(shoulder, contact, upper, lower);
        segment.bone(shoulder, joint, chest.x, upper);
        write(part, segment, shoulder, x, SHOULDER, 0f);
        segment.bone(joint, contact, chest.x, lower).localPitch(PALM_DEPTH * width / lower,
                (ELBOW - PALM) * height / lower);
        write(part + 1, segment, joint, x, ELBOW, 0f);
    }

    private void freeArm(int side, float upper, float elbow, float spread, float lift) {
        int part = side < 0 ? 7 : 9;
        float x = side * SHOULDER_SIDE;
        locate(shoulder, x, SHOULDER, 0f, chest, lift);
        segment.euler(upper, 0f, spread).apply(chest);
        write(part, segment, shoulder, x, SHOULDER, 0f);
        joint.set(0f, (ELBOW - SHOULDER) * height, 0f).apply(segment).addScaled(shoulder, 1f);
        forearm.euler(upper + elbow, 0f, spread).apply(chest);
        write(part + 1, forearm, joint, x, ELBOW, 0f);
        Point palm = side == 1 ? rightPalm : leftPalm;
        palm.set(0f, (PALM - ELBOW) * height, PALM_DEPTH * width).apply(forearm).addScaled(joint, 1f);
    }

    private void bend(Point start, Point end, float upper, float lower) {
        direction.set(end).subtract(start);
        float distance = direction.length();
        if (distance < .001f) direction.set(0f, -1f, 0f);
        else direction.scale(1f / distance);
        float reach = Math.max(Math.abs(upper - lower) + .002f, Math.min(distance, upper + lower - .001f));
        float along = (upper * upper - lower * lower + reach * reach) / (2f * reach);
        pole.addScaled(direction, -pole.dot(direction));
        if (pole.length() < .001f) {
            pole.set(1f, 0f, 0f);
            pole.addScaled(direction, -pole.dot(direction));
        }
        joint.set(start).addScaled(direction, along).addScaled(pole.unit(),
                (float) Math.sqrt(Math.max(0f, upper * upper - along * along)));
    }

    private void locate(Point out, float x, float y, float z, Basis basis, float lift) {
        out.set(x * width, (y - HIP) * height, z * width).apply(basis).addScaled(pelvis, 1f);
        out.y += lift;
    }

    private void write(int part, Basis basis, Point pivot, float x, float y, float z) {
        write(part, basis, pivot, x, y, z, width, height);
    }

    private void write(int part, Basis basis, Point pivot, float x, float y, float z, float width, float height) {
        int at = part * 12;
        work.set(basis.x).apply(world).scale(width);
        parts[at] = work.x; parts[at + 4] = work.y; parts[at + 8] = work.z;
        work.set(basis.y).apply(world).scale(height);
        parts[at + 1] = work.x; parts[at + 5] = work.y; parts[at + 9] = work.z;
        work.set(basis.z).apply(world).scale(width);
        parts[at + 2] = work.x; parts[at + 6] = work.y; parts[at + 10] = work.z;
        work.set(pivot).apply(world).addScaled(origin, 1f);
        parts[at + 3] = work.x - (parts[at] * x + parts[at + 1] * y + parts[at + 2] * z);
        parts[at + 7] = work.y - (parts[at + 4] * x + parts[at + 5] * y + parts[at + 6] * z);
        parts[at + 11] = work.z - (parts[at + 8] * x + parts[at + 9] * y + parts[at + 10] * z);
    }

    private static float angle(float[] pose, int at) { return (float) Math.atan2(pose[at + 1], pose[at]); }
    private static float cos(float angle) { return (float) Math.cos(angle); }
    private static float sin(float angle) { return (float) Math.sin(angle); }

    private static final class Basis {
        final Point x = new Point(), y = new Point(), z = new Point();
        Basis identity() { x.set(1f, 0f, 0f); y.set(0f, 1f, 0f); z.set(0f, 0f, 1f); return this; }
        Basis euler(float pitch, float yaw, float roll) { return identity().rotateX(pitch).rotateY(yaw).rotateZ(roll); }
        Basis apply(Basis outer) { x.apply(outer); y.apply(outer); z.apply(outer); return this; }
        Basis rotateX(float a) { x.rotateX(a); y.rotateX(a); z.rotateX(a); return this; }
        Basis rotateY(float a) { x.rotateY(a); y.rotateY(a); z.rotateY(a); return this; }
        Basis rotateZ(float a) { x.rotateZ(a); y.rotateZ(a); z.rotateZ(a); return this; }

        Basis bone(Point start, Point end, Point right, float restLength) {
            y.set(start).subtract(end);
            float length = y.length();
            y.unit();
            x.set(right).addScaled(y, -right.dot(y));
            if (x.length() < .001f) {
                x.set(0f, 0f, 1f);
                x.addScaled(y, -x.dot(y));
            }
            x.unit();
            z.cross(x, y);
            // The existing hero reaches a little farther than some resident styles.
            // Keep grip contacts exact at that limit with a small extension along the bone.
            y.scale(length / restLength);
            return this;
        }

        void localPitch(float sin, float cos) {
            float a = y.x, b = y.y, c = y.z;
            y.set(cos * a + sin * z.x, cos * b + sin * z.y, cos * c + sin * z.z);
            z.set(cos * z.x - sin * a, cos * z.y - sin * b, cos * z.z - sin * c);
        }
    }

    private static final class Point {
        float x, y, z;
        Point set(float x, float y, float z) { this.x = x; this.y = y; this.z = z; return this; }
        Point set(Point v) { return set(v.x, v.y, v.z); }
        Point add(float x, float y, float z) { return set(this.x + x, this.y + y, this.z + z); }
        Point addScaled(Point v, float weight) { return add(v.x * weight, v.y * weight, v.z * weight); }
        Point subtract(Point v) { return addScaled(v, -1f); }
        Point scale(float scale) { return set(x * scale, y * scale, z * scale); }
        float dot(Point v) { return x * v.x + y * v.y + z * v.z; }
        float length() { return (float) Math.sqrt(dot(this)); }
        Point unit() { float n = length(); return n < .0001f ? set(0f, 1f, 0f) : scale(1f / n); }
        void cross(Point a, Point b) { set(a.y * b.z - a.z * b.y, a.z * b.x - a.x * b.z, a.x * b.y - a.y * b.x); }
        Point apply(Basis b) {
            return set(b.x.x * x + b.y.x * y + b.z.x * z,
                    b.x.y * x + b.y.y * y + b.z.y * z, b.x.z * x + b.y.z * y + b.z.z * z);
        }
        Point rotateX(float angle) { float s = sin(angle), c = cos(angle); return set(x, c * y - s * z, s * y + c * z); }
        Point rotateY(float angle) { float s = sin(angle), c = cos(angle); return set(c * x - s * z, y, s * x + c * z); }
        Point rotateZ(float angle) { float s = sin(angle), c = cos(angle); return set(c * x - s * y, s * x + c * y, z); }
    }
}
