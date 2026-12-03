package ru.pearl.walk;

import android.content.Context;
import java.util.Arrays;
import java.util.Locale;

/** Exercises motorcycle controls and impacts through the normal simulation paths. */
public final class MotorcycleCheck {
    private static final float DT = 1f / 120f;

    private static RideSystem.Vehicle motorcycle(RideSystem rides) {
        return Arrays.stream(rides.vehicles).filter(v -> v.kind == RideSystem.Kind.MOTORCYCLE)
                .findFirst().orElseThrow(() -> new AssertionError("No rideable motorcycle at the Grisha parking lot"));
    }

    private static void check(boolean condition, String description) {
        if (!condition) throw new AssertionError(description);
    }

    private static void at(World world, Runner runner, float x, float z) {
        runner.x = x;
        runner.z = z;
        runner.y = world.floor(x, z);
        runner.grounded = true;
    }

    private static void parking() throws Exception {
        World world = new World(new Context());
        RideSystem fleet = new RideSystem(world);
        check(fleet.motorcycles.length == 46, "The whole parking lot is rideable");
        RideSystem.Vehicle bike = motorcycle(fleet);
        Runner denis = new Runner(world);
        at(world, denis, -593.84f, 278.76f);
        check(fleet.nearby(denis) == bike && fleet.interact(denis) && fleet.active == bike,
                "Walk up to the first parked bike and mount it through the standard action");
        check(Math.hypot(bike.x - denis.x, bike.z - denis.z) < .001f,
                "Denis rides on the bike he approached");
        check(fleet.interact(denis) && fleet.active == null && world.walkable(denis.x, denis.z, denis.y)
                && !fleet.overlapsParked(denis.x, denis.z, .28f), "A stopped bike permits a clear dismount");
        float[] fullSave = fleet.snapshot();
        float[] olderSave = Arrays.copyOf(fullSave, fullSave.length - 46 * 5);
        RideSystem migrated = new RideSystem(world);
        migrated.restore(olderSave, denis);
        RideSystem.Vehicle parked = motorcycle(migrated);
        check(Math.hypot(parked.x - bike.homeX, parked.z - bike.homeZ) < .01f
                && migrated.active == null, "Earlier saves acquire default motorcycles");
    }

    private static void acceleration() throws Exception {
        World world = RideCheck.fixture("", "", "[7040,\"motorcycle\",11214632,0,220,0]");
        RideSystem rides = new RideSystem(world);
        RideSystem.Vehicle bike = motorcycle(rides);
        Runner denis = new Runner(world);
        at(world, denis, 1.1f, 220);
        check(rides.interact(denis) && rides.active == bike, "Mount the road-test motorcycle");
        float peak = 0f;
        for (int frame = 0; frame < 8 * 120; frame++) {
            rides.step(denis, 0, 1, false, DT);
            peak = Math.max(peak, bike.groundSpeed() * 3.6f);
        }
        check(peak >= 100f && peak <= 110.01f && 220 - bike.z > 90f,
                "Full throttle must really move the motorcycle at 100–110 km/h, got " + peak);
        check(!rides.interact(denis) && rides.active == bike, "Cannot step off a moving bike");

        float initialHeading = bike.heading, previousHeading = initialHeading;
        for (int frame = 0; frame < 54; frame++) {
            rides.step(denis, 1, 1, false, DT);
            float lateral = Math.abs((bike.heading - previousHeading) * bike.groundSpeed() / DT);
            check(lateral < 8.7f, "A fast corner must be limited by grip, got " + lateral);
            previousHeading = bike.heading;
        }
        check(bike.heading - initialHeading > .05f && bike.lean < -.19f,
                "A high-speed steering input produces a controlled bank and turn");
        for (int frame = 0; frame < 4 * 120; frame++) rides.step(denis, 0, 0, true, DT);
        check(bike.groundSpeed() == 0f && rides.fits(bike, bike.x, bike.z, bike.heading),
                "Braking stops the bike on a valid pose");
        for (float joint : rides.riderPose()) check(Float.isFinite(joint), "Riding pose stays finite");

        RideSystem reloaded = new RideSystem(world);
        reloaded.restore(rides.snapshot(), denis);
        check(reloaded.active != null && reloaded.active.id == bike.id
                && Math.hypot(reloaded.active.x - bike.x, reloaded.active.z - bike.z) < .001f,
                "Reload restores Denis on the same motorcycle in its new position");
        System.out.printf(Locale.ROOT, "Motorcycle top %.1f km/h, steering, brakes and mounted save OK%n", peak);
    }

