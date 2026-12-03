package ru.pearl.walk;

import java.util.ArrayList;
import java.util.Arrays;

/** Streams each team's road patrol and foot guards around its own territory. */
final class CourierTerritories {
    private static final float[] GUARD_X = { -3.1f, 2.8f, 4.4f, -4.4f, -3.1f, 2.8f };
    private static final float[] GUARD_Z = { -2.7f, -4.3f, 3.3f, 3.8f, -2.7f, -4.3f };
    private static final float[] SEARCH = { 0f, 1.6f, 3.2f, 5.5f, 8.1f };
    private static final int PATROL_ID = 0x480000;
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

    final TerritorySystem progress = new TerritorySystem();
    private final World world;
    private final NpcSystem npcs;
    private final RideSystem rides;
    private final NpcSystem.Environment ground;
    private final CourierCyclist[] patrol = new CourierCyclist[PATROL_VEHICLES.length];
    private final int[] guards = new int[TerritorySystem.GUARDS];
    private int active = -1;
    private float spawnDelay;

    CourierTerritories(World world, NpcSystem npcs, RideSystem rides, NpcSystem.Environment ground) {
        this.world = world;
        this.npcs = npcs;
        this.rides = rides;
        this.ground = ground;
        for (int i = 0; i < patrol.length; i++) patrol[i] = new CourierCyclist(world, rides, npcs, ground);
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
            for (CourierCyclist rider : patrol) rider.release();
            npcs.clearRivals();
            Arrays.fill(guards, -1);
            active = next;
            spawnDelay = 0f;
        }
        if (active < 0) return;
        spawnDelay -= dt;
        if (spawnDelay <= 0f && progress.stage(active) == TerritorySystem.Stage.GUARDED) {
            spawnDelay = .45f;
            TerritorySystem.Site site = TerritorySystem.site(active);
            for (int i = 0; i < guards.length; i++) {
                if (guards[i] >= 0 || progress.isDefeated(active, i)) continue;
                int mounted = i < patrol.length ? spawnPatrol(i, hero) : -1;
                guards[i] = mounted >= 0 ? mounted : spawn(i, site, hero);
            }
        }
        for (CourierCyclist rider : patrol) rider.step(dt, hero, targetable, damage);
    }

    private int spawnPatrol(int guard, Runner hero) {
        RideSystem.Vehicle ride = rides.availableCourierRide(rideId(active, guard));
        if (ride == null || TerritorySystem.nearest(ride.x, ride.z, TerritorySystem.ACTIVE_RANGE) != active
                || !rides.fits(ride, ride.x, ride.z, ride.heading)
                || Math.hypot(hero.x - ride.x, hero.z - ride.z) < 2.2f) return -1;
        float c = (float) Math.cos(ride.heading), s = (float) Math.sin(ride.heading);
        float clearance = ride.model.width * .5f + .45f;
        for (int side = 1; side >= -1; side -= 2) {
            int id = npcs.spawn(NpcSystem.Kind.RIVAL, ride.x + side * c * clearance, ride.z + side * s * clearance,
                    ride.heading, appearance(guard));
            if (id < 0) continue;
            patrol[guard].mountPatrol(npcs.find(id), ride, PATROLS[active][guard / 2]);
            return id;
        }
        return -1;
    }

    private int spawn(int guard, TerritorySystem.Site site, Runner hero) {
        for (float radius : SEARCH) {
            int headings = radius == 0f ? 1 : 8;
            for (int i = 0; i < headings; i++) {
                double angle = i * (Math.PI / 4) + guard;
                float x = site.x + GUARD_X[guard] + radius * (float) Math.cos(angle);
                float z = site.z + GUARD_Z[guard] + radius * (float) Math.sin(angle);
                if (Math.hypot(hero.x - x, hero.z - z) < 1.7f || world.interiorAt(x, z) ||
                        rides.overlapsParked(x, z, NpcSystem.RADIUS)) continue;
                float towardSign = (float) Math.atan2(site.x - x, z - site.z);
                int id = npcs.spawn(NpcSystem.Kind.RIVAL, x, z, towardSign, appearance(guard));
                if (id >= 0) return id;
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
