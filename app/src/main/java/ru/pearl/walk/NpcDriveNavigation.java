package ru.pearl.walk;

import android.content.Context;

import java.io.BufferedInputStream;
import java.io.DataInputStream;
import java.io.IOException;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.PriorityQueue;

/** Plans driveable routes over the district's mapped street network. */
final class NpcDriveNavigation {
    private static final String ASSET = "resident-roads.bin";
    private static final float PI = (float) Math.PI, TAU = 2f * PI;
    private static final float CELL = 20f, ROAD_MARGIN = .95f;
    private static final float PARKING_LINK = 29f, STOP_RANGE = 66f;
    private static final float SAMPLE = .33f;
    private static final int POSE_FIELDS = 4;
    private static final int MAX_SEARCH = 1900, MAX_STOPS = 42;
    private static final float[] STOP_FRACTIONS = {.27f, .52f, .76f};
    private static final float[] PULLOUT_LENGTHS = {2.3f, 4.3f, 6.4f};
    private static final int[] PULLOUT_TURNS = {0, -1, 1};

    private static final class Node {
        final float x, z;
        final List<Lane> exits = new ArrayList<>(3);

        Node(float x, float z) { this.x = x; this.z = z; }
    }

    private static final class Road {
        final Node a, b;
        final float width, length;

        Road(Node a, Node b, float width) {
            this.a = a;
            this.b = b;
            this.width = width;
            length = distance(a.x, a.z, b.x, b.z);
        }

        boolean near(float x, float z, float margin) {
            float bx = b.x - a.x, bz = b.z - a.z;
            float t = Math.max(0f, Math.min(1f, ((x - a.x) * bx + (z - a.z) * bz) / (length * length)));
            float dx = x - a.x - t * bx, dz = z - a.z - t * bz;
            float reach = width * .5f + margin;
            return dx * dx + dz * dz <= reach * reach;
        }
    }

    private static final class Pose {
        final float x, z, heading;

        Pose(float x, float z, float heading) { this.x = x; this.z = z; this.heading = heading; }

        float distanceTo(Pose other) { return distance(x, z, other.x, other.z); }
    }

    private static final class Lane {
        final int index;
        final Road road;
        final Node from, to;
        final boolean roadside;
        final Pose center;

        Lane(int index, Road road, Node from, Node to, boolean roadside) {
            this.index = index;
            this.road = road;
            this.from = from;
            this.to = to;
            this.roadside = roadside;
            float heading = bearing(to.x - from.x, to.z - from.z);
            float right = Math.min(1.45f, Math.max(0f, (road.width - 4.3f) * .36f));
            center = at(.5f, right, heading);
        }

        Pose at(float t, float right, float heading) {
            return new Pose(from.x + (to.x - from.x) * t + right * cos(heading),
                    from.z + (to.z - from.z) * t + right * sin(heading), heading);
        }
    }

    private static final class Stop {
        final Lane lane;
        final Pose pose;
        final float walk;

        Stop(Lane lane, Pose pose, float walk) {
            this.lane = lane;
            this.pose = pose;
            this.walk = walk;
        }
    }

    /** Two constant-radius arcs joined by a tangent at the vehicle's steering pivot. */
    private static final class Curve {
        final float first, straight, last, length;
        Curve(float first, float straight, float last, float radius) {
            this.first = first;
            this.straight = straight;
            this.last = last;
            length = straight + radius * (Math.abs(first) + Math.abs(last));
        }
    }

    private static final class Trace {
        final RideSystem.GroundSample ground = new RideSystem.GroundSample();
        float[] points = new float[128];
        int size;
        float length;

        Trace(RideSystem.GroundSample start) { ground.copyFrom(start); }

        void add(Pose pose, boolean reverse) {
            if (size + POSE_FIELDS > points.length) points = Arrays.copyOf(points, points.length * 2);
            points[size++] = pose.x;
            points[size++] = pose.z;
            points[size++] = pose.heading;
            points[size++] = reverse ? -1f : 1f;
        }
    }

