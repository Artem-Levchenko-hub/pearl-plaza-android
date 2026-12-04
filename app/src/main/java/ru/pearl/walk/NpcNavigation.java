package ru.pearl.walk;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.PriorityQueue;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** Resolves a spoken escort request and plans a walk on the district's pedestrian paths. */
final class NpcNavigation {
    @FunctionalInterface
    interface Clearance {
        boolean clear(float x, float y, float z);
    }

    private static final float STEP = .18f, SAMPLE = .16f;
    private static final float NEIGHBOUR_RANGE = 31f, APPROACH_RANGE = 78f;
    private static final int MAX_LINK_CHECKS = 12_000;
    // The N_MAIN portal axis in world.json and the Plaza's F1 central aisle.
    private static final float[] PLAZA_NORTH_CONNECTOR = {
            -47.9933f, 367.6419f, -48.035f, 372.305f, -48.094f, 384.805f,
            -48.089f, 424.5f, -48.089f, 443.2f, -48.089f, 450.77f
    };
    private static final float[][] MAP_CONNECTORS = {
            // Konovalova path and the school's west drive (SchoolElephantCheck).
            {365.9445f, 155.7177f, 391.13f, 163.55f, 408.33f, 163.33f, 416.13f, 163.23f},
            PLAZA_NORTH_CONNECTOR,
            // The east approach to the courtyard at Cherokova 22.
            {-475.9701f, 274.2784f, BirthdayScenario.Stage.GRISHA_WAIT.x, BirthdayScenario.Stage.GRISHA_WAIT.z},
            // The south approach to the west opening of Tributsa 10's courtyard.
            {366.0553f, 222.5625f, 292f, 204f, 278f, 204f, 276f, 202f, 276f, 178f},
            // Open pavement between the two pedestrian networks by Prospekt Geroyev 31–33.
            {329.2015f, -487.2295f, 359.8799f, -556.2478f, 400.6498f, -570.4081f},
            // The north bank walk in validation/routes/north.txt, past the parking apron.
            {359.8799f, -556.2478f, 358f, -561f, 350f, -580f, 344.5f, -582f, 347f, -598f,
                    344f, -614f, 346f, -617f, 368f, -674f, 386f, -682f, 398f, -656f, 435f, -700f},
            // The pedestrian approach to the courtyard at the Pearl Shore complex.
            {403.1192f, -510.5029f, 403.9f, -486.2f, 369.1956f, -453.7181f},
            // The open north and south paths into the courtyard at Katernikov 5, building 1.
            {505.7156f, -167.4023f, 511.5916f, -115.9368f, 516.0916f, -112.3368f,
                    520.5916f, -110.5368f, 525.0916f, -111.4368f},
            {501.0646f, 56.1532f, 513.2688f, 23.1404f, 528.5688f, 18.6404f, 560.0688f, 19.5404f},
            // Pedestrian approach from the west to Katernikov 7.
            {477.4161f, 266.1513f, 511.7489f, 232.6697f, 567.5489f, 188.5697f},
            // Separate west and east approaches to Petergofskoye Highway 45.
            {488.7848f, 368.3335f, 475.0547f, 372.8332f, 474.1547f, 373.7332f, 470.5547f, 387.2332f,
                    452.5547f, 462.8332f, 452.5547f, 499.7332f, 453.4547f, 503.3332f, 454.3547f, 503.3332f},
            {594.7145f, 475.7683f, 518.6951f, 489.6765f, 502.4951f, 489.6765f,
                    501.5951f, 492.3765f, 501.5951f, 557.1765f},
            // The passages into the two courtyards at Cherokova 20.
            {-456.3499f, 117.7585f, -429.2785f, 113.9793f, -378.8785f, 115.7793f},
            {-319.7446f, 170.8372f, -335.2657f, 136.5293f, -334.3657f, 116.7293f, -306.4657f, 68.1293f},
            // The side approach into Cherokova 18, building 1.
            {-244.5203f, 31.6739f, -274.8f, 19f, -282.9439f, 9.7062f}
    };
    private static final float PLAZA_NORTH_GALLERY_Z = 412.6f, PLAZA_SOUTH_GALLERY_Z = 423.65f;
    private static final float[] PLAZA_GALLERY_X = {-136f, -119f, -102f, -85f, -68f, -48f, -28f, -8f, 12f, 31f};
    // Floor elevation followed by x,z pairs. Ramp landings extend a metre onto each deck.
    private static final float[][] PLAZA_FLOOR_POINTS = {
            {0f,
                    // The public portal axes and the two diagonal entry corridors.
                    -48.157f, 463.269f, -48.089f, 456.77f,
                    -51.889f, 459.75f, -51.889f, 456.75f, -51.889f, 450.75f,
                    -44.289f, 459.79f, -44.289f, 456.79f, -44.289f, 450.79f,
                    -130.795f, 368.218f, -130.541f, 372.21f, -127.946f, 377.619f,
                    -121.8f, 395f, -114.5f, 414.5f,
                    38.991f, 471.563f, 37.237f, 465.304f, 34.808f, 459.818f,
                    25f, 448f, 14f, 432f,
                    // Lower landings on all four F1 escalator banks.
                    -51.6f, 442.6f, -44.45f, 442.6f, -51.6f, 404.8f, -44.45f, 404.8f,
                    -116.6f, 416f, -116.6f, 419.65f, 11.2f, 416f, 11.2f, 419.65f,
                    -2.6f, 396.5f, -2.6f, 377f},
            {5.1f,
                    // F1 arrivals and the F3 ramp starts, between the lateral wells.
                    -51.6f, 426.2f, -44.45f, 426.2f, -51.6f, 388.65f, -44.45f, 388.65f,
                    -100.6f, 416f, -100.6f, 419.65f, -4.8f, 416f, -4.8f, 419.65f,
                    -98.25f, 416f, -98.25f, 419.65f, -6.6f, 416f, -6.6f, 419.65f,
                    -98.25f, PLAZA_NORTH_GALLERY_Z, -98.25f, PLAZA_SOUTH_GALLERY_Z,
                    -6.6f, PLAZA_NORTH_GALLERY_Z, -6.6f, PLAZA_SOUTH_GALLERY_Z,
                    // Aisles around the two central floor openings.
                    -55.6f, 387f, -40.4f, 387f, -55.6f, 408.4f, -40.4f, 408.4f,
                    -55.6f, 425.6f, -40.4f, 425.6f, -55.6f, 449.3f, -40.4f, 449.3f,
                    -2.1f, 395f, -2.1f, 377f},
            {10.2f,
                    -82.2f, 416f, -82.2f, 419.65f, -22.6f, 416f, -22.6f, 419.65f,
                    -82.2f, PLAZA_NORTH_GALLERY_Z, -82.2f, PLAZA_SOUTH_GALLERY_Z,
                    -22.6f, PLAZA_NORTH_GALLERY_Z, -22.6f, PLAZA_SOUTH_GALLERY_Z,
                    // Dining aisles and the path around the south and north wells.
                    -58f, 405f, -58f, 391f, -58f, 379.32f, -40.4f, 387f, -40.4f, 408.4f,
                    -55.6f, 425.6f, -40.4f, 425.6f, -55.6f, 449.3f, -40.4f, 449.3f}
    };

