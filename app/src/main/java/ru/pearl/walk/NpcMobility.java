package ru.pearl.walk;

import java.util.Arrays;
import java.util.Comparator;
import java.util.EnumSet;

/** Coordinates a resident's walk to a shared vehicle or shore, its use and a safe exit. */
final class NpcMobility {
    private static final float VEHICLE_SEARCH = 25f, SHORE_SEARCH = 26f, BOARD_SEARCH = 38f;
    private static final float BOARD_DISTANCE = 1.22f, FOOT_ARRIVAL = .14f;
    private static final float MIN_DRIVE_BUDGET = 420f;
    private static final float MOVEMENT_STEP = 1f / 60f;
    private static final float TRAFFIC_SCAN = .16f, PASSENGER_BRAKING = 6.7f;

    enum Phase {
        WALK, WAIT_PASSENGER, GET_IN, DRIVE, PARK,
        ENTER_WATER, SWIM, PADDLE, LEAVE_WATER
    }

    static final class Trip {
        final NpcSystem.Actor actor;
        final int resident;
        final RideSystem.Vehicle vehicle;
        final NpcNavigation.Destination destination;
        float[] approach;
        final float startX, startZ, parkingX, parkingZ, parkingHeading;
        final WaterSystem.ShoreTransition entry, exit;
        final int board;
        final float walkBudget, driveBudget;
        float[] road;
        NpcDriveNavigation.Route passengerRoute;
        int obstruction = -1;
        float trafficIn, recoveryIn, farthest, slowUntil;
        boolean workingAroundTraffic;
        WaterSystem water;
        Runner swimmer;
        Phase phase = Phase.WALK;
        int next, roadPoint, driveSign, replans, parkingChanges;
        float age, phaseAge, stopped, lastPointDistance = Float.POSITIVE_INFINITY;
        float driveStartedAt;
        float walkWait, swimGoalX, swimGoalZ;
        boolean stoppedByPlayer, seekingExit, arrival;

        Trip(NpcSystem.Actor actor, RideSystem.Vehicle vehicle, NpcNavigation.Destination destination,
             float[] approach, float[] road, WaterSystem.ShoreTransition entry,
             WaterSystem.ShoreTransition exit, int board) {
            this.actor = actor;
            resident = actor.id;
            this.vehicle = vehicle;
            this.destination = destination;
            this.approach = approach;
            startX = actor.x;
            startZ = actor.z;
            parkingX = vehicle == null ? 0f : vehicle.x;
            parkingZ = vehicle == null ? 0f : vehicle.z;
            parkingHeading = vehicle == null ? 0f : vehicle.heading;
            this.road = road;
            this.entry = entry;
            this.exit = exit;
            this.board = board;
            float firstLeg = approach.length < 2 ? 0f : distance(startX, startZ, approach[0], approach[1]);
            walkBudget = destination == null ? 75f
                    : Math.max(75f, 25f + pathLength(approach, 0, firstLeg, Float.POSITIVE_INFINITY) / .82f);
            driveBudget = destination == null ? MIN_DRIVE_BUDGET
                    : Math.max(MIN_DRIVE_BUDGET, 30f + pathLength(road, 0, 0f, Float.POSITIVE_INFINITY) / 3.4f);
        }

        boolean withPlayer() { return destination != null; }

        String activity() {
            switch (phase) {
                case WALK: return vehicle != null ? "идёт к транспорту" : "идёт к воде";
                case WAIT_PASSENGER: return "ждёт Дениса у машины";
                case GET_IN: return "садится в транспорт";
                case DRIVE: return withPlayer() ? "везёт Дениса" : "едет по району";
                case PARK: return "останавливается";
                case ENTER_WATER: return "заходит в воду";
                case PADDLE: return "гребёт на SUP";
                case LEAVE_WATER: return "выходит на берег";
                default: return "плывёт";
            }
        }
    }

    private final World world;
    private final RideSystem rides;
    private final WaterSystem water;
    private final NpcSystem npcs;
    private final NpcDriveNavigation roads;
    private final RideSystem.Vehicle[] nearby;
    private final float[] driverExit = new float[3];
    private final Trip[] running = new Trip[NpcSystem.MAX_HUMANS];
    private Trip passengerTrip, prepared;
    private volatile NpcSystem.GuideView guidance;
    private float guidanceHold;

    NpcMobility(World world, RideSystem rides, WaterSystem water, NpcSystem npcs, NpcDriveNavigation roads) {
        this.world = world;
        this.rides = rides;
        this.water = water;
        this.npcs = npcs;
        this.roads = roads;
        nearby = new RideSystem.Vehicle[rides.vehicles.length];
    }

    static boolean supports(NpcAgency.Action action) {
        return rideKind(action) != null || action == NpcAgency.Action.SWIM || action == NpcAgency.Action.PADDLE;
    }

    private static RideSystem.Kind rideKind(NpcAgency.Action action) {
        switch (action) {
            case DRIVE_CAR: return RideSystem.Kind.CAR;
            case RIDE_MOTORCYCLE: return RideSystem.Kind.MOTORCYCLE;
            case RIDE_BIKE: return RideSystem.Kind.BICYCLE;
            case RIDE_SCOOTER: return RideSystem.Kind.SCOOTER;
            default: return null;
        }
    }

