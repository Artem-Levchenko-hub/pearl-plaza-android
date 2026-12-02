package ru.pearl.walk;

/** Debug starts beside optional encounters, with the player still on dry ground. */
enum EasterEggCheckpoint {
    CLINIC("Поликлиника", -89.90f, 0f, -246.50f, ClinicConversation.CENTER_X, ClinicConversation.CENTER_Z),
    HAT_SHOP("Папахи · Плаза, 3-й этаж", -48.32f, HatShop.Y, 419.20f, HatShop.VENDOR_X, HatShop.VENDOR_Z),
    BOAT("Лодка у Плазы", -49.0787f, -3.65f, 347.17f, -48.77f, 338.10f),
    ELEPHANT("Слон · школа №547", 421.35f, 0f, 160.40f, SchoolElephant.X, SchoolElephant.Z),
    CHALK_CIRCLE("Меловой круг · Decathlon", 57.32f, .10f, -237.56f, ChalkCircle.X, ChalkCircle.Z),
    FISHERMAN("Рыбак у канала", -40.90f, CanalFisherman.Y, 349.55f, CanalFisherman.X, CanalFisherman.Z),
    POLICE_WINDOW("Отдел полиции · окно", -204.75f, 0f, PoliceWindow.Z, PoliceWindow.X, PoliceWindow.Z),
    ROOF_HAY("Прыжок веры · Коновалова", TraversalCheckpoint.ROOF_HAY.x, TraversalCheckpoint.ROOF_HAY.y,
            TraversalCheckpoint.ROOF_HAY.z, RoofHaySite.ENTRY_X, RoofHaySite.DOOR_Z),
    PLAZA_WEB("Прыжок с Плазы · паутина", TraversalCheckpoint.FOOD_COURT.x, TraversalCheckpoint.FOOD_COURT.y,
            TraversalCheckpoint.FOOD_COURT.z, TraversalCheckpoint.FOOD_COURT.x, FoodCourtGlass.MASK_Z);

    final String label;
    final float x, y, z;
    private final float heading;

    EasterEggCheckpoint(String label, float x, float y, float z, float focusX, float focusZ) {
        this.label = label;
        this.x = x;
        this.y = y;
        this.z = z;
        heading = (float) Math.atan2(focusX - x, z - focusZ);
    }

    Runner approach(World world, RideSystem rides, WaterSystem water) {
        float support = world.floorNear(x, z, y);
        if (!Float.isFinite(support) || Math.abs(support - y) > .18f || !world.walkable(x, z, support)
                || world.solidAt(x, z, NpcSystem.RADIUS, support + .40f)
                || rides.overlapsParked(x, z, NpcSystem.RADIUS) || water.vehicleOverWater(x, z)) return null;
        Runner runner = new Runner(world);
        runner.x = x;
        runner.y = support;
        runner.z = z;
        runner.heading = heading;
        return runner;
    }
}
