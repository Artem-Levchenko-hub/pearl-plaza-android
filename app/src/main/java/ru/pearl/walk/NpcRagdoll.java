package ru.pearl.walk;

/** Fixed-step articulated pose for humanoids after a strong impact. */
final class NpcRagdoll {
    static final int TRANSFORM_FLOATS = 12 * 12;
    private static final float STEP = 1f / 90f;
    private static final int PELVIS = 0, CHEST = 1, HEAD = 2;
    private static final int LEFT_HIP = 3, RIGHT_HIP = 4, LEFT_KNEE = 5, LEFT_ANKLE = 6;
    private static final int RIGHT_KNEE = 7, RIGHT_ANKLE = 8, LEFT_SHOULDER = 9, LEFT_ELBOW = 10;
    private static final int LEFT_HAND = 11, RIGHT_SHOULDER = 12, RIGHT_ELBOW = 13, RIGHT_HAND = 14;
    private static final int LEFT_TOE = 15, RIGHT_TOE = 16;
    // Rest-space points match the pivots and proportions of the game meshes.
    private static final float[][] REST = {
            {0, .875f, 0}, {0, 1.395f, 0}, {0, 1.647f, -.014f},
            {-.089f, .875f, 0}, {.089f, .875f, 0}, {-.089f, .485f, 0}, {-.089f, .112f, 0},
            {.089f, .485f, 0}, {.089f, .112f, 0},
            {-.196f, 1.395f, 0}, {-.196f, 1.112f, 0}, {-.196f, .849f, -.006f},
            {.196f, 1.395f, 0}, {.196f, 1.112f, 0}, {.196f, .849f, -.006f},
            {-.089f, .066f, -.124f}, {.089f, .066f, -.124f}
    };
    // Bent knees, peg-level feet and hands at the bar at the moment of ejection.
    private static final float[][] MOTORCYCLE_SEAT = {
            {0, .926f, .28f}, {0, 1.36f, .035f}, {0, 1.57f, -.09f},
            {-.124f, .926f, .28f}, {.124f, .926f, .28f}, {-.215f, .65f, -.12f}, {-.230f, .46f, .23f},
            {.215f, .65f, -.12f}, {.230f, .46f, .23f},
            {-.187f, 1.36f, .035f}, {-.281f, 1.12f, -.12f}, {-.325f, 1.01f, -.40f},
            {.187f, 1.36f, .035f}, {.281f, 1.12f, -.12f}, {.325f, 1.01f, -.40f},
            {-.230f, .42f, .11f}, {.230f, .42f, .11f}
    };
    private static final float[] RADIUS = {.155f,.151f,.126f,.087f,.087f,.064f,.099f,.064f,.099f,
            .071f,.052f,.052f,.071f,.052f,.052f,.060f,.060f};
    private static final float[] INVERSE_MASS = {.24f,.21f,.65f,.48f,.48f,.72f,1.08f,.72f,1.08f,
            .58f,1.04f,1.45f,.58f,1.04f,1.45f,1.24f,1.24f};
    private static final int[][] LINKS = {
            {PELVIS,CHEST},{CHEST,HEAD},{PELVIS,LEFT_HIP},{PELVIS,RIGHT_HIP},{LEFT_HIP,RIGHT_HIP},
            {CHEST,LEFT_SHOULDER},{CHEST,RIGHT_SHOULDER},{LEFT_SHOULDER,RIGHT_SHOULDER},
            {LEFT_HIP,LEFT_SHOULDER},{RIGHT_HIP,RIGHT_SHOULDER},{LEFT_HIP,RIGHT_SHOULDER},{RIGHT_HIP,LEFT_SHOULDER},
            {CHEST,LEFT_HIP},{CHEST,RIGHT_HIP},{PELVIS,LEFT_SHOULDER},{PELVIS,RIGHT_SHOULDER},
            {LEFT_HIP,LEFT_KNEE},{LEFT_KNEE,LEFT_ANKLE},{LEFT_ANKLE,LEFT_TOE},
            {RIGHT_HIP,RIGHT_KNEE},{RIGHT_KNEE,RIGHT_ANKLE},{RIGHT_ANKLE,RIGHT_TOE},
            {LEFT_SHOULDER,LEFT_ELBOW},{LEFT_ELBOW,LEFT_HAND},
            {RIGHT_SHOULDER,RIGHT_ELBOW},{RIGHT_ELBOW,RIGHT_HAND}
    };
    private static final float[] LENGTHS = new float[LINKS.length];
    static {
        for (int i = 0; i < LINKS.length; i++) {
            float[] a = REST[LINKS[i][0]], b = REST[LINKS[i][1]];
            LENGTHS[i] = length(a[0] - b[0], a[1] - b[1], a[2] - b[2]);
        }
    }

