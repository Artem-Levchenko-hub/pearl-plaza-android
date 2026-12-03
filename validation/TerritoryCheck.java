package ru.pearl.walk;

import java.util.EnumSet;

public final class TerritoryCheck {
    private static void check(boolean condition, String message) {
        if (!condition) throw new AssertionError(message);
    }

    public static void main(String[] args) throws Exception {
        captureStages();
        bakedSites();
        legacyTerritoriesKeepTheirProgress();
        travellingCourierCanBlockAndDismount();
        bicycleThenFoot();
        warnWithoutTrapping();
    }

    private static void captureStages() {
        TerritorySystem territories = new TerritorySystem();
        int site = 0;
        check(territories.stage(site) == TerritorySystem.Stage.GUARDED, "a new point is guarded");
        check(!territories.pickUpPaint(site), "paint stays hidden during combat");
        territories.defeat(site, 0);
        territories.defeat(site, 0);
        territories.defeat(site, 2);
        check(territories.remaining(site) == TerritorySystem.GUARDS - 2, "one guard cannot count twice");

        TerritorySystem restored = new TerritorySystem();
        restored.restore(territories.snapshot());
        check(restored.remaining(site) == TerritorySystem.GUARDS - 2 && restored.remaining(1) == TerritorySystem.GUARDS,
                "defeats restore by site and guard");
        for (int guard = 0; guard < TerritorySystem.GUARDS; guard++) restored.defeat(site, guard);
        check(restored.stage(site) == TerritorySystem.Stage.PAINT_HIDDEN, "last defeat unlocks the hidden paint");
        check(!restored.paint(site, true, 1f), "a sign needs collected paint");
        check(restored.pickUpPaint(site) && !restored.pickUpPaint(site), "paint is picked up once");
        check(!restored.paint(1, true, 1f), "paint belongs to its own sign");
        check(!restored.paint(site, true, 1f), "starting to paint does not claim the point");
        check(restored.paintFraction(site) > 0f, "holding advances the repaint");
        restored.paint(site, false, .01f);
        check(restored.paintFraction(site) == 0f, "release cancels the unfinished repaint");
        for (int i = 0; i < 2; i++) check(!restored.paint(site, true, 1f), "hold must be continuous");
        check(restored.paint(site, true, 1f), "a full hold claims the point");
        check(restored.stage(site) == TerritorySystem.Stage.CAPTURED, "the sign has changed ownership");
        territories.restore(restored.snapshot());
        check(territories.stage(site) == TerritorySystem.Stage.CAPTURED &&
                territories.stage(1) == TerritorySystem.Stage.GUARDED, "claimed ownership survives loading");
        check(!territories.hasBirthdayTerritories(), "one required territory is insufficient for the director ending");
        int ozon = 2;
        for (int guard = 0; guard < TerritorySystem.GUARDS; guard++) territories.defeat(ozon, guard);
        check(territories.pickUpPaint(ozon) && territories.paint(ozon, true, 2.4f), "Ozon is captured");
        check(territories.hasBirthdayTerritories() && territories.stage(1) == TerritorySystem.Stage.GUARDED,
                "the birthday ending requires VkusVill and Ozon but is independent of Samokat");
        System.out.println("Territory capture, isolated paint, hold cancellation and save/restore OK");
    }

    private static void legacyTerritoriesKeepTheirProgress() {
        TerritorySystem territories = new TerritorySystem();
        // Old five-bit slots: VkusVill claimed, two Samokat guards down, Ozon paint in hand.
        territories.restore(31 | (5 << 5) | (15 << 10));
        check(territories.stage(0) == TerritorySystem.Stage.CAPTURED, "old claimed zones stay claimed");
        check(territories.remaining(1) == 4, "old partial defeats carry over to the larger group");
        check(territories.stage(2) == TerritorySystem.Stage.PAINT_READY, "old collected paint stays usable");
    }

    private static NpcSystem.Environment ground(World world, RideSystem rides) {
        return new NpcSystem.Environment() {
            @Override public float floor(float x, float z) { return world.floorNear(x, z, 0f); }

            @Override public boolean canOccupy(float x, float z, float radius, float y) {
                return world.walkable(x, z, y) && !world.solidAt(x, z, radius, y + .4f)
                        && !rides.overlapsParked(x, z, radius);
            }

            @Override public boolean lineClear(float x, float y, float z, float tx, float ty, float tz) {
                int steps = Math.max(1, (int) Math.ceil(Math.hypot(tx - x, tz - z) / .15));
                for (int i = 1; i <= steps; i++) {
                    float t = (float) i / steps;
                    if (world.solidAt(x + (tx - x) * t, z + (tz - z) * t, .08f, y + (ty - y) * t)) return false;
                }
                return true;
            }
        };
    }

