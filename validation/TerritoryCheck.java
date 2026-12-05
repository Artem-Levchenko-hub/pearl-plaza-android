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
        patrolChallengesPlayerBesideRoute();
        guardBlocksWalking();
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
            int guards = 0, walkers = 0, mounted = 0;
            int sectors = 0;
            EnumSet<RideSystem.Kind> kinds = EnumSet.noneOf(RideSystem.Kind.class);
            RideSystem.Vehicle[] group = new RideSystem.Vehicle[4];
            NpcSystem.Actor[] foot = new NpcSystem.Actor[6];
            NpcSystem.Actor defender = null;
            for (int slot = 0; slot < NpcSystem.CAPACITY; slot++) {
                NpcSystem.Actor rival = npcs.actorAt(slot);
                if (rival == null) continue;
                RideSystem.Vehicle ride = couriers.bicycleFor(rival);
                float dx = rival.x - site.x, dz = rival.z - site.z;
                if (ride == null && dx * dx + dz * dz < 14f * 14f) {
                    guards++;
                    defender = rival;
                } else if (ride == null) {
                    check(walkers < foot.length, "foot-patrol budget exhausted");
                    foot[walkers++] = rival;
                    sectors |= 1 << ((dx > 0 ? 1 : 0) + (dz > 0 ? 2 : 0));
                } else {
                    check(mounted < group.length, "courier budget exhausted");
                    group[mounted++] = ride;
                    kinds.add(ride.kind);
                }
            }
            check(guards == 6, "six guards must be physically near the repaint sign at " + site.name + ", found " + guards);
            check(walkers == 6 && sectors == 15, "foot patrols cover four parts of " + site.name);
            check(mounted == 4 && kinds.equals(EnumSet.of(RideSystem.Kind.BICYCLE,
                    RideSystem.Kind.SCOOTER, RideSystem.Kind.MOTORCYCLE)), "four independent mounted patrols at " + site.name);
            float[] travelled = new float[group.length], x = new float[group.length], z = new float[group.length];
            float[] distanceOnFoot = new float[foot.length], footX = new float[foot.length], footZ = new float[foot.length];
            for (int frame = 0; frame < 1200; frame++) {
                for (int rider = 0; rider < group.length; rider++) {
                    x[rider] = group[rider].x;
                    z[rider] = group[rider].z;
                }
                couriers.update(.05f, hero, true, false, (damage, hitX, hitZ) -> { });
                for (int walker = 0; walker < foot.length; walker++) {
                    footX[walker] = foot[walker].x;
                    footZ[walker] = foot[walker].z;
                }
                npcs.step(.05f, hero.x, hero.y, hero.z, false, 0f, 0f, true, (damage, hitX, hitZ) -> { });
                for (int walker = 0; walker < foot.length; walker++) {
                    NpcSystem.Actor actor = foot[walker];
                    check(TerritorySystem.nearest(actor.x, actor.z, TerritorySystem.ACTIVE_RANGE) == i,
                            "a foot patrol crossed the zone border at " + site.name);
                    distanceOnFoot[walker] += (float) Math.hypot(actor.x - footX[walker], actor.z - footZ[walker]);
                }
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
            for (int walker = 0; walker < foot.length; walker++) {
                NpcSystem.Actor actor = foot[walker];
                check(distanceOnFoot[walker] > 14f, "foot patrol stalled at " + site.name + " near " + actor.x + ", " + actor.z);
            }
            defeat(npcs, foot[0], hero);
            couriers.update(.05f, hero, true, false, (amount, hitX, hitZ) -> { });
            check(couriers.progress.remaining(i) == 6, "a patrol defeat doesn't count at a repaint point");
            defeat(npcs, defender, hero);
            couriers.update(.05f, hero, true, false, (amount, hitX, hitZ) -> { });
            check(couriers.progress.remaining(i) == 5, "a defeated defender counts at the repaint point");
        }
        couriers.update(.02f, hero, false, false, (damage, x, z) -> { });
        for (int i = 0; i < NpcSystem.CAPACITY; i++) check(npcs.actorAt(i) == null, "disabling the mode releases guards");
        System.out.println("All three repaint points have six guards and ten moving patrols across their own zones");
    }

    private static void defeat(NpcSystem npcs, NpcSystem.Actor actor, Runner hero) {
        check(npcs.applyContact(actor.id, actor.x - 1f, actor.z), "first contact hits the courier");
        for (int frame = 0; frame < 15; frame++) npcs.step(.05f, hero.x, hero.y, hero.z, false);
        check(npcs.applyContact(actor.id, actor.x - 1f, actor.z), "second contact hits the courier");
    }

    private static void patrolChallengesPlayerBesideRoute() throws Exception {
        World world = RideCheck.fixture("");
        GrishaMotorcycles.Circuit route = new GrishaMotorcycles.Circuit(3.5f, 1.1f, new float[][] {
                {-48f,498f}, {-48f,520f}, {-62f,520f}, {-62f,498f}
        });
        GrishaMotorcycles.RoadPose pose = new GrishaMotorcycles.RoadPose();
        route.place(2f, pose);
        RideSystem rides = new RideSystem(world, new World.VehicleSpawn[]{
                new World.VehicleSpawn(7001, "motorcycle", 0, pose.x, pose.z, pose.heading)
        });
        NpcSystem.Environment ground = ground(world, rides);
        NpcSystem npcs = new NpcSystem(ground);
        RideSystem.Vehicle bike = rides.availableCourierRide(7001);
        float sideX = (float) Math.cos(pose.heading), sideZ = (float) Math.sin(pose.heading);
        NpcSystem.Actor courier = npcs.find(npcs.spawn(NpcSystem.Kind.RIVAL,
                pose.x - 1.1f * sideX, pose.z - 1.1f * sideZ, pose.heading, 0));
        CourierCyclist patrol = new CourierCyclist(world, rides, npcs, ground);
        check(courier != null && patrol.mountPatrol(courier, bike, route), "courier starts on the road");
        Runner hero = new Runner(world);
        hero.x = bike.x - 4.9f * sideX;
        hero.z = bike.z - 4.9f * sideZ;
        hero.y = ground.floor(hero.x, hero.z);
        int[] hits = {0};
        NpcSystem.HeroDamage damage = (amount, x, z) -> hits[0]++;
        for (int frame = 0; frame < 240 && hits[0] == 0; frame++) {
            patrol.step(.025f, hero, true, damage);
            npcs.step(.025f, hero.x, hero.y, hero.z, true, 0f, 0f, true, damage);
        }
        check(!bike.courier && hits[0] == 1, "a patrol dismounts and attacks a player standing beside the road");
    }

    private static void guardBlocksWalking() throws Exception {
        World world = RideCheck.fixture("");
        RideSystem rides = new RideSystem(world);
        NpcSystem npcs = new NpcSystem(ground(world, rides));
        TerritorySystem.Site site = TerritorySystem.site(0);
        int id = npcs.spawn(NpcSystem.Kind.RIVAL, site.x, site.z, 0f, 0);
        check(id >= 0, "clear guard position");
        npcs.assignCourier(id, site, null, 0);
        Runner hero = new Runner(world);
        hero.x = site.x + .6f;
        hero.z = site.z;
        hero.y = world.floor(hero.x, hero.z);
        hero.vx = 1.1f;
        npcs.blockCourierWalker(hero, site.x - .8f, site.z);
        check(Math.abs(hero.x - (site.x - NpcSystem.RADIUS - Runner.RADIUS)) < .01f && Math.abs(hero.vx) < .01f,
                "a guard blocks a pass through its body at walking speed");
        float blockedX = hero.x;
        hero.x = site.x - 1f;
        hero.vx = -1f;
        npcs.blockCourierWalker(hero, blockedX, site.z);
        check(hero.x < blockedX && hero.vx == -1f, "Denis can back away from the guard");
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
