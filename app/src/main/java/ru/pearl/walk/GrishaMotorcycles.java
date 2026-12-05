package ru.pearl.walk;

import java.util.ArrayList;

/** Ambient motorcycle traffic and parking on the mapped asphalt behind Cherokova 22. */
final class GrishaMotorcycles {
    static final float FRONT_AXLE = -.73f, REAR_AXLE = .71f;
    static final float FRONT_RADIUS = .340f, REAR_RADIUS = .328f;
    static final float HALF_LENGTH = 1.085f, HALF_WIDTH = .43f;
    static final float LOT_ENGINE_X = -593.65f, LOT_ENGINE_Z = 285.5f;
    private static final float ENTRY_X = -558.25f, ENTRY_Z = 267.87f;
    private static final float HALF_PI = (float) (Math.PI * .5);
    private static final double TAU = Math.PI * 2.0;
    private static final int ROAD_RIDERS = 8, LOT_RIDERS = 4;
    static final int TRAFFIC_COUNT = ROAD_RIDERS + LOT_RIDERS;
    // Reserved IDs persist each bike's parking position and the occupied seat.
    private static final int PARKING_FIRST_ID = 0x400000;
    private static final int[] PAINT = {
            0xa42928, 0x244c64, 0x363839, 0xb08e45, 0xc4bbae, 0x364f43, 0x733b30, 0x434a59,
            0xbf5130, 0x555754, 0x274e50, 0x8e2526, 0x626b77, 0xb39c6e, 0x412e2d, 0x4c6973
    };

    // Service roads 530405539, 530405551 and 530405535 join the one-way
    // Captain Grishchenko Street (299961270) on the south side.
    private static final Circuit BLOCK = new Circuit(9.0f, 2.25f, new float[][] {
            {-584.36f,233.88f}, {-580.10f,233.80f}, {-531.01f,232.92f}, {-486.56f,232.11f},
            {-479.46f,232.29f}, {-479.60f,274.23f}, {-479.62f,287.94f}, {-479.54f,294.62f},
            {-479.43f,309.54f}, {-479.62f,333.98f}, {-479.68f,359.26f},
            {-532.01f,359.16f}, {-539.34f,359.13f}, {-583.94f,359.03f}, {-584.22f,275.09f}
    });
    // The rear parking aisles (530405536) form a separate one-way circuit.
    private static final Circuit LOT = new Circuit(5.35f, 1.95f, new float[][] {
            {-596.78f,292.22f}, {-596.35f,334.70f}, {-616.18f,334.54f}, {-616.02f,292.37f}
    });

    private final World world;
    final Bike[] traffic;
    private final RoadPose nextPose = new RoadPose();
    private RideSystem rides;
    private NpcSystem npcs;
    private double seconds;

    GrishaMotorcycles(World world) {
        this.world = world;
        traffic = new Bike[TRAFFIC_COUNT];
        addTraffic(0, ROAD_RIDERS, BLOCK, .22f);
        addTraffic(ROAD_RIDERS, LOT_RIDERS, LOT, .32f);
        advance(0f);
    }

    static World.VehicleSpawn[] parking(World world) {
        ArrayList<World.VehicleSpawn> rows = new ArrayList<>(46);
        // Surface car park 530405537. Gaps in the rows give access on foot,
        // with the stock cars in the middle bays and the aisles clear.
        parkRow(world, rows, -593.65f, 279.85f, 0, 8, -HALF_PI);
        parkRow(world, rows, -593.68f, 294.08f, 8, 10, -HALF_PI);
        parkRow(world, rows, -593.92f, 312.00f, 18, 12, -HALF_PI);
        parkRow(world, rows, -619.40f, 304.50f, 30, 8, HALF_PI);
        parkRow(world, rows, -619.48f, 318.25f, 38, 8, HALF_PI);
        return rows.toArray(new World.VehicleSpawn[0]);
    }

    private static void parkRow(World world, ArrayList<World.VehicleSpawn> rows, float rowX, float firstZ,
                                int firstSeed, int count, float heading) {
        for (int i = 0; i < count; i++) {
            int seed = firstSeed + i;
            float x = rowX + .041f * ((seed * 13) % 5 - 2);
            float z = firstZ + 1.42f * i + .029f * ((seed * 7) % 5 - 2);
            if (!World.inside(world.boundary, x, z)) continue;
            float yaw = heading + .19f + .035f * ((seed * 3) % 5 - 2);
            String model = variant(seed) == 0 ? "motorcycle" : "sport_motorcycle";
            rows.add(new World.VehicleSpawn(PARKING_FIRST_ID + seed, model, paint(seed), x, z, yaw));
        }
    }

