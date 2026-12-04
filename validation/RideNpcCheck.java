package ru.pearl.walk;

import java.util.Arrays;

final class RideNpcCheck {
    private static final float DT = 1f / 120f;

    private static void require(boolean condition, String message) {
        if (!condition) throw new AssertionError(message);
    }

    private static void position(World w, RideSystem.Vehicle v, float x, float z, float heading) {
        v.x = x;
        v.z = z;
        v.y = w.floor(x, z);
        v.heading = heading;
        v.settle(w);
    }

    private static void atDoor(World w, Runner r, RideSystem.Vehicle v, boolean passenger) {
        r.x = RideSystem.residentDoorX(v, passenger);
        r.z = RideSystem.residentDoorZ(v, passenger);
        r.y = w.floorNear(r.x, r.z, v.y);
    }

    private static void ownershipIsExclusive() throws Exception {
        World w = RideCheck.fixture("");
        RideSystem rides = new RideSystem(w);
        RideSystem.Vehicle bicycle = rides.vehicles[0], car = rides.vehicles[2];
        position(w, bicycle, 0f, 110f, 0f);
        position(w, car, 12f, 110f, 0f);
        Runner walker = new Runner(w);
        atDoor(w, walker, bicycle, false);
        require(rides.residentRideAvailable(bicycle) && rides.reserveResidentRide(bicycle) == bicycle,
                "a resident can reserve a parked bicycle from the original fleet");
        require(rides.active == null && !rides.residentRideAvailable(bicycle) && rides.reserveResidentRide(bicycle) == null,
                "reservation has no side effect on the player's controls");
        require(rides.availableCourierRide(bicycle.id) == null && rides.reserveCourierBike(bicycle.x, bicycle.z, 2f) == null,
                "a courier cannot take the resident bicycle");
        require(rides.nearby(walker) == null && !rides.interact(walker), "walker cannot take over the resident's bicycle");
        rides.releaseResidentRide(bicycle);
        require(rides.reserveCourierBike(bicycle.x, bicycle.z, 2f) == bicycle && rides.reserveResidentRide(bicycle) == null,
                "courier ownership excludes the resident");
        rides.releaseCourierBike(bicycle);
        require(rides.interact(walker) && rides.active == bicycle && rides.reserveResidentRide(bicycle) == null,
                "the player can still ride normally and exclude the resident");
        require(rides.interact(walker) && rides.active == null, "normal player exit still works");
        RideSystem other = new RideSystem(w);
        require(other.reserveResidentRide(car) == null, "a vehicle belongs to one fleet instance");
    }

    private static void everyRideUsesSteeringAndBrake() throws Exception {
        World w = RideCheck.fixture("", "", "[87,\"motorcycle\",0,40,115,0]");
        for (RideSystem.Kind kind : RideSystem.Kind.values()) {
            RideSystem rides = new RideSystem(w);
            RideSystem.Vehicle v = Arrays.stream(rides.vehicles).filter(vehicle -> vehicle.kind == kind).findFirst().orElseThrow();
            position(w, v, 0f, 112f, 0f);
            require(rides.reserveResidentRide(v) == v, "available " + kind);
            for (int frame = 0; frame < 260; frame++) {
                rides.stepResidentRide(v, .36f, .34f, false, DT, null);
                require(rides.active == null && rides.fits(v, v.x, v.z, v.heading), "resident uses the shared dry footprint " + kind);
            }
            require(v.x > .10f && v.z < 111f && v.heading > .08f && v.spin != 0f,
                    "the actual chassis drives and steers " + kind + " at " + v.x + "," + v.z + " heading " + v.heading);
            if (kind == RideSystem.Kind.BICYCLE) require(v.pedal != 0f, "bicycle crank follows the travelled distance");
            if (kind == RideSystem.Kind.MOTORCYCLE) require(v.rearSpin != 0f, "motorcycle rear wheel turns independently");
            float[] pose = new float[32];
            rides.residentRiderPose(v, pose);
            for (float channel : pose) require(Float.isFinite(channel), "finite resident rider pose " + kind);
            for (int frame = 0; frame < 520; frame++) rides.stepResidentRide(v, 0f, 0f, true, DT, null);
            require(v.groundSpeed() == 0f, "ordinary brakes stop " + kind);
            if (kind == RideSystem.Kind.MOTORCYCLE) require(v.brakeLight == 1f, "resident motorcycle shares the brake-light state");
            rides.releaseResidentRide(v);
            require(rides.residentRideAvailable(v) && !rides.residentDriving(v), "released ride returns to the same fleet");
        }
    }

