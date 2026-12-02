package ru.pearl.walk;

import java.util.ArrayList;
import org.json.JSONArray;
import org.json.JSONObject;

/** Finite slabs and walls in the walkable interior, in absolute world metres. */
final class IndoorSupport {
    private static final float THICKNESS = .21f;
    private static final float STEP_SKIN = .001f;
    private static final float EDGE_SKIN = .0001f;
    private static final float RAMP_SUPPORT_TOLERANCE = .18f;
    private static final float COLUMN_WIDTH = 8f;
    private static final float INDEX_RADIUS = 1f;
    private static final int MAX_COLUMNS = 128;

    private final World.Solid region;
    private final SlabSet slabs;
    private final SlabSet[] columns;
    private final int firstColumn;
    private final Ramp[] ramps;
    private float minX, minZ, maxX, maxZ;

    IndoorSupport(JSONObject data) throws Exception {
        region = new World.Solid(data.getJSONArray("region"));
        minX = region.minX;
        maxX = region.maxX;
        minZ = region.minZ;
        maxZ = region.maxZ;
        slabs = new SlabSet(readSlabs(data.getJSONArray("decks"), true), readSlabs(data.getJSONArray("walls"), false));
        JSONArray entries = data.getJSONArray("ramps");
        ramps = new Ramp[entries.length()];
        for (int i = 0; i < ramps.length; i++) {
            ramps[i] = new Ramp(entries.getJSONArray(i));
            include(ramps[i].shape);
        }
        firstColumn = column(minX - INDEX_RADIUS);
        columns = buildColumns();
    }

    private Slab[] readSlabs(JSONArray entries, boolean walkable) throws Exception {
        Slab[] list = new Slab[entries.length()];
        for (int i = 0; i < list.length; i++) {
            JSONArray entry = entries.getJSONArray(i);
            World.Solid shape = new World.Solid(entry.getJSONArray(0));
            float top = (float) entry.getDouble(walkable ? 1 : 2);
            float bottom = walkable ? top - THICKNESS : (float) entry.getDouble(1);
            boolean diningFacade=!walkable&&(i==30&&Math.abs(top-11.43f)<.004f
                    &&Math.abs(shape.minX+56.2803f)<.004f
                    ||i==283&&Math.abs(top-16.40f)<.004f&&Math.abs(shape.minX+49.344f)<.004f);
            list[i] = new Slab(shape, bottom, top,diningFacade);
            include(shape);
        }
        return list;
    }

    private void include(World.Solid shape) {
        minX = Math.min(minX, shape.minX);
        maxX = Math.max(maxX, shape.maxX);
        minZ = Math.min(minZ, shape.minZ);
        maxZ = Math.max(maxZ, shape.maxZ);
    }

    boolean contains(float x, float z) {
        return region.contains(x, z);
    }

    boolean overlaps(float x, float z, float radius) {
        return region.hit(x, z, radius);
    }

    boolean overlaps(World.Footprint footprint) {
        return footprint.overlaps(region);
    }

    private static int column(float x) {
        return (int) Math.floor(x / COLUMN_WIDTH);
    }

    private SlabSet[] buildColumns() {
        if (!(minX >= -Float.MAX_VALUE && maxX <= Float.MAX_VALUE && minX <= maxX)) return null;
        long count = (long) column(maxX + INDEX_RADIUS) - firstColumn + 1;
        if (count > MAX_COLUMNS) return null;
        SlabSet[] result = new SlabSet[(int) count];
        for (int i = 0; i < result.length; i++) {
            int index = firstColumn + i;
            result[i] = new SlabSet(inColumn(slabs.decks, index), inColumn(slabs.walls, index));
        }
        return result;
    }

    private static Slab[] inColumn(Slab[] slabs, int index) {
        ArrayList<Slab> local = new ArrayList<>();
        for (Slab slab : slabs) {
            // Use the same rounded bounds as Solid.hit/contact, with the largest indexed radius.
            if (index >= column(slab.shape.minX - INDEX_RADIUS) && index <= column(slab.shape.maxX + INDEX_RADIUS))
                local.add(slab);
        }
        return local.size() == slabs.length ? slabs : local.toArray(new Slab[0]);
    }

    private SlabSet slabsNear(float x, float radius) {
        if (columns == null || !(radius >= 0 && radius <= INDEX_RADIUS) || !(Math.abs(x) <= Float.MAX_VALUE))
            return slabs;
        long index = (long) column(x) - firstColumn;
        return index >= 0 && index < columns.length ? columns[(int) index] : slabs;
    }