    EnumSet<NpcAgency.Action> options(NpcSystem.Actor actor) {
        EnumSet<NpcAgency.Action> choices = EnumSet.noneOf(NpcAgency.Action.class);
        if (roads != null) {
            int count = rides.collect(actor.x, actor.z, VEHICLE_SEARCH, nearby);
            boolean indoors = world.interiorAt(actor.x, actor.z);
            for (int i = 0; i < count && choices.size() < 4; i++) {
                RideSystem.Vehicle vehicle = nearby[i];
                if (indoors && vehicle.kind != RideSystem.Kind.BICYCLE || !availableDoor(actor, vehicle)) continue;
                NpcAgency.Action action;
                switch (vehicle.kind) {
                    case CAR: action = NpcAgency.Action.DRIVE_CAR; break;
                    case MOTORCYCLE: action = NpcAgency.Action.RIDE_MOTORCYCLE; break;
                    case BICYCLE: action = NpcAgency.Action.RIDE_BIKE; break;
                    default: action = NpcAgency.Action.RIDE_SCOOTER;
                }
                if (!choices.contains(action) && walkToDoor(actor, vehicle) != null) choices.add(action);
            }
        }
        if (planWater(actor, false) != null) choices.add(NpcAgency.Action.SWIM);
        if (planWater(actor, true) != null) choices.add(NpcAgency.Action.PADDLE);
        return choices;
    }

    void startAutonomous(NpcSystem.Actor actor, NpcAgency.Action action, float heroX, float heroZ) {
        if (!Float.isFinite(heroX) || !Float.isFinite(heroZ) || distance(actor.x, actor.z, heroX, heroZ) > 19f) return;
        RideSystem.Kind kind = rideKind(action);
        Trip trip = kind == null ? planWater(actor, action == NpcAgency.Action.PADDLE)
                : planRoad(actor, kind, null);
        if (trip == null || !begin(trip)) actor.mobilityCooldown = 8f;
    }

    boolean startOutingSwim(NpcSystem.Actor actor, WaterSystem.ShoreTransition shore) {
        Trip trip = new Trip(actor, null, null, new float[0], null, shore, shore, -1);
        chooseSwimGoal(trip);
        if (!begin(trip)) return false;
        startWater(trip);
        return actor.mobilityTrip == trip;
    }

    boolean canOfferRide(NpcSystem.Actor actor, NpcNavigation.Destination dest, float x, float y, float z) {
        if (!passengerRequestAllowed(actor, x, y, z)) return false;
        if (!validPreparation(actor, dest)) prepared = planRoad(actor, RideSystem.Kind.CAR, dest);
        return prepared != null;
    }

    boolean startRideWithPlayer(NpcSystem.Actor actor, NpcNavigation.Destination dest, float x, float y, float z) {
        if (!canOfferRide(actor, dest, x, y, z)) return false;
        Trip trip = prepared;
        prepared = null;
        if (!begin(trip)) return false;
        passengerTrip = trip;
        describe(trip, "идёт к машине. Иди за ним");
        return true;
    }

    private boolean passengerRequestAllowed(NpcSystem.Actor actor, float x, float y, float z) {
        return passengerTrip == null && rides.active == null && !water.ownsRunner() && npcs.readyForPassengerPickup(actor)
                && Float.isFinite(x) && Float.isFinite(y) && Float.isFinite(z)
                && Math.abs(actor.y - y) < .55f && distance(actor.x, actor.z, x, z) < 6.1f;
    }

    private boolean validPreparation(NpcSystem.Actor actor, NpcNavigation.Destination dest) {
        return prepared != null && prepared.actor == actor && prepared.resident == actor.id
                && prepared.destination.x == dest.x && prepared.destination.z == dest.z
                && distance(actor.x, actor.z, prepared.startX, prepared.startZ) < .54f
                && distance(prepared.vehicle.x, prepared.vehicle.z, prepared.parkingX, prepared.parkingZ) < .20f
                && Math.abs(angle(prepared.vehicle.heading - prepared.parkingHeading)) < .09f
                && availableDoor(actor, prepared.vehicle);
    }

    NpcSystem.Actor driver() { return passengerTrip == null ? null : passengerTrip.actor; }

    NpcSystem.GuideView guidance() { return guidance; }

    boolean requestStop(NpcSystem.Actor actor) {
        if (actor == null || passengerTrip == null || passengerTrip.actor != actor) return false;
        Trip trip = passengerTrip;
        trip.stoppedByPlayer = true;
        if (trip.phase == Phase.DRIVE || trip.phase == Phase.PARK) park(trip, false);
        else finish(trip, true, false);
        return true;
    }

    String interactionLabel(Runner hero) {
        Trip trip = passengerTrip;
        if (trip == null) return null;
        if (rides.residentPassenger()) return trip.phase == Phase.PARK ? "Выйти" : "Попросить остановиться";
        if (trip.phase == Phase.WAIT_PASSENGER && rides.residentBoardable(trip.vehicle, hero))
            return "Сесть пассажиром";
        return null;
    }

    boolean interact(Runner hero) {
        Trip trip = passengerTrip;
        if (trip == null) return false;
        if (rides.residentPassenger()) {
            if (trip.phase == Phase.PARK) rides.exitResidentPassenger(hero);
            else requestStop(trip.actor);
            return true;
        }
        if (trip.phase != Phase.WAIT_PASSENGER || !rides.boardResidentPassenger(trip.vehicle, hero)) return false;
        startBoarding(trip);
        describe(trip, "садится за руль");
        return true;
    }

    private boolean begin(Trip trip) {
        for (int i = 0; i < running.length; i++) {
            if (running[i] != null) continue;
            if (trip.vehicle != null && rides.reserveResidentRide(trip.vehicle) == null) return false;
            if (trip.entry != null) {
                trip.water = water.residentSession();
                if (trip.board >= 0 && !trip.water.reserveBoard(trip.board)) {
                    trip.water.resetResident();
                    return false;
                }
            }
            running[i] = trip;
            npcs.beginMobility(trip.actor, trip);
            return true;
        }
        return false;
    }