    private static final class Visit {
        final Visit previous;
        final Lane lane;
        final Trace trace;
        final float cost;

        Visit(Visit previous, Lane lane, Trace trace) {
            this.previous = previous;
            this.lane = lane;
            this.trace = trace;
            cost = trace.length + (previous == null ? 0f : previous.cost);
        }
    }

    private static final class Candidate {
        final Visit previous;
        final Lane lane;
        final Stop stop;
        final float priority;

        Candidate(Visit previous, Lane lane, Stop stop, float priority) {
            this.previous = previous;
            this.lane = lane;
            this.stop = stop;
            this.priority = priority;
        }
    }

    private final World world;
    private final WaterSystem water;
    private final List<Lane> lanes = new ArrayList<>();
    private final Map<Long, List<Road>> roads = new HashMap<>();

    NpcDriveNavigation(World world, Context context) throws Exception {
        this(world, new WaterSystem(world, world.waterData), context);
    }

    NpcDriveNavigation(World world, WaterSystem water, Context context) throws IOException {
        this.world = world;
        this.water = water;
        try (DataInputStream in = new DataInputStream(new BufferedInputStream(context.getAssets().open(ASSET)))) {
            if (in.readInt() != 0x4e445231) throw new IOException("Invalid NDR1 road graph");
            int count = in.readUnsignedShort(), edges = in.readUnsignedShort();
            if (count < 2 || count > 8000 || edges < 1 || edges > 12000) throw new IOException("Invalid road graph size");
            Node[] nodes = new Node[count];
            for (int i = 0; i < count; i++) {
                float x = in.readFloat(), z = in.readFloat();
                if (!Float.isFinite(x) || !Float.isFinite(z) || Math.abs(x) > 4000f || Math.abs(z) > 4000f)
                    throw new IOException("Invalid road coordinate");
                nodes[i] = new Node(x, z);
            }
            for (int i = 0; i < edges; i++) {
                int a = in.readUnsignedShort(), b = in.readUnsignedShort(), width = in.readUnsignedShort();
                int flags = in.readUnsignedByte();
                if (a >= count || b >= count || a == b || width < 270 || width > 4000 || (flags & 3) == 0 || flags > 7)
                    throw new IOException("Invalid road link");
                Road road = new Road(nodes[a], nodes[b], width * .01f);
                if (road.length < .01f || road.length > 25f) throw new IOException("Invalid road link length " + road.length);
                addRoad(road);
                if ((flags & 1) != 0) addLane(road, road.a, road.b, (flags & 4) != 0);
                if ((flags & 2) != 0) addLane(road, road.b, road.a, (flags & 4) != 0);
            }
            if (in.read() != -1) throw new IOException("Trailing road graph data");
        }
    }

    private void addLane(Road road, Node from, Node to, boolean roadside) {
        Lane lane = new Lane(lanes.size(), road, from, to, roadside);
        lanes.add(lane);
        from.exits.add(lane);
    }

    private void addRoad(Road road) {
        float reach = road.width * .5f + ROAD_MARGIN;
        for (int x = cell(Math.min(road.a.x, road.b.x) - reach); x <= cell(Math.max(road.a.x, road.b.x) + reach); x++) {
            for (int z = cell(Math.min(road.a.z, road.b.z) - reach); z <= cell(Math.max(road.a.z, road.b.z) + reach); z++) {
                long key = cellKey(x, z);
                List<Road> bucket = roads.get(key);
                if (bucket == null) {
                    bucket = new ArrayList<>();
                    roads.put(key, bucket);
                }
                bucket.add(road);
            }
        }
    }

    private static int cell(float value) { return (int) Math.floor(value / CELL); }

    private static long cellKey(int x, int z) { return ((long) x << 32) | (z & 0xffffffffL); }

    private boolean mappedRoad(float x, float z) {
        List<Road> bucket = roads.get(cellKey(cell(x), cell(z)));
        if (bucket != null) for (Road road : bucket) if (road.near(x, z, ROAD_MARGIN)) return true;
        return false;
    }

