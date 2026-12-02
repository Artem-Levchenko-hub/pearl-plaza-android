package ru.pearl.walk;

import android.content.Context;
import java.util.Arrays;
import java.util.Locale;

public final class RideWaterCheck {
    private static final float DT = 1f / 120f;
    private static final float EAST = (float) (Math.PI * .5);

    private static void require(boolean condition, String detail) {
        if (!condition) throw new AssertionError(detail);
    }

    private static RideSystem.Vehicle park(World world, RideSystem rides, Runner runner,
                                           RideSystem.Model model, float x, float z, float heading) {
        int id = -1;
        for (RideSystem.Vehicle vehicle : rides.vehicles) {
            if (vehicle.model != model) continue;
            id = vehicle.id;
            break;
        }
        require(id >= 0, "Missing " + model + " on the baked map");
        float[] saved = rides.snapshot();
        saved[1] = id;
        for (int at = 2; at < saved.length; at += 5) {
            if (saved[at] != id) continue;
            saved[at + 1] = x;
            saved[at + 2] = z;
            saved[at + 3] = heading;
            saved[at + 4] = world.floor(x, z);
            break;
        }
        rides.restore(saved, runner);
        require(rides.active != null && rides.active.id == id, "Could not stage " + model);
        require(Math.hypot(runner.x - x, runner.z - z) < .05f, "Wrong starting point for " + model);
        return rides.active;
    }

    private static void drive(RideSystem rides, Runner runner, WaterSystem water) {
        rides.step(runner, 0f, 1f, false, DT, water);
    }

    private static void restoreMidair(World world, RideSystem rides, RideSystem.Vehicle vehicle,
                                      float level) {
        RideSystem restored = new RideSystem(world);
        Runner seated = new Runner(world);
        restored.restore(rides.snapshot(), seated);
        require(restored.active != null && restored.active.id == vehicle.id && seated.y > level + .04f
                        && restored.fits(restored.active, seated.x, seated.z, seated.heading),
                vehicle.model + " save did not restore a clear dry seat");
    }

    private static void openShore(World world, RideSystem.Model model) throws Exception {
        RideSystem rides = new RideSystem(world);
        WaterSystem water = new WaterSystem(world, world.waterData, rides::overlapsVehicles);
        Runner runner = new Runner(world);
        RideSystem.Vehicle vehicle = park(world, rides, runner, model, 747.600f, 275.320f, EAST);
        float recoveryX = Float.NaN;
        int airborne = 0;
        for (int i = 0; i < 1440 && !water.ownsRunner(); i++) {
            float x = runner.x, y = runner.y, z = runner.z;
            drive(rides, runner, water);
            require(Math.hypot(runner.x - x, runner.z - z) < .23f
                            && Math.abs(runner.y - y) < .17f,
                    model + " left the continuous route");
            require(rides.airborne() == (!runner.grounded && !water.ownsRunner()),
                    model + " rider and vehicle render disagree about the fall");
            if (rides.droppingIntoWater() && Float.isNaN(recoveryX)) recoveryX = x;
            if (!runner.grounded && !water.ownsRunner()) {
                airborne++;
                require(rides.active == vehicle && !rides.interact(runner),
                        model + " allowed an airborne exit");
                if (airborne == 10) restoreMidair(world, rides, vehicle, water.level());
            }
        }
        require(airborne >= 20 && water.swimming() && rides.active == null && !rides.droppingIntoWater()
                        && runner.y <= water.level() + .09f && !runner.grounded,
                model + " did not pass from the high bank into swimming");
        require(water.clothingWet() >= .25f, model + " splash did not wet the player");
        require(vehicle.placed && vehicle.speed == 0f && vehicle.x <= recoveryX + .1f
                        && rides.fits(vehicle, vehicle.x, vehicle.z, vehicle.heading),
                model + " did not recover dry and accessible");
        require(water.boardCount() == 2, "The original two SUPs must remain available");

        WaterSystem reopened = new WaterSystem(world, world.waterData, rides::overlapsVehicles);
        Runner savedRunner = new Runner(world);
        require(reopened.restore(water.snapshot(), savedRunner) && reopened.swimming(),
                model + " splash save did not restore to swimming");
        for (int i = 0; i < 70; i++) water.step(runner, 1f, 0f, DT);
        require(water.swimming() && runner.y < water.level() - .44f, "Swim stroke did not resume");
        System.out.printf(Locale.ROOT, "%s Duderhof drop: %d airborne steps, swimmer at %.3f, %.3f.%n",
                model, airborne, runner.x, runner.y);
    }