    void remove(NpcSystem.Actor actor) {
        Trip trip = actor.mobilityTrip;
        if (trip != null) finish(trip, false, false);
        if (prepared != null && prepared.actor == actor) prepared = null;
    }

    void reset() {
        for (Trip trip : running) if (trip != null) finish(trip, false, false);
        guidance = null;
        guidanceHold = 0f;
        prepared = null;
    }

    void step(Runner hero, float dt, boolean activeWorld) {
        if (!(dt > 0f)) return;
        if (guidanceHold > 0f && (guidanceHold -= dt) <= 0f && passengerTrip == null) guidance = null;
        for (Trip trip : running) {
            if (trip == null) continue;
            if (trip.actor.id != trip.resident || !trip.actor.livingHuman() || !activeWorld && !trip.withPlayer()) {
                finish(trip, false, false);
                continue;
            }
            if (!activeWorld) continue;
            trip.age += dt;
            trip.phaseAge += dt;
            if (trip.phase == Phase.WALK || trip.phase == Phase.WAIT_PASSENGER || trip.phase == Phase.GET_IN) {
                if (!npcs.canContinueMobileWalk(trip.actor)) {
                    if (!trip.withPlayer()) finish(trip, false, false);
                } else if (!trip.withPlayer() && trip.phase == Phase.WALK && trip.phaseAge > trip.walkBudget) {
                    finish(trip, true, false);
                } else stepPreparation(trip, hero, dt);
            } else if (trip.vehicle != null) {
                int substeps = Math.max(1, (int)Math.ceil(dt / MOVEMENT_STEP));
                for (int i = 0; i < substeps && trip.actor.mobilityTrip == trip; i++)
                    stepRoad(trip, hero, dt / substeps);
            } else {
                int substeps = Math.max(1, (int)Math.ceil(dt * 120f));
                for (int i = 0; i < substeps && trip.actor.mobilityTrip == trip; i++)
                    stepWater(trip, dt / substeps);
            }
        }
    }

    private Trip planRoad(NpcSystem.Actor actor, RideSystem.Kind kind, NpcNavigation.Destination destination) {
        if (roads == null || destination == null && kind != RideSystem.Kind.BICYCLE && world.interiorAt(actor.x, actor.z))
            return null;
        int count;
        if (destination != null) {
            count = 0;
            for (RideSystem.Vehicle vehicle : rides.vehicles) {
                if (vehicle.kind == RideSystem.Kind.CAR && rides.residentRideAvailable(vehicle)) nearby[count++] = vehicle;
            }
        } else count = rides.collect(actor.x, actor.z, VEHICLE_SEARCH, nearby);
        Arrays.sort(nearby, 0, count, Comparator.comparingDouble(v -> {
            float dx = v.x - actor.x, dz = v.z - actor.z;
            return dx * dx + dz * dz;
        }));
        for (int index = 0; index < count; index++) {
            RideSystem.Vehicle v = nearby[index];
            if (v.kind != kind || !availableDoor(actor, v)) continue;
            float[] approach = walkToDoor(actor, v);
            if (approach == null) continue;
            NpcDriveNavigation.Route passengerRoute = destination == null ? null
                    : roads.passengerRoute(rides, v, destination.x, destination.y, destination.z);
            float[] path = destination == null ? roads.cruise(rides, v, actor.id)
                    : passengerRoute == null ? null : passengerRoute.centres;
            if (path == null && destination == null && (kind == RideSystem.Kind.BICYCLE || kind == RideSystem.Kind.SCOOTER))
                path = shortCyclePath(v);
            if (path != null && path.length >= 2) {
                Trip trip = new Trip(actor, v, destination, approach, path, null, null, -1);
                trip.passengerRoute = passengerRoute;
                return trip;
            }
        }
        return null;
    }

    private boolean availableDoor(NpcSystem.Actor actor, RideSystem.Vehicle v) {
        if (!rides.residentRideAvailable(v)) return false;
        if (v.kind == RideSystem.Kind.CAR)
            return rides.residentDoorClear(v, false) || rides.residentDoorClear(v, true);
        return Math.abs(actor.y - v.y) < .66f && rides.residentDoorClear(v, false);
    }

    private float[] walkToDoor(NpcSystem.Actor actor, RideSystem.Vehicle vehicle) {
        float[] approach = walkToDoor(actor, vehicle, false);
        return approach == null && vehicle.kind == RideSystem.Kind.CAR ? walkToDoor(actor, vehicle, true) : approach;
    }

    private float[] walkToDoor(NpcSystem.Actor actor, RideSystem.Vehicle vehicle, boolean rightSide) {
        if (!rides.residentDoorClear(vehicle, rightSide)) return null;
        float x = RideSystem.residentDoorX(vehicle, rightSide), z = RideSystem.residentDoorZ(vehicle, rightSide);
        float y = world.floorNear(x, z, vehicle.y);
        return npcs.mobilityStandingClear(actor, x, y, z) ? npcs.mobilityPath(actor, x, y, z) : null;
    }

    private boolean reachedDoor(Trip trip, boolean rightSide) {
        RideSystem.Vehicle v = trip.vehicle;
        return rides.residentDoorClear(v, rightSide) && distance(trip.actor.x, trip.actor.z,
                RideSystem.residentDoorX(v, rightSide), RideSystem.residentDoorZ(v, rightSide)) <= .44f;
    }

