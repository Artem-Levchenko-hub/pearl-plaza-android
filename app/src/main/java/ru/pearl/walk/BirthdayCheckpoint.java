package ru.pearl.walk;

/** Shortcuts used by the debuggable activity. */
enum BirthdayCheckpoint {
    OPENING("Предисловие", BirthdayScenario.Stage.VLAD),
    VLAD("Влад у Плазы", BirthdayScenario.Stage.VLAD),
    MARK("Марк в парке", BirthdayScenario.Stage.MARK),
    VLAD_RETURN("Снова к Владу", BirthdayScenario.Stage.VLAD_AGAIN),
    SERYOGA("Серёга у КБ", BirthdayScenario.Stage.SERYOGA),
    BENCH("Лавочка у поликлиники", BirthdayScenario.Stage.CLINIC_BENCH),
    BAKERY("Хлебник", BirthdayScenario.Stage.BAKERY_LIZA),
    ARTEM("Разбуди Артёма хлебом", BirthdayScenario.Stage.ARTEM_WAKE),
    GRISHA_PHONE("Звонок Грише", BirthdayScenario.Stage.GRISHA_CALL),
    GRISHA_YARD("Двор Гриши", BirthdayScenario.Stage.GRISHA_WAIT),
    GRISHA_ENTRANCE("Подъезд Гриши", BirthdayScenario.Stage.GRISHA_HALL),
    GRISHA_BALCONY("Гриша на балконе", BirthdayScenario.Stage.GRISHA_BALCONY),
    SNAKE("Змей у канала", BirthdayScenario.Stage.CANAL_SNAKE),
    BUCKET("Взять ведро", BirthdayScenario.Stage.CANAL_BUCKET),
    DOUSE("Полить змея", BirthdayScenario.Stage.CANAL_DOUSE),
    HOME("Дом Дениса", BirthdayScenario.Stage.DENIS_HOME),
    DIRECTOR("Концовка · Денис остаётся директором", BirthdayScenario.Stage.DENIS_HOME, true),
    FIRED("Концовка · Дениса увольняют", BirthdayScenario.Stage.DENIS_HOME, false);

    private static final float[] APPROACH_DISTANCES = {1.35f, 1.10f, 1.65f};
    private static final float[] BUCKET_APPROACH_DISTANCES = {.45f};
    final String label;
    final BirthdayScenario.Stage stage;
    final Boolean directorEnding;

    BirthdayCheckpoint(String label, BirthdayScenario.Stage stage) {
        this(label, stage, null);
    }

    BirthdayCheckpoint(String label, BirthdayScenario.Stage stage, Boolean directorEnding) {
        this.label = label;
        this.stage = stage;
        this.directorEnding = directorEnding;
    }

    Runner approach(World world, RideSystem rides, WaterSystem water, BirthdayScenario story) {
        if (stage.phoneAction()) return new Runner(world);
        return approach(world, rides, water, stage, story, this == VLAD || this == VLAD_RETURN ? 8 : 0);
    }

    static Runner cutsceneApproach(World world, RideSystem rides, WaterSystem water, BirthdayScenario.Stage stage) {
        return approach(world, rides, water, stage, null, 0);
    }

    private static Runner approach(World world, RideSystem rides, WaterSystem water, BirthdayScenario.Stage stage,
                                   BirthdayScenario story, int openSide) {
        Runner candidate = new Runner(world);
        // The offline JVM witness checks these same short, raised-level approaches.
        float[] distances = stage == BirthdayScenario.Stage.CANAL_DOUSE ? BUCKET_APPROACH_DISTANCES : APPROACH_DISTANCES;
        for (float distance : distances) {
            for (int i = 0; i < 16; i++) {
                // Approach the performer from the open side of his audience.
                double angle = (i + openSide) * Math.PI / 8;
                float x = stage.x - (float) Math.sin(angle) * distance;
                float z = stage.z + (float) Math.cos(angle) * distance;
                float y = world.floorNear(x, z, stage.y);
                if (Math.abs(y - stage.y) > .30f || !world.walkable(x, z, y)
                        || world.solidAt(x, z, NpcSystem.RADIUS, y + .4f)
                        || rides.overlapsParked(x, z, NpcSystem.RADIUS)
                        || water.blocksFenceClimb(x, z, NpcSystem.RADIUS)) continue;
                candidate.x = x;
                candidate.y = y;
                candidate.z = z;
                candidate.heading = (float) Math.atan2(stage.x - x, z - stage.z);
                if (story == null) return candidate;
                story.update(0f, candidate, false);
                if (story.action(candidate, true) != null) return candidate;
            }
        }
        return null;
    }
}