    /** Returns centre x,z waypoints from the current parking pose to a roadside stop. */
    float[] route(RideSystem rides, RideSystem.Vehicle car, float destX, float destY, float destZ) {
        Route planned = passengerRoute(rides, car, destX, destY, destZ);
        return planned == null ? null : planned.centres;
    }

    Route passengerRoute(RideSystem rides, RideSystem.Vehicle car, float destX, float destY, float destZ) {
        if (!available(car) || car.kind != RideSystem.Kind.CAR
                || !Float.isFinite(destX) || !Float.isFinite(destY) || !Float.isFinite(destZ)) return null;
        if (!World.inside(world.boundary, destX, destZ)) return null;
        Search search = new Search(rides, car, new Pose(destX, destZ, 0f), destY, false);
        float[] poses = search.run();
        return poses == null ? null : new Route(car, search.source, poses);
    }

    float[] cruise(RideSystem rides, RideSystem.Vehicle vehicle, int seed) {
        if (!available(vehicle)) return null;
        float offset = ((seed % 5 + 5) % 5) * .25f - .5f;
        float direction = vehicle.heading + offset;
        Pose aim = new Pose(vehicle.x + 48f * sin(direction), vehicle.z - 48f * cos(direction), direction);
        float[] poses = new Search(rides, vehicle, aim, vehicle.y, true).run();
        return poses == null ? null : centres(poses);
    }

    /** Steering and braking refer to the rear axle, the same pivot used by RideSystem. */
    static final class Route {
        private static final float LATERAL_ACCELERATION = 7.2f, BRAKING = 7.1f;
        final float[] centres, axle, metres, speedSquared;
        final float startX, startZ;
        private final float[] poses;

        private Route(RideSystem.Vehicle car, Pose start, float[] poses) {
            this.poses = poses;
            centres = centres(poses);
            int count = poses.length / POSE_FIELDS;
            axle = new float[count * 2];
            metres = new float[count];
            speedSquared = new float[count];
            float pivot = car.model.rearAxle;
            startX = start.x - pivot * sin(start.heading);
            startZ = start.z + pivot * cos(start.heading);
            float x = startX, z = startZ, heading = start.heading;
            for (int i = 0; i < count; i++) {
                float bearing = heading(i);
                float px = centres[i * 2] - pivot * sin(bearing), pz = centres[i * 2 + 1] + pivot * cos(bearing);
                axle[i * 2] = px;
                axle[i * 2 + 1] = pz;
                float length = Math.max(.001f, distance(x, z, px, pz));
                metres[i] = (i == 0 ? 0f : metres[i - 1]) + length;
                float bend = Math.abs(wrap(bearing - heading));
                float cap = gear(i) > 0 ? RideSystem.RESIDENT_CAR_TOP_SPEED : 1.85f;
                speedSquared[i] = Math.min(cap * cap, LATERAL_ACCELERATION * length / Math.max(.0001f, bend));
                if (i > 0 && gear(i - 1) != gear(i)) speedSquared[i - 1] = .16f;
                x = px;
                z = pz;
                heading = bearing;
            }
            speedSquared[count - 1] = .16f;
            for (int i = count - 2; i >= 0; i--) {
                float braking = speedSquared[i + 1] + 2f * BRAKING * (metres[i + 1] - metres[i]);
                speedSquared[i] = Math.min(speedSquared[i], braking);
            }
        }

        int count() { return metres.length; }

        float heading(int index) { return poses[index * POSE_FIELDS + 2]; }

        int gear(int index) { return poses[index * POSE_FIELDS + 3] > 0f ? 1 : -1; }

        private Pose pose(int index, float across) {
            float h = heading(index);
            return new Pose(centres[index * 2] + across * cos(h), centres[index * 2 + 1] + across * sin(h), h);
        }
    }

