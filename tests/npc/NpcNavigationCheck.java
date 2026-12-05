package ru.pearl.walk;

import java.io.DataInputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Arrays;

/** Exercises escort intent, bounded route finding, and real district walkability. */
public final class NpcNavigationCheck {
    private static void require(boolean passed, String message) {
        if (!passed) throw new AssertionError(message);
    }

    private static void intent() {
        BirthdayScenario.Stage stage = BirthdayScenario.Stage.BAKERY_LIZA;
        String[][] examples = {
                {"Не мог бы ты проводить меня в Плазу?", "Жемчужная Плаза"},
                {"Пойдём вместе к Матисову каналу у Плазы", "Матисов канал"},
                {"Доведи, пожалуйста, до К&Б", "КБ"},
                {"От Плазы отведи меня в Хлебник", "Хлебник"},
                {"Проведи меня от Плазы до поликлиники", "Поликлиника"},
                {"До школы № 547 проводишь меня?", "Школа №547"},
                {"Пойдём во двор Гриши", "Двор Гриши"},
                {"Сможешь отвести меня к текущей цели задания?", "Хлебник"}
        };
        for (String[] example : examples) {
            require(NpcNavigation.asksForGuide(example[0]), "Missed escort request: " + example[0]);
            NpcNavigation.Destination target = NpcNavigation.destination(example[0], stage);
            require(target != null && target.label.equals(example[1]), "Wrong destination: " + example[0]);
        }
        NpcNavigation.Destination marker = NpcNavigation.destination("Доведи меня до маркера задания", stage);
        require(marker != null && marker.x == stage.x && marker.y == stage.y && marker.z == stage.z && marker.approachRadius == 0f,
                "The current story marker supplies the destination");
        for (BirthdayScenario.Stage meeting : new BirthdayScenario.Stage[]{
                BirthdayScenario.Stage.VLAD, BirthdayScenario.Stage.VLAD_AGAIN}) {
            for (String phrase : new String[]{"проводи до Влада", "Проведи меня к Владу", "Проводи до Владоса", "К Владосу проводишь меня?"}) {
                require(NpcNavigation.asksForGuide(phrase), "Missed Vlad escort request: " + phrase);
                NpcNavigation.Destination vlad = NpcNavigation.destination(phrase, meeting);
                require(vlad != null && vlad.label.equals("Влад") && vlad.x == meeting.x && vlad.y == meeting.y
                                && vlad.z == meeting.z && vlad.approachRadius >= .9f && vlad.approachRadius <= 1.25f,
                        "Vlad's name must resolve to the rear entrance: " + phrase);
            }
            NpcNavigation.Destination current = NpcNavigation.destination("Проводи меня к метке задания", meeting);
            require(current != null && current.x == meeting.x && current.y == meeting.y && current.z == meeting.z
                            && current.approachRadius >= .9f && current.approachRadius <= 1.25f,
                    "Vlad's story marker must also leave room for an approach");
        }
        for (String phrase : new String[]{null, "Где Плаза?", "Где Влад?", "Подскажи, как мне дойти до КБ",
                "Покажи на карте, как пройти к каналу", "Я часто провожаю друзей в школу",
                "Не провожай меня к Плазе", "Не надо меня вести к Хлебнику", "Проведи урок в школе",
                "Он сказал: «проводи меня к каналу»", "Что значит «отведи меня к Плазе»?"}) {
            require(!NpcNavigation.asksForGuide(phrase) && NpcNavigation.destination(phrase, stage) == null,
                    "A statement, direction query or refusal started an escort: " + phrase);
        }
        String unknown = "Я у Плазы, отведи меня к Кремлю";
        require(NpcNavigation.asksForGuide(unknown) && NpcNavigation.destination(unknown, stage) == null,
                "An unknown requested place must not silently fall back to a known origin");
        require(NpcNavigation.destination("Отведи меня в кафе у Жемчужной Плазы", stage) == null,
                "A landmark describing an unknown place is not itself the requested destination");
        require(NpcNavigation.destination("Проводи меня до следующей точки", BirthdayScenario.Stage.GRISHA_CALL) == null,
                "A phone-only objective does not supply a walking destination");
        for (String phrase : new String[]{"Спасибо, дальше я сам", "Не надо меня больше провожать", "Остановись, пожалуйста"}) {
            require(NpcNavigation.asksToEndGuide(phrase), "Missed explicit escort cancellation: " + phrase);
        }
        for (String phrase : new String[]{null, "Спасибо", "Куда мы идём?", "Не останавливайся",
                "Она сказала: «остановись»", "Проводи меня к каналу"}) {
            require(!NpcNavigation.asksToEndGuide(phrase), "Cancelled an escort without a stop request: " + phrase);
        }
    }