    private static final class Point {
        float x, y, z, previousX, previousY, previousZ;
        float travelX, travelZ;
    }

    private final Point[] points = new Point[REST.length];
    private final float[] transforms = new float[TRANSFORM_FLOATS];
    private final float[] sideAxes = new float[12 * 3];
    private final World.Footprint carFootprint = new World.Footprint();
    private final World.Contact carContact = new World.Contact();
    private float age, duration, remainder, rightX, rightZ;
    private float minimumFloor;
    private RideSystem.Vehicle releasedBike;

    NpcRagdoll() {
        for (int i = 0; i < points.length; i++) points[i] = new Point();
    }

    boolean active() { return age < duration; }
    boolean fromMotorcycle() { return releasedBike != null; }
    void stop() { duration = 0f; }
    float x() { return points[PELVIS].x; }
    float y() { return points[PELVIS].y; }
    float z() { return points[PELVIS].z; }

    void translate(float dx, float dy, float dz) {
        for (Point point : points) {
            point.x += dx; point.y += dy; point.z += dz;
            point.previousX += dx; point.previousY += dy; point.previousZ += dz;
        }
        minimumFloor += dy;
        refreshTransforms();
    }

    void deepenCarContact(RideSystem.Vehicle car, World.Footprint footprint, float dx, float dz,
                          World.Contact deepest) {
        for (int i = 0; i < points.length; i++) {
            Point p = points[i];
            float radius = RADIUS[i];
            if (car.coversHeight(p.y, radius) && footprint.circleContact(p.x + dx, p.z + dz, radius, carContact)
                    && carContact.depth > deepest.depth) {
                deepest.depth = carContact.depth;
                deepest.nx = carContact.nx;
                deepest.nz = carContact.nz;
            }
        }
    }

    boolean canTranslate(NpcSystem.Environment environment, float dx, float dz) {
        for (int i = 0; i < points.length; i++) {
            Point p = points[i];
            if (!environment.bodyClear(p.x + dx, p.y, p.z + dz, RADIUS[i])) return false;
        }
        return true;
    }

    float weight() {
        if (!active()) return 0f;
        float start = releasedBike == null ? smooth(age / .085f) : 1f;
        return start * (1f - smooth((age - duration + .68f) / .68f));
    }

    float tilt() {
        return 1f - Math.min(1f, Math.abs(points[CHEST].y - points[PELVIS].y) / .52f);
    }

    void launch(float x, float y, float z, float heading, float phase, float stride,
                float vx, float vy, float vz, float nx, float nz, float strength, float turn, boolean keepLevel) {
        launch(x,y,z,heading,phase,stride,vx,vy,vz,nx,nz,strength,turn,keepLevel,null);
    }

    void launchRider(RideSystem.Vehicle bike, float vx, float vy, float vz, float nx, float nz, float strength, float turn) {
        launch(bike.x,bike.y,bike.z,bike.heading,0f,0f,vx,vy,vz,nx,nz,strength,turn,true,bike);
    }