    private static void thinBarrier() throws Exception {
        World world = RideCheck.fixture(RideCheck.box(0, 100, 8, .055f), "",
                "[7041,\"sport_motorcycle\",2378852,0,109,0]");
        RideSystem rides = new RideSystem(world);
        RideSystem.Vehicle bike = motorcycle(rides);
        Runner denis = new Runner(world);
        at(world, denis, 1.1f, 109);
        check(rides.interact(denis), "Mount the sport motorcycle");
        bike.speed = 110f / 3.6f;
        float closest = bike.z;
        for (int frame = 0; frame < 100; frame++) {
            rides.step(denis, 0, 1, false, DT);
            closest = Math.min(closest, bike.z);
            check(rides.fits(bike, bike.x, bike.z, bike.heading), "No tunnelling through a thin barrier");
        }
        check(closest >= 101.109f && closest < 101.16f && bike.groundSpeed() < .4f,
                "Contact should occur at the front tip of the chassis, got " + closest);
    }

    private static void districtRoad() throws Exception {
        World world = new World(new Context());
        RideSystem rides = new RideSystem(world);
        RideSystem.Vehicle bike = motorcycle(rides);
        WaterSystem water = new WaterSystem(world, world.waterData, rides::overlapsVehicles);
        Runner denis = new Runner(world);
        // Northeast lane of Admiral Cherokova Street, OSM way 792948440.
        float startX = -598.9866f, startZ = 211.7956f;
        bike.x = startX;
        bike.z = startZ;
        bike.heading = .76278f;
        bike.settle(world);
        at(world, denis, startX + .82f, startZ + .79f);
        check(rides.interact(denis) && rides.active == bike, "Mount on the straight Cherokova lane");
        int step = 0;
        while (step < 7 * 120 && bike.groundSpeed() * 3.6f < 109.99f) {
            rides.step(denis, 0, 1, false, DT, water);
            step++;
        }
        float kph = bike.groundSpeed() * 3.6f;
        float metres = (float)Math.hypot(bike.x - startX, bike.z - startZ);
        check(kph >= 109.99f && metres > 85f && metres < 120f,
                "Achieve the advertised speed on the baked road, got " + kph + " after " + metres + " m");
        for (int frame = 0; frame < 4 * 120; frame++) rides.step(denis, 0, 0, true, DT, water);
        check(bike.groundSpeed() == 0f && !water.ownsRunner() && rides.interact(denis),
                "Brake and stop back on foot entirely within the test road");
        System.out.printf(Locale.ROOT, "Cherokova road: %.1f km/h in %.2f s over %.2f m before braking%n",
                kph, step * DT, metres);
    }

    private static NpcSystem.Environment ground(World world, RideSystem rides) {
        return new NpcSystem.Environment() {
            final World.Contact contact = new World.Contact();

            @Override public float floor(float x, float z) { return world.floor(x, z); }
            @Override public boolean canOccupy(float x, float z, float radius, float y) {
                return world.walkable(x, z, y) && !world.solidAt(x, z, radius, y + .4f)
                        && !rides.overlapsParked(x, z, radius);
            }
            @Override public float bodyFloor(float x, float z, float top, float radius) {
                return world.floorBelow(x, z, top, radius);
            }
            @Override public boolean bodyClear(float x, float y, float z, float radius) {
                return bodyClear(x, y, z, radius, null);
            }
            @Override public boolean bodyClear(float x, float y, float z, float radius, RideSystem.Vehicle exempt) {
                return !world.contactHeight(x, z, radius, y - radius + .026f, y - radius, y + radius, contact)
                        && !rides.vehicleSolidAt(x, z, radius, y, exempt);
            }
            @Override public boolean lineClear(float x, float y, float z, float tx, float ty, float tz) {
                int samples = Math.max(1, (int)Math.ceil(Math.hypot(tx - x, tz - z) / .15f));
                for (int sample = 1; sample <= samples; sample++) {
                    float t = (float)sample / samples;
                    float px = x + (tx - x) * t, py = y + (ty - y) * t, pz = z + (tz - z) * t;
                    if (world.solidAt(px, pz, .08f, py) || rides.vehicleSolidAt(px, pz, .08f, py)) return false;
                }
                return true;
            }
        };
    }