    private static int variant(int seed) { return seed % 5 < 3 ? 0 : 1; }

    private static int paint(int seed) { return PAINT[(seed * 11 + seed / 5) % PAINT.length]; }

    private void addTraffic(int first, int count, Circuit circuit, float phase) {
        for (int i = 0; i < count; i++)
            traffic[first + i] = new Bike(first + i + 17, circuit, circuit.duration * (i + phase) / count);
    }

    void advance(float elapsed) {
        if (elapsed > 0f && Float.isFinite(elapsed)) seconds += elapsed;
        for (Bike bike : traffic) {
            bike.circuit.place(seconds + bike.phase, bike);
            bike.y = world.floor(bike.x, bike.z);
        }
    }

    void connectTraffic(RideSystem rides, NpcSystem npcs) {
        this.rides = rides;
        this.npcs = npcs;
        for (int i = 0; i < traffic.length; i++) {
            Bike bike = traffic[i];
            bike.vehicle = rides.createTrafficMotorcycle(i, bike);
            bike.rider = npcs.createTrafficRider(i, bike.jacket >= .5f ? 1 : 0);
        }
    }

    void advance(float elapsed, float dt, Runner denis) {
        if (rides == null) {
            advance(elapsed);
            return;
        }
        if (elapsed > 0f && Float.isFinite(elapsed)) seconds += elapsed;
        for (Bike bike : traffic) {
            RideSystem.Vehicle vehicle = bike.vehicle;
            boolean recovering = vehicle.placed && !bike.mounted();
            if (recovering && (bike.rider.reactingToImpact() || vehicle.drifting()
                    || !distant(denis, vehicle.x, vehicle.z) || !distant(denis, bike.rider.x, bike.rider.z))) continue;
            double phase = seconds + bike.phase;
            if (!vehicle.placed || recovering || elapsed > .25f && distant(denis, vehicle.x, vehicle.z)) {
                bike.circuit.place(phase, nextPose);
                if ((!recovering || distant(denis, nextPose.x, nextPose.z))
                        && rides.placeTrafficMotorcycle(vehicle, nextPose, denis)) {
                    bike.routeTime = phase;
                    npcs.mountTrafficRider(bike.rider, vehicle);
                    bike.rev = nextPose.rev;
                    bike.sync();
                    continue;
                }
                if (!vehicle.placed || recovering) continue;
            }
            if (!(dt > 0f) || !(elapsed > 0f)) continue;
            // Following physical substeps allows a slow bike to wait for traffic at a blocked pose.
            int steps = Math.max(1, (int)Math.ceil(dt * 60f));
            float routeStep = Math.min(dt, elapsed) / steps;
            for (int step = 0; step < steps; step++) {
                bike.circuit.place(bike.routeTime + routeStep, nextPose);
                if (!rides.moveTrafficMotorcycle(vehicle, nextPose, routeStep, denis)) break;
                bike.routeTime += routeStep;
                bike.rev = nextPose.rev;
            }
            if (bike.mounted()) {
                npcs.mountTrafficRider(bike.rider, vehicle);
                bike.sync();
            }
        }
    }

    private static boolean distant(Runner denis, float x, float z) {
        if (denis == null) return false;
        float dx = denis.x - x, dz = denis.z - z;
        return dx * dx + dz * dz > 30f * 30f;
    }

    /** Gain, left/right pan, and engine effort, independent of camera culling. */
    void sampleAudio(float x, float z, float heading, float[] out) {
        float offsetX = LOT_ENGINE_X - x, offsetZ = LOT_ENGINE_Z - z;
        float rightX = (float) Math.cos(heading), rightZ = (float) Math.sin(heading);
        float lotDistance = length(offsetX, offsetZ);
        float entryDistance = length(ENTRY_X - x, ENTRY_Z - z);
        float lotGain = .85f * falloff(lotDistance, 15f, 112f);
        float entryGain = .75f * falloff(entryDistance, 12f, 54f);
        float bed = Math.max(lotGain, entryGain);
        float gain = bed, sum = bed;
        float pan = bed * (offsetX * rightX + offsetZ * rightZ) / Math.max(12f, lotDistance);
        float rev = bed * .28f;
        for (Bike bike : traffic) {
            if (!bike.mounted()) continue;
            float dx = bike.x - x, dz = bike.z - z;
            if (Math.abs(dx) >= 40f || Math.abs(dz) >= 40f) continue;
            float distance = length(dx, dz);
            float moving = falloff(distance, 3f, 40f) * (.63f + .32f * bike.rev);
            gain = Math.max(gain, moving);
            sum += moving;
            pan += moving * (dx * rightX + dz * rightZ) / Math.max(7f, distance);
            rev += moving * bike.rev;
        }
        out[0] = Math.min(1f, gain + (1f - gain) * .38f * (sum - gain));
        out[1] = sum > 0f ? .81f * pan / sum : 0f;
        out[2] = sum > 0f ? rev / sum : 0f;
    }

