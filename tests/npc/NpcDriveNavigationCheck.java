package ru.pearl.walk;

import android.content.Context;
import android.content.res.AssetManager;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.DataOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Arrays;

public final class NpcDriveNavigationCheck {
    private static void require(boolean condition, String message) {
        if (!condition) throw new AssertionError(message);
    }

    private static Context straightRoad(boolean wall, boolean canal) throws Exception {
        String world = "{\"play\":[[-55,-32],[55,-32],[55,32],[-55,32],[-55,-32]],"
                + "\"spawn\":[-25,2],\"yaw\":0,\"supports\":[],\"obstacles\":"
                + (wall ? "[[[[-1,-32],[1,-32],[1,32],[-1,32],[-1,-32]]]]" : "[]")
                + (canal ? ",\"water\":{\"level\":0,\"areas\":[[[[-1,-32],[1,-32],[1,32],[-1,32],[-1,-32]]]],"
                        + "\"access\":[],\"boards\":[]}" : "") + "}";
        ByteArrayOutputStream bytes = new ByteArrayOutputStream();
        try (DataOutputStream out = new DataOutputStream(bytes)) {
            out.writeInt(0x4e445231); // NDR1
            out.writeShort(5);
            out.writeShort(4);
            for (float x : new float[]{-35f, -15f, 5f, 25f, 45f}) {
                out.writeFloat(x);
                out.writeFloat(0f);
            }
            for (int i = 0; i < 4; i++) {
                out.writeShort(i);
                out.writeShort(i + 1);
                out.writeShort(640);
                out.writeByte(7); // Both directions and eligible for a roadside stop.
            }
        }
        return new Context() {
            @Override public AssetManager getAssets() {
                return new AssetManager() {
                    @Override public InputStream open(String name) throws IOException {
                        if (name.equals("world.json")) {
                            return new ByteArrayInputStream(world.getBytes(StandardCharsets.UTF_8));
                        }
                        if (name.equals("resident-roads.bin")) return new ByteArrayInputStream(bytes.toByteArray());
                        return super.open(name);
                    }
                };
            }
        };
    }

    private static void roadFixtures() throws Exception {
        for (boolean wall : new boolean[]{false, true}) {
            Context context = straightRoad(wall, false);
            World world = new World(context);
            RideSystem rides = new RideSystem(world);
            NpcDriveNavigation routes = new NpcDriveNavigation(world, context);
            for (RideSystem.Model model : new RideSystem.Model[]{RideSystem.Model.SEDAN, RideSystem.Model.HATCHBACK,
                    RideSystem.Model.SUV, RideSystem.Model.SPORTS_CAR}) {
                RideSystem.Vehicle car = new RideSystem.Vehicle(rides, 297, model, 0, -25f, 0f, (float) (Math.PI * .5));
                float[] path = routes.route(rides, car, 30f, 0f, 6f);
                if (wall) {
                    require(path == null, model + " routed through a wall that interrupts the mapped road");
                } else {
                    require(path != null && path.length >= 4 && path[path.length - 2] > 15f
                                    && path[path.length - 1] > 2.3f,
                            model + " did not reach a roadside stop short of the landmark");
                    require(Arrays.equals(path, routes.route(rides, car, 30f, 0f, 6f)), "Route should be repeatable");
                }
                require(car.x == -25f && car.z == 0f, "Route search moved the live vehicle");
                car.placed = false;
            }
        }
        Context context = straightRoad(false, true);
        World world = new World(context);
        RideSystem rides = new RideSystem(world);
        RideSystem.Vehicle car = new RideSystem.Vehicle(rides, 297, RideSystem.Model.SEDAN, 0,
                -25f, 0f, (float) (Math.PI * .5));
        NpcDriveNavigation routes = new NpcDriveNavigation(world, context);
        require(routes.route(rides, car, 30f, 0f, 6f) == null, "The road graph must not bridge an actual canal");
    }

    private static void cycleCruises() throws Exception {
        Context context = straightRoad(false, false);
        World world = new World(context);
        RideSystem rides = new RideSystem(world);
        NpcDriveNavigation routes = new NpcDriveNavigation(world, context);
        for (RideSystem.Model model : new RideSystem.Model[]{RideSystem.Model.BICYCLE, RideSystem.Model.SCOOTER,
                RideSystem.Model.MOTORCYCLE, RideSystem.Model.SPORT_MOTORCYCLE}) {
            RideSystem.Vehicle ride = new RideSystem.Vehicle(rides, 297, model, 0, -25f, 0f, (float) (Math.PI * .5));
            float[] path = routes.cruise(rides, ride, 2);
            require(path != null && path[path.length - 2] > -5f, model + " should reach a nearby roadside stop");
            require(routes.route(rides, ride, 30f, 0f, 6f) == null, "Named passenger trips require a car");
            ride.placed = false;
        }
    }

    private static void district() throws Exception {
        Context context = new Context();
        World world = new World(context);
        RideSystem rides = new RideSystem(world);
        NpcDriveNavigation routes = new NpcDriveNavigation(world, context);
        RideSystem.Vehicle plazaCar = rides.availableCourierRide(3);
        NpcNavigation.Destination target = NpcNavigation.destination("Проводи меня к КБ", null);
        long started = System.nanoTime();
        float[] path = routes.route(rides, plazaCar, target.x, target.y, target.z);
        require(path != null && path.length >= 6, "Parked Plaza car could not reach КБ by the district roads");
        float x = path[path.length - 2], z = path[path.length - 1];
        require(Math.hypot(x - target.x, z - target.z) <= 60f, "The car stopped too far from КБ");
        System.out.printf(java.util.Locale.ROOT, "Plaza to КБ in %.0f ms, %d waypoints, stop (%.1f, %.1f)%n",
                (System.nanoTime() - started) / 1e6, path.length / 2, x, z);

        NpcPlaces places = NpcPlaces.read(Files.readString(Path.of("app/src/main/assets/npc-places.json")));
        String bakeryRequest = NpcAgent.driveTarget("Подвези меня до Хлебника");
        NpcPlaces.Lookup bakery = places.find(bakeryRequest, plazaCar.x, plazaCar.y, plazaCar.z);
        require(bakery.candidates.size() == 1 && bakery.candidates.get(0).name.equals("Хлебник"),
                "The player's exact passenger request resolves to the mapped bakery");
        for (NpcNavigation.Destination entrance : bakery.candidates.get(0).approaches) {
            float[] bakeryRoute = routes.route(rides, plazaCar, entrance.x, entrance.y, entrance.z);
            if (bakeryRoute != null && bakeryRoute.length >= 6
                    && Math.hypot(bakeryRoute[bakeryRoute.length - 2] - entrance.x, bakeryRoute[bakeryRoute.length - 1] - entrance.z) < 44f)
                return;
        }
        throw new AssertionError("Parked Plaza car could not reach a roadside stop near Хлебник");
    }

    public static void main(String[] args) throws Exception {
        roadFixtures();
        cycleCruises();
        district();
        System.out.println("NpcDriveNavigationCheck passed (car and cycle chassis, walls and water, real parking-to-landmark route).");
    }
}
