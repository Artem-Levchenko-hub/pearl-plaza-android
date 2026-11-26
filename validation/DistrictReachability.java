package ru.pearl.walk;

import java.util.Locale;

/** Conservative two-metre ground graph; controller walks remain the final proof. */
final class DistrictReachability {
    private static final int GRID = 2;
    private static final float CLEARANCE = .75f;

    private static boolean clear(World world, float x, float z) {
        if (!World.inside(world.boundary, x, z)
                || World.near(world.boundary, x, z, CLEARANCE)) return false;
        int cx = (int)Math.floor((x - world.originX) / 16);
        int cz = (int)Math.floor((z - world.originZ) / 16);
        if (cx < 0 || cz < 0 || cx >= world.columns || cz >= world.rows) return false;
        for (World.Solid solid : world.cells.get(cz * world.columns + cx))
            if (solid.height > .17f && solid.hit(x, z, CLEARANCE)) return false;
        for (float[] support : world.supports)
            if (support[4] > .17f && x > support[0] - CLEARANCE && x < support[2] + CLEARANCE
                    && z > support[1] - CLEARANCE && z < support[3] + CLEARANCE) return false;
        return true;
    }

    static void audit(World world) {
        float minX = Float.POSITIVE_INFINITY, minZ = minX;
        float maxX = Float.NEGATIVE_INFINITY, maxZ = maxX;
        for (int i = 0; i < world.boundary.length; i += 2) {
            minX = Math.min(minX, world.boundary[i]); maxX = Math.max(maxX, world.boundary[i]);
            minZ = Math.min(minZ, world.boundary[i + 1]); maxZ = Math.max(maxZ, world.boundary[i + 1]);
        }
        int left = (int)Math.floor(minX), top = (int)Math.floor(minZ);
        int width = (int)Math.ceil((maxX - left) / GRID) + 1;
        int height = (int)Math.ceil((maxZ - top) / GRID) + 1;
        byte[] mask = new byte[width * height];
        int seed = -1, available = 0;
        double nearest = Double.POSITIVE_INFINITY;
        for (int row = 0; row < height; row++) for (int col = 0; col < width; col++) {
            float x = left + col * GRID, z = top + row * GRID;
            if (!clear(world, x, z)) continue;
            int index = row * width + col;
            mask[index] = 1; available++;
            double distance = Math.hypot(x - world.spawnX, z - world.spawnZ);
            if (distance < nearest) { nearest = distance; seed = index; }
        }
        if (seed < 0 || nearest > 4) throw new AssertionError("No clear graph point at spawn");
        int[] queue = new int[available];
        int count = 1; queue[0] = seed; mask[seed] = 2;
        for (int head = 0; head < count; head++) {
            int index = queue[head], row = index / width, col = index % width;
            for (int direction = 0; direction < 4; direction++) {
                int dx = direction < 2 ? (direction == 0 ? 1 : -1) : 0;
                int dz = direction >= 2 ? (direction == 2 ? 1 : -1) : 0;
                int nextX = col + dx, nextZ = row + dz;
                if (nextX < 0 || nextZ < 0 || nextX >= width || nextZ >= height) continue;
                int next = nextZ * width + nextX;
                if (mask[next] != 1 || !clear(world, left + (col + dx * .5f) * GRID,
                        top + (row + dz * .5f) * GRID)) continue;
                mask[next] = 2; queue[count++] = next;
            }
        }
        if (count < 200_000) throw new AssertionError("District graph is truncated: " + count);
        System.out.printf(Locale.ROOT,
                "Conservative reachable ground: %,d / %,d clear positions on a %d m grid "
                        + "(%.1f%%; %.2f km2 sampled area, %.2f m nearest to spawn).%n",
                count, available, GRID, 100. * count / available, count * GRID * GRID / 1_000_000., nearest);
    }
}