    private static void carSweepsAndStopsAtAnObstacle() throws Exception {
        World w = RideCheck.fixture(RideCheck.box(0f, 101f, 20f, .06f));
        RideSystem rides = new RideSystem(w);
        RideSystem.Vehicle v = rides.vehicles[2];
        position(w, v, 0f, 108f, 0f);
        require(rides.reserveResidentRide(v) == v, "car starts on a clear footprint");
        int[] callbacks = new int[3];
        float[] largestImpact = {0f};
        rides.pedestrianContacts = (car, x, y, z, heading, dt) -> {
            require(car == v && dt == DT, "resident commits the same pedestrian separation callback");
            callbacks[0]++;
            return true;
        };
        rides.impactListener = new RideSystem.ImpactListener() {
            public void moved(RideSystem.Vehicle vehicle, float x, float y, float z, float heading, float dt) {
                require(vehicle == v && dt == DT, "resident reports the true committed substep");
                callbacks[1]++;
            }

            public void collided(RideSystem.Vehicle vehicle, RideSystem.Vehicle other, World.Solid obstacle,
                                 float x, float y, float z, float nx, float nz, float closing) {
                require(vehicle == v && other == null && obstacle != null && closing >= .65f, "actual wall impact is surfaced");
                callbacks[2]++;
                largestImpact[0] = Math.max(largestImpact[0], closing);
            }
        };
        Runner walker = new Runner(w);
        walker.x = 0f;
        walker.z = 104.1f;
        walker.y = w.floor(walker.x, walker.z);
        for (int frame = 0; frame < 360; frame++) rides.stepResidentRide(v, 0f, 1f, false, DT, walker);
        require(v.groundSpeed() == 0f && v.z >= walker.z + v.model.length * .5f + .26f,
                "the moving chassis leaves space for Denis on foot");
        require(callbacks[2] == 0, "a safety stop is not reported as a physical wall hit");
        float stopped = v.z;
        for (int frame = 0; frame < 400; frame++) {
            rides.stepResidentRide(v, 0f, 1f, false, DT, null);
            require(v.z > 103.08f && rides.fits(v, v.x, v.z, v.heading), "swept car cannot cross a thin wall");
        }
        require(v.z < stopped && callbacks[0] > 100 && callbacks[0] == callbacks[1] && callbacks[2] > 0 && largestImpact[0] > 2f,
                "passenger-free driving emits one pedestrian callback per committed move and resolves an impact");
    }

    private static void passengerFollowsTheRightSeatAndSavesOnFoot() throws Exception {
        World w = RideCheck.fixture("");
        RideSystem rides = new RideSystem(w);
        RideSystem.Vehicle car = rides.vehicles[2];
        Runner r = new Runner(w);
        position(w, car, 0f, 112f, .35f);
        atDoor(w, r, car, true);
        require(!rides.residentBoardable(car, r), "ordinary parked car is a player ride, not a resident passenger offer");
        require(rides.reserveResidentRide(car) == car, "car reserves for the resident driver");
        atDoor(w, r, car, false);
        require(rides.residentBoardable(car, r) && rides.boardResidentPassenger(car, r) && rides.active == car
                && rides.residentPassenger() && rides.residentDriving(car), "a clear left door boards the existing resident car");
        float originalZ = car.z, originalHeading = car.heading;
        for (int i = 0; i < 90; i++) rides.step(r, 1f, 1f, false, DT);
        require(car.z == originalZ && car.heading == originalHeading && car.speed == 0f, "passenger input cannot steer or accelerate");
        for (int i = 0; i < 180; i++) rides.stepResidentRide(car, .20f, .31f, false, DT, r);
        require(car.z < originalZ - .7f && car.heading > originalHeading && car.speed > 1f, "resident retains real control with a passenger");
        float dx = r.x - car.x, dz = r.z - car.z, c = (float)Math.cos(car.heading), s = (float)Math.sin(car.heading);
        require(Math.abs(c * dx + s * dz - .37f) < .001f && Math.abs(c * dz - s * dx + .12f) < .001f
                && r.y == car.y && r.heading == car.heading, "runner follows the actual right front seat as the car turns");
        require(rides.riderPose()[8] == 0f && rides.riderPose()[10] == 0f, "passenger pose is relative to its own seat anchor");
        float[] driver = new float[32];
        rides.residentRiderPose(car, driver);
        require(driver[8] < 0f && driver[10] < 0f && rides.riderPose()[16] != driver[16], "driver stays on the left with the wheel pose");
        require(!rides.exitResidentPassenger(r) && !rides.interact(r), "cannot leave a moving car");

        RideSystem reopened = new RideSystem(w);
        Runner saved = new Runner(w);
        saved.x = r.x;
        saved.y = r.y;
        saved.z = r.z;
        reopened.restore(rides.snapshot(), saved);
        RideSystem.Vehicle parked = reopened.vehicles[2];
        require(reopened.active == null && !reopened.residentPassenger() && reopened.residentRideAvailable(parked)
                && parked.x == car.x && parked.z == car.z, "save restores the fleet parked with no resident owner");
        require(w.walkable(saved.x, saved.z, saved.y) && !reopened.overlapsVehicles(saved.x, saved.z, .28f, saved.y),
                "the former passenger restores on a clear walkable point");

        for (int i = 0; i < 360; i++) rides.stepResidentRide(car, 0f, 0f, true, DT, r);
        require(rides.interact(r) && !rides.residentPassenger() && rides.active == null && rides.residentDriving(car)
                && !rides.overlapsVehicles(r.x, r.z, .28f, r.y), "safe exit leaves the car with its resident driver");
    }