    private static final class Patrol {
        final World world;
        final RideSystem rides;
        final NpcSystem npcs;
        final CourierCyclist courier;
        final NpcSystem.Actor actor;
        final RideSystem.Vehicle bike;
        final Runner denis;

        Patrol(String obstacles) throws Exception {
            world = RideCheck.fixture(obstacles);
            GrishaMotorcycles.Circuit route = new GrishaMotorcycles.Circuit(3.5f, 1.1f, new float[][] {
                    {40f, 110f}, {40f, 134f}, {25f, 134f}, {25f, 110f}
            });
            GrishaMotorcycles.RoadPose pose = new GrishaMotorcycles.RoadPose();
            route.place(2f, pose);
            rides = new RideSystem(world, new World.VehicleSpawn[] {
                    new World.VehicleSpawn(7041, "sport_motorcycle", 2378852, pose.x, pose.z, pose.heading)
            });
            NpcSystem.Environment ground = ground(world, rides);
            npcs = new NpcSystem(ground, rides);
            rides.pedestrianContacts = npcs::drivenCarSweep;
            actor = npcs.find(npcs.spawn(NpcSystem.Kind.RIVAL, pose.x + 1.1f, pose.z, pose.heading, 0));
            bike = rides.availableCourierRide(7041);
            courier = new CourierCyclist(world, rides, npcs, ground);
            check(actor != null && courier.mountPatrol(actor, bike, route), "Courier boards the test motorcycle");
            denis = new Runner(world);
            for (int frame = 0; frame < 12; frame++) courier.step(DT, denis, false, (damage, x, z) -> {});
            check(bike.speed > 2f && actor.onBicycle, "Courier is already driving at contact");
        }

        void step() {
            rides.stepUnoccupied(DT);
            courier.step(DT, denis, false, (damage, x, z) -> {});
            npcs.step(DT, denis.x, denis.y, denis.z, false);
        }
    }

    private static void struckPatrolRider() throws Exception {
        Patrol patrol = new Patrol("");
        RideSystem.Vehicle bike = patrol.bike;
        Runner denis = patrol.denis;
        at(patrol.world, denis, bike.x + 1.02f, bike.z);
        denis.heading = -(float)Math.PI * .5f;
        float x = bike.x, z = bike.z;
        HeroMelee melee = new HeroMelee();
        melee.attack();
        check(melee.advance(.15f, true, denis, patrol.npcs::punchRival),
                "Denis's animated punch reaches the moving rider above the bike body");
        check(!patrol.actor.onBicycle && !bike.courier && patrol.courier.bicycleFor(patrol.actor) == null
                        && patrol.actor.reactingToImpact(),
                "A direct punch ejects the courier immediately");
        for (int i = 0; i < 42; i++) patrol.step();
        check(Math.hypot(bike.x - x, bike.z - z) > .30f
                        && patrol.actor.ragdoll != null && patrol.actor.ragdoll.active()
                        && Math.hypot(patrol.actor.ragdoll.x() - bike.x, patrol.actor.ragdoll.z() - bike.z) > .32f,
                "The unmanned bike carries momentum while the rider tumbles independently");
    }

    private static void runningBump(boolean fast) throws Exception {
        Patrol patrol = new Patrol("");
        RideSystem.Vehicle bike = patrol.bike;
        Runner denis = patrol.denis;
        float oldX = bike.x + .74f;
        at(patrol.world, denis, bike.x + .68f, bike.z + .39f);
        denis.vx = fast ? -5.5f : -.70f;
        patrol.rides.guardWalker(denis, oldX, denis.z);
        check(fast ? !bike.courier && patrol.actor.reactingToImpact() : bike.courier && patrol.actor.onBicycle,
                fast ? "A committed running bump knocks the rider off" : "A light side brush leaves the rider seated");
        check(denis.x >= bike.x + .73f, "The bike still blocks Denis's foot movement");
    }

    private static void carHitsPatrol() throws Exception {
        Patrol patrol = new Patrol("");
        RideSystem.Vehicle bike = patrol.bike, car = patrol.rides.vehicles[2];
        Runner denis = patrol.denis;
        car.x = bike.x - 5f;
        car.z = bike.z;
        car.heading = (float)Math.PI * .5f;
        car.settle(patrol.world);
        RideCheck.atDoor(patrol.world, denis, car);
        check(patrol.rides.interact(denis) && patrol.rides.active == car, "Denis drives the test car");
        car.speed = 11f;
        float x = bike.x;
        for (int i = 0; i < 90 && bike.courier; i++) {
            patrol.rides.step(denis, 0f, 1f, false, DT);
            patrol.step();
        }
        check(!bike.courier && !patrol.actor.onBicycle && patrol.actor.reactingToImpact(),
                "A driven car's normal impact ejects the motorcycle rider");
        for (int i = 0; i < 30; i++) patrol.step();
        check(bike.x > x + .25f && car.x < bike.x - 1f, "The impact moves the bike without chassis penetration");
    }

