package ru.pearl.walk;

import android.content.Context;
import android.content.res.AssetManager;
import java.io.ByteArrayInputStream;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.zip.ZipEntry;
import java.util.zip.ZipFile;
import org.json.JSONArray;
import org.json.JSONObject;

/** Drives the production controller through every F1 door in the packaged map. */
public final class PlazaExitsCheck {
    private static final Set<String> EXPECTED = Set.of(
            "S_MAIN", "S_EAST", "N_MAIN", "N_WEST", "S_MAIN_DRUM_W", "S_MAIN_DRUM_E");
    private static final float DT = 1f / 120;
    private static final float WALK_INPUT = .62f;
    private static final float F1_TOLERANCE = .175f;
    private static final float ARRIVAL = .08f;
    private static final float MIN_GATE_SPEED = .40f;

    private record Point(float x, float z) {
        static Point read(JSONArray pair) {
            require(pair.length() == 2, "portal points use x,z");
            Point point = new Point((float) pair.getDouble(0), (float) pair.getDouble(1));
            require(Float.isFinite(point.x) && Float.isFinite(point.z), "finite portal coordinates");
            return point;
        }

        float distance(Point other) {
            return (float) Math.hypot(x - other.x, z - other.z);
        }
    }

    private record Portal(String id, Point outside, Point anchor, Point inside) {
        static Portal read(JSONObject record) {
            String id = record.getString("id");
            require("F1".equals(record.getString("floor")) && record.getDouble("y") == 0,
                    id + " must be on F1");
            require(record.getDouble("height") > Runner.STANDING_HEIGHT
                    && record.getDouble("width") > .56, id + " has insufficient clearance");
            JSONArray axis = record.getJSONArray("axis");
            require(axis.length() == 3, id + " needs outside, wall and inside points");
            return new Portal(id, Point.read(axis.getJSONArray(0)),
                    Point.read(axis.getJSONArray(1)), Point.read(axis.getJSONArray(2)));
        }
    }

    private static void require(boolean condition, String message) {
        if (!condition) throw new AssertionError(message);
    }

    private static byte[] readWorld(String apk) throws Exception {
        try (ZipFile archive = new ZipFile(apk)) {
            ZipEntry entry = archive.getEntry("assets/world.json");
            require(entry != null && !entry.isDirectory(), "APK has no assets/world.json");
            try (InputStream stream = archive.getInputStream(entry)) {
                return stream.readAllBytes();
            }
        }
    }

    private static World loadWorld(byte[] data) throws Exception {
        return new World(new Context() {
            @Override public AssetManager getAssets() {
                return new AssetManager() {
                    @Override public InputStream open(String name) {
                        require("world.json".equals(name), "unexpected world asset " + name);
                        return new ByteArrayInputStream(data);
                    }
                };
            }
        });
    }

    private static void sweep(World world, Point from, Point to, String label) {
        float distance = from.distance(to);
        require(distance >= 2f, label + " has no approach");
        int samples = (int) Math.ceil(distance / .08);
        for (int i = 0; i <= samples; i++) {
            float t = i / (float) samples;
            float x = from.x + (to.x - from.x) * t;
            float z = from.z + (to.z - from.z) * t;
            float floor = world.floorNear(x, z, 0);
            require(Math.abs(floor) <= F1_TOLERANCE && world.walkable(x, z, floor),
                    label + " blocked or unsupported at (" + x + ", " + z + ", " + floor + ")");
        }
    }

    private static void checkAxis(World world, float[] mall, Portal portal) {
        Point outside = portal.outside, inside = portal.inside, anchor = portal.anchor;
        require(!World.inside(mall, outside.x, outside.z) && !world.interiorAt(outside.x, outside.z),
                portal.id + " outside point is inside the mall");
        require(World.inside(mall, inside.x, inside.z) && world.interiorAt(inside.x, inside.z),
                portal.id + " inside point is outside the public floor");
        require(World.near(mall, anchor.x, anchor.z, .025f), portal.id + " anchor misses the facade");
        sweep(world, outside, anchor, portal.id + " exterior leg");
        sweep(world, anchor, inside, portal.id + " interior leg");
    }