    private static class Ground implements NpcSystem.Environment {
        @Override public float floor(float x, float z) { return 0f; }
        @Override public boolean canOccupy(float x, float z, float radius, float y) { return true; }
        @Override public boolean lineClear(float x, float y, float z, float tx, float ty, float tz) { return true; }
    }

    private static final class Wall extends Ground {
        boolean closed;

        @Override public boolean canOccupy(float x, float z, float radius, float y) {
            return Math.abs(x - 2f) > radius || !closed && z > 1f + radius;
        }

        @Override public boolean lineClear(float x, float y, float z, float tx, float ty, float tz) {
            if (Math.min(x, tx) >= 2f || Math.max(x, tx) <= 2f) return true;
            return !closed && z + (tz - z) * (2f - x) / (tx - x) > 1f;
        }
    }

    private static void blockedLinks() {
        NpcNavigation.Destination goal = new NpcNavigation.Destination("Точка", 4f, 0f, 0f);
        float[] direct = new NpcNavigation(new Ground(), new float[0][]).route(0f, 0f, 0f, goal);
        require(Arrays.equals(direct, new float[]{4f, 0f}), "An unobstructed route should target the destination directly");

        Wall wall = new Wall();
        NpcNavigation city = new NpcNavigation(wall, new float[][]{{.5f, .3f, .8f, 2f}, {3.2f, 2f, 3.5f, .3f}});
        float[] path = city.route(0f, 0f, 0f, goal);
        require(path != null && path.length >= 4, "A nearby link must join baked paths around the wall");
        checkSegments(wall, 0f, 0f, 0f, path, goal);
        require(Arrays.equals(path, city.route(0f, 0f, 0f, goal)), "The same request must choose the same path");
        wall.closed = true;
        require(city.route(0f, 0f, 0f, goal) == null, "A previous search must not cache links through new obstacles");

        Ground narrowBarrier = new Ground() {
            @Override public boolean lineClear(float x, float y, float z, float tx, float ty, float tz) {
                return Math.min(x, tx) > 2.025f || Math.max(x, tx) < 2.025f;
            }
        };
        require(new NpcNavigation(narrowBarrier, new float[][]{{1f, 0f, 3f, 0f}}).route(0f, 0f, 0f, goal) == null,
                "A continuous line test must catch a barrier between point samples");

        Ground separateFloor = new Ground() {
            @Override public float floor(float x, float z) { return x >= 2f ? 4f : 0f; }
        };
        goal = new NpcNavigation.Destination("Другой этаж", 4f, 4f, 0f);
        require(new NpcNavigation(separateFloor, new float[][]{{1f, 0f, 3f, 0f}}).route(0f, 0f, 0f, goal) == null,
                "Baked neighbours and visible edges cannot jump between floors");

        Ground overhang = new Ground() {
            @Override public boolean bodyClear(float x, float y, float z, float radius) {
                return Math.abs(x - 2f) > radius || y < 1.3f;
            }
        };
        goal = new NpcNavigation.Destination("За низкой стеной", 4f, 0f, 0f);
        require(new NpcNavigation(overhang, new float[][]{{1f, 0f, 3f, 0f}}).route(0f, 0f, 0f, goal) == null,
                "A link must leave headroom over the walkable floor");
    }

    private static float[][] readPedestrianRoutes() throws Exception {
        Path path = Path.of("app/src/main/assets/pedestrian-routes.bin");
        try (DataInputStream in = new DataInputStream(Files.newInputStream(path))) {
            require(in.readInt() == 0x4e505231, "pedestrian-routes.bin must contain NPR1 data");
            float[][] routes = new float[in.readUnsignedShort()][];
            for (int i = 0; i < routes.length; i++) {
                float[] vertices = routes[i] = new float[in.readUnsignedByte() * 2];
                for (int j = 0; j < vertices.length; j++) vertices[j] = in.readFloat();
            }
            require(in.read() == -1, "Unexpected NPR1 trailing bytes");
            return routes;
        }
    }

