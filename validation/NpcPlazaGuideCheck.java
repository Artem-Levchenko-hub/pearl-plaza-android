package ru.pearl.walk;

import android.content.Context;
import java.io.InputStream;
import java.util.ArrayDeque;

/** Checks guides against the actual Plaza and connected district geometry. */
public final class NpcPlazaGuideCheck {
    private static final float DT = 1f / 60f;
    private static final NpcNavigation.Destination STREET =
            new NpcNavigation.Destination("South forecourt", -48.1781f, 0f, 465.2593f);
    private static final NpcNavigation.Destination INFO =
            new NpcNavigation.Destination("Ground-floor information counter", -59.7f, 0f, 419.25f);
    private static final NpcNavigation.Destination GALLERY =
            new NpcNavigation.Destination("Second-floor gallery", -48.085f, 5.1f, 425.95f);
    private static final NpcNavigation.Destination DINING =
            new NpcNavigation.Destination("Third-floor food court", -65.8f, 10.2f, 412.75f);
    private static final NpcNavigation.Destination WINDOW =
            new NpcNavigation.Destination("Third-floor dining window", -58f, 10.2f, 379.32f);
    private static final NpcNavigation.Destination NORTH_SHOP =
            new NpcNavigation.Destination("Rial Beef storefront", 485.9043f, 0f, -712.492f);
    private static final NpcNavigation.Destination EAST_COURTYARD =
            new NpcNavigation.Destination("Katernikov 5 courtyard", 560.0688f, 0f, 19.5404f);
    private static final NpcNavigation.Destination WEST_COURTYARD =
            new NpcNavigation.Destination("Cherokova 20 courtyard", -306.4657f, 0f, 68.1293f);

    static final class District implements NpcSystem.Environment {
        private final Context context = new Context();
        final World world = new World(context);
        final RideSystem rides = new RideSystem(world, CourierTerritories.parking(world));
        final WaterSystem water = new WaterSystem(world, world.waterData, rides::overlapsVehicles);
        private final World.Contact contact = new World.Contact();
        final NpcSystem npcs = new NpcSystem(this, rides, new NpcDailySite[0]);

        District() throws Exception {
            try (InputStream in = context.getAssets().open("pedestrian-routes.bin")) {
                npcs.loadStreetRoutes(in);
            }
            npcs.enablePlazaCrowd();
        }

        @Override public float floor(float x, float z) { return world.floorNear(x, z, 0f); }

        @Override public boolean canOccupy(float x, float z, float radius, float y) {
            return world.walkable(x, z, y) && !world.solidAt(x, z, radius, y + .4f)
                    && !water.blocksFenceClimb(x, z, radius) && !rides.overlapsParked(x, z, radius);
        }

        @Override public float bodyFloor(float x, float z, float maxY, float radius) {
            return world.floorBelow(x, z, maxY, radius);
        }

        @Override public boolean bodyClear(float x, float y, float z, float radius) {
            return World.inside(world.boundary, x, z)
                    && !world.contactHeight(x, z, radius, y - radius + .026f, y - radius, y + radius, contact)
                    && !rides.vehicleSolidAt(x, z, radius, y)
                    && (!water.blocksFenceClimb(x, z, radius)
                    || world.floorBelow(x, z, y + radius, radius) > water.level() + .25f);
        }

        @Override public boolean lineClear(float x, float y, float z, float tx, float ty, float tz) {
            int steps = Math.max(1, (int) Math.ceil(Math.hypot(tx - x, tz - z) / .15f));
            for (int i = 1; i <= steps; i++) {
                float t = (float) i / steps;
                float px = x + (tx - x) * t, py = y + (ty - y) * t, pz = z + (tz - z) * t;
                if (world.solidAt(px, pz, .08f, py) || rides.vehicleSolidAt(px, pz, .08f, py)) return false;
            }
            return true;
        }
    }

    private static void require(boolean condition, String note) {
        if (!condition) throw new AssertionError(note);
    }

    private record Point(float x, float z) {
        double distance(float otherX, float otherZ) { return Math.hypot(x - otherX, z - otherZ); }
    }