    private float[] shortCyclePath(RideSystem.Vehicle v) {
        RideSystem.GroundSample floor = new RideSystem.GroundSample();
        float[] path = new float[48];
        float dx = (float)Math.sin(v.heading), dz = -(float)Math.cos(v.heading);
        for (int direction : new int[]{1, -1}) {
            floor.copyFrom(v.ground);
            int count = 0, safeEnd = 0;
            for (int i = 1; i <= 24; i++) {
                float x = v.x + dx * direction * i * .44f, z = v.z + dz * direction * i * .44f;
                if (!rides.npcDriveFits(v, x, z, v.heading, floor, floor)) break;
                path[count++] = x;
                path[count++] = z;
                if (i >= 10 && rides.npcDriverExitFits(v, x, z, v.heading, floor.level())) safeEnd = count;
            }
            if (safeEnd > 0) return Arrays.copyOf(path, safeEnd);
        }
        return null;
    }

    private Trip planWater(NpcSystem.Actor actor, boolean paddle) {
        if (Math.abs(actor.y - water.level()) > 4.25f || world.interiorAt(actor.x, actor.z)) return null;
        int board = paddle ? water.npcBoardCandidate(actor.x, actor.z, BOARD_SEARCH) : -1;
        if (paddle && board < 0) return null;
        WaterSystem.Board target = board < 0 ? null : water.board(board);
        WaterSystem.ShoreTransition[] shores = water.residentShoreTransitions(actor.x, actor.z, SHORE_SEARCH);
        for (WaterSystem.ShoreTransition entry : shores) {
            if (!npcs.mobilityStandingClear(actor, entry.landX, entry.landY, entry.landZ)) continue;
            if (target != null && !water.residentSwimLine(entry.waterX, entry.waterZ, target.x, target.z, board)) continue;
            WaterSystem.ShoreTransition exit = entry.canExit ? entry : exitNear(entry.waterX, entry.waterZ, board);
            float[] path = npcs.mobilityPath(actor, entry.landX, entry.landY, entry.landZ);
            if (path == null) continue;
            Trip trip = new Trip(actor, null, null, path, null, entry, exit, board);
            chooseSwimGoal(trip);
            return trip;
        }
        return null;
    }

    private WaterSystem.ShoreTransition exitNear(float x, float z, int board) {
        WaterSystem.ShoreTransition[] shores = water.residentShoreTransitions(x, z, 48f);
        for (WaterSystem.ShoreTransition shore : shores) {
            if (shore.canExit && water.residentSwimLine(x, z, shore.waterX, shore.waterZ, board)) return shore;
        }
        return null;
    }

    private void chooseSwimGoal(Trip trip) {
        WaterSystem.ShoreTransition shore = trip.entry;
        float length = Math.max(.01f, distance(shore.landX, shore.landZ, shore.waterX, shore.waterZ));
        float nx = (shore.waterX - shore.landX) / length, nz = (shore.waterZ - shore.landZ) / length;
        for (float reach = 5f; reach >= .8f; reach -= 1.05f) {
            float x = shore.waterX + nx * reach, z = shore.waterZ + nz * reach;
            if (!water.residentSwimLine(shore.waterX, shore.waterZ, x, z, -1)) continue;
            trip.swimGoalX = x;
            trip.swimGoalZ = z;
            return;
        }
        trip.swimGoalX = shore.waterX;
        trip.swimGoalZ = shore.waterZ;
    }

    private void stepPreparation(Trip trip, Runner hero, float dt) {
        if (trip.phase == Phase.WAIT_PASSENGER) return;
        if (trip.phase == Phase.GET_IN) {
            if (trip.phaseAge >= .43f) {
                trip.actor.residentRide = trip.vehicle;
                syncDriver(trip);
                trip.driveStartedAt = trip.age;
                changePhase(trip, Phase.DRIVE);
                if (trip.withPlayer()) describe(trip, "везёт тебя");
            }
            return;
        }
        if (trip.withPlayer() && distance(trip.actor.x, trip.actor.z, hero.x, hero.z) > 7f) {
            trip.actor.speed = 0f;
            if (trip.walkWait == 0f) describe(trip, "ждёт тебя");
            trip.walkWait += dt;
            return;
        }
        if (trip.walkWait > 0f) {
            trip.walkWait = 0f;
            describe(trip, "идёт к машине. Иди за ним");
        }
        if (trip.next < trip.approach.length) {
            float x = trip.approach[trip.next], z = trip.approach[trip.next + 1];
            boolean last = trip.next == trip.approach.length - 2;
            float tolerance = (trip.entry != null && last) || (trip.withPlayer() && !last) ? .045f : FOOT_ARRIVAL;
            if (distance(trip.actor.x, trip.actor.z, x, z) > tolerance) {
                if (npcs.mobilityWalkStep(trip.actor, x, z, dt, hero)) trip.stopped = 0f;
                else {
                    trip.stopped += dt;
                    if (trip.withPlayer() && trip.stopped > .85f && (trip.recoveryIn -= dt) <= 0f) {
                        trip.recoveryIn = 2.4f;
                        float[] route = walkToDoor(trip.actor, trip.vehicle);
                        if (route != null) {
                            trip.approach = route;
                            trip.next = 0;
                            trip.stopped = 0f;
                        }
                    }
                    if (!trip.withPlayer() && trip.stopped > 4f) finish(trip, true, false);
                }
                return;
            }
            trip.next += 2;
        }
        if (trip.next < trip.approach.length) return;
        trip.actor.speed = 0f;
        if (trip.entry != null) startWater(trip);
        else if (!reachedDoor(trip, false) && !(trip.vehicle.kind == RideSystem.Kind.CAR && reachedDoor(trip, true))) {
            if (!trip.withPlayer()) finish(trip, true, false);
            else if ((trip.recoveryIn -= dt) <= 0f) {
                trip.recoveryIn = 2.4f;
                float[] route = walkToDoor(trip.actor, trip.vehicle);
                if (route != null) {
                    trip.approach = route;
                    trip.next = 0;
                }
            }
        } else if (trip.withPlayer()) {
            changePhase(trip, Phase.WAIT_PASSENGER);
            describe(trip, "ждёт у машины. Подойди к доступной двери");
        } else startBoarding(trip);
    }