    private static void oneClearDoorIsEnough() throws Exception {
        World w = RideCheck.fixture(RideCheck.box(1.45f, 110f, .12f, 5.5f));
        RideSystem rides = new RideSystem(w);
        RideSystem.Vehicle car = rides.vehicles[2];
        Runner r = new Runner(w);
        position(w, car, 0f, 110f, 0f);
        require(rides.reserveResidentRide(car) == car && rides.residentDoorClear(car, false) && !rides.residentDoorClear(car, true),
                "right doorway beside wall is blocked, left driver doorway is clear");
        float[] exit = new float[3];
        require(rides.npcPassengerExitFits(car, car.x, car.z, car.heading, car.y, exit)
                && exit[0] < -car.model.width * .5f && car.z == 110f,
                "navigation finds the clear side without moving the car");
        atDoor(w, r, car, true);
        require(!rides.boardResidentPassenger(car, r), "cannot board through an obstructed door");
        atDoor(w, r, car, false);
        require(rides.boardResidentPassenger(car, r) && rides.exitResidentPassenger(r) && r.x < 0f,
                "a passenger can enter and leave from the clear side");

        position(w, car, 0f, 110f, (float)Math.PI);
        require(!rides.residentDoorClear(car, false) && rides.residentDoorClear(car, true)
                && rides.npcDriverExitFits(car, car.x, car.z, car.heading, car.y),
                "a driver can exit on the other side when the driver door is blocked");
    }

    private static void blockedDoorsDoNotTransferControls() throws Exception {
        World w = RideCheck.fixture(RideCheck.box(1.45f, 110f, .12f, 5.5f)
                + "," + RideCheck.box(-1.45f, 110f, .12f, 5.5f));
        RideSystem rides = new RideSystem(w);
        RideSystem.Vehicle car = rides.vehicles[2];
        Runner r = new Runner(w);
        position(w, car, 0f, 118f, 0f);
        require(rides.reserveResidentRide(car) == car, "resident reserves the car outside the narrow dropoff");
        atDoor(w, r, car, true);
        require(rides.boardResidentPassenger(car, r), "same car can be boarded in the open");
        position(w, car, 0f, 110f, 0f);
        rides.step(r, 0f, 0f, true, DT);
        rides.releaseResidentRide(car);
        require(rides.residentPassenger() && !rides.residentDriving(car) && !rides.exitResidentPassenger(r),
                "a dropoff with both sides blocked stays seated when the resident driver leaves");
        for (int i = 0; i < 45; i++) rides.step(r, 1f, 1f, false, DT);
        require(car.x == 0f && car.z == 110f && car.speed == 0f, "abandoned occupied car remains unavailable to passenger controls");
        position(w, car, 0f, 118f, 0f);
        require(rides.exitResidentPassenger(r) && rides.residentRideAvailable(car), "safe egress releases the abandoned car back to the fleet");
    }

    private static void navigationProbeCanReuseItsOwnGround() throws Exception {
        World w = RideCheck.fixture(RideCheck.box(0f, 103f, 16f, .06f));
        RideSystem rides = new RideSystem(w);
        RideSystem.Vehicle car = rides.vehicles[2];
        position(w, car, 0f, 110f, 0f);
        RideSystem.GroundSample scratch = new RideSystem.GroundSample();
        scratch.copyFrom(car.ground);
        require(rides.npcDriveFits(car, 0f, 109f, 0f, scratch, scratch), "preview reuses the prior support buffer");
        float floor = scratch.level();
        require(!rides.npcDriveFits(car, 0f, 104f, 0f, scratch, scratch) && scratch.level() == floor
                && car.x == 0f && car.z == 110f, "blocked probe changes neither the input support nor the live ride");
    }

    public static void main(String[] args) throws Exception {
        ownershipIsExclusive();
        everyRideUsesSteeringAndBrake();
        carSweepsAndStopsAtAnObstacle();
        passengerFollowsTheRightSeatAndSavesOnFoot();
        oneClearDoorIsEnough();
        blockedDoorsDoNotTransferControls();
        navigationProbeCanReuseItsOwnGround();
        System.out.println("Resident ride ownership, four vehicle dynamics, swept collisions, right passenger seat, safe exit and save passed.");
    }
}