    private static void barrierLimitsImpact() throws Exception {
        Patrol occluded = new Patrol(RideCheck.box(40.73f, 116f, .09f, 12f));
        Runner denis = occluded.denis;
        at(occluded.world, denis, occluded.bike.x + 1.06f, occluded.bike.z);
        denis.heading = -(float)Math.PI * .5f;
        check(!occluded.npcs.punchRival(denis, 1.11f, 9) && occluded.actor.onBicycle,
                "A wall blocks a close strike at rider height");

        Patrol inLane = new Patrol(RideCheck.box(39.28f, 116f, .10f, 12f));
        denis = inLane.denis;
        at(inLane.world, denis, inLane.bike.x + 1.04f, inLane.bike.z);
        denis.heading = -(float)Math.PI * .5f;
        denis.y += 2.5f;
        check(!inLane.npcs.punchRival(denis, 1.11f, 9) && inLane.actor.onBicycle,
                "An actor below the player's floor cannot be struck");
        denis.y -= 2.5f;
        check(inLane.npcs.punchRival(denis, 1.11f, 9), "A same-floor strike ejects the rider toward the wall");
        for (int frame = 0; frame < 360; frame++) {
            inLane.step();
            check(inLane.rides.fits(inLane.bike, inLane.bike.x, inLane.bike.z, inLane.bike.heading),
                    "The sliding bike stays outside the wall");
            if (inLane.actor.ragdoll.active()) {
                check(inLane.actor.ragdoll.x() > 39.32f && inLane.actor.ragdoll.y() >= 0f,
                        "The fallen body stays on the original side of the wall and above the pavement");
            }
        }
        check(!inLane.actor.reactingToImpact() && inLane.world.walkable(inLane.actor.x, inLane.actor.z, inLane.actor.y)
                        && !inLane.rides.overlapsParked(inLane.actor.x, inLane.actor.z, NpcSystem.RADIUS),
                "After a fall the rider comes to rest on a clear supported point: " + inLane.actor.x + "," + inLane.actor.z
                        + " next to bike " + inLane.bike.x + "," + inLane.bike.z);
    }

    private static void ambientTraffic() throws Exception {
        World world = new World(new Context());
        RideSystem rides = new RideSystem(world);
        NpcSystem npcs = new NpcSystem(ground(world, rides), rides);
        GrishaMotorcycles traffic = new GrishaMotorcycles(world);
        int saveLength = rides.snapshot().length;
        traffic.connectTraffic(rides, npcs);
        Runner denis = new Runner(world);
        at(world, denis, -559f, 276f);
        traffic.advance(0f, 0f, denis);
        int moving = 0;
        float[] starts = new float[traffic.traffic.length];
        for (int i = 0; i < starts.length; i++) starts[i] = traffic.traffic[i].x;
        for (int frame = 0; frame < 180; frame++) traffic.advance(DT, DT, denis);
        for (int i = 0; i < starts.length; i++) {
            if (Math.abs(traffic.traffic[i].x - starts[i]) > 1f) moving++;
        }
        check(moving >= 5, "The district's existing circuits still carry multiple moving riders, got " + moving);
        GrishaMotorcycles.Bike target = null;
        for (GrishaMotorcycles.Bike bike : traffic.traffic) {
            if (!bike.mounted() || bike.vehicle.groundSpeed() < 3f) continue;
            for (int side : new int[] {1, -1}) {
                float x = bike.x + side * (float)Math.cos(bike.heading) * 1.02f;
                float z = bike.z + side * (float)Math.sin(bike.heading) * 1.02f;
                at(world, denis, x, z);
                if (Math.abs(denis.y - bike.y) > .25f || !world.walkable(x, z, denis.y)
                        || !ground(world, rides).lineClear(x, denis.y + 1.36f, z, bike.x, bike.y + 1.36f, bike.z)) continue;
                denis.heading = (float)Math.atan2(bike.x - x, z - bike.z);
                target = bike;
                break;
            }
            if (target != null) break;
        }
        check(target != null && rides.overlapsVehicles(target.x, target.z, .20f, target.y) && rides.nearby(denis) == null,
                "A live ambient motorcycle has a physical footprint without appearing as a parked ride");
        float x = target.x, z = target.z;
        check(npcs.punchRival(denis, 1.11f, 9) && !target.mounted() && target.rider.reactingToImpact(),
                "Denis can knock a real Grisha-road rider off the visible motorcycle");
        for (int frame = 0; frame < 50; frame++) {
            traffic.advance(DT, DT, denis);
            rides.stepUnoccupied(DT);
            npcs.step(DT, denis.x, denis.y, denis.z, false);
        }
        check(Math.hypot(target.vehicle.x - x, target.vehicle.z - z) > .20f
                        && Math.hypot(target.rider.ragdoll.x() - target.vehicle.x, target.rider.ragdoll.z() - target.vehicle.z) > .24f,
                "The ambient bike stops following the circuit and moves separately from its rider");
        check(rides.snapshot().length == saveLength, "Transient traffic does not alter the saved parked fleet");
    }