    private void startBoarding(Trip trip) {
        trip.actor.heading = trip.vehicle.heading;
        changePhase(trip, Phase.GET_IN);
    }

    private void stepRoad(Trip trip, Runner hero, float dt) {
        RideSystem.Vehicle v = trip.vehicle;
        if (!rides.residentDriving(v)) { finish(trip, true, true); return; }
        if (trip.phase == Phase.PARK) {
            rides.stepResidentRide(v, 0f, 0f, true, dt, hero);
            syncDriver(trip);
            if (v.groundSpeed() <= .33f) disembark(trip, hero);
            return;
        }
        if (trip.passengerRoute != null) {
            stepPassengerRoad(trip, hero, dt);
            return;
        }
        if (!trip.seekingExit && trip.age - trip.driveStartedAt > trip.driveBudget) { park(trip, false); return; }
        float distance = pointDistance(trip, v);
        boolean last = trip.roadPoint + 2 >= trip.road.length;
        if (!last && distance < .74f) {
            trip.roadPoint += 2;
            trip.driveSign = 0;
            trip.lastPointDistance = Float.POSITIVE_INFINITY;
            distance = pointDistance(trip, v);
            last = trip.roadPoint + 2 >= trip.road.length;
        }
        if (last && distance < .48f) {
            park(trip, trip.seekingExit ? trip.arrival : !trip.stoppedByPlayer);
            return;
        }
        float dx = trip.road[trip.roadPoint] - v.x, dz = trip.road[trip.roadPoint + 1] - v.z;
        float bearing = (float)Math.atan2(dx, -dz);
        float turn = angle(bearing - v.heading);
        if (trip.driveSign == 0)
            trip.driveSign = Math.abs(turn) > 1.95f && distance <= 10f ? -1 : 1;
        int sign = trip.driveSign;
        if (sign < 0) turn = angle(turn - (float)Math.PI);
        float target = (float)Math.atan2(2f * v.kind.wheelbase * Math.sin(turn), Math.max(.82f, distance));
        float steer = clamp(sign * target / v.kind.maxSteer, -1f, 1f);
        float cruise = v.kind == RideSystem.Kind.MOTORCYCLE ? 7.8f : v.kind == RideSystem.Kind.CAR ? 6.8f : 4.8f;
        float limit = sign < 0 ? 1.65f : Math.min(cruise, 2.1f + 5f * Math.max(0f, 1f - 1.8f * Math.abs(turn)));
        float remaining = pathLength(trip.road, trip.roadPoint, distance, 12f);
        limit = Math.min(limit, (float)Math.sqrt(5.6f * Math.max(.10f, remaining - .24f)));
        if (!last && distance < 4f) limit = Math.min(limit, cornerSpeed(trip, v, turn, distance));
        float oldX = v.x, oldZ = v.z;
        float speed = v.groundSpeed();
        boolean passingHero = rides.active != v && hero.grounded && Math.abs(v.y - hero.y) < .65f
                && blocksCar(v, hero, sign, speed);
        boolean brake = passingHero || speed > limit + .32f || v.speed * sign < -.14f;
        float demand = speed + .24f < limit ? .67f
                : Math.max(.065f, limit / (sign < 0 ? v.kind.reverseSpeed : v.kind.topSpeed));
        rides.stepResidentRide(v, steer, sign * demand, brake, dt, hero);
        syncDriver(trip);
        float moved = distance(v.x, v.z, oldX, oldZ);
        if (distance < trip.lastPointDistance - .16f) {
            trip.lastPointDistance = distance;
            trip.stopped = 0f;
        } else if (moved < .018f || distance > trip.lastPointDistance + 1.1f) {
            trip.stopped += dt;
        }
        if (trip.stopped > (passingHero ? 6f : 3.1f)) replan(trip);
    }