    private static float falloff(float distance, float inner, float outer) {
        float t = Math.max(0f, Math.min(1f, (distance - inner) / (outer - inner)));
        return 1f - t * t * (3f - 2f * t);
    }

    private static float length(float x, float z) {
        return (float) Math.sqrt(x * x + z * z);
    }

    private static float mix(float a, float b, float fraction) {
        return a + (b - a) * fraction;
    }

    static class RoadPose {
        float x, z, heading, spin, rearSpin, lean, steer, rev, speed;
    }

    static final class Bike extends RoadPose {
        final int variant, paint;
        final float jacket;
        private final Circuit circuit;
        private final double phase;
        private double routeTime;
        RideSystem.Vehicle vehicle;
        NpcSystem.Actor rider;
        float y;

        private Bike(int seed, Circuit circuit, double phase) {
            this.circuit = circuit;
            this.phase = phase;
            variant = variant(seed);
            paint = paint(seed);
            jacket = ((seed * 7) % 11) / 10f;
        }

        boolean mounted() { return vehicle == null || vehicle.placed && rider.onBicycle; }

        private void sync() {
            x = vehicle.x;
            y = vehicle.y;
            z = vehicle.z;
            heading = vehicle.heading;
            spin = vehicle.spin;
            rearSpin = vehicle.rearSpin;
            lean = vehicle.lean;
            steer = vehicle.steer;
        }
    }

    /** Rounded road corners with a speed profile constrained by braking and corner grip. */
    static final class Circuit {
        private static final int TURN_STEPS = 10;
        private static final float ACCEL = 2.40f, BRAKE = 3.05f, LATERAL_ACCEL = 3.60f;
        private final Node[] nodes;
        private final float speedLimit, distance;
        final double duration;

        Circuit(float speedLimit, float trim, float[][] waypoints) {
            this.speedLimit = speedLimit;
            ArrayList<Node> path = new ArrayList<>();
            float[][] enter = new float[waypoints.length][2], exit = new float[waypoints.length][2];
            for (int i = 0; i < waypoints.length; i++) {
                float[] start = waypoints[(i + waypoints.length - 1) % waypoints.length], middle = waypoints[i];
                float[] end = waypoints[(i + 1) % waypoints.length];
                float incoming = length(middle[0] - start[0], middle[1] - start[1]);
                float outgoing = length(end[0] - middle[0], end[1] - middle[1]);
                float cut = Math.min(trim, .36f * Math.min(incoming, outgoing));
                for (int j = 0; j < 2; j++) {
                    enter[i][j] = mix(middle[j], start[j], cut / incoming);
                    exit[i][j] = mix(middle[j], end[j], cut / outgoing);
                }
            }
            for (int i = 0; i < waypoints.length; i++) {
                float[] a = enter[i], b = waypoints[i], c = exit[i], d = enter[(i + 1) % waypoints.length];
                float ux = b[0] - a[0], uz = b[1] - a[1], vx = c[0] - b[0], vz = c[1] - b[1];
                for (int k = 0; k <= TURN_STEPS; k++) {
                    float t = (float) k / TURN_STEPS;
                    float dx = mix(ux, vx, t), dz = mix(uz, vz, t);
                    float tangent = length(dx, dz);
                    float curvature = (ux * vz - uz * vx) / (2f * tangent * tangent * tangent);
                    path.add(new Node(mix(mix(a[0], b[0], t), mix(b[0], c[0], t), t),
                            mix(mix(a[1], b[1], t), mix(b[1], c[1], t), t),
                            dx / tangent, dz / tangent, curvature, speedLimit));
                }
                float dx = d[0] - c[0], dz = d[1] - c[1];
                float straight = length(dx, dz);
                int divisions = (int) Math.ceil(straight / 1.4f);
                for (int k = 1; k < divisions; k++) {
                    float t = (float) k / divisions;
                    path.add(new Node(mix(c[0], d[0], t), mix(c[1], d[1], t),
                            dx / straight, dz / straight, 0f, speedLimit));
                }
            }
            nodes = path.toArray(new Node[0]);
            profileSpeed();
            float metres = 0f;
            double time = 0.0;
            for (int i = 0; i < nodes.length; i++) {
                Node here = nodes[i], next = nodes[(i + 1) % nodes.length];
                float span = here.distanceTo(next);
                here.metres = metres;
                here.time = time;
                here.secondsToNext = 2f * span / (here.speed + next.speed);
                metres += span;
                time += here.secondsToNext;
            }
            distance = metres;
            duration = time;
        }

