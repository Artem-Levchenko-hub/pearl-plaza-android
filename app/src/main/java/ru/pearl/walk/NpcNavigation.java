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
    private static final float[][] MAP_CONNECTORS = {
            // Konovalova path and the school's west drive (SchoolElephantCheck).
            {365.9445f, 155.7177f, 391.13f, 163.55f, 408.33f, 163.33f, 416.13f, 163.23f},
            // The N_MAIN public portal axis in world.json and the Plaza's F1 central aisle.
            {-47.9933f, 367.6419f, -48.035f, 372.305f, -48.094f, 384.805f,
                    -48.089f, 424.5f, -48.089f, 443.2f, -48.089f, 450.77f},
            // The east approach to the courtyard at Cherokova 22.
            {-475.9701f, 274.2784f, BirthdayScenario.Stage.GRISHA_WAIT.x, BirthdayScenario.Stage.GRISHA_WAIT.z},
            // The south approach to the west opening of Tributsa 10's courtyard.
            {366.0553f, 222.5625f, 292f, 204f, 278f, 204f, 276f, 202f, 276f, 178f}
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
            + "|(?<!не )(?:стоп|стой|остановись|остановитесь)|(?:отмени|прекрати)(?:те)? сопровождение");
    private static final Pattern REPORTED = words("что (?:значит|означает)|как (?:мне )?(?:понять|сказать|попросить)"
            + "|(?:он|она|они|друг|подруга|кто то)(?: (?:мне|нам|тебе|вам|ему|ей))?"
            + " (?:сказал[аи]?|говорил[аи]?|попросил[аи]?|просил[аи]?)");
    private static final Pattern NON_WALK = Pattern.compile("^ (?:урок|занятие|лекцию|измерение|тест|время|вечер)(?!\\S)");
    private static final Pattern TOWARDS = words("к|ко|до|в|во|на");
    private static final Pattern FROM = Pattern.compile("(?:^| )(?:от|из|с|со|у|возле|около|напротив|в|во|на) $");
    private static final Pattern FILLER = Pattern.compile("(?: (?:меня|нас|пожалуйста|со мной|с нами|вместе))*");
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
        final float x, z;
        final List<Vertex> bakedNeighbours = new ArrayList<>(2);

        Vertex(int index, float x, float z) {
            this.index = index;
            this.x = x;
            this.z = z;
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
        if (target == null) return null;
        float sourceY = support(startX, startZ, startY);
        float targetY = support(target.x, target.z, target.y);
        if (!Float.isFinite(sourceY) || !Float.isFinite(targetY)
                || !standingClear(startX, sourceY, startZ) || !standingClear(target.x, targetY, target.z)) return null;
        if (Math.hypot(target.x - startX, target.z - startZ) <= APPROACH_RANGE
                && walkableLink(startX, sourceY, startZ, target.x, targetY, target.z)) {
            return new float[]{target.x, target.z};
        }
        if (vertices.isEmpty()) indexRoutes();
        Vertex source = new Vertex(vertices.size(), startX, startZ);
        Vertex goal = new Vertex(vertices.size() + 1, target.x, target.z);
        return new Search(source, sourceY, goal, targetY).run();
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
                vertex = new Vertex(vertices.size(), x, z);
                exact.put(key, vertex);
                vertices.add(vertex);
                long cellKey = pair(cell(x), cell(z));
                List<Vertex> local = cells.get(cellKey);
                if (local == null) {
                    local = new ArrayList<>();
                    cells.put(cellKey, local);
                }
                local.add(vertex);
            }
            if (previous != null && previous != vertex && previous.distanceTo(vertex) > NEIGHBOUR_RANGE) {
                if (!previous.bakedNeighbours.contains(vertex)) previous.bakedNeighbours.add(vertex);
                if (!vertex.bakedNeighbours.contains(previous)) vertex.bakedNeighbours.add(previous);
            }
            previous = vertex;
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

    private boolean walkableLink(float x, float y, float z, float tx, float ty, float tz) {
        return environment.lineClear(x, y + 1f, z, tx, ty + 1f, tz)
                && Math.abs(traceFloor(x, y, z, tx, tz, null) - ty) <= .025f;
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
        private final float[] heights;
        private final boolean[] settled;
        private final PriorityQueue<Visit> open = new PriorityQueue<>();

        Search(Vertex source, float sourceY, Vertex goal, float goalY) {
            this.source = source;
            this.goal = goal;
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
                y = environment.floor(point.x, point.z);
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
            return walkableLink(from.x, height(from), from.z, to.x, height(to), to.z);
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