    private static final Pattern SEPARATORS = Pattern.compile("[^\\p{L}\\p{N}]+");
    private static final String IMPERATIVE = "провед(?:и|ите|ешь|ете)|провод(?:и|ите|ишь)|"
            + "(?:от|до|при|по)вед(?:и|ите|ешь|ете)|сопровод(?:и|ите|ишь)";
    private static final String INFINITIVE = "прово(?:дить|жать)|провести|(?:от|до|при|по)вести|сопроводить";
    private static final Pattern ESCORT = words(IMPERATIVE + "|веди(?= (?:меня|нас|к|до|в|во|на)(?!\\S))"
            + "|(?:можешь|сможешь|можете|сможете|мог бы|могла бы|могли бы|давай|давайте)"
            + "(?: (?:ты|вы|меня|нас|пожалуйста)){0,3} (?:" + INFINITIVE + ")"
            + "|(?:пойдем|пойдемте|пошли|идем|идемте)(?= (?:со мной|со мною|с нами|вместе|к|ко|до|в|во|на|туда)(?!\\S))"
            + "|(?:пройди|пройдись|пройти|сходи|пойди) (?:со мной|со мною|с нами|вместе)"
            + "|помоги(?:те)?(?: мне| нам)? дойти");
    private static final Pattern END_ESCORT = words("не (?:(?:надо|нужно|стоит|хочу|меня|нас|больше|дальше) ){0,4}"
            + "(?:" + IMPERATIVE + "|" + INFINITIVE + "|веди|вести|провожай|провожайте)"
            + "|без сопровождения|я сам(?:а)? дойду|дальше я сам(?:а)?|я дальше сам(?:а)?"
            + "|(?<!не )(?:остановись|остановитесь)|(?:отмени|прекрати)(?:те)? сопровождение");
    private static final Pattern REPORTED = words("что (?:значит|означает)|как (?:мне )?(?:понять|сказать|попросить)"
            + "|(?:он|она|они|друг|подруга|кто то)(?: (?:мне|нам|тебе|вам|ему|ей))?"
            + " (?:сказал[аи]?|говорил[аи]?|попросил[аи]?|просил[аи]?)");
    private static final Pattern NON_WALK = Pattern.compile("^ (?:урок|занятие|лекцию|измерение|тест|время|вечер)(?!\\S)");
    private static final Pattern TOWARDS = words("к|ко|до|в|во|на");
    private static final Pattern FROM = Pattern.compile("(?:^| )(?:от|из|с|со|у|возле|около|напротив|в|во|на) $");
    private static final Pattern FILLER = Pattern.compile("(?: (?:меня|нас|пожалуйста|со мной|с нами|вместе))*");
    private static final Pattern LEADING_FILLER = Pattern.compile("^(?:(?:меня|нас|пожалуйста|со мной|с нами|вместе)(?: |$))*");
    private static final Pattern SOURCE = Pattern.compile("^(?:от|из|с|со|у|возле|около) ");
    private static final Pattern TOKEN = Pattern.compile("[\\p{L}\\p{N}]+");
    private static final Pattern MARKER = words("(?:(?:текущ\\p{L}*|следующ\\p{L}*|мо\\p{L}*) )?"
            + "(?:цел[ьи]|метк[еиуы]|отметк[еиуы]|маркер\\p{L}*|задани\\p{L}*|следующ\\p{L}* точк\\p{L}*)"
            + "|куда (?:мне |нам )?(?:сейчас |дальше )?(?:идти|нужно идти|надо идти)(?: по заданию)?"
            + "|дальше по (?:сюжету|заданию)");