        private void profileSpeed() {
            for (int pass = 0; pass < 2; pass++) {
                for (int i = 0; i < nodes.length; i++) {
                    Node ahead = nodes[i], behind = nodes[(i + nodes.length - 1) % nodes.length];
                    ahead.capSpeed(behind, ACCEL);
                }
                for (int i = nodes.length - 1; i >= 0; i--) {
                    Node behind = nodes[i], ahead = nodes[(i + 1) % nodes.length];
                    behind.capSpeed(ahead, BRAKE);
                }
            }
        }

        double phaseAt(float x, float z, float heading) {
            float directionX = (float) Math.sin(heading), directionZ = -(float) Math.cos(heading);
            float best = .09f * .09f;
            double phase = Double.NaN;
            for (int i = 0; i < nodes.length; i++) {
                Node a = nodes[i], b = nodes[(i + 1) % nodes.length];
                if (a.dx * directionX + a.dz * directionZ < .84f) continue;
                float dx = b.x - a.x, dz = b.z - a.z;
                float span2 = dx * dx + dz * dz;
                float t = Math.max(0f, Math.min(1f, ((x - a.x) * dx + (z - a.z) * dz) / span2));
                float missX = x - (a.x + t * dx), missZ = z - (a.z + t * dz);
                float miss2 = missX * missX + missZ * missZ;
                if (miss2 >= best) continue;
                best = miss2;
                float speed = (float) Math.sqrt(mix(a.speed * a.speed, b.speed * b.speed, t));
                phase = a.time + 2f * t * (float) Math.sqrt(span2) / (a.speed + speed);
            }
            return phase;
        }

        void place(double seconds, RoadPose bike) {
            double laps = Math.floor(seconds / duration), time = seconds - laps * duration;
            int low = 0, high = nodes.length;
            while (high - low > 1) {
                int mid = (low + high) / 2;
                if (nodes[mid].time <= time) low = mid;
                else high = mid;
            }
            Node a = nodes[low], b = nodes[(low + 1) % nodes.length];
            float dt = (float) (time - a.time);
            float acceleration = (b.speed - a.speed) / a.secondsToNext;
            float speed = a.speed + acceleration * dt;
            bike.speed = speed;
            float metres = dt * (a.speed + speed) * .5f;
            float fraction = metres / a.distanceTo(b);
            bike.x = mix(a.x, b.x, fraction);
            bike.z = mix(a.z, b.z, fraction);
            bike.heading = (float) Math.atan2(mix(a.dx, b.dx, fraction), -mix(a.dz, b.dz, fraction));
            float curve = mix(a.curvature, b.curvature, fraction);
            bike.lean = -(float) Math.atan(speed * speed * curve / 9.81f);
            bike.steer = Math.max(-.44f, Math.min(.44f, 1.15f * curve));
            double travelled = laps * distance + a.metres + metres;
            bike.spin = (float) (-(travelled / FRONT_RADIUS) % TAU);
            bike.rearSpin = (float) (-(travelled / REAR_RADIUS) % TAU);
            bike.rev = .29f + .46f * speed / speedLimit + .24f * Math.max(0f, acceleration) / ACCEL;
        }
    }

    private static final class Node {
        final float x, z, dx, dz, curvature;
        float speed, metres, secondsToNext;
        double time;

        Node(float x, float z, float dx, float dz, float curvature, float speedLimit) {
            this.x = x;
            this.z = z;
            this.dx = dx;
            this.dz = dz;
            this.curvature = curvature;
            speed = Math.min(speedLimit, (float) Math.sqrt(Circuit.LATERAL_ACCEL / Math.abs(curvature)));
        }

        float distanceTo(Node other) {
            return length(x - other.x, z - other.z);
        }

        void capSpeed(Node other, float rate) {
            float bound = (float) Math.sqrt(other.speed * other.speed + 2f * rate * distanceTo(other));
            speed = Math.min(speed, bound);
        }
    }
}
