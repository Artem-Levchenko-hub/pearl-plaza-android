package ru.pearl.walk;

import java.util.ArrayList;
import java.util.Arrays;

/** Streams the defenders at each repaint point and the patrols around their territory. */
final class CourierTerritories {
    private static final float[] GUARD_X = { -3.1f, 2.8f, 4.4f, -4.4f, -2.4f, 4.5f };
    private static final float[] GUARD_Z = { -2.7f, -4.3f, 3.3f, 3.8f, 5.8f, -.6f };
    private static final float[] SEARCH = { 0f, 1.6f, 3.2f, 5.5f, 8.1f };
    private static final float GUARD_RADIUS = 12f;
    private static final int PATROL_ID = 0x480000;
    static final int PATROLLERS = 10;
    private static final RideSystem.Model[] PATROL_VEHICLES = { RideSystem.Model.BICYCLE, RideSystem.Model.SCOOTER,
            RideSystem.Model.MOTORCYCLE, RideSystem.Model.SPORT_MOTORCYCLE };

    // Each pair of loops follows the baked service roads or the local residential street.
    private static final GrishaMotorcycles.Circuit[][] PATROLS = {
        {
            new GrishaMotorcycles.Circuit(4.4f, 1.55f, new float[][]{
                    {-87.69f,481.90f}, {-69.24f,481.90f}, {-69.14f,496.47f}, {-82.92f,525.86f}, {-87.68f,525.86f}}),
            new GrishaMotorcycles.Circuit(7.5f, 1.55f, new float[][]{
                    {-32.02f,482.05f}, {-4.76f,482.05f}, {-4.66f,507.47f}, {-24.70f,507.36f}, {-30.90f,489.60f}})
        }, {
            new GrishaMotorcycles.Circuit(4.4f, .86f, new float[][]{
                    {-331.14f,498.6f}, {-329.10f,498.6f}, {-329.31f,556.0f}, {-331.25f,556.0f}}),
            new GrishaMotorcycles.Circuit(7.5f, 1.08f, new float[][]{
                    {-399.8f,557.47f}, {-289.2f,561.87f}, {-289.25f,564.35f}, {-399.9f,559.96f}})
        }, {
            new GrishaMotorcycles.Circuit(4.4f, 1.65f, new float[][]{
                    {492.95f,481.61f}, {450.86f,481.07f}, {450.14f,535.87f}, {491.29f,535.87f}}),
            new GrishaMotorcycles.Circuit(7.5f, 1.25f, new float[][]{
                    {465.20f,422.8f}, {467.15f,422.8f}, {468.04f,467.0f}, {470.7f,469.15f},
                    {494.4f,469.15f}, {503.25f,472.4f}, {502.15f,421.5f}, {504.12f,421.5f},
                    {505.30f,476.67f}, {501.24f,477.15f}, {492.95f,481.61f}, {467.26f,480.85f}, {465.92f,478.9f}})
        }
    };

    // Foot patrols use the sidewalk and courtyard space on different sides of the district.
    private static final float[][][] FOOT_PATHS = {
        {
            {-113f,470.84f, -89f,470.58f},
            {-48.09f,456.77f, -48.23f,470.15f, -50.21f,477.29f},
            {-13.5f,472.12f, 9f,473.41f},
            {-81.83f,557.08f, -80.30f,553.98f, -69.47f,531.93f},
            {-50.89f,533.50f, -50.68f,555.17f, -50.65f,558.46f},
            {-31.65f,532.45f, -19.36f,556.05f, -17.40f,559.82f}
        }, {
            {-365.71f,516.69f, -397.30f,515.84f},
            {-335.52f,495.13f, -335.11f,488.88f, -332.73f,479.26f, -336.96f,471.78f},
            {-320.35f,517.98f, -314.98f,518.16f, -291.97f,518.88f, -290.49f,518.93f},
            {-292.06f,522.95f, -292.60f,548.49f},
            {-295.57f,575.51f, -331.13f,574.11f},
            {-366.68f,572.71f, -402.24f,571.30f}
        }, {
            {460f,422f, 460f,447f},
            {443f,476f, 462f,476f},
            {460.8f,492f, 460.8f,530f},
            {508.5f,426f, 508.5f,453f},
            {537.3f,452f, 537.3f,479f},
            {528.5f,499f, 528.5f,530f}
        }
    };