    static final class Destination {
        final String label;
        final float x, y, z, approachRadius;

        Destination(String label, float x, float y, float z) {
            this(label, x, y, z, 0f);
        }

        Destination(String label, float x, float y, float z, float approachRadius) {
            this.label = label;
            this.x = x;
            this.y = y;
            this.z = z;
            this.approachRadius = approachRadius;
        }
    }

    private enum Place {
        // South entrance and canal promenade approach on the baked pedestrian paths.
        PLAZA(new Destination("Жемчужная Плаза", -48.1781f, 0f, 465.2593f),
                "(?:жемчужн(?:ая|ой|ую|ою) )?плаз(?:[аыуе]|ой|ою)|pearl plaza|трц|торгов\\p{L}* центр\\p{L}*"),
        CANAL(new Destination("Матисов канал", -47.9933f, 0f, 367.6419f),
                "матисов\\p{L}*(?: канал\\p{L}*)?|канал\\p{L}*|набережн\\p{L}*"),
        VLAD(stagePlace("Влад", BirthdayScenario.Stage.VLAD), "влад(?:ос)?(?:а|у|ом|е)?"),
        KB(new Destination("КБ", 5.4259f, 0f, 199.0005f),
                "кб|к б|красн\\p{L}* (?:и )?бел\\p{L}*|(?:адмирала )?трибуца 7"),
        BAKERY(stagePlace("Хлебник", BirthdayScenario.Stage.BAKERY_LIZA), "хлебник\\p{L}*|пекарн\\p{L}*"),
        CLINIC(eggPlace("Поликлиника", EasterEggCheckpoint.CLINIC), "поликлиник\\p{L}*"),
        SCHOOL(eggPlace("Школа №547", EasterEggCheckpoint.ELEPHANT),
                "школ\\p{L}*(?: номер)? 547|547(?: я)? школ\\p{L}*|547|школ(?:[аыеу]|ой|ою)(?! (?:номер )?\\p{N})"),
        PARK(stagePlace("Парк", BirthdayScenario.Stage.MARK), "парк(?:а|е|у|ом)?"),
        DECATHLON(eggPlace("Decathlon", EasterEggCheckpoint.CHALK_CIRCLE), "decathlon|декатлон\\p{L}*"),
        GRISHA(stagePlace("Двор Гриши", BirthdayScenario.Stage.GRISHA_WAIT),
                "двор\\p{L}* гриш\\p{L}*|гриш[иеуы]|черокова 22"),
        HOME(stagePlace("Дом Дениса", BirthdayScenario.Stage.DENIS_HOME),
                "дом\\p{L}* денис\\p{L}*|домой|(?:адмирала )?трибуца 10"),
        FOOD_COURT(eggPlace("Фудкорт Плазы", EasterEggCheckpoint.PLAZA_WEB),
                "фудкорт\\p{L}*|фуд корт\\p{L}*|трет\\p{L}* этаж\\p{L}*");