    private void stepPassengerRoad(Trip trip, Runner hero, float dt) {
        RideSystem.Vehicle car = trip.vehicle;
        NpcDriveNavigation.Route route = trip.passengerRoute;
        int next = trip.roadPoint / 2, last = route.count() - 1;
        float speed = car.groundSpeed(), pivot = car.model.rearAxle;
        float x = car.x - pivot * (float)Math.sin(car.heading), z = car.z + pivot * (float)Math.cos(car.heading);
        float progress, t;
        while (true) {
            float fromX = next == 0 ? route.startX : route.axle[next * 2 - 2];
            float fromZ = next == 0 ? route.startZ : route.axle[next * 2 - 1];
            float dx = route.axle[next * 2] - fromX, dz = route.axle[next * 2 + 1] - fromZ;
            float length2 = Math.max(.000001f, dx * dx + dz * dz);
            float along = ((x - fromX) * dx + (z - fromZ) * dz) / length2;
            t = clamp(along, 0f, 1f);
            float gap = distance(x, z, route.axle[next * 2], route.axle[next * 2 + 1]);
            float side = Math.abs((x - fromX) * dz - (z - fromZ) * dx) / (float)Math.sqrt(length2);
            if (next == last && (gap < .32f || along >= 1f && gap < .52f)) {
                park(trip, trip.seekingExit ? trip.arrival : !trip.stoppedByPlayer);
                return;
            }
            boolean changeGear = next < last && route.gear(next + 1) != route.gear(next);
            if (next == last || !(gap <= .14f || along >= 1f && side < .85f) || changeGear && speed > .50f) {
                float from = next == 0 ? 0f : route.metres[next - 1];
                progress = from + (route.metres[next] - from) * t;
                break;
            }
            trip.roadPoint = ++next * 2;
        }

        if (progress >= trip.farthest + .095f) {
            trip.farthest = progress;
            trip.stopped = 0f;
        } else trip.stopped += dt;
        float sight = Math.min(116f, 18f + speed * speed / (2f * PASSENGER_BRAKING) + speed * TRAFFIC_SCAN);
        if ((trip.trafficIn -= dt) <= 0f || trip.obstruction >= 0 && trip.obstruction < next) {
            trip.trafficIn = TRAFFIC_SCAN;
            trip.obstruction = -1;
            for (int i = next; i <= last && route.metres[i] - progress <= sight; i++) {
                if (rides.residentTrafficAt(car, route.centres[i * 2], route.centres[i * 2 + 1], route.heading(i))) {
                    trip.obstruction = i;
                    break;
                }
            }
        }
        float obstacleDistance = trip.obstruction < 0 ? Float.POSITIVE_INFINITY
                : Math.max(0f, route.metres[trip.obstruction] - progress);
        if (trip.workingAroundTraffic && trip.obstruction < 0 && trip.stopped < .45f && progress >= trip.slowUntil) {
            trip.workingAroundTraffic = false;
            describe(trip, "продолжает путь");
        }
        trip.recoveryIn -= dt;
        if (trip.recoveryIn <= 0f && (obstacleDistance < 15f && speed < 7.4f || trip.stopped > 2.7f)) {
            if (recoverPassengerRoad(trip, obstacleDistance)) return;
        }

        int gear = route.gear(next), aim = next;
        float look = progress + Math.min(13f, 1.45f + .33f * speed);
        while (aim < last && route.metres[aim] < look && route.gear(aim + 1) == gear) aim++;
        float from = aim == 0 ? 0f : route.metres[aim - 1];
        float blend = clamp((look - from) / (route.metres[aim] - from), 0f, 1f);
        float aimFromX = aim == 0 ? route.startX : route.axle[aim * 2 - 2];
        float aimFromZ = aim == 0 ? route.startZ : route.axle[aim * 2 - 1];
        float dx = aimFromX + (route.axle[aim * 2] - aimFromX) * blend - x;
        float dz = aimFromZ + (route.axle[aim * 2 + 1] - aimFromZ) * blend - z;
        float turn = angle((float)Math.atan2(dx, -dz) - car.heading - (gear < 0 ? (float)Math.PI : 0f));
        float wheelbase = car.model.rearAxle - car.model.frontAxle;
        float targetSteer = (float)Math.atan2(2f * wheelbase * Math.sin(turn), Math.max(.38f, Math.hypot(dx, dz)));
        float top = RideSystem.RESIDENT_CAR_TOP_SPEED, ratio = speed / top;
        float availableSteer = car.kind.maxSteer / (1f + 2.7f * ratio * ratio);
        float steer = clamp(gear * targetSteer / availableSteer, -1f, 1f);

        float endLimit = route.speedSquared[next];
        float startLimit = next == 0 ? endLimit + 2f * PASSENGER_BRAKING * route.metres[0]
                : route.speedSquared[next - 1];
        float limit = (float)Math.sqrt(Math.max(.16f, startLimit + (endLimit - startLimit) * t));
        limit = Math.min(limit, gear < 0 ? 1.85f : top);
        if (trip.seekingExit || progress < trip.slowUntil) limit = Math.min(limit, 8.5f);
        if (Float.isFinite(obstacleDistance))
            limit = Math.min(limit, (float)Math.sqrt(2f * PASSENGER_BRAKING * Math.max(0f, obstacleDistance - 1.45f)));
        if (Math.abs(turn) > .45f) limit = Math.min(limit, 4.6f);
        float demand = gear < 0 ? Math.min(1f, Math.max(.09f, limit / car.kind.reverseSpeed))
                : speed + .22f < limit ? 1f : Math.max(.065f, limit / top);
        boolean brake = limit < .13f || speed > limit + .32f || car.speed * gear < -.14f;
        rides.stepResidentRide(car, steer, gear * demand, brake, dt, hero);
        syncDriver(trip);
    }

    private boolean recoverPassengerRoad(Trip trip, float obstacleDistance) {
        RideSystem.Vehicle car = trip.vehicle;
        NpcDriveNavigation.Route path = trip.obstruction < 0 ? null : roads.bypass(rides, car, trip.passengerRoute, trip.obstruction);
        boolean passing = path != null;
        if (path == null && (trip.stopped > 1.35f || obstacleDistance < 7f || trip.seekingExit)) {
            NpcNavigation.Destination to = trip.destination;
            path = trip.seekingExit && trip.stoppedByPlayer
                    ? roads.passengerRoute(rides, car, car.x, car.y, car.z)
                    : roads.passengerRoute(rides, car, to.x, to.y, to.z);
        }
        if (path == null) {
            trip.recoveryIn = 2.7f;
            if (!trip.workingAroundTraffic) {
                trip.workingAroundTraffic = true;
                describe(trip, "ищет объезд");
            }
            return false;
        }
        float length = path.metres[path.count() - 1];
        if (length < .48f && trip.stopped > 1f) {
            park(trip, !trip.stoppedByPlayer);
            return true;
        }
        replacePassengerRoad(trip, path);
        trip.workingAroundTraffic = passing;
        trip.slowUntil = passing ? Math.min(length, 27f) : 0f;
        trip.recoveryIn = 2.7f;
        describe(trip, passing ? "объезжает помеху" : "продолжает путь");
        return true;
    }

    private static void replacePassengerRoad(Trip trip, NpcDriveNavigation.Route path) {
        trip.passengerRoute = path;
        trip.road = path.centres;
        trip.roadPoint = 0;
        trip.obstruction = -1;
        trip.trafficIn = trip.stopped = trip.farthest = 0f;
    }