    float floorBelow(float x, float z, float maxY, float radius) {
        float wallRadius = Math.max(radius, EDGE_SKIN);
        SlabSet local = slabsNear(x, wallRadius);
        float floor = flatFloor(local.decks, x, z, maxY, EDGE_SKIN, Float.NEGATIVE_INFINITY);
        floor = flatFloor(local.walls, x, z, maxY, wallRadius, floor);
        for (Ramp ramp : ramps) {
            float along = ramp.along(x, z);
            if (!ramp.contains(x, z, along)) continue;
            float height = ramp.topAt(along);
            if (height <= maxY && height > floor) floor = height;
        }
        return floor;
    }

    private static float flatFloor(Slab[] slabs, float x, float z, float maxY, float radius, float floor) {
        for (Slab slab : slabs) {
            if (slab.top <= maxY && slab.top > floor && slab.shape.hit(x, z, radius)) floor = slab.top;
        }
        return floor;
    }

    /** A long footprint meeting an end of a ramp can overlap its continuous support ahead of the sole. */
    float mountedFloorLimit(float x, float z, float radius, float bottom, float maxFloor) {
        if (!inBounds(x, z, radius)) return maxFloor;
        float limit = maxFloor;
        for (Ramp ramp : ramps) {
            float along = ramp.along(x, z);
            if (along < -radius || along > ramp.length + radius || !ramp.inLane(x, z)) continue;
            float base = ramp.topAt(along);
            if (base > maxFloor + STEP_SKIN || base < bottom - RAMP_SUPPORT_TOLERANCE) continue;
            float leading = Math.max(ramp.topAt(along - radius), ramp.topAt(along + radius));
            limit = Math.max(limit, leading);
        }
        return limit;
    }

    /** Tracks the height of Mark's front and rear probes on the same ramp as his centre. */
    float mountedProbeY(float x, float z, float y, float probeX, float probeZ) {
        if (!inBounds(x, z, 0f) && !inBounds(probeX, probeZ, 0f)) return y;
        for (Ramp ramp : ramps) {
            float along = ramp.along(x, z), probeAlong = ramp.along(probeX, probeZ);
            if (Math.max(along, probeAlong) < 0f || Math.min(along, probeAlong) > ramp.length
                    || !ramp.inLane(x, z) || !ramp.inLane(probeX, probeZ)) continue;
            float base = ramp.topAt(along);
            if (Math.abs(y - base) <= RAMP_SUPPORT_TOLERANCE)
                return y + ramp.topAt(probeAlong) - base;
        }
        return y;
    }

    boolean contact(float x, float z, float radius, float maxFloor, float bottom, float top, World.Contact out) {
        return contact(x, z, radius, maxFloor, bottom, top, out, null);
    }

    boolean contact(float x, float z, float radius, float maxFloor, float bottom, float top,
                    World.Contact out, World.Footprint footprint) {
        return contact(x,z,radius,maxFloor,bottom,top,out,footprint,false);
    }

    boolean contact(float x,float z,float radius,float maxFloor,float bottom,float top,
                    World.Contact out,World.Footprint footprint,boolean passPane) {
        if (!inBounds(x, z, radius)) return false;
        SlabSet local = slabsNear(x, radius);
        for (Slab wall : local.walls) {
            if(passPane&&wall.diningFacade)continue;
            if (wall.top > bottom && wall.bottom < top && hit(wall.shape, x, z, radius, out, footprint)) return true;
        }
        for (Slab deck : local.decks) {
            if (deck.top > maxFloor + STEP_SKIN && deck.top > bottom && deck.bottom < top
                    && hit(deck.shape, x, z, radius, out, footprint)) return true;
        }
        for (Ramp ramp : ramps) {
            float along = ramp.along(x, z);
            float reach = ramp.alongReach(x, z, radius);
            if (reach < 0 || along + reach < 0 || along - reach > ramp.length) continue;
            float first = ramp.topAt(along - reach);
            float last = ramp.topAt(along + reach);
            float high = Math.max(first, last);
            float low = Math.min(first, last) - THICKNESS;
            if (high <= bottom || low >= top) continue;
            // The reachable surface at the sole lets the player climb naturally.
            float stepHeight = ramp.contains(x, z, along) ? ramp.topAt(along) : high;
            if (stepHeight > maxFloor + STEP_SKIN && hit(ramp.shape, x, z, radius, out, footprint)) return true;
        }
        return out != null && out.depth > 0;
    }

