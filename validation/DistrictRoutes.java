package ru.pearl.walk;

import java.io.BufferedWriter;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Comparator;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;

/** Walks saved, metre-coordinate district routes with the production controller. */
public final class DistrictRoutes {
    private static final float DT = 1f / 60;
    private static final Set<Long> visited = new HashSet<>();
    private static float minX = Float.POSITIVE_INFINITY, minZ = Float.POSITIVE_INFINITY;
    private static float maxX = Float.NEGATIVE_INFINITY, maxZ = Float.NEGATIVE_INFINITY;
    private static double[] nearestVertex;

    private static void require(boolean value, String message) {
        if (!value) throw new AssertionError(message);
    }

    private static List<float[]> read(Path file) throws Exception {
        List<float[]> points = new ArrayList<>();
        for (String line : Files.readAllLines(file, StandardCharsets.US_ASCII)) {
            if (line.isBlank() || line.startsWith("#")) continue;
            String[] xy = line.trim().split("\\s+");
            require(xy.length == 2, "Invalid route point in " + file + ": " + line);
            points.add(new float[]{Float.parseFloat(xy[0]), Float.parseFloat(xy[1])});
        }
        require(points.size() > 1, "Empty route: " + file);
        return points;
    }

    static double walk(World world, Path file, BufferedWriter trace) throws Exception {
        List<float[]> points = read(file);
        Runner runner = new Runner(world);
        String name = file.getFileName().toString().replace(".txt", "");
        require(Math.hypot(points.get(0)[0] - runner.x, points.get(0)[1] - runner.z) < .01,
                name + " must start at the real spawn");
        double distance = 0, planned = 0;
        int frame = 0;
        for (int index = 1; index < points.size(); index++) {
            float tx = points.get(index)[0], tz = points.get(index)[1];
            planned += Math.hypot(tx - points.get(index - 1)[0], tz - points.get(index - 1)[1]);
            double segment = Math.hypot(tx - runner.x, tz - runner.z);
            int limit = (int)Math.ceil((segment / 1.2 + 15) / DT);
            boolean reached = false;
            for (int step = 0; step < limit; step++) {
                float dx = tx - runner.x, dz = tz - runner.z;
                float remaining = (float)Math.hypot(dx, dz);
                if (remaining < .13f) { reached = true; break; }
                float stick = Math.min(.64f, .10f + .54f * remaining / .60f);
                float oldX = runner.x, oldZ = runner.z;
                runner.step(dx / remaining * stick, dz / remaining * stick, DT);
                distance += Math.hypot(runner.x - oldX, runner.z - oldZ);
                long cellX = (long)Math.floor(runner.x), cellZ = (long)Math.floor(runner.z);
                visited.add((cellX << 32) ^ (cellZ & 0xffffffffL));
                minX = Math.min(minX, runner.x); maxX = Math.max(maxX, runner.x);
                minZ = Math.min(minZ, runner.z); maxZ = Math.max(maxZ, runner.z);
                if (nearestVertex != null)
                    for (int vertex = 0; vertex < nearestVertex.length; vertex++)
                        nearestVertex[vertex] = Math.min(nearestVertex[vertex],
                                Math.hypot(runner.x - world.boundary[vertex * 2],
                                           runner.z - world.boundary[vertex * 2 + 1]));
                frame++;
                String where = name + " point " + index + " frame " + frame
                        + " at " + runner.x + ", " + runner.z;
                require(Float.isFinite(runner.x) && Float.isFinite(runner.z) && Float.isFinite(runner.y),
                        "Nonfinite controller state: " + where);
                require(world.walkable(runner.x, runner.z), "Collision penetration: " + where);
                require(!runner.fallen && runner.impacts == 0, "Unexpected stumble: " + where);
                require(runner.y >= world.floor(runner.x, runner.z) - .025f,
                        "Below mapped ground: " + where);
                if (trace != null && frame % 30 == 0)
                    trace.write(String.format(Locale.ROOT, "%s,%d,%.4f,%.4f,%.4f%n",
                            name, frame, runner.x, runner.z, runner.y));
            }
            require(reached, "Controller stalled on " + name + " point " + index
                    + " approaching " + tx + ", " + tz + " from " + runner.x + ", " + runner.z);
        }
        require(distance >= planned * .96 && distance <= planned * 1.07,
                name + " travelled " + distance + " m for a " + planned + " m route");
        System.out.printf(Locale.ROOT, "%s: %.1f m, %.1f simulated s, %d points, endpoint %.2f %.2f%n",
                name, distance, frame * DT, points.size(), runner.x, runner.z);
        return distance;
    }