    private float pointDistance(Trip trip, RideSystem.Vehicle v) {
        return distance(v.x, v.z, trip.road[trip.roadPoint], trip.road[trip.roadPoint + 1]);
    }

    private static float pathLength(float[] path, int start, float length, float lookAhead) {
        for (int i = start; i + 3 < path.length && length < lookAhead; i += 2)
            length += distance(path[i], path[i + 1], path[i + 2], path[i + 3]);
        return length;
    }

    private float cornerSpeed(Trip trip, RideSystem.Vehicle v, float turn, float distance) {
        int at = trip.roadPoint;
        float following = (float)Math.atan2(trip.road[at + 2] - trip.road[at],
                trip.road[at + 1] - trip.road[at + 3]);
        float bend = Math.abs(angle(following - v.heading - turn));
        return bend < .4f ? 6f : 1.45f + .72f * distance;
    }

    private boolean blocksCar(RideSystem.Vehicle v, Runner hero, int sign, float speed) {
        float dx = hero.x - v.x, dz = hero.z - v.z;
        float c = (float)Math.cos(v.heading), s = (float)Math.sin(v.heading);
        float along = sign * (s * dx - c * dz), across = Math.abs(c * dx + s * dz);
        return along > 0f && along < v.model.length * .5f + 1.0f + speed * .32f
                && across < v.model.width * .5f + .44f;
    }

    private void replan(Trip trip) {
        if (trip.seekingExit) { park(trip, trip.arrival); return; }
        float[] path = null;
        if (++trip.replans <= 2) {
            path = roads.cruise(rides, trip.vehicle, trip.resident + trip.replans);
            if (path == null && (trip.vehicle.kind == RideSystem.Kind.BICYCLE
                    || trip.vehicle.kind == RideSystem.Kind.SCOOTER)) path = shortCyclePath(trip.vehicle);
        }
        if (path == null || path.length < 2) park(trip, false);
        else {
            trip.road = path;
            trip.roadPoint = trip.driveSign = 0;
            trip.lastPointDistance = Float.POSITIVE_INFINITY;
            trip.stopped = 0f;
        }
    }

    private void park(Trip trip, boolean arrived) {
        if (trip.phase == Phase.PARK) return;
        trip.arrival = arrived;
        changePhase(trip, Phase.PARK);
        if (trip.withPlayer()) describe(trip, arrived ? "паркуется у цели" : "останавливается");
    }

    private void disembark(Trip trip, Runner hero) {
        RideSystem.Vehicle v = trip.vehicle;
        if (!trip.withPlayer() || !rides.residentPassenger() || rides.exitResidentPassenger(hero)) {
            for (int option = 0; option < RideSystem.residentDriverExitCount(v); option++) {
                if (!rides.residentDriverExit(v, option, driverExit)) continue;
                float x = driverExit[0], y = driverExit[1], z = driverExit[2];
                if (distance(hero.x, hero.z, x, z) < .60f || !npcs.mobilityStandingClear(trip.actor, x, y, z)) continue;
                trip.actor.x = x;
                trip.actor.y = y;
                trip.actor.z = z;
                finish(trip, true, true);
                if (trip.arrival && trip.withPlayer() && distance(hero.x, hero.z, trip.destination.x, trip.destination.z) > 5f) {
                    float[] finalWalk = npcs.routeForGuide(trip.actor, trip.destination);
                    if (npcs.startGuide(trip.actor, trip.destination, finalWalk, hero.x, hero.z)) guidance = null;
                }
                return;
            }
        }
        if (trip.passengerRoute != null) {
            if (trip.phaseAge > 1.3f && (trip.recoveryIn -= MOVEMENT_STEP) <= 0f) {
                trip.recoveryIn = 3.2f;
                NpcNavigation.Destination to = trip.destination;
                NpcDriveNavigation.Route parking = trip.arrival
                        ? roads.passengerRoute(rides, v, to.x, to.y, to.z)
                        : roads.passengerRoute(rides, v, v.x, v.y, v.z);
                if (parking != null && parking.metres[parking.count() - 1] > 1.15f) {
                    replacePassengerRoad(trip, parking);
                    trip.seekingExit = true;
                    changePhase(trip, Phase.DRIVE);
                    describe(trip, "ищет место для остановки");
                }
            }
        } else if (trip.phaseAge > 1.3f && trip.parkingChanges < 2) pullOver(trip);
    }

    private void pullOver(Trip trip) {
        trip.parkingChanges++;
        RideSystem.Vehicle v = trip.vehicle;
        float length = pointDistance(trip, v);
        for (int at = trip.roadPoint + 2; at + 1 < trip.road.length && length < 14f; at += 2) {
            float x = trip.road[at], z = trip.road[at + 1];
            float px = trip.road[at - 2], pz = trip.road[at - 1];
            length += distance(px, pz, x, z);
            if (length < 2.3f) continue;
            float heading = (float)Math.atan2(x - px, pz - z);
            float y = world.floorNear(x, z, v.y);
            if (!rides.npcDriverExitFits(v, x, z, heading, y)
                    || trip.withPlayer() && !rides.npcPassengerExitFits(v, x, z, heading, y, null)) continue;
            trip.road = Arrays.copyOf(trip.road, at + 2);
            trip.seekingExit = true;
            trip.driveSign = 0;
            trip.lastPointDistance = Float.POSITIVE_INFINITY;
            changePhase(trip, Phase.DRIVE);
            if (trip.withPlayer()) describe(trip, "ищет место для остановки");
            return;
        }
    }