    private void launch(float x, float y, float z, float heading, float phase, float stride,
                        float vx, float vy, float vz, float nx, float nz, float strength, float turn, boolean keepLevel,
                        RideSystem.Vehicle bike) {
        age = remainder = 0f;
        releasedBike = bike;
        duration = 1.93f + .26f * strength;
        float c = (float) Math.cos(heading), s = (float) Math.sin(heading);
        rightX = c;
        rightZ = s;
        minimumFloor = keepLevel ? y - .18f : Float.NEGATIVE_INFINITY;
        for (int i = 0; i < sideAxes.length; i += 3) {
            sideAxes[i] = c;
            sideAxes[i + 1] = 0f;
            sideAxes[i + 2] = s;
        }
        float gait = .105f * stride * (float) Math.cos(phase * 2 * Math.PI);
        float pitch = 2.05f + 2.9f * strength;
        float bank = bike == null ? 0f : MotorcycleRig.roll(bike);
        float grade = bike == null ? 0f : bike.grade + bike.pitch;
        float rollCos = (float)Math.cos(bank), rollSin = (float)Math.sin(bank);
        float gradeCos = (float)Math.cos(grade), gradeSin = (float)Math.sin(grade);
        float[][] pose = bike == null ? REST : MOTORCYCLE_SEAT;
        for (int i = 0; i < points.length; i++) {
            float[] rest = pose[i];
            Point p = points[i];
            float localX = rest[0] * rollCos - rest[1] * rollSin;
            float up = rest[0] * rollSin + rest[1] * rollCos;
            float localY = up * gradeCos - rest[2] * gradeSin;
            float localZ = up * gradeSin + rest[2] * gradeCos + strideOffset(i, gait);
            float rx = c * localX - s * localZ, rz = s * localX + c * localZ;
            float relativeY = rest[1] - pose[PELVIS][1];
            boolean leftHand = i == LEFT_ELBOW || i == LEFT_HAND;
            boolean rightHand = i == RIGHT_ELBOW || i == RIGHT_HAND;
            // Apply angular velocity about the pelvis and different inertia to the arms.
            float sweep = leftHand ? -.72f * strength : rightHand ? .92f * strength : 0f;
            float angular = pitch * relativeY;
            float vertical = vy - pitch * (rx * nx + rz * nz) + (leftHand ? .40f : rightHand ? 1.20f : 0f) * strength;
            p.x = x + rx;
            p.y = y + localY;
            p.z = z + rz;
            p.previousX = p.x - STEP * (vx + nx * angular - rz * turn + c * sweep);
            p.previousY = p.y - STEP * vertical;
            p.previousZ = p.z - STEP * (vz + nz * angular + rx * turn + s * sweep);
        }
        refreshTransforms();
    }

    void advance(float dt, NpcSystem.Environment environment) {
        advance(dt, environment, null);
    }

    void advance(float dt, NpcSystem.Environment environment, RideSystem.Vehicle car) {
        age += dt;
        remainder += dt;
        if (car != null) car.placeChassis(carFootprint, car.x, car.z, car.heading);
        while (remainder >= STEP) {
            integrate(environment, car);
            remainder -= STEP;
        }
    }

    private void integrate(NpcSystem.Environment environment, RideSystem.Vehicle car) {
        for (Point p : points) {
            float x = p.x, y = p.y, z = p.z;
            p.travelX = (x - p.previousX) * .991f;
            p.travelZ = (z - p.previousZ) * .991f;
            p.x += p.travelX;
            p.y += (y - p.previousY) * .991f - 9.81f * STEP * STEP;
            p.z += p.travelZ;
            p.previousX = x;
            p.previousY = y;
            p.previousZ = z;
        }
        for (int pass = 0; pass < 6; pass++) {
            for (int i = 0; i < LINKS.length; i++) distance(LINKS[i][0], LINKS[i][1], LENGTHS[i], LENGTHS[i]);
            distance(LEFT_HIP, LEFT_ANKLE, .26f, .760f);
            distance(RIGHT_HIP, RIGHT_ANKLE, .26f, .760f);
            distance(LEFT_SHOULDER, LEFT_HAND, .16f, .543f);
            distance(RIGHT_SHOULDER, RIGHT_HAND, .16f, .543f);
            if (pass == 1 || pass == 3 || pass == 5) {
                for (int i = 0; i < points.length; i++) constrainSurface(environment, car, points[i], RADIUS[i], pass == 5);
            }
        }
        refreshTransforms();
    }

    private void distance(int a, int b, float minimum, float maximum) {
        Point p = points[a], q = points[b];
        float dx = q.x - p.x, dy = q.y - p.y, dz = q.z - p.z;
        float distance = length(dx, dy, dz);
        if (distance <= .0001f || distance >= minimum && distance <= maximum) return;
        float correction = (distance - (distance < minimum ? minimum : maximum))
                / (distance * (INVERSE_MASS[a] + INVERSE_MASS[b]));
        float pull = correction * INVERSE_MASS[a], push = correction * INVERSE_MASS[b];
        p.x += dx * pull; p.y += dy * pull; p.z += dz * pull;
        q.x -= dx * push; q.y -= dy * push; q.z -= dz * push;
    }