    private static void checkSegments(NpcSystem.Environment env, float x, float y, float z, float[] path,
                                      NpcNavigation.Destination goal) {
        for (int i = 0; i < path.length; i += 2) {
            float tx = path[i], tz = path[i + 1];
            int samples = Math.max(1, (int) Math.ceil(Math.hypot(tx - x, tz - z) / .13f));
            for (int j = 1; j <= samples; j++) {
                float t = (float) j / samples;
                float px = x + (tx - x) * t, pz = z + (tz - z) * t;
                float nextY = env.bodyFloor(px, pz, y + .18f, NpcSystem.RADIUS);
                require(Float.isFinite(nextY) && Math.abs(nextY - y) <= .18f &&
                                env.canOccupy(px, pz, NpcSystem.RADIUS, y),
                        "Route to " + goal.label + " left walkable ground at " + px + ", " + pz);
                y = nextY;
            }
            x = tx;
            z = tz;
        }
        require(x == goal.x && z == goal.z && Math.abs(y - goal.y) <= .18f,
                "The tested route did not end at " + goal.label);
    }

    private static void mapRoutes() throws Exception {
        World world = new World(new android.content.Context());
        RideSystem rides = new RideSystem(world);
        WaterSystem water = new WaterSystem(world, world.waterData, rides::overlapsVehicles);
        NpcSystem.Environment env = new NpcSystem.Environment() {
            private final World.Contact contact = new World.Contact();

            @Override public float floor(float x, float z) { return world.floorNear(x, z, 0f); }
            @Override public boolean canOccupy(float x, float z, float radius, float y) {
                return world.walkable(x, z, y) && !world.solidAt(x, z, radius, y + .4f)
                        && !water.blocksFenceClimb(x, z, radius) && !rides.overlapsParked(x, z, radius);
            }
            @Override public float bodyFloor(float x, float z, float maxY, float radius) {
                return world.floorBelow(x, z, maxY, radius);
            }
            @Override public boolean bodyClear(float x, float y, float z, float radius) {
                return World.inside(world.boundary, x, z)
                        && !world.contactHeight(x, z, radius, y - radius + .026f, y - radius, y + radius, contact)
                        && !rides.vehicleSolidAt(x, z, radius, y)
                        && (!water.blocksFenceClimb(x, z, radius)
                        || world.floorBelow(x, z, y + radius, radius) > water.level() + .25f);
            }
            @Override public boolean lineClear(float x, float y, float z, float tx, float ty, float tz) {
                int samples = Math.max(1, (int) Math.ceil(Math.hypot(tx - x, tz - z) / .15f));
                for (int i = 1; i <= samples; i++) {
                    float t = (float) i / samples;
                    float px = x + (tx - x) * t, py = y + (ty - y) * t, pz = z + (tz - z) * t;
                    if (world.solidAt(px, pz, .08f, py) || rides.vehicleSolidAt(px, pz, .08f, py)) return false;
                }
                return true;
            }
        };
        NpcNavigation nav = new NpcNavigation(env, readPedestrianRoutes());
        for (String phrase : new String[]{"Отведи меня к Матисову каналу", "Проводи меня к КБ",
                "Доведи до Хлебника", "Пойдем к поликлинике вместе", "Отведи к школе №547", "Проводи в парк"}) {
            checkMapRoute(nav, env, -69.80f, 465.925f, NpcNavigation.destination(phrase, null));
        }
        NpcNavigation.Destination vlad = NpcNavigation.destination("проводи до Влада", null);
        checkMapRoute(nav, env, -69.80f, 465.925f, vlad); // South forecourt.
        checkMapRoute(nav, env, -47.5f, 438.2f, vlad);    // Ground-floor central gallery.
        checkMapRoute(nav, env, -47.9933f, 367.6419f, vlad); // Canal promenade.
        checkMapRoute(nav, env, -54f, 452.6f, NpcNavigation.destination("Доведи до КБ", null));
        float x = -54f, z = 452.6f;
        float[] entrance = checkMapRoute(nav, env, x, z, NpcNavigation.destination("Проводи в Плазу", null));
        float length = 0f;
        for (int i = 0; i < entrance.length; i += 2) {
            length += (float) Math.hypot(entrance[i] - x, entrance[i + 1] - z);
            x = entrance[i];
            z = entrance[i + 1];
        }
        require(length < 26f, "A Plaza resident should guide through the nearby south entrance threshold");
        checkMapRoute(nav, env, -69.80f, 465.925f,
                NpcNavigation.destination("Проводи к следующей цели", BirthdayScenario.Stage.GRISHA_HALL));
        checkMapRoute(nav, env, -69.80f, 465.925f,
                NpcNavigation.destination("Проводи к следующей цели", BirthdayScenario.Stage.DENIS_HOME));
        followVladThroughPlaza(world, rides, env, vlad, -69.80f, 465.925f, -71.05f, 466.05f, false);
        followVladThroughPlaza(world, rides, env, vlad, -47.5f, 438.2f, -47.5f, 440.1f, true);
    }