    private void syncDriver(Trip trip) {
        NpcSystem.Actor a = trip.actor;
        RideSystem.Vehicle v = trip.vehicle;
        if (a.residentRide != v) return;
        npcs.attachMotorcycleRider(a, v);
        a.x = v.x; a.y = v.y; a.z = v.z;
        a.heading = v.heading;
        a.speed = 0f;
    }

    private void startWater(Trip trip) {
        Runner r = new Runner(world);
        NpcSystem.Actor a = trip.actor;
        r.x = a.x; r.y = a.y; r.z = a.z; r.heading = a.heading;
        r.grounded = true;
        if (!trip.water.enterResidentWater(r, trip.entry)) { finish(trip, true, false); return; }
        trip.swimmer = r;
        a.residentWater = trip.water;
        a.residentWaterRunner = r;
        changePhase(trip, Phase.ENTER_WATER);
    }

    private void stepWater(Trip trip, float dt) {
        WaterSystem session = trip.water;
        Runner r = trip.swimmer;
        if (!session.ownsRunner()) { syncSwimmer(trip); finish(trip, true, true); return; }
        if (trip.phase == Phase.ENTER_WATER) {
            waterStep(trip, trip.entry.waterX, trip.entry.waterZ, dt);
            if (session.swimming()) changePhase(trip, Phase.SWIM);
            return;
        }
        if (trip.phase == Phase.SWIM && trip.board >= 0) {
            WaterSystem.Board b = water.board(trip.board);
            if (distance(r.x, r.z, b.x, b.z) < BOARD_DISTANCE && session.interactBoard(r, trip.board)) {
                changePhase(trip, Phase.PADDLE);
            } else if (trip.phaseAge > 20f) {
                session.releaseBoardReservation();
                changePhase(trip, Phase.LEAVE_WATER);
            } else waterStep(trip, b.x, b.z, dt);
            return;
        }
        if (trip.phase == Phase.SWIM) {
            waterStep(trip, trip.swimGoalX, trip.swimGoalZ, dt);
            if (distance(r.x, r.z, trip.swimGoalX, trip.swimGoalZ) < .58f || trip.phaseAge > 9f)
                changePhase(trip, Phase.LEAVE_WATER);
            return;
        }
        if (trip.phase == Phase.PADDLE) {
            WaterSystem.ShoreTransition shore = trip.exit == null ? trip.entry : trip.exit;
            waterStep(trip, shore.waterX, shore.waterZ, dt);
            if (!session.riding() || (trip.phaseAge > 2.1f
                    && (session.dismountResident(r, shore) || trip.phaseAge > 19f && session.interact(r)))) {
                changePhase(trip, Phase.LEAVE_WATER);
            }
            return;
        }
        WaterSystem.ShoreTransition exit = trip.exit;
        if (exit != null && trip.phaseAge <= 32f) {
            if (session.exitResidentWater(r, exit) || session.wading())
                waterStep(trip, exit.landX, exit.landZ, dt);
            else waterStep(trip, exit.waterX, exit.waterZ, dt);
        } else {
            waterStep(trip, trip.entry.landX, trip.entry.landZ, dt);
        }
    }

    private void waterStep(Trip trip, float x, float z, float dt) {
        Runner r = trip.swimmer;
        float dx = x - r.x, dz = z - r.z;
        float length = Math.max(.16f, (float)Math.hypot(dx, dz));
        trip.water.step(r, dx / length, dz / length, dt);
        syncSwimmer(trip);
    }

    private void syncSwimmer(Trip trip) {
        Runner r = trip.swimmer;
        NpcSystem.Actor a = trip.actor;
        a.x = r.x; a.y = r.y; a.z = r.z;
        a.heading = r.heading;
        a.speed = r.speed;
    }

    private void finish(Trip trip, boolean resume, boolean newPatrol) {
        if (trip.vehicle != null) rides.releaseResidentRide(trip.vehicle);
        if (trip.water != null) {
            trip.water.resetResident();
            if (trip.swimmer != null && trip.actor.id == trip.resident) syncSwimmer(trip);
        }
        for (int i = 0; i < running.length; i++) if (running[i] == trip) running[i] = null;
        if (trip.actor.mobilityTrip == trip) npcs.endMobility(trip.actor, resume, newPatrol);
        if (passengerTrip == trip) {
            passengerTrip = null;
            if (trip.arrival) describe(trip, "привёз тебя");
            else if (trip.stoppedByPlayer) describe(trip, "остановил поездку");
            else describe(trip, "поездка прервана");
            guidanceHold = 3.2f;
        }
    }

    private void describe(Trip trip, String caption) {
        boolean pickup = trip.actor.mobilityTrip == trip && (trip.phase == Phase.WALK || trip.phase == Phase.WAIT_PASSENGER);
        boolean rightSide = pickup && rides.residentDoorClear(trip.vehicle, true);
        float markerX = pickup ? RideSystem.residentDoorX(trip.vehicle, rightSide) : trip.destination.x;
        float markerZ = pickup ? RideSystem.residentDoorZ(trip.vehicle, rightSide) : trip.destination.z;
        guidance = new NpcSystem.GuideView(trip.destination,
                NpcDialogue.Actor.forIndex(trip.actor.dialoguePersona).displayName()
                        + " · " + caption + " · " + trip.destination.label, markerX, markerZ);
    }

    private static void changePhase(Trip trip, Phase phase) {
        trip.phase = phase;
        trip.phaseAge = trip.stopped = 0f;
    }

    private static float angle(float value) { return (float)Math.atan2(Math.sin(value), Math.cos(value)); }

    private static float clamp(float value, float lower, float upper) {
        return Math.min(upper, Math.max(lower, value));
    }

    private static float distance(float x, float z, float tx, float tz) {
        return (float)Math.hypot(tx - x, tz - z);
    }
}
