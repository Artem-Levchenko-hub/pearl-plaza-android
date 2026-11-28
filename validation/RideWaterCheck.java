package ru.pearl.walk;

import android.content.Context;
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
        rides.step(runner, 0f, 0f, true, false, false, DT, water);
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

    public static void main(String[] args) throws Exception {
        World world = new World(new Context());
        openShore(world, RideSystem.Model.SEDAN);
        openShore(world, RideSystem.Model.BICYCLE);
        bridgeRail(world, RideSystem.Model.SEDAN);
        bridgeRail(world, RideSystem.Model.BICYCLE);
    }
}