        final Destination destination;
        final Pattern alias;

        Place(Destination destination, String alias) {
            this.destination = destination;
            this.alias = words(alias);
        }
    }

    private static Pattern words(String pattern) {
        return Pattern.compile("(?<!\\S)(?:" + pattern + ")(?!\\S)");
    }

    private static String normalize(String phrase) {
        return SEPARATORS.matcher(NpcAgent.clean(phrase).toLowerCase(Locale.ROOT).replace('ё', 'е')).replaceAll(" ").trim();
    }

    private static Matcher escort(String phrase) {
        if (endsEscort(phrase)) return null;
        Matcher action = ESCORT.matcher(phrase);
        while (action.find()) {
            if (!reported(phrase, action.start()) && !NON_WALK.matcher(phrase.substring(action.end())).find()) return action;
        }
        return null;
    }

    private static boolean reported(String phrase, int start) {
        return REPORTED.matcher(phrase.substring(0, start)).find();
    }

    private static boolean endsEscort(String phrase) {
        if (NpcAgent.isStandaloneStop(phrase)) return true;
        Matcher end = END_ESCORT.matcher(phrase);
        while (end.find()) {
            if (!reported(phrase, end.start())) return true;
        }
        return false;
    }

    static boolean asksForGuide(String phrase) {
        return escort(normalize(phrase)) != null;
    }

    static boolean asksToEndGuide(String phrase) {
        return endsEscort(normalize(phrase));
    }

    /** Keep the destination's spelling and house-number punctuation for the district directory. */
    static String guideTargetWords(String phrase) {
        String raw = NpcAgent.clean(phrase), normalized = normalize(raw);
        Matcher action = escort(normalized);
        if (action == null) return null;
        int start = action.end(), end = normalized.length();
        if (FILLER.matcher(normalized.substring(start)).matches()) {
            start = 0;
            end = action.start();
        }
        while (start < end && normalized.charAt(start) == ' ') start++;
        String target = normalized.substring(start, end);
        Matcher filler = LEADING_FILLER.matcher(target);
        if (filler.find()) {
            start += filler.end();
            target = normalized.substring(start, end);
        }
        Matcher towards = TOWARDS.matcher(target);
        if (towards.find() && (towards.start() == 0 || SOURCE.matcher(target).find())) start += towards.end();

        Matcher words = TOKEN.matcher(normalized).region(0, end), original = TOKEN.matcher(raw);
        int first = -1, last = 0;
        while (words.find() && original.find()) {
            if (words.start() < start) continue;
            if (first < 0) first = original.start();
            last = original.end();
        }
        return first < 0 ? "" : raw.substring(first, last);
    }

