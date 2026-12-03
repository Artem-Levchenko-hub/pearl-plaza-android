package ru.pearl.walk;

import android.content.Context;
import java.io.InputStream;
import java.util.Locale;

/** Drives the ordinary mobility coordinator on the packaged district, with an actual passenger seat. */
public final class NpcMobilityCheck {
    private static final float DT = 1f / 60f;

    private static final class District {
        final Context context = new Context();
        final World world;
        final RideSystem rides;
        final WaterSystem water;
        final NpcSystem npcs;
        final NpcMobility mobility;
        final Runner hero;

        District() throws Exception {
            world = new World(context);
            rides = new RideSystem(world);
            water = new WaterSystem(world, world.waterData, rides::overlapsVehicles);
            rides.setResidentWater(water);
            NpcSystem.Environment ground = new NpcSystem.Environment() {
                final World.Contact contact = new World.Contact();
                @Override public float floor(float x, float z) { return world.floorNear(x, z, 0f); }
                @Override public float bodyFloor(float x, float z, float maxY, float radius) {
                    return world.floorBelow(x, z, maxY, radius);
                }
                @Override public boolean canOccupy(float x, float z, float radius, float y) {
                    return world.walkable(x, z, y) && !world.solidAt(x, z, radius, y + .4f)
                            && !water.blocksFenceClimb(x, z, radius) && !rides.overlapsParked(x, z, radius);
                }
                @Override public boolean bodyClear(float x, float y, float z, float radius) {
                    return World.inside(world.boundary, x, z)
                            && !world.contactHeight(x, z, radius, y - radius + .026f, y - radius, y + radius, contact)
                            && !rides.vehicleSolidAt(x, z, radius, y)
                            && (!water.blocksFenceClimb(x, z, radius)
                            || world.floorBelow(x, z, y + radius, radius) > water.level() + .25f);
                }
                @Override public boolean lineClear(float x, float y, float z, float tx, float ty, float tz) {
                    int samples = Math.max(1, (int)Math.ceil(Math.hypot(tx - x, tz - z) / .15f));
                    for (int t = 1; t <= samples; t++) {
                        float f = (float)t / samples;
                        float px = x + (tx - x) * f, py = y + (ty - y) * f, pz = z + (tz - z) * f;
                        if (world.solidAt(px, pz, .08f, py) || rides.vehicleSolidAt(px, pz, .08f, py)) return false;
                    }
                    return true;
                }
            };
            npcs = new NpcSystem(ground, rides);
            rides.pedestrianContacts = npcs::drivenCarSweep;
            try (InputStream in = context.getAssets().open("pedestrian-routes.bin")) {
                npcs.loadStreetRoutes(in);
            }
            mobility = new NpcMobility(world, rides, water, npcs, new NpcDriveNavigation(world, water, context));
            npcs.setMobility(mobility);
            npcs.updateResidentClock(690);
            hero = new Runner(world);
        }

        NpcSystem.Actor resident(float x, float z) {
            int id = npcs.spawn(NpcSystem.Kind.HUMAN, x, z, 0f, 0);
            require(id >= 0, "A resident starts on real supported dry ground " + x + "," + z);
            return npcs.find(id);
        }

        void placeHero(float x, float z, float nearY) {
            hero.x = x; hero.z = z; hero.y = world.floorNear(x, z, nearY);
            hero.grounded = true;
        }

        void advance() { mobility.step(hero, DT, true); }
    }

    private static void require(boolean condition, String note) {
        if (!condition) throw new AssertionError(note);
    }