    private static void residentTrip() throws Exception {
        Context context = new Context();
        World world = new World(context);
        RideSystem rides = new RideSystem(world);
        WaterSystem water = new WaterSystem(world, world.waterData, rides::overlapsVehicles);
        rides.setResidentWater(water);
        NpcSystem npcs = new NpcSystem(ground(world, rides), rides);
        NpcMobility mobility = new NpcMobility(world, rides, water, npcs, new NpcDriveNavigation(world, water, context));
        npcs.setMobility(mobility);
        RideSystem.Vehicle bike = motorcycle(rides);
        bike.x = -598.9866f;
        bike.z = 211.7956f;
        bike.heading = .76278f;
        bike.settle(world);
        float doorX = RideSystem.residentDoorX(bike, false), doorZ = RideSystem.residentDoorZ(bike, false);
        NpcSystem.Actor resident = npcs.find(npcs.spawn(NpcSystem.Kind.HUMAN, doorX, doorZ, bike.heading, 0));
        check(resident != null, "A resident can approach the motorcycle on the Cherokova road");
        Runner denis = new Runner(world);
        at(world, denis, doorX - 2.4f, doorZ + 2.2f);
        mobility.startAutonomous(resident, NpcAgency.Action.RIDE_MOTORCYCLE, denis.x, denis.z);
        check(resident.mobilityTrip != null && resident.mobilityTrip.vehicle == bike,
                "A resident reserves a motorcycle through autonomous road planning");
        for (int frame = 0; frame < 2400 && (resident.residentRide == null || bike.groundSpeed() < 3f); frame++)
            mobility.step(denis, DT, true);
        check(resident.residentRide == bike && bike.groundSpeed() >= 3f, "The resident is actively driving");
        at(world, denis, bike.x + (float)Math.cos(bike.heading) * 1.01f, bike.z + (float)Math.sin(bike.heading) * 1.01f);
        denis.heading = (float)Math.atan2(bike.x - denis.x, denis.z - bike.z);
        check(npcs.punchRival(denis, 1.11f, 9), "A close contact reaches the resident rider");
        check(resident.mobilityTrip == null && resident.residentRide == null && !rides.residentDriving(bike)
                        && resident.reactingToImpact() && bike.groundSpeed() > .20f,
                "The autonomous trip stops immediately and the released motorcycle retains momentum");
        float x = bike.x, z = bike.z;
        for (int frame = 0; frame < 48; frame++) {
            rides.stepUnoccupied(DT);
            npcs.step(DT, denis.x, denis.y, denis.z, false);
            mobility.step(denis, DT, true);
        }
        check(Math.hypot(bike.x - x, bike.z - z) > .20f && resident.ragdoll.active(),
                "Autonomous drive updates do not recover the bike or snap the rider back into the seat");
    }

    public static void main(String[] args) throws Exception {
        parking();
        acceleration();
        thinBarrier();
        districtRoad();
        System.out.println("Motorcycle parking, dismount, older save and thin barrier checks passed.");
        struckPatrolRider();
        runningBump(false);
        runningBump(true);
        carHitsPatrol();
        barrierLimitsImpact();
        ambientTraffic();
        residentTrip();
        System.out.println("Motorcycle punches, running bumps, car collisions, limited impacts and rider release checks passed.");
    }
}
