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
                "Слон · школа №547", "Меловой круг · Decathlon", "Рыбак у канала"};
        EasterEggCheckpoint[] checkpoints = EasterEggCheckpoint.values();
        require(checkpoints.length == labels.length, "All six preview destinations must be on the menu");
        for (EasterEggCheckpoint checkpoint : checkpoints) {
            Runner runner = checkpoint.approach(world, rides, water);
            require(labels[checkpoint.ordinal()].equals(checkpoint.label), "Wrong menu label");
            require(runner != null && runner.grounded && runner.x == checkpoint.x && runner.z == checkpoint.z
                            && Math.abs(runner.y - checkpoint.y) < .015f && world.walkable(runner.x, runner.z, runner.y)
                            && !water.vehicleOverWater(runner.x, runner.z),
                    "No dry support for " + checkpoint.label);
        }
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
        System.out.println("Easter previews: six dry starts, hat and pier interaction prompts, elephant reply cleanup, chalk approach and boat anchor.");
    }
}