    static Destination destination(String phrase, BirthdayScenario.Stage stage) {
        String normalized = normalize(phrase);
        Matcher action = escort(normalized);
        if (action == null) return null;
        String request = normalized.substring(action.end());
        if (FILLER.matcher(request).matches()) request = normalized.substring(0, action.start());
        Matcher towards = TOWARDS.matcher(request);
        if (towards.find()) request = request.substring(towards.end());

        int first = request.length();
        Destination result = null;
        for (Place place : Place.values()) {
            Matcher mention = place.alias.matcher(request);
            while (mention.find() && mention.start() < first) {
                if (FROM.matcher(request.substring(0, mention.start())).find()) continue;
                first = mention.start();
                result = place.destination;
            }
        }
        Matcher marker = MARKER.matcher(request);
        if (marker.find() && marker.start() < first && stage != null && stage.hasMarker()) {
            return stagePlace(stage.marker.isEmpty() ? "Цель задания" : stage.marker, stage);
        }
        return result;
    }

    private static Destination stagePlace(String label, BirthdayScenario.Stage stage) {
        float approachRadius = stage == BirthdayScenario.Stage.VLAD || stage == BirthdayScenario.Stage.VLAD_AGAIN ? 1.05f : 0f;
        return new Destination(label, stage.x, stage.y, stage.z, approachRadius);
    }

    private static Destination eggPlace(String label, EasterEggCheckpoint checkpoint) {
        return new Destination(label, checkpoint.x, checkpoint.y, checkpoint.z);
    }

    private static final class Vertex {
        final int index;
        final float x, z, referenceY;
        final List<Vertex> bakedNeighbours = new ArrayList<>(2);

        Vertex(int index, float x, float z) {
            this(index, x, z, Float.NaN);
        }

        Vertex(int index, float x, float z, float referenceY) {
            this.index = index;
            this.x = x;
            this.z = z;
            this.referenceY = referenceY;
        }

        float distanceTo(Vertex other) {
            return (float) Math.hypot(other.x - x, other.z - z);
        }
    }

    private static final class Visit implements Comparable<Visit> {
        final Vertex vertex;
        final Visit previous;
        final float cost, estimate, priority;

        Visit(Vertex vertex, Visit previous, float cost, float estimate) {
            this.vertex = vertex;
            this.previous = previous;
            this.cost = cost;
            this.estimate = estimate;
            priority = cost + 1.28f * estimate;
        }

        @Override public int compareTo(Visit other) {
            int order = Float.compare(priority, other.priority);
            if (order == 0) order = Float.compare(estimate, other.estimate);
            if (order == 0) order = Integer.compare(vertex.index, other.vertex.index);
            if (order == 0) order = Integer.compare(previous.vertex.index, other.previous.vertex.index);
            return order;
        }
    }

    private final NpcSystem.Environment environment;
    private final float[][] bakedRoutes;
    private final List<Vertex> vertices = new ArrayList<>();
    private final Map<Long, List<Vertex>> cells = new HashMap<>();

    NpcNavigation(NpcSystem.Environment environment, float[][] bakedRoutes) {
        this.environment = environment;
        this.bakedRoutes = bakedRoutes;
    }

    /** Returns x,z pairs after the origin, or null when the destination cannot be walked to. */
    float[] route(float startX, float startY, float startZ, Destination target) {
        return route(startX, startY, startZ, target, null);
    }

    float[] route(float startX, float startY, float startZ, Destination target, Clearance clearance) {
        if (target == null) return null;
        float sourceY = support(startX, startZ, startY);
        float targetY = support(target.x, target.z, target.y);
        if (!Float.isFinite(sourceY) || !Float.isFinite(targetY)
                || !standingClear(startX, sourceY, startZ) || !standingClear(target.x, targetY, target.z)) return null;
        if (Math.hypot(target.x - startX, target.z - startZ) <= APPROACH_RANGE
                && walkableLink(startX, sourceY, startZ, target.x, targetY, target.z, clearance)) {
            return new float[]{target.x, target.z};
        }
        if (vertices.isEmpty()) indexRoutes();
        Vertex source = new Vertex(vertices.size(), startX, startZ);
        Vertex goal = new Vertex(vertices.size() + 1, target.x, target.z);
        return new Search(source, sourceY, goal, targetY, clearance).run();
    }

    private static long pair(int x, int z) {
        return ((long) x << 32) | (z & 0xffffffffL);
    }

    private static int cell(float value) {
        return (int) Math.floor(value / NEIGHBOUR_RANGE);
    }