    final TerritorySystem progress = new TerritorySystem();
    private final World world;
    private final NpcSystem npcs;
    private final RideSystem rides;
    private final NpcSystem.Environment ground;
    private final CourierCyclist[] patrol = new CourierCyclist[PATROL_VEHICLES.length];
    private final int[] guards = new int[TerritorySystem.GUARDS];
    private final int[] patrollers = new int[PATROLLERS];
    private int active = -1;
    private float spawnDelay;

    CourierTerritories(World world, NpcSystem npcs, RideSystem rides, NpcSystem.Environment ground) {
        this.world = world;
        this.npcs = npcs;
        this.rides = rides;
        this.ground = ground;
        for (int i = 0; i < patrol.length; i++) patrol[i] = new CourierCyclist(world, rides, npcs, ground);
        Arrays.fill(guards, -1);
        Arrays.fill(patrollers, -1);
    }

    private static int rideId(int site, int rider) {
        return PATROL_ID + site * PATROL_VEHICLES.length + rider;
    }

    static World.VehicleSpawn[] parking(World world) {
        ArrayList<World.VehicleSpawn> rows = new ArrayList<>();
        GrishaMotorcycles.RoadPose pose = new GrishaMotorcycles.RoadPose();
        for (int site = 0; site < PATROLS.length; site++) {
            for (int rider = 0; rider < PATROL_VEHICLES.length; rider++) {
                GrishaMotorcycles.Circuit route = PATROLS[site][rider / 2];
                route.place(route.duration * ((rider & 1) == 0 ? .16 : .66), pose);
                if (World.inside(world.boundary, pose.x, pose.z))
                    rows.add(new World.VehicleSpawn(rideId(site, rider), PATROL_VEHICLES[rider].key,
                            TerritorySystem.site(site).color & 0xffffff, pose.x, pose.z, pose.heading));
            }
        }
        return rows.toArray(new World.VehicleSpawn[0]);
    }

    void update(float dt, Runner hero, boolean enabled, boolean targetable, NpcSystem.HeroDamage damage) {
        // Collect defeats before clearing a territory that the player just left.
        if (active >= 0) for (int i = 0; i < guards.length; i++) {
            NpcSystem.Actor guard = npcs.find(guards[i]);
            if (guard != null && guard.defeated()) progress.defeat(active, i);
        }
        int next = enabled ? TerritorySystem.nearest(hero.x, hero.z, TerritorySystem.ACTIVE_RANGE) : -1;
        if (next != active) {
            clearPatrols();
            clearActors(guards);
            active = next;
            spawnDelay = 0f;
        }
        if (active < 0) return;
        TerritorySystem.Stage stage = progress.stage(active);
        if (stage == TerritorySystem.Stage.CAPTURED) {
            clearPatrols();
            clearActors(guards);
            return;
        }
        spawnDelay -= dt;
        if (spawnDelay <= 0f) {
            spawnDelay = .45f;
            TerritorySystem.Site site = TerritorySystem.site(active);
            if (stage == TerritorySystem.Stage.GUARDED) for (int i = 0; i < guards.length; i++) {
                if (guards[i] < 0 && !progress.isDefeated(active, i)) guards[i] = spawnGuard(i, site, hero);
            }
            for (int i = 0; i < patrollers.length; i++) {
                if (patrollers[i] >= 0) continue;
                int mounted = i < patrol.length ? spawnMountedPatrol(i, site, hero) : -1;
                patrollers[i] = mounted >= 0 ? mounted : spawnFootPatrol(i, site, hero);
            }
        }
        for (CourierCyclist rider : patrol) rider.step(dt, hero, targetable, damage);
    }

    private void clearPatrols() {
        for (CourierCyclist rider : patrol) rider.release();
        clearActors(patrollers);
    }

    private void clearActors(int[] roster) {
        for (int i = 0; i < roster.length; i++) if (roster[i] >= 0) {
            npcs.removeRival(roster[i]);
            roster[i] = -1;
        }
    }

    private int spawnMountedPatrol(int member, TerritorySystem.Site site, Runner hero) {
        RideSystem.Vehicle ride = rides.availableCourierRide(rideId(active, member));
        GrishaMotorcycles.Circuit circuit = PATROLS[active][member / 2];
        if (ride == null || TerritorySystem.nearest(ride.x, ride.z, TerritorySystem.ACTIVE_RANGE) != active
                || !rides.fits(ride, ride.x, ride.z, ride.heading)
                || !Double.isFinite(circuit.phaseAt(ride.x, ride.z, ride.heading))
                || Math.hypot(hero.x - ride.x, hero.z - ride.z) < 2.2f) return -1;
        float c = (float) Math.cos(ride.heading), s = (float) Math.sin(ride.heading);
        float clearance = ride.model.width * .5f + .45f;
        for (int side = 1; side >= -1; side -= 2) {
            int id = npcs.spawn(NpcSystem.Kind.RIVAL, ride.x + side * c * clearance, ride.z + side * s * clearance,
                    ride.heading, appearance(member));
            if (id < 0) continue;
            npcs.assignCourier(id, site, null, 0);
            if (patrol[member].mountPatrol(npcs.find(id), ride, circuit)) return id;
            npcs.removeRival(id);
        }
        return -1;
    }