    private static void coveredPassage57(World world) {
        // Start and end 48 cm beyond the mapped endpoints so both portals are crossed.
        float westX = -480.21716f, westZ = 432.54453f;
        float eastX = -463.24260f, eastZ = 432.32016f;
        float length = (float)Math.hypot(eastX - westX, eastZ - westZ);
        Runner runner = new Runner(world);
        runner.x = westX;
        runner.z = westZ;
        runner.y = world.floor(westX, westZ);
        for (boolean eastbound : new boolean[]{true, false}) {
            float x = eastbound ? eastX : westX;
            float z = eastbound ? eastZ : westZ;
            float remaining = length;
            for (int tick = 0; tick < 1500; tick++) {
                float dx = x - runner.x, dz = z - runner.z;
                remaining = (float)Math.hypot(dx, dz);
                if (remaining < .07f) break;
                float stick = Math.min(.62f, .10f + .95f * remaining);
                runner.step(dx / remaining * stick, dz / remaining * stick, DT);
                float lateral = (runner.x - westX) * (eastZ - westZ) - (runner.z - westZ) * (eastX - westX);
                require(Math.abs(lateral / length) < .12f && runner.grounded && !runner.fallen
                        && world.walkable(runner.x, runner.z), "Left the axis of passage no. 57");
            }
            require(remaining < .07f, "Passage no. 57 blocked at " + runner.x + ", " + runner.z);
        }
        System.out.println("Covered passage no. 57 (OSM way 139724970): both portals crossed in both directions.");
    }

    public static void main(String[] args) throws Exception {
        World world = new World(new android.content.Context());
        require(world.boundary.length == 18, "Expected the complete original eight-vertex district");
        coveredPassage57(world);
        DistrictReachability.audit(world);
        nearestVertex = new double[8];
        Arrays.fill(nearestVertex, Double.POSITIVE_INFINITY);
        Path routes = Path.of(args.length > 0 ? args[0] : "validation/routes");
        List<Path> files;
        try (var stream = Files.list(routes)) {
            files = stream.filter(file -> file.toString().endsWith(".txt"))
                    .sorted(Comparator.comparing(Path::toString)).toList();
        }
        require(!files.isEmpty(), "No saved district routes in " + routes);
        for (String required : List.of("west", "north", "east", "south", "matisov", "southeast"))
            require(files.stream().anyMatch(file -> file.getFileName().toString().equals(required + ".txt")),
                    "Missing district route: " + required);
        BufferedWriter trace = args.length > 1 ? Files.newBufferedWriter(Path.of(args[1])) : null;
        double total = 0;
        try {
            if (trace != null) trace.write("route,frame,x,z,y\n");
            for (Path file : files) total += walk(world, file, trace);
        } finally {
            if (trace != null) trace.close();
        }
        require(minX < -650 && maxX > 790 && minZ < -680 && maxZ > 610,
                "Walks did not reach all four district extents");
        for (int vertex = 0; vertex < nearestVertex.length; vertex++)
            // The north-east ruler vertex is in Duderhof water; its nearest
            // surveyed dry bank is 118 m away. The other seven have dry land.
            require(nearestVertex[vertex] < (vertex == 2 ? 140 : 90),
                    "No continuous walk reached the land near district vertex " + vertex
                            + ": closest " + nearestVertex[vertex] + " m");
        System.out.printf(Locale.ROOT,
                "District controller walks passed: %d routes, %.1f m, %d distinct one-metre cells; "
                        + "bounds x %.1f..%.1f, z %.1f..%.1f.%n",
                files.size(), total, visited.size(), minX, maxX, minZ, maxZ);
        System.out.println("Closest actual walk to each original vertex (m): " + Arrays.toString(nearestVertex));
    }
}