    /**
     * Try passing in either direction around occupied road space, then rejoin the verified route.
     * The connector checks the whole vehicle while pulling out, alongside traffic and returning.
     */
    Route bypass(RideSystem rides, RideSystem.Vehicle car, Route route, int obstruction) {
        int beside = obstruction;
        while (beside + 1 < route.count() && route.metres[beside] - route.metres[obstruction] < 3.4f) beside++;
        int join = beside;
        while (join + 1 < route.count() && route.metres[join] - route.metres[beside] < 8f) join++;
        if (route.gear(join) < 0 || route.metres[join] - route.metres[beside] < 4.5f) return null;
        Pose end = route.pose(join, 0f);
        Search search = new Search(rides, car, end, car.y, false);
        for (float shift : new float[]{-2.8f, 2.8f, -3.9f, 3.9f, -4.9f, 4.9f}) {
            Pose middle = route.pose(beside, shift);
            if (!mappedRoad(middle.x, middle.z)) continue;
            Trace first = search.connect(search.source, middle, car.ground, false, true, null,
                    search.source.distanceTo(middle) + 4f);
            if (first == null) continue;
            Trace last = search.connect(middle, end, first.ground, false, true, null, middle.distanceTo(end) + 5f);
            if (last == null) continue;
            int resume = (join + 1) * POSE_FIELDS;
            float[] poses = Arrays.copyOf(first.points, first.size + last.size + route.poses.length - resume);
            System.arraycopy(last.points, 0, poses, first.size, last.size);
            System.arraycopy(route.poses, resume, poses, first.size + last.size, route.poses.length - resume);
            return new Route(car, search.source, poses);
        }
        return null;
    }

    private static boolean available(RideSystem.Vehicle vehicle) {
        return vehicle != null && vehicle.placed && Float.isFinite(vehicle.x) && Float.isFinite(vehicle.y)
                && Float.isFinite(vehicle.z) && Float.isFinite(vehicle.heading);
    }

    private final class Search {
        private final RideSystem rides;
        private final RideSystem.Vehicle vehicle;
        private final Pose source, target;
        private final float targetY, radius, pivot;
        private final boolean cruising;
        private final boolean[] visited = new boolean[lanes.size()];
        private final PriorityQueue<Candidate> open = new PriorityQueue<>(64, (a, b) -> {
            int order = Float.compare(a.priority, b.priority);
            return order != 0 ? order : Integer.compare(a.lane.index, b.lane.index);
        });
        private final List<Stop> stops = new ArrayList<>();
        private final List<Pullout> pullouts = new ArrayList<>();
        private boolean triedPullouts;

        Search(RideSystem rides, RideSystem.Vehicle vehicle, Pose target, float targetY, boolean cruising) {
            this.rides = rides;
            this.vehicle = vehicle;
            this.target = target;
            this.targetY = targetY;
            this.cruising = cruising;
            source = new Pose(vehicle.x, vehicle.z, vehicle.heading);
            radius = (vehicle.model.rearAxle - vehicle.model.frontAxle) / (float) Math.tan(vehicle.kind.maxSteer * .925f);
            pivot = vehicle.kind == RideSystem.Kind.CAR ? vehicle.model.rearAxle : 0f;
        }

        float[] run() {
            collectStops();
            if (stops.isEmpty()) return null;
            for (Lane lane : lanes) {
                if (source.distanceTo(lane.center) <= PARKING_LINK && wideEnough(lane)) offer(null, lane, null);
            }
            for (Stop stop : stops) if (source.distanceTo(stop.pose) <= PARKING_LINK) offer(null, stop.lane, stop);
            for (int checks = 0; !open.isEmpty() && checks < MAX_SEARCH;) {
                Candidate next = open.remove();
                Lane lane = next.lane;
                if (next.stop == null && visited[lane.index]) continue;
                checks++;
                Pose end = next.stop == null ? lane.center : next.stop.pose;
                Trace trace = next.previous == null ? pullOut(end) : roadLink(next.previous, end, next.stop);
                if (trace == null) continue;
                Visit visit = new Visit(next.previous, lane, trace);
                if (cruising && visit.cost > 145f) continue;
                if (next.stop != null) return waypoints(visit);
                visited[lane.index] = true;
                for (Lane adjacent : lane.to.exits) {
                    if (adjacent.road != lane.road && !visited[adjacent.index] && wideEnough(adjacent)) offer(visit, adjacent, null);
                }
                for (Stop stop : stops) {
                    if (stop.lane == lane || stop.lane.from == lane.to && stop.lane.road != lane.road) offer(visit, stop.lane, stop);
                }
            }
            return null;
        }