    private static boolean hit(World.Solid shape, float x, float z, float radius, World.Contact out,
                               World.Footprint footprint) {
        if (out == null) return shape.hit(x, z, radius) && (footprint == null || footprint.overlaps(shape));
        shape.contact(x, z, radius, out, footprint);
        return false;
    }

    float ceilingAbove(float x, float z, float radius, float fromY) {
        if (!inBounds(x, z, radius)) return Float.POSITIVE_INFINITY;
        SlabSet local = slabsNear(x, radius);
        float ceiling = flatCeiling(local.decks, x, z, radius, fromY, Float.POSITIVE_INFINITY);
        ceiling = flatCeiling(local.walls, x, z, radius, fromY, ceiling);
        for (Ramp ramp : ramps) {
            float along = ramp.along(x, z);
            float reach = ramp.alongReach(x, z, radius);
            if (reach < 0 || along + reach < 0 || along - reach > ramp.length) continue;
            float first = ramp.topAt(along - reach) - THICKNESS;
            float last = ramp.topAt(along + reach) - THICKNESS;
            if (Math.max(first, last) >= fromY) {
                ceiling = Math.min(ceiling, Math.max(fromY, Math.min(first, last)));
            }
        }
        return ceiling;
    }

    private static float flatCeiling(Slab[] slabs, float x, float z, float radius, float fromY, float ceiling) {
        for (Slab slab : slabs) {
            if (slab.bottom >= fromY && slab.bottom < ceiling && slab.shape.hit(x, z, radius)) ceiling = slab.bottom;
        }
        return ceiling;
    }

    private boolean inBounds(float x, float z, float radius) {
        return x >= minX - radius && x <= maxX + radius && z >= minZ - radius && z <= maxZ + radius;
    }

    private static final class SlabSet {
        final Slab[] decks, walls;

        SlabSet(Slab[] decks, Slab[] walls) {
            this.decks = decks;
            this.walls = walls;
        }
    }

    private static final class Slab {
        final World.Solid shape;
        final float bottom, top;

        final boolean diningFacade;
        Slab(World.Solid shape, float bottom, float top,boolean diningFacade) {
            this.diningFacade=diningFacade;
            this.shape = shape;
            this.bottom = bottom;
            this.top = top;
        }
    }

    private static final class Ramp {
        final World.Solid shape;
        final float x0, z0, ux, uz, length, halfWidth, startY, endY;

        Ramp(JSONArray entry) throws Exception {
            JSONArray start = entry.getJSONArray(0), end = entry.getJSONArray(1);
            x0 = (float) start.getDouble(0);
            z0 = (float) start.getDouble(1);
            float x1 = (float) end.getDouble(0), z1 = (float) end.getDouble(1);
            float dx = x1 - x0, dz = z1 - z0;
            length = (float) Math.hypot(dx, dz);
            halfWidth = (float) entry.getDouble(2) * .5f;
            if (!(length > 0) || !(halfWidth > 0)) throw new IllegalArgumentException("Empty indoor ramp");
            ux = dx / length;
            uz = dz / length;
            startY = (float) entry.getDouble(3);
            endY = (float) entry.getDouble(4);
            float nx = -uz * halfWidth, nz = ux * halfWidth;
            shape = new World.Solid(new float[][] {{
                    x0 + nx, z0 + nz, x0 - nx, z0 - nz, x1 - nx, z1 - nz,
                    x1 + nx, z1 + nz, x0 + nx, z0 + nz
            }});
        }

        float along(float x, float z) {
            return (x - x0) * ux + (z - z0) * uz;
        }

        private float distanceAcross(float x, float z) {
            return Math.abs((z - z0) * ux - (x - x0) * uz);
        }

        boolean contains(float x, float z, float along) {
            return along >= -EDGE_SKIN && along <= length + EDGE_SKIN && inLane(x, z);
        }

        boolean inLane(float x, float z) { return distanceAcross(x, z) <= halfWidth + EDGE_SKIN; }

        /** The half-length of the circle's projection along the ramp within its width. */
        float alongReach(float x, float z, float radius) {
            float gap = Math.max(0, distanceAcross(x, z) - halfWidth);
            return gap > radius ? -1 : (float) Math.sqrt(radius * radius - gap * gap);
        }

        float topAt(float along) {
            if (along <= EDGE_SKIN) return startY;
            if (along >= length - EDGE_SKIN) return endY;
            return startY + (endY - startY) * (along / length);
        }
    }
}