    private static void bakedSites() throws Exception {
        World world = new World(new android.content.Context());
        RideSystem rides = new RideSystem(world, CourierTerritories.parking(world));
        NpcSystem.Environment ground = ground(world, rides);
        NpcSystem npcs = new NpcSystem(ground);
        CourierTerritories couriers = new CourierTerritories(world, npcs, rides, ground);
        Runner hero = new Runner(world);
        for (int i = 0; i < TerritorySystem.count(); i++) {
            TerritorySystem.Site site = TerritorySystem.site(i);
            check(ground.canOccupy(site.x, site.z, .32f, ground.floor(site.x, site.z)), "clear sign at " + site.name);
            check(ground.canOccupy(site.paintX, site.paintZ, .25f, ground.floor(site.paintX, site.paintZ)),
                    "clear paint pickup at " + site.name);
            hero.x = site.x;
            hero.z = site.z + 14f;
            hero.y = ground.floor(hero.x, hero.z);
            couriers.update(.02f, hero, true, false, (damage, x, z) -> { });
            int onFoot = 0, mounted = 0;
            EnumSet<RideSystem.Kind> kinds = EnumSet.noneOf(RideSystem.Kind.class);
            RideSystem.Vehicle[] group = new RideSystem.Vehicle[4];
            for (int slot = 0; slot < NpcSystem.CAPACITY; slot++) {
                NpcSystem.Actor rival = npcs.actorAt(slot);
                if (rival == null) continue;
                RideSystem.Vehicle ride = couriers.bicycleFor(rival);
                if (ride == null) onFoot++;
                else {
                    check(mounted < group.length, "courier budget exhausted");
                    group[mounted++] = ride;
                    kinds.add(ride.kind);
                }
            }
            check(onFoot == 2 && mounted == 4 && kinds.equals(EnumSet.of(RideSystem.Kind.BICYCLE,
                    RideSystem.Kind.SCOOTER, RideSystem.Kind.MOTORCYCLE)), "six guards on foot and in mixed traffic at " + site.name);
            float[] travelled = new float[group.length], x = new float[group.length], z = new float[group.length];
            for (int frame = 0; frame < 1200; frame++) {
                for (int rider = 0; rider < group.length; rider++) {
                    x[rider] = group[rider].x;
                    z[rider] = group[rider].z;
                }
                couriers.update(.05f, hero, true, false, (damage, hitX, hitZ) -> { });
                for (int rider = 0; rider < group.length; rider++) {
                    RideSystem.Vehicle ride = group[rider];
                    check(ride.courier && TerritorySystem.nearest(ride.x, ride.z, TerritorySystem.ACTIVE_RANGE) == i,
                            "a rider crossed the zone border at " + site.name);
                    float step = (float) Math.hypot(ride.x - x[rider], ride.z - z[rider]);
                    check(step <= ride.kind.topSpeed * .05f + .035f, "no rider teleports along a route");
                    travelled[rider] += step;
                }
            }
            for (float metres : travelled) check(metres > 100f, "a courier stalled on the route at " + site.name + " at " + metres + " m");
        }
        couriers.update(.02f, hero, false, false, (damage, x, z) -> { });
        for (int i = 0; i < NpcSystem.CAPACITY; i++) check(npcs.actorAt(i) == null, "disabling the mode releases guards");
        System.out.println("All three sites have two foot guards and four working patrol riders confined to their own zones");
    }

