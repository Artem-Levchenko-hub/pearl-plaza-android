package ru.pearl.walk;

/** Verified starts and local hints for optional encounters. */
enum EasterEggCheckpoint {
    CLINIC("Поликлиника", -89.90f, 0f, -246.50f, ClinicConversation.CENTER_X, ClinicConversation.CENTER_Z,
            "У поликлиники все обычно спешат мимо. Попробуй задержаться на улице у входа.",
            "поликлиник", "медсестр"),
    HAT_SHOP("Папахи · Плаза, 3-й этаж", -48.32f, HatShop.Y, 419.20f, HatShop.VENDOR_X, HatShop.VENDOR_Z,
            "На третьем этаже Плазы все смотрят на витрины вдоль стен. Пройдись как-нибудь по середине зала.",
            "папах", "шапк", "головной убор"),
    BOAT("Лодка у Плазы", -49.0787f, -3.65f, 347.17f, -48.77f, 338.10f,
            "За Плазой есть спуск прямо к каналу. Внизу шум торгового центра почти пропадает.",
            "лодк", "попутчиц", "гребл"),
    ELEPHANT("Слон · школа №547", 421.35f, 0f, 160.40f, SchoolElephant.X, SchoolElephant.Z,
            "Мимо 547-й школы легко пройти и ни разу не взглянуть во двор. А зря.",
            "слон", "547"),
    CHALK_CIRCLE("Меловой круг · Decathlon", 57.32f, .10f, -237.56f, ChalkCircle.X, ChalkCircle.Z,
            "У «Декатлона» все смотрят на вывески. Там стоит иногда смотреть под ноги.",
            "мелов", "декатлон", "decathlon"),
    FISHERMAN("Рыбак у канала", -40.90f, CanalFisherman.Y, 349.55f, CanalFisherman.X, CanalFisherman.Z,
            "Если гуляешь у Плазы, спустись на причал. На уровне воды у канала совсем другой шум.",
            "рыбак", "рыболов", "удочк"),
    POLICE_WINDOW("Отдел полиции · окно", -204.75f, 0f, PoliceWindow.Z, PoliceWindow.X, PoliceWindow.Z,
            "У отдела полиции с восточной стороны бывает шумно даже в тихий день.",
            "окно полиции", "полици", "полицейск"),
    ROOF_HAY("Прыжок веры · Коновалова", TraversalCheckpoint.ROOF_HAY.x, TraversalCheckpoint.ROOF_HAY.y,
            TraversalCheckpoint.ROOF_HAY.z, RoofHaySite.ENTRY_X, RoofHaySite.DOOR_Z,
            "На Коновалова загляни в ближайший подъезд со стороны двора. Оттуда район виден лучше.",
            "прыжок веры", "стог", "сено", "коновалов", "крыш"),
    PLAZA_WEB("Прыжок с Плазы · паутина", TraversalCheckpoint.FOOD_COURT.x, TraversalCheckpoint.FOOD_COURT.y,
            TraversalCheckpoint.FOOD_COURT.z, TraversalCheckpoint.FOOD_COURT.x, FoodCourtGlass.MASK_Z,
            "На фудкорте Плазы все смотрят на меню. У дальних окон тоже стоит задержаться.",
            "прыжок с плазы", "паутин", "фудкорт", "стекло фудкорта");

    final String label, hint;
    final String[] aliases;
    final EasterEggProgress.Egg egg;
    final float x, y, z;
    private final float heading;

    EasterEggCheckpoint(String label, float x, float y, float z, float focusX, float focusZ,
                        String hint, String... aliases) {
        this.label = label;
        this.hint = hint;
        this.aliases = aliases;
        egg = EasterEggProgress.Egg.valueOf(name());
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