    private void constrainSurface(NpcSystem.Environment environment, RideSystem.Vehicle car, Point p, float radius, boolean finish) {
        float floor = environment.bodyFloor(p.x, p.z, p.previousY + radius + .055f, radius);
        boolean grounded = p.y - radius <= floor + .002f;
        float down = Math.max(0f, p.previousY - p.y);
        if (grounded) p.y = Math.max(p.y, floor + radius);
        float wallX = 0f, wallZ = 0f;
        boolean covered = false;
        if (!clear(environment, car, p.x, p.y, p.z, radius)) {
            if (clear(environment, car, p.x, p.y, p.previousZ, radius)) {
                wallZ = p.z - p.previousZ;
                p.z = p.previousZ;
            } else if (clear(environment, car, p.previousX, p.y, p.z, radius)) {
                wallX = p.x - p.previousX;
                p.x = p.previousX;
            } else {
                wallX = p.x - p.previousX;
                wallZ = p.z - p.previousZ;
                p.x = p.previousX;
                p.z = p.previousZ;
                if (!clear(environment, car, p.x, p.y, p.z, radius)) p.y = p.previousY;
            covered = !environment.bodyClear(p.x, p.y, p.z, radius, bikeToClear());
            }
        }
        if (!finish) return;
        if (grounded) {
            p.previousY = p.y - .16f * down;
            p.previousX += .22f * (p.x - p.previousX);
            p.previousZ += .22f * (p.z - p.previousZ);
        }
        if (covered) {
            // A moving car can cover a joint's previous location. Wait for a free
            // position without deleting the remaining impulse in a single step.
            p.previousX = p.x - p.travelX * .965f;
            p.previousZ = p.z - p.travelZ * .965f;
        } else {
            p.previousX += .16f * wallX;
            p.previousZ += .16f * wallZ;
        }
    }

    private boolean clear(NpcSystem.Environment env, RideSystem.Vehicle car, float x, float y, float z, float radius) {
        return (minimumFloor == Float.NEGATIVE_INFINITY ||
                env.bodyFloor(x, z, minimumFloor + .38f, 0f) >= minimumFloor)
                && env.bodyClear(x, y, z, radius, bikeToClear())
                && (car == null || !car.coversHeight(y, radius) || !carFootprint.circleContact(x, z, radius, carContact));
    }

    private RideSystem.Vehicle bikeToClear() {
        return age < .25f ? releasedBike : null;
    }

    void writeTransforms(float[] out) {
        System.arraycopy(transforms, 0, out, 0, transforms.length);
    }

    private void refreshTransforms() {
        float[] out = transforms;
        Point left = points[LEFT_SHOULDER], right = points[RIGHT_SHOULDER];
        float sideX = right.x - left.x, sideY = right.y - left.y, sideZ = right.z - left.z;
        if (length(sideX, sideY, sideZ) < .01f) { sideX = rightX; sideY = 0f; sideZ = rightZ; }
        write(out, 0, PELVIS, CHEST, 1, sideX, sideY, sideZ);
        write(out, 1, LEFT_HIP, LEFT_KNEE, -1, sideX, sideY, sideZ);
        write(out, 2, LEFT_KNEE, LEFT_ANKLE, -1, sideX, sideY, sideZ);
        write(out, 3, LEFT_ANKLE, LEFT_TOE, 0, sideX, sideY, sideZ);
        write(out, 4, RIGHT_HIP, RIGHT_KNEE, -1, sideX, sideY, sideZ);
        write(out, 5, RIGHT_KNEE, RIGHT_ANKLE, -1, sideX, sideY, sideZ);
        write(out, 6, RIGHT_ANKLE, RIGHT_TOE, 0, sideX, sideY, sideZ);
        write(out, 7, LEFT_SHOULDER, LEFT_ELBOW, -1, sideX, sideY, sideZ);
        write(out, 8, LEFT_ELBOW, LEFT_HAND, -1, sideX, sideY, sideZ);
        write(out, 9, RIGHT_SHOULDER, RIGHT_ELBOW, -1, sideX, sideY, sideZ);
        write(out, 10, RIGHT_ELBOW, RIGHT_HAND, -1, sideX, sideY, sideZ);
        write(out, 11, HEAD, CHEST, -1, sideX, sideY, sideZ);
    }