    private void indexRoutes() {
        Map<Long, Vertex> exact = new HashMap<>();
        for (float[] route : bakedRoutes) indexRoute(route, exact);
        for (float[] connector : MAP_CONNECTORS) {
            if (exact.containsKey(positionKey(connector[0], connector[1]))) indexRoute(connector, exact);
        }
        if (exact.containsKey(positionKey(PLAZA_NORTH_CONNECTOR[0], PLAZA_NORTH_CONNECTOR[1]))) indexPlazaFloors();
    }

    private static long positionKey(float x, float z) {
        return pair(Float.floatToIntBits(x), Float.floatToIntBits(z));
    }

    private void indexRoute(float[] route, Map<Long, Vertex> exact) {
        Vertex previous = null;
        for (int i = 0; i + 1 < route.length; i += 2) {
            float x = route[i], z = route[i + 1];
            long key = positionKey(x, z);
            Vertex vertex = exact.get(key);
            if (vertex == null) {
                vertex = indexVertex(x, z, Float.NaN);
                exact.put(key, vertex);
            }
            if (previous != null && previous != vertex && previous.distanceTo(vertex) > NEIGHBOUR_RANGE) {
                if (!previous.bakedNeighbours.contains(vertex)) previous.bakedNeighbours.add(vertex);
                if (!vertex.bakedNeighbours.contains(previous)) vertex.bakedNeighbours.add(previous);
            }
            previous = vertex;
        }
    }

    private Vertex indexVertex(float x, float z, float referenceY) {
        Vertex vertex = new Vertex(vertices.size(), x, z, referenceY);
        vertices.add(vertex);
        cells.computeIfAbsent(pair(cell(x), cell(z)), key -> new ArrayList<>()).add(vertex);
        return vertex;
    }

    private void indexPlazaFloors() {
        for (float[] floor : PLAZA_FLOOR_POINTS) {
            float y = floor[0];
            for (int i = 1; i < floor.length; i += 2) indexVertex(floor[i], floor[i + 1], y);
            for (float x : PLAZA_GALLERY_X) {
                if (y == 0f && (x < -119f || x > 12f)) continue;
                indexVertex(x, PLAZA_NORTH_GALLERY_Z, y);
                indexVertex(x, PLAZA_SOUTH_GALLERY_Z, y);
            }
        }
    }

    private float support(float x, float z, float referenceY) {
        if (!Float.isFinite(x) || !Float.isFinite(z) || !Float.isFinite(referenceY)) return Float.NaN;
        float y = environment.bodyFloor(x, z, referenceY + STEP, NpcSystem.RADIUS);
        return Math.abs(y - referenceY) <= STEP ? y : Float.NaN;
    }

    private boolean bodyClear(float x, float y, float z) {
        // Floor and occupancy checks already enforce step height, including the Plaza's door sills.
        return environment.bodyClear(x, y + STEP + .29f, z, .29f)
                && environment.bodyClear(x, y + 1.04f, z, NpcSystem.RADIUS)
                && environment.bodyClear(x, y + 1.60f, z, .23f);
    }

    private boolean standingClear(float x, float y, float z) {
        return environment.canOccupy(x, z, NpcSystem.RADIUS, y) && bodyClear(x, y, z);
    }

    private boolean walkableLink(float x, float y, float z, float tx, float ty, float tz, Clearance clearance) {
        return environment.lineClear(x, y + 1f, z, tx, ty + 1f, tz)
                && Math.abs(traceFloor(x, y, z, tx, tz, clearance) - ty) <= .025f;
    }

    /** Returns the landing floor of a checked walk, or NaN if the passage is blocked. */
    float passageFloor(float x, float y, float z, float tx, float tz, Clearance clearance) {
        if (!Float.isFinite(tx) || !Float.isFinite(tz)) return Float.NaN;
        float endY = traceFloor(x, y, z, tx, tz, clearance);
        return Float.isFinite(endY) && environment.lineClear(x, y + 1f, z, tx, endY + 1f, tz) ? endY : Float.NaN;
    }

    private float traceFloor(float x, float y, float z, float tx, float tz, Clearance clearance) {
        int samples = Math.max(1, (int) Math.ceil(Math.hypot(tx - x, tz - z) / SAMPLE));
        for (int i = 1; i <= samples; i++) {
            float t = (float) i / samples;
            float px = x + (tx - x) * t, pz = z + (tz - z) * t;
            float nextY = support(px, pz, y);
            if (!Float.isFinite(nextY) || !environment.canOccupy(px, pz, NpcSystem.RADIUS, y)
                    || !bodyClear(px, nextY, pz) || clearance != null && !clearance.clear(px, nextY, pz)) return Float.NaN;
            y = nextY;
        }
        return y;
    }