    private static void followGuide(District map, NpcSystem.Actor guide,
                                    NpcNavigation.Destination target, boolean waitAtStart) {
        float[] route = map.npcs.routeForGuide(guide, target);
        require(route != null && route.length >= 2, "Route exists to " + target.label);
        // Begin each escort with the player standing behind the guide on its current floor.
        Runner hero = new Runner(map.world);
        float firstX = route[0] - guide.x, firstZ = route[1] - guide.z;
        float back = 1.35f / (float) Math.hypot(firstX, firstZ);
        hero.x = guide.x - firstX * back;
        hero.z = guide.z - firstZ * back;
        hero.y = map.world.floorNear(hero.x, hero.z, guide.y);
        require(Math.abs(hero.y - guide.y) < .08f && map.world.walkable(hero.x, hero.z, hero.y),
                "Player can stand behind the guide to " + target.label);
        require(map.npcs.startGuide(guide, target, route, hero.x, hero.z), "Guide can start to " + target.label);
        // Follow the guide around corners and into escalator lanes with the production player controller.
        ArrayDeque<Point> trail = new ArrayDeque<>();
        Point last = new Point(guide.x, guide.z);
        trail.add(last);
        boolean waited = false;
        for (int frame = 0; frame < 165 * 60; frame++) {
            if (last.distance(guide.x, guide.z) >= .25f) {
                last = new Point(guide.x, guide.z);
                trail.add(last);
            }
            if (!waitAtStart || frame >= 6 * 60) {
                while (trail.size() >= 7 && trail.getFirst().distance(hero.x, hero.z) < .17f) trail.removeFirst();
                Point next = trail.getFirst();
                float dx = next.x - hero.x, dz = next.z - hero.z;
                float input = trail.size() >= 7 ? .62f / (float) Math.hypot(dx, dz) : 0f;
                float oldX = hero.x, oldZ = hero.z;
                hero.stepOnFoot(dx * input, dz * input, 0f, .62f, DT);
                map.rides.guardWalker(hero, oldX, oldZ);
            }
            map.npcs.step(DT, hero.x, hero.y, hero.z, true, hero.speed, hero.phase, hero.grounded);
            NpcSystem.GuideView status = map.npcs.guidance();
            require(status != null, "Guide continued to " + target.label);
            require(hero.grounded && !hero.fallen && hero.jumps == 0, "Player follows the route on foot");
            if (frame < 6 * 60 && status.caption.contains("ждёт тебя")) waited = true;
            if (status.caption.contains("у цели")) {
                require(!waitAtStart || waited, "Guide waits until the player catches up");
                require(Math.abs(guide.y - target.y) < .08f && Math.abs(hero.y - target.y) < .08f,
                        "Guide and player reach the requested floor at " + target.label);
                require(Math.hypot(guide.x - target.x, guide.z - target.z) < .80f,
                        "Guide reaches the landmark at " + target.label);
                return;
            }
        }
        throw new AssertionError("Escort stalled toward " + target.label + " with the guide at "
                + guide.x + ", " + guide.y + ", " + guide.z + " and player at "
                + hero.x + ", " + hero.y + ", " + hero.z + " (" + map.npcs.guidance().caption + ")");
    }

    private static void checkDistrictLink(District map, NpcSystem.Actor guide, NpcNavigation.Destination target) {
        require(map.npcs.routeForGuide(guide, target) != null, "Plaza to " + target.label);
        int id = map.npcs.spawn(NpcSystem.Kind.HUMAN, target.x, target.z, 0f, 1);
        NpcSystem.Actor resident = map.npcs.find(id);
        require(resident != null && map.npcs.routeForGuide(resident, STREET) != null, target.label + " back to the Plaza");
    }

    public static void main(String[] args) throws Exception {
        District map = new District();
        int id = map.npcs.spawn(NpcSystem.Kind.HUMAN, STREET.x, STREET.z, 0f, 0);
        require(id >= 0, "A guide can stand on the south forecourt");
        NpcSystem.Actor guide = map.npcs.find(id);
        require(map.npcs.routeForGuide(guide, GALLERY) != null, "Street to the second-floor gallery");
        require(map.npcs.routeForGuide(guide, DINING) != null, "Street to the third-floor food court");
        checkDistrictLink(map, guide, NORTH_SHOP);
        checkDistrictLink(map, guide, EAST_COURTYARD);
        checkDistrictLink(map, guide, WEST_COURTYARD);
        followGuide(map, guide, INFO, true);
        followGuide(map, guide, GALLERY, false);
        followGuide(map, guide, DINING, false);
        followGuide(map, guide, WINDOW, false);
        followGuide(map, guide, STREET, false);
        require(!map.world.interiorAt(guide.x, guide.z), "Guide returns outside the Plaza");
        System.out.println("Plaza guide reached district storefronts and courtyards and walked all three floors with the player.");
    }
}