    private static void bridgeRail(World world, RideSystem.Model model) throws Exception {
        RideSystem rides = new RideSystem(world);
        WaterSystem water = new WaterSystem(world, world.waterData, rides::overlapsVehicles);
        Runner runner = new Runner(world);
        RideSystem.Vehicle vehicle = park(world, rides, runner, model, 618f, -355.5f, .26f);
        float startX = runner.x, deckY = runner.y;
        for (int i = 0; i < 840; i++) {
            drive(rides, runner, water);
            require(!water.ownsRunner() && !rides.droppingIntoWater() && rides.active == vehicle,
                    "Valaam railing yielded to " + model);
        }
        require(runner.x > startX + .1f && runner.x < 620.5f && Math.abs(runner.y - deckY) < .12f
                        && runner.grounded && Math.abs(vehicle.speed) < .001f,
                model + " did not drive up to the Valaam railing and stop");
        System.out.printf(Locale.ROOT, "%s stopped at the Valaam railing at %.3f on the dry deck.%n",
                model, runner.x);
    }

    private static void plazaRowboat(World world) throws Exception {
        WaterSystem water = new WaterSystem(world, world.waterData);
        Runner runner = new Runner(world);
        runner.x = -49.0787f;
        runner.z = 347.17f;
        runner.y = world.floor(runner.x, runner.z);
        for (int i = 0; i < 960 && runner.z > 340f && water.action(runner) != WaterSystem.Action.MOUNT; i++) {
            if (!water.step(runner, 0f, -1f, DT)) runner.step(0f, -1f, DT);
        }
        require(runner.z > 340f && "Сесть в лодку".equals(water.interactionLabel(runner))
                        && water.interact(runner) && water.ridingBoat(),
                "Plaza's public ramp did not lead to a boardable rowboat: z=" + runner.z);
        water.step(runner, 0f, 0f, DT);
        for (int i = 0; i < 51; i++) water.step(runner, 0f, 0f, DT);
        WaterSystem restoredBoarding = new WaterSystem(world, world.waterData);
        Runner boardingRunner = new Runner(world);
        require(restoredBoarding.restore(water.snapshot(), boardingRunner) && restoredBoarding.ridingBoat()
                        && Math.hypot(runner.x - boardingRunner.x, runner.z - boardingRunner.z) < .02f,
                "The boat mount did not survive a save mid-animation");
        for (int i = 0; i < 1200; i++) water.step(runner, 0f, 0f, DT);
        WaterSystem.Board boat = water.boat();
        require(water.boatLine() == null && !water.pollBoatDialogueCompleted()
                        && water.boardCount() == 2 && water.craftCount() == 3
                        && Math.abs(runner.z - (boat.z + WaterSystem.BOAT_RIDER_Z)) < .006f,
                "Idle time counted as rowing, or a craft or seat was lost");
        int moved = 0;
        float startZ = boat.z;
        for (int i = 0; i < 1200 && water.boatLine() == null; i++) {
            float before = boat.z;
            water.step(runner, 0f, -1f, DT);
            if (boat.z < before && boat.speed > .35f) moved++;
        }
        require(moved >= 950 && moved <= 970 && boat.z < startZ - 14f
                        && water.boatLine() == BoatDialogue.Line.QUESTION && !water.pollBoatDialogueCompleted(),
                "The first line must follow eight seconds of actual rowing. Moving steps: " + moved + ", z=" + boat.z);
        WaterSystem reopened = new WaterSystem(world, world.waterData);
        Runner savedRunner = new Runner(world);
        require(reopened.restore(water.snapshot(), savedRunner) && reopened.ridingBoat()
                        && reopened.boatLine() == BoatDialogue.Line.QUESTION,
                "Saving a boat trip lost its dialogue or craft");
        for (int i = 0; i < 360 && reopened.action(savedRunner) != WaterSystem.Action.DISMOUNT; i++)
            reopened.step(savedRunner, 0f, 0f, DT);
        require(reopened.boatLine() != null && reopened.interact(savedRunner),
                "Could not dismount before finishing the conversation");
        for (int i = 0; i < 1200; i++) reopened.step(savedRunner, 0f, 0f, DT);
        require(reopened.boatLine() == null && !reopened.pollBoatDialogueCompleted(),
                "An interrupted conversation earned the optional reward");

        BoatDialogue.Line[] lines = BoatDialogue.Line.values();
        int heard = 0;
        BoatDialogue.Line previous = null;
        for (int i = 0; i < 1440; i++) {
            water.step(runner, 0f, 0f, DT);
            BoatDialogue.Line line = water.boatLine();
            if (line != null && line != previous)
                require(heard < lines.length && line == lines[heard++], "Wrong order in the boat conversation");
            previous = line;
        }
        require(heard == 3 && water.boatLine() == null && water.pollBoatDialogueCompleted()
                        && !water.pollBoatDialogueCompleted(), "The optional reward must complete exactly once");
        require(reopened.restore(water.snapshot(), savedRunner) && reopened.boatLine() == null,
                "Restoring a finished trip restarted its dialogue");
        for (int i = 0; i < 120; i++) reopened.step(savedRunner, 0f, 0f, DT);
        require(!reopened.pollBoatDialogueCompleted(), "A completed trip incorrectly earned a second reward after restore");
        require(water.interact(runner) && !water.ridingBoat(), "Stopped rowboat offered no safe exit");
        for (int i = 0; i < 100; i++) water.step(runner, 0f, 0f, DT);
        require(water.ownsRunner() && water.boatLine() == null && !water.pollBoatDialogueCompleted()
                        && "Сесть в лодку".equals(water.interactionLabel(runner)),
                "The boat exit did not leave a swimmer who can reboard");
        System.out.println("Plaza rowboat: both SUPs kept, boardable from ramp, seated, 8s rowing, three lines, one reward and safe exit.");
    }