    private static void followVladThroughPlaza(World world, RideSystem rides, NpcSystem.Environment env,
                                              NpcNavigation.Destination destination, float startX, float startZ,
                                              float playerX, float playerZ, boolean crossing) throws Exception {
        NpcSystem npcs = new NpcSystem(env, rides);
        try (java.io.InputStream in = Files.newInputStream(Path.of("app/src/main/assets/pedestrian-routes.bin"))) {
            npcs.loadStreetRoutes(in);
        }
        Runner hero = new Runner(world);
        hero.x = playerX;
        hero.z = playerZ;
        hero.y = env.floor(playerX, playerZ);
        NpcSystem.Actor guide = npcs.find(npcs.spawn(NpcSystem.Kind.HUMAN, startX, startZ, 0f, 0));
        int storyActor = npcs.spawn(NpcSystem.Kind.STORY, destination.x, destination.z, 0f, 0);
        require(guide != null && storyActor >= 0, "Place a resident and Vlad in the real district");
        require(npcs.startGuide(guide, destination, npcs.routeForGuide(guide, destination), hero.x, hero.z),
                "The real Plaza route accepts the named escort");

        NpcDialogue dialogue = new NpcDialogue(() -> null, (key, payload) -> {
            throw new AssertionError("Following the guide should not need another provider call");
        });
        float dt = 1f / 60f;
        NpcSystem.Actor bystander = null;
        try (NpcEncounters encounters = new NpcEncounters(npcs, dialogue, env::lineClear)) {
            for (int frame = 0; frame < 135 * 60; frame++) {
                if (crossing && frame == 8 * 60) {
                    bystander = npcs.find(npcs.spawn(NpcSystem.Kind.STORY, -47.599f, 426.092f, 0f, 0));
                    require(bystander != null, "Place a bystander in the gallery after the guide has started");
                }
                float dx = guide.x - hero.x, dz = guide.z - hero.z;
                float gap = (float) Math.hypot(dx, dz);
                float input = gap > .37f ? .62f / gap : 0f;
                float oldX = hero.x, oldY = hero.y, oldZ = hero.z;
                boolean grounded = hero.grounded && !hero.fallen;
                hero.stepOnFoot(dx * input, dz * input, 0f, .62f, dt);
                rides.guardWalker(hero, oldX, oldZ);
                if (grounded && hero.grounded && !hero.fallen) {
                    float bump = npcs.playerSweep(oldX, oldY, oldZ, hero.x, hero.y, hero.z, dt);
                    if (bump > 0f) hero.bodyBump(bump);
                }
                npcs.step(dt, hero.x, hero.y, hero.z, true, hero.speed, hero.phase, hero.grounded);
                encounters.update(dt, hero.x, hero.y, hero.z, hero.speed, true, false);
                require(npcs.guideListener() == guide, "Ordinary walking stopped the Vlad escort at " + guide.x + ", " + guide.z);
                if (bystander != null) require(Math.hypot(bystander.x - guide.x, bystander.z - guide.z) >= .598f,
                        "The guide cannot walk through a bystander");
                if (npcs.guidance().caption.contains("у цели")) {
                    require(Math.hypot(guide.x - destination.x, guide.z - destination.z) <= 1.35f,
                            "The escort must reach Vlad's rear entrance");
                    return;
                }
            }
        }
        throw new AssertionError("The guide did not reach Vlad from " + startX + ", " + startZ);
    }

    private static float[] checkMapRoute(NpcNavigation nav, NpcSystem.Environment env, float x, float z,
                                         NpcNavigation.Destination goal) {
        require(goal != null, "Missing map destination");
        float y = env.floor(x, z);
        float[] path = nav.route(x, y, z, goal);
        require(path != null && path.length % 2 == 0, "No walk from " + x + ", " + z + " to " + goal.label);
        checkSegments(env, x, y, z, path, goal);
        return path;
    }

    public static void main(String[] args) throws Exception {
        intent();
        blockedLinks();
        mapRoutes();
        System.out.println("NpcNavigationCheck passed (escort intent, blocked links, and baked district routes).");
    }
}