    private static void travellingCourierCanBlockAndDismount() throws Exception {
        World world = new World(new android.content.Context());
        RideSystem rides = new RideSystem(world, CourierTerritories.parking(world));
        NpcSystem.Environment ground = ground(world, rides);
        NpcSystem npcs = new NpcSystem(ground);
        CourierTerritories couriers = new CourierTerritories(world, npcs, rides, ground);
        Runner denis = new Runner(world);
        TerritorySystem.Site site = TerritorySystem.site(1);
        denis.x = site.x;
        denis.z = site.z + 14f;
        denis.y = ground.floor(denis.x, denis.z);
        couriers.update(.02f, denis, true, true, (damage, x, z) -> { });
        RideSystem.Vehicle roadBike = null;
        for (int slot = 0; slot < NpcSystem.CAPACITY; slot++) {
            NpcSystem.Actor actor = npcs.actorAt(slot);
            if (actor == null) continue;
            RideSystem.Vehicle ride = couriers.bicycleFor(actor);
            if (ride != null && ride.model == RideSystem.Model.SPORT_MOTORCYCLE) roadBike = ride;
        }
        check(roadBike != null, "Samokat's road motorcycle starts with a rider");
        denis.x = roadBike.x + 5.1f * (float) Math.sin(roadBike.heading);
        denis.z = roadBike.z - 5.1f * (float) Math.cos(roadBike.heading);
        denis.y = ground.floor(denis.x, denis.z);
        int[] hits = {0};
        for (int frame = 0; frame < 70 && roadBike.courier; frame++) {
            couriers.update(.04f, denis, true, true, (damage, x, z) -> hits[0]++);
            check(roadBike.gap2(denis.x, denis.z) >= .28f * .28f,
                    "a patrol yields to the runner's collision shape instead of driving through it");
        }
        check(!roadBike.courier && hits[0] == 1, "the road motorcycle can hit once and its courier dismounts");
        RideCheck.atDoor(world, denis, roadBike);
        check(rides.interact(denis) && rides.active == roadBike, "the unoccupied patrol vehicle is rideable");
    }

    private static void bicycleThenFoot() throws Exception {
        World world = RideCheck.fixture("");
        RideSystem rides = new RideSystem(world);
        NpcSystem.Environment ground = ground(world, rides);
        NpcSystem npcs = new NpcSystem(ground);
        RideSystem.Vehicle bike = rides.vehicles[0];
        NpcSystem.Actor courier = npcs.find(npcs.spawn(NpcSystem.Kind.RIVAL, bike.x - 2f, bike.z, bike.heading, 0));
        CourierCyclist rider = new CourierCyclist(world, rides, npcs, ground);
        check(courier != null && rider.mount(courier, bike.x, bike.z), "courier boards a fleet bicycle");
        Runner hero = new Runner(world);
        hero.x = bike.x + 4f * (float) Math.sin(bike.heading);
        hero.z = bike.z - 4f * (float) Math.cos(bike.heading);
        hero.y = ground.floor(hero.x, hero.z);
        int[] hit = {0, 0};
        for (int t = 0; t < 140 && courier.onBicycle; t++)
            rider.step(1f / 60f, hero, true, (damage, x, z) -> hit[0]++);
        check(hit[0] == 1 && !courier.onBicycle && rider.bicycleFor(courier) == null,
                "one bicycle contact followed by a dismount");
        for (int t = 0; t < 180 && hit[1] == 0; t++)
            npcs.step(1f / 60f, hero.x, hero.y, hero.z, true, 0f, 0f, true, (damage, x, z) -> hit[1]++);
        check(hit[1] == 1, "the same courier attacks on foot after dismounting");
        RideCheck.atDoor(world, hero, bike);
        check(rides.interact(hero) && rides.active == bike, "Denis can mount the released courier bicycle");
        System.out.println("One bicycle hit, safe dismount, foot attack and player remount OK");
    }

    private static void warnWithoutTrapping() throws Exception {
        World world = RideCheck.fixture("");
        RideSystem rides = new RideSystem(world);
        NpcSystem.Environment ground = ground(world, rides);
        NpcSystem npcs = new NpcSystem(ground);
        RideSystem.Vehicle bike = rides.vehicles[0];
        NpcSystem.Actor courier = npcs.find(npcs.spawn(NpcSystem.Kind.RIVAL, bike.x - 2f, bike.z, bike.heading, 0));
        CourierCyclist rider = new CourierCyclist(world, rides, npcs, ground);
        check(rider.mount(courier, bike.x, bike.z), "courier boards before close warning");
        Runner hero = new Runner(world);
        hero.x = bike.x + 1.20f * (float) Math.sin(bike.heading);
        hero.z = bike.z - 1.20f * (float) Math.cos(bike.heading);
        hero.y = ground.floor(hero.x, hero.z);
        for (int t = 0; t < 90 && courier.onBicycle; t++) {
            rider.step(1f / 60f, hero, true, (damage, x, z) -> { });
            check(!rides.overlapsParked(hero.x, hero.z, .28f), "bike leaves the near pedestrian room to move");
        }
        check(!courier.onBicycle, "close contact initiates a safe foot pursuit");
        System.out.println("Close cyclist warning and dismount leave Denis's footprint free");
    }
}