    private final class Search {
        private final Vertex source, goal;
        private final Clearance clearance;
        private final float[] heights;
        private final boolean[] settled;
        private final PriorityQueue<Visit> open = new PriorityQueue<>();

        Search(Vertex source, float sourceY, Vertex goal, float goalY, Clearance clearance) {
            this.source = source;
            this.goal = goal;
            this.clearance = clearance;
            heights = new float[vertices.size() + 2];
            Arrays.fill(heights, Float.POSITIVE_INFINITY);
            heights[source.index] = sourceY;
            heights[goal.index] = goalY;
            settled = new boolean[heights.length];
        }

        float[] run() {
            Visit origin = new Visit(source, null, 0f, source.distanceTo(goal));
            settled[source.index] = true;
            offerNearby(origin, APPROACH_RANGE);
            int links = 0;
            while (!open.isEmpty() && links < MAX_LINK_CHECKS) {
                Visit visit = open.remove();
                Vertex point = visit.vertex;
                if (settled[point.index] || !Float.isFinite(height(point))) continue;
                // Check a proposed link only when its cost makes it the most promising choice.
                links++;
                if (!walkable(visit.previous.vertex, point)) continue;
                if (point == goal) return waypoints(visit);
                settled[point.index] = true;
                offerNearby(visit, NEIGHBOUR_RANGE);
                for (Vertex neighbour : point.bakedNeighbours) offer(visit, neighbour, point.distanceTo(neighbour));
                if (visit.estimate <= APPROACH_RANGE) offer(visit, goal, visit.estimate);
            }
            return null;
        }

        private float height(Vertex point) {
            float y = heights[point.index];
            if (y == Float.POSITIVE_INFINITY) {
                y = Float.isNaN(point.referenceY) ? environment.floor(point.x, point.z)
                        : support(point.x, point.z, point.referenceY);
                if (!Float.isFinite(y) || !standingClear(point.x, y, point.z)) y = Float.NaN;
                heights[point.index] = y;
            }
            return y;
        }

        private void offerNearby(Visit visit, float range) {
            Vertex point = visit.vertex;
            int left = cell(point.x - range), right = cell(point.x + range);
            int near = cell(point.z - range), far = cell(point.z + range);
            for (int x = left; x <= right; x++) {
                for (int z = near; z <= far; z++) {
                    List<Vertex> local = cells.get(pair(x, z));
                    if (local == null) continue;
                    for (Vertex neighbour : local) {
                        if (settled[neighbour.index]) continue;
                        float distance = point.distanceTo(neighbour);
                        if (distance <= range) offer(visit, neighbour, distance);
                    }
                }
            }
        }

        private void offer(Visit visit, Vertex next, float length) {
            if (!settled[next.index]) open.add(new Visit(next, visit, visit.cost + length, next.distanceTo(goal)));
        }

        private boolean walkable(Vertex from, Vertex to) {
            return walkableLink(from.x, height(from), from.z, to.x, height(to), to.z, clearance);
        }

        private float[] waypoints(Visit end) {
            List<Vertex> path = new ArrayList<>();
            for (Visit visit = end; visit != null; visit = visit.previous) path.add(visit.vertex);
            Collections.reverse(path);
            float[] result = new float[(path.size() - 1) * 2];
            int written = 0;
            for (int i = 0; i < path.size() - 1;) {
                Vertex from = path.get(i);
                int next = i + 1;
                for (int j = Math.min(i + 7, path.size() - 1); j > next; j--) {
                    Vertex candidate = path.get(j);
                    if (from.distanceTo(candidate) <= APPROACH_RANGE && walkable(from, candidate)) {
                        next = j;
                        break;
                    }
                }
                Vertex point = path.get(next);
                if (from.x != point.x || from.z != point.z) {
                    result[written++] = point.x;
                    result[written++] = point.z;
                }
                i = next;
            }
            return Arrays.copyOf(result, written);
        }
    }
}
