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
                "Слон · школа №547", "Меловой круг · Decathlon", "Рыбак у канала", "Отдел полиции · окно", "Прыжок веры · Коновалова"};
        EasterEggCheckpoint[] checkpoints = EasterEggCheckpoint.values();
        require(checkpoints.length == labels.length, "All eight preview destinations must be on the menu");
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
        System.out.println("Easter previews: eight dry starts, live encounters and the roof entrance verified.");
    }

    private static void policeWindow(World world, RideSystem rides, WaterSystem water) {
        Runner runner = EasterEggCheckpoint.POLICE_WINDOW.approach(world, rides, water);
        PoliceWindow window = new PoliceWindow();
        float approachX = runner.x, yaw = runner.heading;
        require(world.solidAt(PoliceWindow.X - .24f, PoliceWindow.Z, .06f, PoliceWindow.Y)
                        && !world.solidAt(PoliceWindow.X + .24f, PoliceWindow.Z, .06f, PoliceWindow.Y),
                "The sound source belongs on the actual station wall");
        window.update(.016f, runner, yaw, true);
        require(window.sound() == null, "Arrival at the preview must wait for an approach");
        for (int frame = 0; frame < 180 && window.sound() == null; frame++) {
            runner.step(-.70f, 0f, 1f / 60f);
            window.update(1f / 60f, runner, yaw, true);
        }
        PoliceWindow.Sound approach = window.sound();
        require(approach != null && window.caption() == null && !window.pollCompleted(),
                "Walking to the window starts its background audio before the shout");
        runner.x = PoliceWindow.X + 2f;
        window.update(1.75f, runner, 0f, true);
        PoliceWindow.Sound close = window.sound();
        require(close.left > close.right && close.left > approach.left && close.right > 0f
                        && "Из окна: Тринадцатая колония отдыхает!".equals(window.caption()),
                "The shout should be louder nearby and balanced toward the window");
        window.update(3f, runner, yaw, true);
        require(window.sound() != null && window.caption() == null && !window.pollCompleted(),
                "The music and background cries continue past the caption");
        runner.x = approachX + 5f;
        window.update(.1f, runner, yaw, true);
        require(window.sound() == null && !window.pollCompleted(), "Leaving early should stop the audio without credit");
        runner.x = PoliceWindow.X + 3f;
        window.update(0f, runner, yaw, true);
        require(window.sound() != null, "Returning to the window should replay the clip");
        window.update(7.45f, runner, yaw, true);
        require(window.sound() == null && window.pollCompleted() && !window.pollCompleted(),
                "The full clip should complete exactly once");
        window.update(.016f, runner, yaw, true);
        require(window.sound() == null, "Standing in place must not loop the encounter");
        System.out.println("Police window: dry approach, stereo and distance, shout timing, early exit and completed visit.");
    }
}
