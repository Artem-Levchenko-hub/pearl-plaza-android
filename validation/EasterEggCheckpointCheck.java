package ru.pearl.walk;

/** Preview destinations use the packaged map and enter the ordinary encounter gates. */
public final class EasterEggCheckpointCheck {
    private static void require(boolean value, String message) {
        if (!value) throw new AssertionError(message);
    }

    public static void main(String[] args) throws Exception {
        World world = new World(new android.content.Context());
        RideSystem rides = new RideSystem(world);
        WaterSystem water = new WaterSystem(world, world.waterData, rides::overlapsVehicles);
        String[] labels = {"Поликлиника", "Папахи · Плаза, 3-й этаж", "Лодка у Плазы",
                "Слон · школа №547", "Меловой круг · Decathlon", "Рыбак у канала", "Отдел полиции · окно", "Прыжок веры · Коновалова", "Прыжок с Плазы · паутина"};
        EasterEggCheckpoint[] checkpoints = EasterEggCheckpoint.values();
        require(checkpoints.length == labels.length, "All nine preview destinations must be on the menu");
        for (EasterEggCheckpoint checkpoint : checkpoints) {
            Runner runner = checkpoint.approach(world, rides, water);
            require(labels[checkpoint.ordinal()].equals(checkpoint.label), "Wrong menu label");
            require(runner != null && runner.grounded && runner.x == checkpoint.x && runner.z == checkpoint.z
                            && Math.abs(runner.y - checkpoint.y) < .015f && world.walkable(runner.x, runner.z, runner.y)
                            && !water.vehicleOverWater(runner.x, runner.z),
                    "No dry support for " + checkpoint.label);
        }
        Runner clinic = EasterEggCheckpoint.CLINIC.approach(world, rides, water);
        double rightX = Math.cos(clinic.heading), rightZ = Math.sin(clinic.heading);
        double nurseSide = (ClinicConversation.NURSE_X - clinic.x) * rightX
                + (ClinicConversation.NURSE_Z - clinic.z) * rightZ;
        double manSide = (ClinicConversation.MAN_X - clinic.x) * rightX
                + (ClinicConversation.MAN_Z - clinic.z) * rightZ;
        require(nurseSide < -.35 && manSide > .35, "Both clinic actors should be visible beside the player");
        Runner hat = EasterEggCheckpoint.HAT_SHOP.approach(world, rides, water);
        require(HatShop.inReach(hat) && new HatShop().poll() == null,
                "The preview should put the player in range of the seller without queuing the scene");
        Runner fisher = EasterEggCheckpoint.FISHERMAN.approach(world, rides, water);
        require(CanalFisherman.inReach(fisher) && new CanalFisherman().poll() == null,
                "The preview should keep the fisherman and the player on the dry pier");
        Runner elephant = EasterEggCheckpoint.ELEPHANT.approach(world, rides, water);
        SchoolElephant scene = new SchoolElephant(world);
        require(scene.action(elephant) != null && scene.caption() == null, "Elephant preview begins before talking");
        require(scene.interact(elephant) != null && scene.caption() != null, "Elephant responds after interaction");
        scene.cancelReply();
        scene.advance(3f);
        require(scene.caption() == null && !scene.pollCompleted(), "A preview response must not finish after return");
        Runner chalk = EasterEggCheckpoint.CHALK_CIRCLE.approach(world, rides, water);
        ChalkCircle circle = new ChalkCircle(world);
        require(Math.hypot(chalk.x - ChalkCircle.X, chalk.z - ChalkCircle.Z) > ChalkCircle.RADIUS + .50
                        && !circle.advance(chalk, 0f, 0f, true) && !circle.trapped() && circle.poll() == null,
                "The preview must start clear of the chalk trap");
        for (int frame = 0; frame < 160 && !circle.trapped(); frame++) {
            float dx = ChalkCircle.X - chalk.x, dz = ChalkCircle.Z - chalk.z;
            chalk.step(.56f * dx, .56f * dz, 1f / 60f);
            circle.advance(chalk, dx, dz, true);
        }
        require(circle.trapped(), "The chalk circle is reachable by ordinary movement from its preview");
        float[] dry = water.snapshot();
        WaterSystem.Board boat = water.boat();
        require(boat != null && Math.abs(boat.x + 48.77f) < .005f && Math.abs(boat.z - 338.10f) < .005f,
                "The boat must have its public slip anchor");
        boat.z -= 1.20f;
        Runner bank = EasterEggCheckpoint.BOAT.approach(world, rides, water);
        water.restore(dry, bank);
        require(!water.ownsRunner() && Math.abs(water.boat().z - 338.10f) < .005f,
                "The dry preview snapshot restores the original boat anchor");
        policeWindow(world, rides, water);
        Runner roof = EasterEggCheckpoint.ROOF_HAY.approach(world, rides, water);
        RoofHaySite site = new RoofHaySite(world);
        for (int frame=0; frame<120 && site.action(roof)==null; frame++) roof.step(.65f,0f,1f/60f);
        require(site.ready() && RoofHaySite.UP.equals(site.action(roof)),
                "The ordinary roof entrance is reachable on foot from the leap preview");
        Runner plaza = EasterEggCheckpoint.PLAZA_WEB.approach(world, rides, water);
        require(plaza.heading == TraversalCheckpoint.FOOD_COURT.heading
                        && world.foodCourtGlass.findPane(plaza.x, plaza.y, plaza.z, 0f, -1f, true, false) != null,
                "The Plaza Easter egg starts facing the actual food-court window");
        System.out.println("Easter previews: nine dry starts, live encounters and the traversal entrances verified.");
    }