        private boolean wideEnough(Lane lane) { return lane.road.width >= vehicle.model.width + .34f; }

        private void offer(Visit previous, Lane lane, Stop stop) {
            Pose from = previous == null ? source : previous.lane.center;
            Pose end = stop == null ? lane.center : stop.pose;
            float cost = from.distanceTo(end) + (previous == null ? 0f : previous.cost);
            float remaining = stop == null ? end.distanceTo(target) : stop.walk;
            float parkPenalty = stop == null || cruising ? 0f : 1.8f * stop.walk;
            open.add(new Candidate(previous, lane, stop, cost + remaining * 1.18f + parkPenalty));
        }

        private void collectStops() {
            float halfWidth = vehicle.model.width * .5f;
            List<Stop> nearby = new ArrayList<>();
            for (Lane lane : lanes) {
                if (!lane.roadside || lane.road.length < 4.5f || !wideEnough(lane) || lane.center.distanceTo(target) > STOP_RANGE + 16f) continue;
                float heading = lane.center.heading;
                for (float fraction : STOP_FRACTIONS) {
                    addStop(nearby, lane, lane.at(fraction, lane.road.width * .5f + halfWidth + .14f, heading));
                    // A curb stop on the pavement is viable only if another car still fits beside it.
                    if (lane.road.width - vehicle.model.width >= 2.72f) {
                        addStop(nearby, lane, lane.at(fraction, lane.road.width * .5f - halfWidth - .12f, heading));
                    }
                }
            }
            Collections.sort(nearby, (a, b) -> {
                int order = Float.compare(a.walk, b.walk);
                return order != 0 ? order : Integer.compare(a.lane.index, b.lane.index);
            });
            RideSystem.GroundSample ground = new RideSystem.GroundSample();
            float[] exit = new float[3];
            for (Stop stop : nearby) {
                if (stops.size() >= MAX_STOPS) break;
                Pose pose = stop.pose;
                float y = world.floorNear(pose.x, pose.z, 0f);
                if (world.interiorAt(pose.x, pose.z) || (!cruising && Math.abs(y - targetY) > 1.1f)
                        || !dry(pose)) continue;
                ground.sample(world, vehicle.model, pose.x, pose.z, sin(pose.heading), cos(pose.heading),
                        y + vehicle.model.step, y + vehicle.model.step);
                if (!rides.npcDriveFits(vehicle, pose.x, pose.z, pose.heading, ground, ground)) continue;
                if (!rides.npcDriverExitFits(vehicle, pose.x, pose.z, pose.heading, ground.level())) continue;
                if (!cruising && (!rides.npcPassengerExitFits(vehicle, pose.x, pose.z, pose.heading, ground.level(), exit)
                        || !walkToTarget(exit[0], exit[2], exit[1]))) continue;
                stops.add(stop);
            }
        }

        private void addStop(List<Stop> nearby, Lane lane, Pose pose) {
            if (cruising) {
                float drive = pose.distanceTo(source);
                if (drive < 20f || drive > 80f) return;
            }
            float gap = pose.distanceTo(target);
            if (gap <= STOP_RANGE) nearby.add(new Stop(lane, pose, gap));
        }

        private boolean walkableExit(float x, float z, float y) {
            return !water.blocksFenceClimb(x, z, .28f) && world.walkable(x, z, y)
                    && !world.solidAt(x, z, .30f, y + .57f) && !rides.overlapsVehicles(x, z, .30f, y);
        }