    private static float walkLeg(Runner runner, Point from, Point to, boolean endAtDoor, String label) {
        float length = from.distance(to);
        float ux = (to.x - from.x) / length, uz = (to.z - from.z) / length;
        int tickLimit = (int) ((length / .9f + 3f) / DT);
        float exitSpeed = 0;
        for (int tick = 0; tick < tickLimit; tick++) {
            float dx = to.x - runner.x, dz = to.z - runner.z;
            float distance = (float) Math.hypot(dx, dz);
            float forwardSpeed = runner.vx * ux + runner.vz * uz;
            if (distance < ARRIVAL) return endAtDoor ? forwardSpeed : exitSpeed;

            float command = endAtDoor ? WALK_INPUT : Math.min(WALK_INPUT, distance * .9f);
            runner.step(dx * command / distance, dz * command / distance, DT);
            require(runner.grounded && runner.jumps == 0 && !runner.fallen
                    && Math.abs(runner.y) <= F1_TOLERANCE && Math.abs(runner.vy) < .001f,
                    label + " left F1 at (" + runner.x + ", " + runner.z + ", " + runner.y + ")");
            float px = runner.x - from.x, pz = runner.z - from.z;
            require(Math.abs(px * uz - pz * ux) <= .30f, label + " left the axis");
            if (!endAtDoor && exitSpeed == 0 && px * ux + pz * uz >= .28f) {
                exitSpeed = runner.vx * ux + runner.vz * uz;
                require(exitSpeed >= MIN_GATE_SPEED, label + " stopped leaving the doorway");
            }
        }
        throw new AssertionError(label + " stalled at (" + runner.x + ", " + runner.z
                + ", " + runner.y + "), heading to " + to);
    }

    private static void checkDirection(World world, Portal portal, boolean entering) {
        Point start = entering ? portal.outside : portal.inside;
        Point finish = entering ? portal.inside : portal.outside;
        String label = portal.id + (entering ? " outside→inside" : " inside→outside");
        Runner runner = new Runner(world);
        runner.x = start.x;
        runner.z = start.z;
        runner.y = world.floorNear(start.x, start.z, 0);
        float approachSpeed = walkLeg(runner, start, portal.anchor, true, label);
        require(approachSpeed >= MIN_GATE_SPEED, label + " stopped approaching the doorway");
        float exitSpeed = walkLeg(runner, portal.anchor, finish, false, label);
        require(exitSpeed >= MIN_GATE_SPEED, label + " did not cross the doorway");
        require(world.interiorAt(runner.x, runner.z) == entering, label + " ended on the wrong side");
        System.out.printf(java.util.Locale.ROOT, "%s: F1, %.2f / %.2f m/s, no jump%n",
                label, approachSpeed, exitSpeed);
    }

    private static void checkUpperNorthFacade(World world) {
        float x = -48.094f, startZ = 381.2f, y = 5.1f;
        require(world.walkable(x, startZ, y), "F2 north gallery approach is obstructed");
        Runner runner = new Runner(world);
        runner.x = x;
        runner.z = startZ;
        runner.y = y;
        for (int i = 0; i < 180; i++) runner.step(0, -1, 1f / 120f);
        require(runner.z < startZ - .18f && runner.z > 379.1f && runner.y > 5f,
                "F2 north glazing must stop the runner above the F1 opening");
        System.out.println("F2 north glazing stays closed above the F1 portal.");
    }

    public static void main(String[] args) throws Exception {
        require(args.length == 1, "usage: PlazaExitsCheck <built APK>");
        byte[] data = readWorld(args[0]);
        JSONObject scene = new JSONObject(new String(data, StandardCharsets.UTF_8));
        JSONArray records = scene.getJSONObject("interior").getJSONArray("portals");
        require(records.length() == EXPECTED.size(), "expected six packaged Pearl Plaza portals");
        List<Portal> portals = new ArrayList<>();
        Set<String> ids = new HashSet<>();
        for (int i = 0; i < records.length(); i++) {
            Portal portal = Portal.read(records.getJSONObject(i));
            require(EXPECTED.contains(portal.id) && ids.add(portal.id), "unexpected portal " + portal.id);
            for (Portal other : portals) {
                require(other.anchor.distance(portal.anchor) > 1f, portal.id + " shares a wall anchor");
            }
            portals.add(portal);
        }

        World world = loadWorld(data);
        float[] mall = World.points(scene.getJSONArray("mall"));
        List<String> failures = new ArrayList<>();
        for (Portal portal : portals) {
            try {
                checkAxis(world, mall, portal);
                checkDirection(world, portal, true);
                checkDirection(world, portal, false);
            } catch (AssertionError failure) {
                failures.add(failure.getMessage());
            }
        }
        require(failures.isEmpty(), String.join(System.lineSeparator(), failures));
        checkUpperNorthFacade(world);
        System.out.println("Pearl Plaza: 12 F1 crossings verified in assets/world.json.");
    }
}
