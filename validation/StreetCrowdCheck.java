package ru.pearl.walk;

import java.io.DataInputStream;
import java.io.FileInputStream;
import java.io.InputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.HashMap;
import java.util.Locale;
import java.util.Map;

final class StreetCrowdCheck {
    private final World world;
    private final RideSystem rides;
    private final WaterSystem water;
    private final NpcSystem.Environment environment = new NpcSystem.Environment() {
        @Override public float floor(float x, float z) { return world.floorNear(x, z, 0f); }
        @Override public boolean canOccupy(float x, float z, float radius, float y) {
            return Float.isFinite(y) && world.walkable(x, z, y) && !world.solidAt(x, z, radius, y + .4f)
                    && !water.blocksFenceClimb(x, z, radius) && !rides.overlapsParked(x, z, radius);
        }
        @Override public boolean lineClear(float x, float y, float z, float tx, float ty, float tz) {
            int probes = Math.max(1, (int) Math.ceil(Math.hypot(tx - x, tz - z) / .15));
            for (int i = 1; i <= probes; i++) {
                float t = (float) i / probes;
                if (world.solidAt(x + (tx-x)*t, z + (tz-z)*t, .08f, y + (ty-y)*t)) return false;
            }
            return true;
        }
    };

    StreetCrowdCheck() throws Exception {
        world = new World(new android.content.Context());
        rides = new RideSystem(world);
        water = new WaterSystem(world, world.waterData, rides::overlapsVehicles);
    }

    private static void require(boolean condition, String detail) {
        if (!condition) throw new AssertionError(detail);
    }

    private static float[][] read(Path source) throws Exception {
        try (DataInputStream in = new DataInputStream(new FileInputStream(source.toFile()))) {
            require(in.readInt() == 0x4e505231, "NPR1 route table magic");
            float[][] result = new float[in.readUnsignedShort()][];
            for (int i = 0; i < result.length; i++) {
                float[] xy = result[i] = new float[2*in.readUnsignedByte()];
                for (int j = 0; j < xy.length; j++) xy[j] = in.readFloat();
            }
            require(in.read() == -1, "Unexpected route table bytes");
            return result;
        }
    }

    private boolean passable(float[] route) {
        float y = environment.floor(route[0], route[1]);
        if (!environment.canOccupy(route[0], route[1], NpcSystem.RADIUS, y)) return false;
        for (int p = 2; p < route.length; p += 2) {
            int probes = Math.max(1, (int) Math.ceil(Math.hypot(route[p] - route[p-2], route[p+1] - route[p-1]) / .12));
            for (int i = 1; i <= probes; i++) {
                float t = (float) i / probes;
                float x = route[p-2] + (route[p] - route[p-2])*t;
                float z = route[p-1] + (route[p+1] - route[p-1])*t;
                float next = environment.floor(x, z);
                if (!environment.canOccupy(x, z, NpcSystem.RADIUS, y) || Math.abs(y - next) > .169f) return false;
                y = next;
            }
        }
        return true;
    }

    private static boolean nearRoute(float x, float z, float[][] routes) {
        for (float[] path : routes) {
            for (int i = 0; i + 2 < path.length; i += 2) {
                float dx = path[i+2] - path[i], dz = path[i+3] - path[i+1];
                float t = Math.max(0, Math.min(1, ((x-path[i])*dx + (z-path[i+1])*dz) / (dx*dx + dz*dz)));
                if (Math.hypot(x-path[i]-t*dx, z-path[i+1]-t*dz) < .46) return true;
            }
        }
        return false;
    }

    private void test(Path input, float[][] routes) throws Exception {
        NpcSystem people = new NpcSystem(environment);
        try (InputStream data = Files.newInputStream(input)) { people.loadStreetRoutes(data); }
        int story = people.spawn(NpcSystem.Kind.STORY, -12, 191, 0, NpcSystem.GRISHA_APPEARANCE);
        require(story >= 0, "Story actor still has its original slot");
        for (float[] point : new float[][]{{world.spawnX,world.spawnZ}, {-48,373}, {-10.17f,191}, {-484,433}, {255,319}, {508,-678}, {615,73}}) {
            float x=point[0], z=point[1], y=world.floorNear(x,z,0);
            Map<Integer, float[]> last = new HashMap<>();
            double walked = 0, stopped = 0;
            int peak = 0, appearanceMask = 0;
            for (int i = 0; i < 60 * 30; i++) {
                people.step(1f/60f, x, y, z, true);
                int seen = 0;
                for (int k = 0; k < NpcSystem.CAPACITY; k++) {
                    NpcSystem.Actor a = people.actorAt(k);
                    if (a == null || a.kind != NpcSystem.Kind.HUMAN || a.appearance < NpcSystem.STREET_APPEARANCE) continue;
                    if (i < 70 && Math.hypot(a.x - x,a.z-z) > 80f) continue;
                    require(Math.hypot(a.x-x,a.z-z) < 80.5f,"Distant street actor was not reclaimed");
                    require(environment.canOccupy(a.x,a.z,NpcSystem.RADIUS,a.y),"Street actor walked into a blocked point");
                    if (i % 30 == 0) require(nearRoute(a.x,a.z,routes),"Street actor left pedestrian path");
                    float[] prior = last.computeIfAbsent(a.id,key -> new float[]{a.x,a.z});
                    double step = Math.hypot(prior[0]-a.x,prior[1]-a.z);
                    require(step < .15,"Pedestrian teleported or crossed a thin obstacle");
                    walked += step;
                    if (step == 0) stopped++;
                    prior[0] = a.x;
                    prior[1] = a.z;
                    appearanceMask |= 1<<(a.appearance-NpcSystem.STREET_APPEARANCE);
                    seen++;
                }
                require(seen <= 8,"Crowd budget exceeded");
                peak = Math.max(peak,seen);
            }
            require(peak >= 4 && walked > 19,"Expected a walking street crowd at " + x + ", " + z + ": " + peak + " / " + walked);
            require(Integer.bitCount(appearanceMask) >= 3,"Too few separate street appearances");
            System.out.printf(Locale.ROOT,"(%.2f, %.2f) peak %d, distinct models %d, %.1f m walked%n",x,z,peak,Integer.bitCount(appearanceMask),walked);
        }
        require(people.find(story).appearance == NpcSystem.GRISHA_APPEARANCE,"Story actor was replaced by ambient pedestrians");
    }

    public static void main(String[] args) throws Exception {
        StreetCrowdCheck check = new StreetCrowdCheck();
        Path input = Path.of(args.length == 0 ? "app/src/main/assets/pedestrian-routes.bin" : args[args.length-1]);
        float[][] routes = read(input);
        if (args.length > 0 && args[0].equals("--audit")) {
            for (int i = 0; i < routes.length; i++) if (check.passable(routes[i])) System.out.println(i);
        } else {
            for (float[] route : routes) require(check.passable(route), "A pedestrian route crosses an obstacle");
            check.test(input, routes);
            System.out.println(routes.length + " baked pedestrian routes passed the collision checks.");
        }
    }
}