        private boolean walkToTarget(float x, float z, float y) {
            int count = Math.max(1, (int) Math.ceil(distance(x, z, target.x, target.z) / .26f));
            for (int i = 1; i <= count; i++) {
                float t = (float) i / count;
                float px = x + (target.x - x) * t, pz = z + (target.z - z) * t;
                float nextY = world.floorNear(px, pz, y);
                if (Math.abs(nextY - y) > .18f || !walkableExit(px, pz, nextY)) return false;
                y = nextY;
            }
            return Math.abs(y - targetY) <= .23f;
        }

        private boolean dry(Pose pose) {
            if (!World.inside(world.boundary, pose.x, pose.z) || water.vehicleOverWater(pose.x, pose.z)) return false;
            float c = cos(pose.heading), s = sin(pose.heading);
            float side = vehicle.model.width * .5f, end = vehicle.model.length * .5f;
            for (int i = -1; i <= 1; i += 2) for (int j = -1; j <= 1; j += 2) {
                float x = pose.x + c * side * i + s * end * j, z = pose.z + s * side * i - c * end * j;
                if (!World.inside(world.boundary, x, z) || water.vehicleOverWater(x, z)) return false;
            }
            return true;
        }

        private Trace roadLink(Visit from, Pose end, Stop stop) {
            Pose start = from.lane.center;
            return connect(start, end, from.trace.ground, false, true, stop, start.distanceTo(end) + 6.8f);
        }

        private final class Pullout {
            final Pose end;
            final Trace trace;

            Pullout(Pose end, Trace trace) { this.end = end; this.trace = trace; }
        }

        private Trace pullOut(Pose end) {
            float distance = source.distanceTo(end);
            Trace direct = connect(source, end, vehicle.ground, false, false, null, distance + 10f);
            if (direct != null) return direct;
            direct = connect(source, end, vehicle.ground, true, false, null, distance + 7f);
            if (direct != null) return direct;
            if (!triedPullouts) {
                triedPullouts = true;
                for (int gear = -1; gear <= 1; gear += 2) {
                    for (float metres : PULLOUT_LENGTHS) {
                        for (int turn : PULLOUT_TURNS) {
                            Trace trace = new Trace(vehicle.ground);
                            Pose pose = sweep(source, turn * metres / radius, metres, gear < 0, false, null, trace);
                            if (pose != null) pullouts.add(new Pullout(pose, trace));
                        }
                    }
                }
            }
            for (Pullout pullout : pullouts) {
                Trace next = connect(pullout.end, end, pullout.trace.ground, false, false, null,
                        pullout.end.distanceTo(end) + 8f);
                if (next == null) continue;
                Trace joined = new Trace(next.ground);
                joined.points = Arrays.copyOf(pullout.trace.points, pullout.trace.size + next.size);
                System.arraycopy(next.points, 0, joined.points, pullout.trace.size, next.size);
                joined.size = joined.points.length;
                joined.length = pullout.trace.length + next.length;
                return joined;
            }
            return null;
        }

        private Trace connect(Pose from, Pose to, RideSystem.GroundSample ground, boolean reverse,
                              boolean roadOnly, Stop stop, float maximum) {
            if (from.distanceTo(to) < .04f && Math.abs(wrap(from.heading - to.heading)) < .06f) return new Trace(ground);
            List<Curve> choices = new ArrayList<>(4);
            for (int first = -1; first <= 1; first += 2) for (int last = -1; last <= 1; last += 2) {
                Curve curve = curve(from, to, first, last, reverse);
                if (curve != null && curve.length <= maximum) choices.add(curve);
            }
            Collections.sort(choices, (a, b) -> Float.compare(a.length, b.length));
            for (Curve curve : choices) {
                Trace trace = new Trace(ground);
                Pose pose = sweep(from, curve.first, Math.abs(curve.first) * radius, reverse, roadOnly, stop, trace);
                if (pose != null) pose = sweep(pose, 0f, curve.straight, reverse, roadOnly, stop, trace);
                if (pose != null) pose = sweep(pose, curve.last, Math.abs(curve.last) * radius, reverse, roadOnly, stop, trace);
                if (pose != null && pose.distanceTo(to) < .045f) return trace;
            }
            return null;
        }