    private static void passengerTrip() throws Exception {
        District d = new District();
        NpcSystem.Actor resident = d.resident(-71.7f, 507.25f);
        d.placeHero(-71.7f, 508.5f, 0f);
        NpcNavigation.Destination dest = NpcAgent.driveDestination("Довези меня до КБ", null);
        require(dest != null && d.npcs.startDriveTo(resident, dest, d.hero.x, d.hero.y, d.hero.z),
                "A resident finds a walkable driver door and a road route from the Plaza to KB");
        NpcMobility.Trip trip = resident.mobilityTrip;
        RideSystem.Vehicle v = trip.vehicle;
        float fx = resident.x, fz = resident.z, startX = v.x, startZ = v.z;
        for (int i = 0; i < 60 * 20 && trip.phase != NpcMobility.Phase.WAIT_PASSENGER; i++) d.advance();
        require(trip.phase == NpcMobility.Phase.WAIT_PASSENGER
                && Math.hypot(resident.x - fx, resident.z - fz) > .9f,
                "The resident physically walks to the car and waits for Denis at the door");
        require(!d.rides.residentRideAvailable(v), "A reserved car cannot be occupied by a second driver");
        float x = RideSystem.residentDoorX(v, true), z = RideSystem.residentDoorZ(v, true);
        d.placeHero(x, z, v.y);
        require("Сесть пассажиром".equals(d.mobility.interactionLabel(d.hero)) && d.mobility.interact(d.hero),
                "Denis boards through the right-side passenger interaction");
        require(d.rides.active == v && d.rides.residentPassenger(), "The camera and runner share the real fleet");
        float high = 0f;
        for (int i = 0; i < 60 * 430 && resident.mobilityTrip != null; i++) {
            d.rides.step(d.hero, 1f, -1f, true, DT, d.water);
            d.advance();
            high = Math.max(high, v.groundSpeed());
            if (d.rides.residentPassenger())
                require(Math.hypot(d.hero.x - v.x, d.hero.z - v.z) < .52f, "Passenger follows the seat throughout each drive step");
        }
        System.out.printf(Locale.ROOT, "Actual passenger drive ended (%s, %.2f seconds), position %.2f %.2f, distance %.1f m, waypoint %d/%d, speed %.1f km/h%n",
                trip.arrival, trip.age, v.x, v.z, Math.hypot(v.x - startX, v.z - startZ),
                trip.roadPoint / 2, trip.road.length / 2, high * 3.6f);
        require(trip.arrival && resident.mobilityTrip == null && d.rides.active == null,
                "The real chauffeur arrives, parks, and both characters get out");
        require(Math.hypot(v.x - startX, v.z - startZ) > 180 && Math.hypot(d.hero.x - dest.x, d.hero.z - dest.z) < 44,
                "Open route goes most of the way from the Plaza to KB and stops by its road");
        require(d.rides.residentRideAvailable(v) && !d.rides.overlapsVehicles(d.hero.x, d.hero.z, .26f, d.hero.y),
                "Legal curbside exit and released fleet reservation");
    }

    private static void residentWaterTrip(boolean paddle) throws Exception {
        District d = new District();
        NpcSystem.Actor resident = d.resident(-49.08f, 348.95f);
        d.placeHero(-48.9f, 352.65f, 0f);
        NpcAgency.Action action = paddle ? NpcAgency.Action.PADDLE : NpcAgency.Action.SWIM;
        require(d.npcs.mobilityOptions(resident).contains(action), "The Plaza ramp offers " + action);
        d.npcs.applyAgencyDecision(resident, action, d.hero.x, d.hero.z);
        require(resident.mobilityTrip != null, "Resident accepts the checked shore visit");
        boolean swimming = false, riding = false;
        float waterTravel = 0f;
        NpcMobility.Trip trip = resident.mobilityTrip;
        NpcMobility.Phase previous = null;
        for (int i = 0; i < 60 * 75 && resident.mobilityTrip != null; i++) {
            d.advance();
            if (trip.phase != previous || resident.mobilityTrip == null) {
                System.out.printf(Locale.ROOT, "%s %s at %.2f %.2f %.2f, target %.2f %.2f %.2f, wet %.2f %.2f, age %.2f, live %s%n",
                        action, trip.phase, resident.x, resident.y, resident.z, trip.entry.landX, trip.entry.landY, trip.entry.landZ,
                        trip.entry.waterX, trip.entry.waterZ, trip.age, resident.mobilityTrip != null);
                previous = trip.phase;
            }
            if (resident.residentWater == null) continue;
            swimming |= resident.residentWater.swimming();
            riding |= resident.residentWater.riding();
            waterTravel = Math.max(waterTravel, (float)Math.hypot(resident.x - trip.entry.waterX, resident.z - trip.entry.waterZ));
        }
        require(swimming && (!paddle || riding) && waterTravel > .70f,
                action + " uses the live swimmer and shares the SUP, travelled " + waterTravel);
        require(resident.mobilityTrip == null && d.world.walkable(resident.x, resident.z, resident.y),
                action + " returns to dry land: " + trip.phase + " at " + resident.x + "," + resident.z);
        System.out.println("Resident " + action + " used the Plaza ramp, moved through water and returned dry.");
    }

    private static void streetJoggers() throws Exception {
        District d = new District();
        d.placeHero(421f, 159f, 0f);
        float peak = 0f;
        for (int i = 0; i < 60 * 30; i++) {
            d.npcs.step(DT, d.hero.x, d.hero.y, d.hero.z, true, 0f, 0f, true);
            for (int slot = 0; slot < NpcSystem.CAPACITY; slot++) {
                NpcSystem.Actor actor = d.npcs.actorAt(slot);
                if (actor != null && actor.residentJogger()) peak = Math.max(peak, actor.speed);
            }
        }
        require(peak > 2.43f, "A tracked jogger actually runs on a baked district sidewalk, peak " + peak);
        System.out.printf(Locale.ROOT, "Resident street jogger reached %.2f m/s.%n", peak);
    }

    public static void main(String[] args) throws Exception {
        passengerTrip();
        residentWaterTrip(false);
        residentWaterTrip(true);
        streetJoggers();
    }
}