    private static void legacySup(World world) throws Exception {
        WaterSystem water = new WaterSystem(world, world.waterData);
        Runner runner = new Runner(world);
        float[] legacy = Arrays.copyOf(water.snapshot(), 30);
        legacy[0] = 1;
        legacy[1] = 3;
        legacy[16] = 0;
        // A pre-boat player could have parked the first SUP at the new mooring.
        legacy[22] = water.boat().x;
        legacy[23] = water.boat().z;
        require(water.restore(legacy, runner) && water.riding() && !water.ridingBoat()
                        && Math.abs(runner.x - legacy[22]) < .001f && Math.abs(runner.z - legacy[23]) < .001f
                        && Math.hypot(water.boat().x - runner.x, water.boat().z - runner.z) > 1.15f,
                "Legacy occupied SUP was not retained when the mooring overlapped it");
        System.out.println("Legacy SUP save: existing ride and parking retained, rowboat found a clear mooring.");
    }

    private static void rowboatCollision(World world) throws Exception {
        WaterSystem water = new WaterSystem(world, world.waterData);
        Runner runner = new Runner(world);
        float[] atSup = water.snapshot();
        atSup[1] = 3;
        atSup[16] = 2;
        atSup[30] = -49.3f;
        atSup[31] = water.board(0).z;
        atSup[32] = EAST;
        require(water.restore(atSup, runner) && water.ridingBoat(), "Could not stage a rowboat facing SUP 1");
        for (int i = 0; i < 1260; i++) water.step(runner, 1f, 0f, DT);
        float impactX = water.boat().x;
        require(impactX > atSup[30] + .40f && impactX + 1.5f < water.board(0).x
                        && water.boat().speed == 0f && water.boatLine() == null,
                "The rowboat did not stop against the SUP, or rowing against it started the dialogue");
        float impactZ = water.boat().z;
        for (int i = 0; i < 360; i++) water.step(runner, 0f, -1f, DT);
        require(water.boat().z < impactZ - .60f, "The blocked rowboat could not steer away");
        System.out.printf(Locale.ROOT, "Rowboat stopped at another craft at x %.3f and steered away.%n", impactX);
    }

    public static void main(String[] args) throws Exception {
        World world = new World(new Context());
        openShore(world, RideSystem.Model.SEDAN);
        openShore(world, RideSystem.Model.BICYCLE);
        bridgeRail(world, RideSystem.Model.SEDAN);
        bridgeRail(world, RideSystem.Model.BICYCLE);
        plazaRowboat(world);
        legacySup(world);
        rowboatCollision(world);
    }
}