    private int spawnFootPatrol(int member, TerritorySystem.Site site, Runner hero) {
        float[][] paths = FOOT_PATHS[active];
        float[] path = paths[Math.floorMod(member - patrol.length, paths.length)];
        int last = path.length - 2;
        int start = member < patrol.length ? last : 0;
        for (int attempt = 0; attempt < 2; attempt++, start = last - start) {
            float x = path[start], z = path[start + 1];
            if (Math.hypot(hero.x - x, hero.z - z) < 2.2f) continue;
            int next = start == 0 ? 2 : last - 2;
            float heading = (float) Math.atan2(path[next] - x, z - path[next + 1]);
            int id = npcs.spawn(NpcSystem.Kind.RIVAL, x, z, heading, appearance(member));
            if (id < 0) continue;
            npcs.assignCourier(id, site, path, start);
            return id;
        }
        return -1;
    }

    private int spawnGuard(int guard, TerritorySystem.Site site, Runner hero) {
        for (float radius : SEARCH) {
            int headings = radius == 0f ? 1 : 8;
            for (int i = 0; i < headings; i++) {
                double angle = i * (Math.PI / 4) + guard;
                float x = site.x + GUARD_X[guard] + radius * (float) Math.cos(angle);
                float z = site.z + GUARD_Z[guard] + radius * (float) Math.sin(angle);
                if (Math.hypot(site.x - x, site.z - z) > GUARD_RADIUS || Math.hypot(hero.x - x, hero.z - z) < 1.7f || world.interiorAt(x, z) ||
                        rides.overlapsParked(x, z, NpcSystem.RADIUS)) continue;
                float outward = (float) Math.atan2(x - site.x, site.z - z);
                int id = npcs.spawn(NpcSystem.Kind.RIVAL, x, z, outward, appearance(guard));
                if (id < 0) continue;
                npcs.assignCourier(id, site, null, 0);
                return id;
            }
        }
        return -1;
    }

    private int appearance(int guard) { return active * 3 + guard % 3; }

    RideSystem.Vehicle bicycleFor(NpcSystem.Actor actor) {
        if (!actor.onBicycle) return null;
        for (CourierCyclist rider : patrol) {
            RideSystem.Vehicle ride = rider.bicycleFor(actor);
            if (ride != null) return ride;
        }
        return null;
    }

    String status(boolean equipped) {
        if (active < 0) return null;
        TerritorySystem.Stage stage = progress.stage(active);
        switch (stage) {
            case GUARDED:
                return equipped ? TerritorySystem.site(active).guardCounts[progress.remaining(active)]
                        : "Экипируйте клинки из галереи Плазы";
            case PAINT_HIDDEN: return "Найдите баллончик рядом с точкой";
            case PAINT_READY: return "У вывески удерживайте «Красить»";
            case CAPTURED: return "Яндекс Лавка  ·  Точка захвачена";
            default: return null;
        }
    }

    int paintingAt(Runner hero) {
        if (active < 0 || progress.stage(active) != TerritorySystem.Stage.PAINT_READY) return -1;
        TerritorySystem.Site site = TerritorySystem.site(active);
        return near(hero, site.x, site.z) ? active : -1;
    }

    boolean canPickUp(Runner hero) {
        if (active < 0 || progress.stage(active) != TerritorySystem.Stage.PAINT_HIDDEN) return false;
        TerritorySystem.Site site = TerritorySystem.site(active);
        return near(hero, site.paintX, site.paintZ);
    }

    boolean pickUp(Runner hero) { return canPickUp(hero) && progress.pickUpPaint(active); }

    private boolean near(Runner hero, float x, float z) {
        if (!hero.grounded || hero.fallen || Math.hypot(hero.x - x, hero.z - z) >= TerritorySystem.INTERACT_RANGE) return false;
        float y = world.floorNear(x, z, 0f);
        return Math.abs(y - hero.y) <= .32f && ground.lineClear(hero.x, hero.y + 1.12f, hero.z, x, y + .80f, z);
    }
}
