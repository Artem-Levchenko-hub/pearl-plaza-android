package ru.pearl.walk;

import android.content.Context;
import java.util.Arrays;
import java.util.Locale;

/** Exercises the normal mount, drive and save paths with the parked motorcycles. */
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

    public static void main(String[] args) throws Exception {
        parking();
        acceleration();
        thinBarrier();
        districtRoad();
        System.out.println("Motorcycle parking, dismount, older save and thin barrier checks passed.");
    }
}
