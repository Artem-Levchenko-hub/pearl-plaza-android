package ru.pearl.walk;

import java.util.Random;

/** The thirteen resident profiles in NpcDialogue.Actor order. Positions prefer nearby baked routes. */
final class NpcResidents {
    static final class Activity {
        final String walking, resting;
        final float pace, pause, glance;

        Activity(String walking, String resting, float pace, float pause, float glance) {
            this.walking = walking;
            this.resting = resting;
            this.pace = pace;
            this.pause = pause;
            this.glance = glance;
        }
    }

    static final class Profile {
        final float homeX, homeZ;
        final int offset;
        final Activity morning, daytime, evening;
        final EasterEggCheckpoint clue;

        Profile(float homeX, float homeZ, int offset, Activity morning, Activity daytime, Activity evening,
                EasterEggCheckpoint clue) {
            this.homeX = homeX;
            this.homeZ = homeZ;
            this.offset = offset;
            this.morning = morning;
            this.daytime = daytime;
            this.evening = evening;
            this.clue = clue;
        }

        Activity at(int minute) {
            int hour = Math.floorMod(minute + offset, 1440) / 60;
            if (hour >= 6 && hour < 11) return morning;
            return hour < 17 && hour >= 11 ? daytime : evening;
        }
    }

    private static final Profile[] CAST = {
        new Profile(-49, 373, 0, activity("гуляет в спокойном темпе", "осматривает окрестности", .89f, 1.3f, .36f),
                activity("идёт неспешно, смотрит по сторонам", "прислушивается", .92f, 1.4f, -.28f),
                activity("заканчивает прогулку", "на минуту задержалась", .96f, 1.15f, .2f), EasterEggCheckpoint.FISHERMAN),
        new Profile(-65, 466, 24, activity("неспешно идёт к месту встречи", "ждёт знакомого", .86f, 1.7f, -.22f),
                activity("разминает ноги, пока ждёт", "высматривает знакомого", .91f, 1.55f, .43f),
                activity("собирается уходить", "в последний раз оглядывается", 1.02f, 1.12f, .32f), EasterEggCheckpoint.PLAZA_WEB),
        new Profile(-54, 453, -34, activity("идёт, замечая вывески", "присматривается к ориентирам", .97f, 1.14f, .35f),
                activity("идёт по делам", "сверяется, куда дальше идти", 1.07f, .94f, -.32f),
                activity("идёт размеренно", "осматривается перед уходом", .93f, 1.21f, .21f), EasterEggCheckpoint.HAT_SHOP),
        new Profile(-45, 438, 11, activity("идёт проверить велостойки", "осматривает проход", 1.03f, 1.07f, .19f),
                activity("идёт спокойным шагом", "даёт другим пройти", .98f, 1.12f, -.2f),
                activity("заканчивает дела на сегодня", "смотрит, свободно ли впереди", 1.01f, 1.04f, .24f), EasterEggCheckpoint.BOAT),
        new Profile(-65, 421, 43, activity("выбирает удобный проход", "прикидывает, куда свернуть", 1.11f, .96f, .33f),
                activity("двигается бодро, осматривая повороты", "изучает развилку", 1.08f, 1.05f, -.40f),
                activity("идёт знакомым путём", "на секунду остановилась", .98f, 1.10f, .19f), EasterEggCheckpoint.PLAZA_WEB),
        new Profile(-79, 507, -18, activity("идёт вдоль проезда", "смотрит, свободна ли дорога", .94f, 1.2f, -.34f),
                activity("идёт размеренно", "пропускает движение", .97f, 1.18f, .38f),
                activity("смотрит вдоль дороги на ходу", "выбирает свободный проход", .95f, 1.31f, -.27f), EasterEggCheckpoint.POLICE_WINDOW),
        new Profile(-10, 191, 51, activity("торопится к остановке", "оценивает время ожидания", 1.12f, .96f, .20f),
                activity("идёт по запланированному маршруту", "ждёт следующего отправления", .99f, 1.55f, .29f),
                activity("идёт быстро, поглядывая вперёд", "проверяет, пора ли идти", 1.10f, 1.07f, -.22f), EasterEggCheckpoint.CLINIC),
        new Profile(-45, 466, -42, activity("вышел пройтись после кофе", "передохнул по дороге", .91f, 1.29f, .21f),
                activity("идёт и обдумывает дальнейшие дела", "на коротком перерыве", .96f, 1.27f, -.18f),
                activity("идёт домой", "минуту стоит в стороне", 1.04f, 1.11f, .18f), EasterEggCheckpoint.HAT_SHOP),
        new Profile(-88, 185, 9, activity("идёт за покупками", "даёт встречным пройти", 1.04f, 1.14f, -.19f),
                activity("возвращается с покупок", "ненадолго остановилась", .94f, 1.29f, .24f),
                activity("направляется домой", "прикидывает, что приготовить", .98f, 1.18f, .19f), EasterEggCheckpoint.CLINIC),
        new Profile(421, 159, 3, activity("двигается быстрым шагом после пробежки", "восстанавливает дыхание", 1.28f, .89f, .15f),
                activity("идёт энергичным шагом", "переводит дух", 1.17f, .93f, -.14f),
                activity("заканчивает прогулку в лёгком темпе", "отдыхает после ходьбы", 1.10f, 1.17f, .17f), EasterEggCheckpoint.ELEPHANT),
        new Profile(8, 200, -12, activity("ищет свободный проход", "осматривает дорожку", 1.05f, 1.09f, -.30f),
                activity("идёт к крытому проходу", "смотрит, где удобнее пройти", .98f, 1.13f, .38f),
                activity("идёт по знакомым тропинкам", "проверяет поворот", .94f, 1.22f, .28f), EasterEggCheckpoint.POLICE_WINDOW),
        new Profile(58, -237, -40, activity("идёт по своим делам", "выжидает у края прохода", 1.01f, 1.12f, .20f),
                activity("вышел пройтись в обед", "остановился передохнуть", .88f, 1.61f, -.20f),
                activity("гуляет после работы", "на минуту задержался", .92f, 1.39f, .22f), EasterEggCheckpoint.CHALK_CIRCLE),
        new Profile(-548, 272, 32, activity("идёт через двор", "высматривает знакомых", .97f, 1.27f, .42f),
                activity("возвращается через двор", "смотрит, кто идёт навстречу", .94f, 1.37f, -.36f),
                activity("идёт домой привычной дорогой", "оглядывается перед уходом", .99f, 1.20f, .29f), EasterEggCheckpoint.ROOF_HAY)
    };

    private static Activity activity(String walking, String resting, float pace, float pause, float glance) {
        return new Activity(walking, resting, pace, pause, glance);
    }

    static Profile profile(int resident) { return CAST[Math.floorMod(resident, CAST.length)]; }

    static EasterEggCheckpoint pickHint(int resident, EasterEggCheckpoint retained, int discovered, Random random) {
        if (retained != null && (discovered & retained.egg.bit) == 0) return retained;
        EasterEggCheckpoint familiar = profile(resident).clue;
        if ((discovered & familiar.egg.bit) == 0 && random.nextInt(3) == 0) return familiar;
        return NpcAgent.pickHint(null, discovered, random);
    }

    private NpcResidents() {}
}