    private static void policeWindow(World world, RideSystem rides, WaterSystem water) {
        Runner runner = EasterEggCheckpoint.POLICE_WINDOW.approach(world, rides, water);
        PoliceWindow window = new PoliceWindow();
        float approachX = runner.x;
        require(world.solidAt(PoliceWindow.X - .24f, PoliceWindow.Z, .06f, PoliceWindow.Y)
                        && !world.solidAt(PoliceWindow.X + .24f, PoliceWindow.Z, .06f, PoliceWindow.Y),
                "The sound source belongs on the actual station wall");
        window.update(runner, true);
        require(window.playback() == null, "Arrival at the preview must wait for an approach");
        for (int frame = 0; frame < 180 && window.playback() == null; frame++) {
            runner.step(-.70f, 0f, 1f / 60f);
            window.update(runner, true);
        }
        PoliceWindow.Playback recording = window.playback();
        require(recording != null && !window.pollCompleted(), "Walking to the window starts the recording");
        for (int frame = 0; frame < 1800; frame++) window.update(runner, true);
        require(window.playback() == recording && !window.pollCompleted(),
                "Simulation ticks alone never finish or restart the recording");
        runner.x = approachX + 5f;
        window.update(runner, false);
        require(window.playback() == recording && !window.pollCompleted(),
                "Leaving the approach must keep the original recording playing");
        runner.x = PoliceWindow.X + 3f;
        window.update(runner, true);
        require(window.playback() == recording, "Returning during playback must keep the same recording instance");
        recording.finish();
        window.update(runner, true);
        require(window.playback() == null && window.pollCompleted() && !window.pollCompleted(),
                "The playback completion callback must count the encounter exactly once");
        window.update(runner, true);
        require(window.playback() == null, "Standing in place must not loop the recording");
        runner.x = approachX + 5f;
        window.update(runner, true);
        runner.x = PoliceWindow.X + 3f;
        window.update(runner, true);
        PoliceWindow.Playback revisit = window.playback();
        require(revisit != null && revisit != recording, "A later visit can start a new recording");
        revisit.fail();
        window.update(runner, true);
        require(window.playback() == null && !window.pollCompleted(), "A playback error must not count the encounter");
        System.out.println("Police window: uninterrupted recording, end-of-file completion, and repeat visit passed.");
    }
}