        private Curve curve(Pose from, Pose to, int first, int last, boolean reverse) {
            float start = from.heading + (reverse ? PI : 0f), finish = to.heading + (reverse ? PI : 0f);
            float dx = to.x - from.x - pivot * (sin(to.heading) - sin(from.heading))
                    + radius * (last * cos(finish) - first * cos(start));
            float dz = to.z - from.z + pivot * (cos(to.heading) - cos(from.heading))
                    + radius * (last * sin(finish) - first * sin(start));
            float across = radius * (last - first);
            float tangent2 = dx * dx + dz * dz - across * across;
            if (tangent2 < 0f) return null;
            float line = (float) Math.sqrt(tangent2);
            float angle = bearing(dx, dz) - (float) Math.atan2(across, line);
            return new Curve(first * positive(first * (angle - start)), line,
                    last * positive(last * (finish - angle)), radius);
        }

        private Pose sweep(Pose from, float turn, float metres, boolean reverse, boolean roadOnly, Stop stop, Trace trace) {
            if (metres < .003f) return from;
            int samples = Math.max(1, (int) Math.ceil(metres / SAMPLE));
            float direction = from.heading + (reverse ? PI : 0f);
            float rx = from.x - pivot * sin(from.heading), rz = from.z + pivot * cos(from.heading);
            Pose pose = from;
            for (int i = 1; i <= samples; i++) {
                float t = (float) i / samples;
                float heading = from.heading + turn * t;
                float x, z;
                if (turn == 0f) {
                    x = rx + metres * t * sin(direction);
                    z = rz - metres * t * cos(direction);
                } else {
                    float bend = direction + turn * t, signedRadius = Math.copySign(radius, turn);
                    x = rx + signedRadius * (cos(direction) - cos(bend));
                    z = rz + signedRadius * (sin(direction) - sin(bend));
                }
                pose = new Pose(x + pivot * sin(heading), z - pivot * cos(heading), heading);
                if (roadOnly && !mappedRoad(pose.x, pose.z) && (stop == null || pose.distanceTo(stop.pose) > 5f)) return null;
                if (!dry(pose) || !rides.npcDriveFits(vehicle, pose.x, pose.z, heading, trace.ground, trace.ground)) return null;
                if (i % 3 == 0 || i == samples) trace.add(pose, reverse);
            }
            trace.length += metres;
            return pose;
        }
    }

    private static float[] waypoints(Visit last) {
        List<Trace> pieces = new ArrayList<>();
        int size = 0;
        for (Visit visit = last; visit != null; visit = visit.previous) {
            pieces.add(visit.trace);
            size += visit.trace.size;
        }
        if (size == 0) return null;
        Collections.reverse(pieces);
        float[] points = new float[size];
        int offset = 0;
        for (Trace piece : pieces) {
            System.arraycopy(piece.points, 0, points, offset, piece.size);
            offset += piece.size;
        }
        return points;
    }

    private static float[] centres(float[] poses) {
        float[] points = new float[poses.length / 2];
        for (int i = 0, j = 0; i < poses.length; i += POSE_FIELDS, j += 2) {
            points[j] = poses[i];
            points[j + 1] = poses[i + 1];
        }
        return points;
    }

    private static float positive(float angle) {
        float value = angle % TAU;
        if (Math.abs(value) < .0002f || Math.abs(value) > TAU - .0002f) return 0f;
        return value < 0f ? value + TAU : value;
    }

    private static float wrap(float angle) { return (float) Math.atan2(sin(angle), cos(angle)); }

    private static float bearing(float x, float z) { return (float) Math.atan2(x, -z); }

    private static float distance(float x, float z, float tx, float tz) { return (float) Math.hypot(tx - x, tz - z); }

    private static float sin(float angle) { return (float) Math.sin(angle); }

    private static float cos(float angle) { return (float) Math.cos(angle); }
}