    private void write(float[] out, int part, int root, int end, int sign, float sx, float sy, float sz) {
        Point p = points[root], q = points[end];
        float dx = q.x - p.x, dy = q.y - p.y, dz = q.z - p.z;
        float distance = length(dx, dy, dz);
        float scale = distance < .001f ? 0f : (sign > 0 ? 1 : -1) / distance;
        float ax = dx * scale, ay = scale == 0f ? 1f : dy * scale, az = dz * scale;
        int sideIndex = part * 3;
        if (part != 0) {
            // Transport the last side axis in the bone's new plane. This keeps the
            // twist continuous even when the limb points across the shoulders.
            sx = sideAxes[sideIndex]; sy = sideAxes[sideIndex + 1]; sz = sideAxes[sideIndex + 2];
        }
        float projection = sx * ax + sy * ay + sz * az;
        float xx = sx - projection * ax, xy = sy - projection * ay, xz = sz - projection * az;
        float sideLength = length(xx, xy, xz);
        if (sideLength < .01f) {
            xx = Math.abs(ax) < .85f ? 1f : 0f;
            xy = Math.abs(ax) < .85f ? 0f : 1f;
            projection = xx * ax + xy * ay;
            xx -= projection * ax; xy -= projection * ay; xz = -projection * az;
            sideLength = length(xx, xy, xz);
        }
        xx /= sideLength; xy /= sideLength; xz /= sideLength;
        sideAxes[sideIndex] = xx;
        sideAxes[sideIndex + 1] = xy;
        sideAxes[sideIndex + 2] = xz;
        float bx = xy * az - xz * ay, by = xz * ax - xx * az, bz = xx * ay - xy * ax;
        if (sign == 0) {
            // In the foot frame, axis A is the axis along the toe, adjusted for its rest pitch.
            float fx = ax, fy = ay, fz = az;
            ax = -.938f * bx + .348f * fx; ay = -.938f * by + .348f * fy; az = -.938f * bz + .348f * fz;
            bx = .938f * fx + .348f * bx; by = .938f * fy + .348f * by; bz = .938f * fz + .348f * bz;
        }
        float[] rest = REST[root];
        int i = part * 12;
        out[i] = xx; out[i+1] = ax; out[i+2] = bx; out[i+3] = p.x - xx*rest[0] - ax*rest[1] - bx*rest[2];
        out[i+4] = xy; out[i+5] = ay; out[i+6] = by; out[i+7] = p.y - xy*rest[0] - ay*rest[1] - by*rest[2];
        out[i+8] = xz; out[i+9] = az; out[i+10] = bz; out[i+11] = p.z - xz*rest[0] - az*rest[1] - bz*rest[2];
    }

    float maximumStretch() {
        float excess = 0f;
        for (int i = 0; i < LINKS.length; i++) {
            Point p = points[LINKS[i][0]], q = points[LINKS[i][1]];
            excess = Math.max(excess, Math.abs(length(p.x-q.x, p.y-q.y, p.z-q.z) - LENGTHS[i]));
        }
        return excess;
    }

    private static float strideOffset(int i, float gait) {
        if (i == LEFT_KNEE || i == RIGHT_ELBOW) return .45f * gait;
        if (i == RIGHT_KNEE || i == LEFT_ELBOW) return -.45f * gait;
        if (i == LEFT_ANKLE || i == LEFT_TOE || i == RIGHT_HAND) return gait;
        if (i == RIGHT_ANKLE || i == RIGHT_TOE || i == LEFT_HAND) return -gait;
        return 0f;
    }

    private static float length(float x, float y, float z) { return (float) Math.sqrt(x*x + y*y + z*z); }
    private static float smooth(float v) {
        v = Math.max(0f, Math.min(1f, v));
        return v * v * (3f - 2f * v);
    }
}
