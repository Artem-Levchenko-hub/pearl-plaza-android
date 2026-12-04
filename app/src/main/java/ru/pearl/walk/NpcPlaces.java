package ru.pearl.walk;

import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

import java.text.Normalizer;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.regex.Pattern;

/** The destination names and pedestrian approaches present in this district. */
final class NpcPlaces {
    static final NpcPlaces EMPTY = new NpcPlaces(Collections.emptyList(), Collections.emptyList());

    private static final Pattern SEPARATORS = Pattern.compile("[^\\p{L}0-9/-]+|(?<![0-9])[/–—-]|[/–—-](?![0-9])");
    private static final Pattern NUMBER_SEPARATOR = Pattern.compile("(?<=[0-9])\\s*([/–—-])\\s*(?=[0-9])");
    private static final Pattern TYPED_ORDINAL = Pattern.compile("(?<=[0-9])-(?:ый|ой|ий|ая|ое|яя|ее|ую|го|му|ом|й|я|е|ю|м)(?!\\p{L})");
    private static final Pattern HOUSE_ABBREVIATION = Pattern.compile("(?<!\\p{L})д\\.\\s*(?=[0-9])");
    private static final Pattern COMPACT_HOUSE = Pattern.compile("(?<=[0-9])(?=(?:к(?:орп(?:ус)?)?|с(?:тр(?:оение)?)?)\\.?[0-9]|лит(?:ера)?\\.?[а-яa-z])");
    private static final Pattern COMPACT_PART = Pattern.compile("(?<!\\p{L})(к(?:орп(?:ус)?)?|с(?:тр(?:оение)?)?)(?=[0-9])|(?<!\\p{L})(лит(?:ера)?)(?=[а-яa-z](?!\\p{L}))");
    private static final Pattern NUMBER = Pattern.compile("[0-9]{1,5}(?:[/-][0-9]{1,5})?[а-яa-z]{0,3}");
    private static final Pattern INTEGER = Pattern.compile("[0-9]{1,5}");
    private static final Pattern LETTER = Pattern.compile("[а-яa-z]");
    private static final Pattern SPOKEN_LETTER = Pattern.compile("бэ|вэ|гэ|дэ");
    private static final Pattern RUSSIAN = Pattern.compile("[а-я]{4,}");
    private static final Pattern ENDING = Pattern.compile("(?<=[а-я]{3})(?:иями|ями|ами|ией|иям|ыми|ими|ого|его|ому|ему|"
            + "ая|яя|ое|ее|ые|ие|ый|ий|ой|ую|юю|ых|их|ою|ею|ым|им|ом|ем|ям|ам|ах|ях|ия|ью|ей|ев|ов|[аяоыиеуюьй])$");
    private static final Pattern ROAD_TYPE = Pattern.compile("ул|улиц|пр|просп|проспект|ш|шосс|наб|набережн|"
            + "пер|переул|проезд|бульвар|алле|площад|пл");
    private static final Pattern TITLE = Pattern.compile("адмирал|маршал|капитан|летчик|генерал");
    private static final Pattern BEFORE_ROAD = Pattern.compile("на|по|у|около|возле|к|ко|до|адрес|адресу|адресе");
    private static final Pattern FILLER = Pattern.compile("а|и|в|во|на|по|у|к|ко|до|с|со|от|около|возле|внутри|рядом|"
            + "адрес|адресу|адресе|дом|дома|доме|дому|номер|пожалуйста|спасибо|эй|ну|слушай|"
            + "ты|вы|мне|нам|меня|нас|мной|вместе|тут|там|здесь|поблизости|"
            + "близко|ближе|ближайш[а-я]*|недалеко|сам[а-я]{0,3}|точно|"
            + "скажи(?:те)?|подскажи(?:те)?|покажи(?:те)?|расскажи(?:те)?|где|куда|как|что|какой|какая|какие|"
            + "наход[ия][а-я]*|расположен[а-я]*|есть|найти|искать|купить|идти|пойти|сходить|добраться|дойти|пройти|попасть|"
            + "можно|могу|можешь|можете|сможешь|сможете|хочу|хотел|хотела|бы|мог|могла|могли|давай|давайте|"
            + "провед[а-я]*|провод[а-я]*|(?:по|от|до|при)вед[а-я]*|(?:по|от|до|при)вест[а-я]*|сопровод[а-я]*|"
            + "веди|пойдем(?:те)?|идем(?:те)?|пошли|помоги(?:те)?");
    private static final Map<String, Integer> NUMERALS = numerals();
    private static final Map<String, Integer> ORDINALS = ordinals();
    private static final Category MALL = new Category("mall plaza", "тц|трц|торговый центр|торгово развлекательный центр");
    private static final Category[] CATEGORIES = {
            new Category("pharmacy", "аптека|аптечный пункт|лекарства"),
            new Category("atm", "банкомат|atm|снять деньги"),
            new Category("bank", "банк|отделение банка"),
            new Category("supermarket convenience", "супермаркет|гипермаркет|продуктовый|продуктовый магазин|продукты|магазин продуктов"),
            new Category("bakery", "пекарня|булочная"),
            new Category("cafe", "кафе|кофейня"),
            new Category("restaurant", "ресторан"),
            new Category("fast_food", "фастфуд|фаст фуд|бургерная"),
            new Category("bar", "бар|паб"),
            new Category("clinic", "клиника|поликлиника"),
            new Category("hospital", "больница|госпиталь"),
            new Category("laboratory", "лаборатория"),
            new Category("school", "школа"),
            new Category("kindergarten", "садик|детский сад"),
            new Category("stop", "остановка|автобусная остановка"),
            new Category("park", "парк|сквер"),
            new Category("square", "площадь"),
            new Category("bridge", "мост"),
            new Category("canal", "канал|набережная"),
            new Category("parking", "парковка|стоянка"),
            new Category("playground", "детская площадка|игровая площадка"),
            new Category("sport", "спортплощадка|спортивная площадка|стадион"),
            new Category("fitness", "фитнес|фитнес зал|фитнес клуб|тренажерный зал"),
            new Category("outpost", "пвз|пункт выдачи|пункт выдачи заказов"),
            new Category("florist", "цветочный|цветочный магазин|магазин цветов|цветы"),
            new Category("optician", "оптика|магазин оптики"),
            new Category("hairdresser", "парикмахерская|барбершоп"),
            new Category("electronics", "электроника|магазин электроники"),
            new Category("clothing", "магазин одежды"),
            new Category("alcohol", "алкомаркет|винный магазин"),
            new Category("food_court", "фудкорт|фуд корт"),
            new Category("gallery", "галерея"),
            new Category("cinema", "кинотеатр|кино"),
            MALL,
            new Category("shop supermarket convenience bakery alcohol florist optician electronics clothing", "магазин|магазинчик")
    };

    static final class Lookup {
        final boolean handled;
        final List<Place> candidates;

        private Lookup(boolean handled, List<Place> candidates) {
            this.handled = handled;
            this.candidates = Collections.unmodifiableList(candidates);
        }
    }

    static final class Place {
        final String id, name, category, address, entrance, access;
        final int level;
        final List<NpcNavigation.Destination> approaches;
        private final List<Phrase> aliases = new ArrayList<>();
        private final List<Address> addresses = new ArrayList<>();
        private final String site;
        private final Qualifier entranceNumber;

        private Place(JSONObject row, Map<String, Street> streets) throws JSONException {
            id = requiredText(row, "id");
            name = requiredText(row, "name");
            category = requiredText(row, "category");
            address = optionalText(row, "address");
            entrance = optionalText(row, "entrance");
            access = optionalText(row, "access");
            site = optionalText(row, "site");
            level = row.optInt("level");
            addAddress(address, streets);
            JSONArray addressAliases = row.optJSONArray("addressAliases");
            if (addressAliases != null) {
                for (int i = 0; i < addressAliases.length(); i++) addAddress(addressAliases.getString(i), streets);
            }
            entranceNumber = qualifier(new Phrase(entrance), false);
            if (!category.equals("address")) {
                addAlias(name);
                JSONArray alternativeNames = row.optJSONArray("aliases");
                if (alternativeNames != null) {
                    for (int i = 0; i < alternativeNames.length(); i++) addAlias(alternativeNames.getString(i));
                }
            }
            JSONArray points = row.getJSONArray("approaches");
            List<NpcNavigation.Destination> destinations = new ArrayList<>(points.length());
            for (int i = 0; i < points.length(); i++) {
                JSONArray point = points.getJSONArray(i);
                if (point.length() != 4) throw new JSONException("Invalid place approach for " + id);
                float x = (float) point.getDouble(0), y = (float) point.getDouble(1);
                float z = (float) point.getDouble(2), radius = (float) point.getDouble(3);
                if (!Float.isFinite(x) || !Float.isFinite(y) || !Float.isFinite(z) || !Float.isFinite(radius) || radius < 0) {
                    throw new JSONException("Invalid place approach for " + id);
                }
                destinations.add(new NpcNavigation.Destination(name, x, y, z, radius));
            }
            approaches = Collections.unmodifiableList(destinations);
        }

        private void addAlias(String alias) {
            Phrase phrase = new Phrase(alias);
            if (category.equals("entrance") && entranceNumber != null && qualifier(phrase, false) != null) return;
            CategoryMatch generic = category(phrase);
            if (phrase.size() > 0 && (generic == null || generic.span.end - generic.span.start != phrase.size())) aliases.add(phrase);
        }

        private void addAddress(String label, Map<String, Street> streets) {
            Address location = readAddress(label, streets);
            if (location != null) addresses.add(location);
        }

        private Address at(StreetMention street) {
            Address best = null;
            for (Address address : addresses) {
                if (street.matches(address) && (best == null || address.house.parts() < best.house.parts())) best = address;
            }
            return best;
        }

        private Span nameIn(Phrase query) {
            Span best = null;
            for (Phrase alias : aliases) {
                Span hit = query.find(alias);
                if (hit != null && (best == null || hit.relevance() > best.relevance())) best = hit;
            }
            return best;
        }

        private double distanceSquared(float x, float y, float z) {
            double closest = Double.POSITIVE_INFINITY;
            if (!Float.isFinite(x) || !Float.isFinite(z)) return closest;
            for (NpcNavigation.Destination approach : approaches) {
                double dx = approach.x - x, dy = Float.isFinite(y) ? approach.y - y : 0, dz = approach.z - z;
                closest = Math.min(closest, dx * dx + dy * dy + dz * dz);
            }
            return closest;
        }

    }

    private final List<Place> places;
    private final Iterable<Street> streets;
    private final List<Place> malls = new ArrayList<>();

    private NpcPlaces(List<Place> places, Iterable<Street> streets) {
        this.places = places;
        this.streets = streets;
        for (Place place : places) {
            if (place.category.equals("mall") || place.category.equals("plaza")) malls.add(place);
        }
    }

    static NpcPlaces read(String assetJson) throws JSONException {
        JSONArray rows = new JSONArray(assetJson);
        List<Place> places = new ArrayList<>(rows.length());
        Set<String> ids = new HashSet<>();
        Map<String, Street> streets = new LinkedHashMap<>();
        for (int i = 0; i < rows.length(); i++) {
            Place place = new Place(rows.getJSONObject(i), streets);
            if (!ids.add(place.id)) throw new JSONException("Duplicate place " + place.id);
            places.add(place);
        }
        return new NpcPlaces(places, streets.values());
    }

    Place byId(String id) {
        if (!id.isEmpty()) for (Place place : places) if (place.id.equals(id)) return place;
        return null;
    }

    /** Searches the destination of a place request, keeping exact qualifications when a route fails. */
    Lookup find(String query, float x, float y, float z) {
        return find(query, x, y, z, false);
    }

    Lookup findNamed(String query, float x, float y, float z) {
        return find(query, x, y, z, true);
    }

    private Lookup find(String query, float x, float y, float z, boolean requireName) {
        Phrase phrase = new Phrase(NpcAgent.clean(query));
        if (places.isEmpty() || phrase.size() == 0) return new Lookup(false, Collections.emptyList());
        Qualifier entrance = qualifier(phrase, false);
        Qualifier floor = qualifier(phrase, true);
        StreetMention street = streetIn(phrase, entrance, floor);
        Scope scope = mallIn(phrase);
        CategoryMatch category = category(phrase, scope == null ? null : scope.span);
        boolean pureAddress = street != null && street.house != null && phrase.covered(street.span, span(entrance), span(floor));
        boolean handled = street != null && street.house != null && phrase.fillerBefore(street.span.start)
                || category != null && phrase.fillerBefore(category.span.start)
                || phrase.addressShape();
        List<RankedPlace> ranked = new ArrayList<>();
        for (Place place : places) {
            Span name = pureAddress ? null : place.nameIn(phrase);
            boolean useStreet = street != null && (name == null
                    || (street.house != null ? !name.covers(street.span) : !name.overlaps(street.span)));
            boolean useScope = scope != null && !scope.span.overlaps(name);
            boolean useCategory = category != null && !category.span.overlaps(name)
                    && (!useStreet || !category.span.overlaps(street.span));
            boolean addressOnly = name == null && !useCategory && useStreet && street.house != null;
            if (name == null && !addressOnly && (requireName || !useCategory)) continue;
            if (name != null && phrase.fillerBefore(name.start) && phrase.locationAfter(name.end)) handled = true;
            if (!phrase.covered(name, useStreet ? street.span : null, useScope ? scope.span : null,
                    useCategory ? category.span : null, span(entrance), span(floor))) continue;
            handled = true;
            Address address = useStreet ? place.at(street) : null;
            if (useStreet && address == null || useScope && !scope.center.id.equals(place.site)
                    || useCategory && !category.category.includes(place.category)
                    || floor != null && (place.level == 0 || floor.number != place.level)
                    || entrance != null && !entrance.same(place.entranceNumber)) continue;
            if (addressOnly && !place.category.equals(entrance == null ? "address" : "entrance")) continue;
            House exactHouse = address != null && street.house != null ? address.house : null;
            int extraAddressParts = exactHouse == null ? 0 : exactHouse.parts() - street.house.parts();
            int relevance = name == null ? 0 : name.relevance();
            ranked.add(new RankedPlace(place, relevance, exactHouse, extraAddressParts, place.distanceSquared(x, y, z)));
        }
        if (ranked.isEmpty()) return new Lookup(handled, Collections.emptyList());
        ranked.sort(RankedPlace.ORDER);
        RankedPlace best = ranked.get(0);
        List<Place> result = new ArrayList<>();
        for (RankedPlace candidate : ranked) {
            if (candidate.relevance != best.relevance || candidate.extraAddressParts != best.extraAddressParts) break;
            if (best.extraAddressParts > 0 && !candidate.exactHouse.same(best.exactHouse)) {
                return new Lookup(true, Collections.emptyList());
            }
            result.add(candidate.place);
        }
        return new Lookup(true, result);
    }

    private static final class RankedPlace {
        static final Comparator<RankedPlace> ORDER = Comparator
                .comparingInt((RankedPlace hit) -> -hit.relevance).thenComparingInt(hit -> hit.extraAddressParts)
                .thenComparingDouble(hit -> hit.distance).thenComparing(hit -> hit.place.id);
        final Place place;
        final House exactHouse;
        final int relevance, extraAddressParts;
        final double distance;

        RankedPlace(Place place, int relevance, House exactHouse, int extraAddressParts, double distance) {
            this.place = place;
            this.relevance = relevance;
            this.exactHouse = exactHouse;
            this.extraAddressParts = extraAddressParts;
            this.distance = distance;
        }
    }

    private static final class Phrase {
        final String[] words, stems;

        Phrase(String input) {
            String text = Normalizer.normalize(input.replace('№', ' '), Normalizer.Form.NFKC)
                    .toLowerCase(Locale.ROOT).replace('ё', 'е');
            text = text.replace("пр-т", "проспект").replace("бул-р", "бульвар");
            text = NUMBER_SEPARATOR.matcher(text).replaceAll("$1").replace('–', '-').replace('—', '-');
            text = TYPED_ORDINAL.matcher(text).replaceAll("");
            text = HOUSE_ABBREVIATION.matcher(text).replaceAll("дом ");
            text = COMPACT_HOUSE.matcher(text).replaceAll(" ");
            text = COMPACT_PART.matcher(text).replaceAll("$1$2 ");
            text = SEPARATORS.matcher(text).replaceAll(" ").trim();
            words = spokenNumbers(text.isEmpty() ? new String[0] : text.split(" +"));
            stems = new String[words.length];
            for (int i = 0; i < words.length; i++) stems[i] = stem(words[i]);
        }

        int size() {
            return words.length;
        }

        Span at(Phrase alias, int start) {
            if (start + alias.size() > size() || alias.size() == 0) return null;
            boolean literal = true;
            for (int i = 0; i < alias.size(); i++) {
                int offset = start + i;
                if (words[offset].equals(alias.words[i])) continue;
                literal = false;
                if (!stems[offset].equals(alias.stems[i]) && !words[offset].equals(alias.stems[i])
                        && !stems[offset].equals(alias.words[i])) return null;
            }
            return new Span(start, start + alias.size(), literal);
        }

        Span find(Phrase alias) {
            Span found = null;
            for (int i = 0; i + alias.size() <= size(); i++) {
                Span match = at(alias, i);
                if (match != null && match.literal) return match;
                if (found == null && match != null) found = match;
            }
            return found;
        }

        boolean filler(int i) {
            return FILLER.matcher(words[i]).matches() || ROAD_TYPE.matcher(stems[i]).matches();
        }

        boolean covered(Span... hits) {
            for (int i = 0; i < size(); i++) {
                boolean found = false;
                for (Span hit : hits) if (hit != null && hit.contains(i)) found = true;
                if (!found && !filler(i)) return false;
            }
            return true;
        }

        boolean fillerBefore(int end) {
            for (int i = 0; i < end; i++) if (!filler(i)) return false;
            return true;
        }

        boolean locationAfter(int start) {
            if (start + 1 < size() && (BEFORE_ROAD.matcher(words[start]).matches()
                    || words[start].equals("в") || words[start].equals("во") || words[start].equals("внутри"))) return true;
            for (int i = start; i < size(); i++) if (NUMBER.matcher(words[i]).matches()) return true;
            return false;
        }

        boolean addressShape() {
            for (int i = 0; i + 1 < size(); i++) {
                if ((ROAD_TYPE.matcher(stems[i]).matches() || stems[i].equals("дом")) && fillerBefore(i)) {
                    for (int j = i + 1; j < size(); j++) if (NUMBER.matcher(words[j]).matches()) return true;
                }
            }
            int first = 0;
            while (first < size() && filler(first)) first++;
            return first + 1 < size() && RUSSIAN.matcher(words[first]).matches() && NUMBER.matcher(words[first + 1]).matches();
        }
    }

    private static final class Span {
        final int start, end;
        final boolean literal;

        Span(int start, int end, boolean literal) {
            this.start = start;
            this.end = end;
            this.literal = literal;
        }

        boolean contains(int index) {
            return start <= index && index < end;
        }

        boolean overlaps(Span other) {
            return other != null && start < other.end && other.start < end;
        }

        boolean covers(Span other) {
            return start <= other.start && end >= other.end;
        }

        int relevance() {
            return 2 * (end - start) + (literal ? 1 : 0);
        }
    }

    private static final class Street {
        final List<Phrase> aliases = new ArrayList<>();

        Street(String key) {
            Phrase full = new Phrase(key);
            aliases.add(full);
            if (full.size() == 2 && TITLE.matcher(full.stems[0]).matches()) aliases.add(new Phrase(full.words[1]));
            if (full.size() == 2 && full.stems[1].equals("канал")) aliases.add(new Phrase(full.words[0]));
        }
    }

    private static final class Address {
        final Street street;
        final House house;

        Address(Street street, House house) {
            this.street = street;
            this.house = house;
        }
    }

    private static Address readAddress(String address, Map<String, Street> streets) {
        Phrase phrase = new Phrase(address);
        StringBuilder key = new StringBuilder();
        for (int i = 0; i < phrase.size(); i++) {
            if (NUMBER.matcher(phrase.words[i]).matches() && key.length() > 0) {
                String streetKey = key.toString();
                Street street = streets.get(streetKey);
                if (street == null) {
                    street = new Street(streetKey);
                    streets.put(streetKey, street);
                }
                return new Address(street, house(phrase, i));
            }
            if (ROAD_TYPE.matcher(phrase.stems[i]).matches() || phrase.stems[i].equals("дом")) continue;
            if (key.length() > 0) key.append(' ');
            key.append(phrase.words[i]);
        }
        return null;
    }

    private static final class StreetMention {
        final Street street;
        final House house;
        final Span span;

        StreetMention(Street street, House house, Span span) {
            this.street = street;
            this.house = house;
            this.span = span;
        }

        boolean matches(Address address) {
            return street == address.street && (house == null || house.matches(address.house));
        }
    }

    private StreetMention streetIn(Phrase phrase, Qualifier entrance, Qualifier floor) {
        StreetMention best = null;
        int bestScore = 0;
        for (Street street : streets) {
            for (Phrase alias : street.aliases) {
                Span found = phrase.find(alias);
                if (found == null) continue;
                int start = found.start;
                while (start > 0 && ROAD_TYPE.matcher(phrase.stems[start - 1]).matches()) start--;
                int next = found.end;
                while (next < phrase.size() && ROAD_TYPE.matcher(phrase.stems[next]).matches()) next++;
                boolean inQualifier = entrance != null && entrance.span.contains(next) || floor != null && floor.span.contains(next);
                House house = inQualifier ? null : house(phrase, next);
                Span span = new Span(start, house == null ? next : house.end, found.literal);
                if (house == null) {
                    for (int i = start - 1; i >= 0; i--) {
                        if (!phrase.stems[i].equals("дом")) continue;
                        House earlier = house(phrase, i);
                        if (earlier != null && earlier.end <= start && roadConnector(phrase, earlier.end, start)) {
                            house = earlier;
                            span = new Span(i, next, found.literal);
                        }
                        break;
                    }
                }
                int score = found.relevance() + (house == null ? 0 : 100);
                if (score > bestScore) {
                    bestScore = score;
                    best = new StreetMention(street, house, span);
                }
            }
        }
        return best;
    }

    private static boolean roadConnector(Phrase phrase, int start, int end) {
        for (int i = start; i < end; i++) {
            if (!ROAD_TYPE.matcher(phrase.stems[i]).matches() && !BEFORE_ROAD.matcher(phrase.words[i]).matches()) return false;
        }
        return true;
    }

    private static final class House {
        final String number, corpus, structure, letter;
        final int end;

        House(String number, String corpus, String structure, String letter, int end) {
            this.number = number;
            this.corpus = corpus;
            this.structure = structure;
            this.letter = letter;
            this.end = end;
        }

        boolean matches(House actual) {
            return actual != null && number.equals(actual.number) && matchesPart(corpus, actual.corpus)
                    && matchesPart(structure, actual.structure) && matchesPart(letter, actual.letter);
        }

        boolean same(House other) {
            return other != null && matches(other) && other.matches(this);
        }

        int parts() {
            return (corpus.isEmpty() ? 0 : 1) + (structure.isEmpty() ? 0 : 1) + (letter.isEmpty() ? 0 : 1);
        }
    }

    private static House house(Phrase phrase, int start) {
        int i = start;
        if (i < phrase.size() && phrase.stems[i].equals("дом")) i++;
        if (i >= phrase.size() || !NUMBER.matcher(phrase.words[i]).matches()) return null;
        String number = addressLetters(phrase.words[i++]);
        String corpus = "", structure = "", letter = "";
        if (i < phrase.size() && LETTER.matcher(phrase.words[i]).matches()
                && (i + 1 == phrase.size() || addressPart(phrase, i + 1) != 0)) {
            number += addressLetters(phrase.words[i++]);
        }
        while (i < phrase.size()) {
            int kind = addressPart(phrase, i);
            if (kind == 0) break;
            i++;
            String value = "?";
            if (i < phrase.size() && (kind == 3 ? LETTER : NUMBER).matcher(phrase.words[i]).matches()) {
                value = addressLetters(phrase.words[i++]);
            } else if (kind == 3 && i < phrase.size() && SPOKEN_LETTER.matcher(phrase.words[i]).matches()) {
                value = phrase.words[i++].substring(0, 1);
            }
            if (kind == 1) corpus = corpus.isEmpty() ? value : "?";
            if (kind == 2) structure = structure.isEmpty() ? value : "?";
            if (kind == 3) letter = letter.isEmpty() ? value : "?";
        }
        return new House(number, corpus, structure, letter, i);
    }

    private static int addressPart(Phrase phrase, int index) {
        String stem = phrase.stems[index];
        if (stem.equals("корпус") || stem.equals("корп") || stem.equals("к")) return 1;
        if (stem.equals("строен") || stem.equals("стр") || stem.equals("с")) return 2;
        if (stem.equals("литер") || stem.equals("лит")) return 3;
        return 0;
    }

    private static String addressLetters(String value) {
        String latin = "abcehkmoptxy", cyrillic = "авсенкмортху";
        StringBuilder result = new StringBuilder(value.length());
        for (int i = 0; i < value.length(); i++) {
            char letter = value.charAt(i);
            int matching = latin.indexOf(letter);
            result.append(matching < 0 ? letter : cyrillic.charAt(matching));
        }
        return result.toString();
    }

    private static boolean matchesPart(String query, String actual) {
        return query.isEmpty() || !query.equals("?") && query.equals(actual);
    }

    private static final class Qualifier {
        final String kind;
        final int number;
        final Span span;

        Qualifier(String kind, int number, Span span) {
            this.kind = kind;
            this.number = number;
            this.span = span;
        }

        boolean same(Qualifier other) {
            return other != null && kind.equals(other.kind) && number == other.number;
        }
    }

    private static Qualifier qualifier(Phrase phrase, boolean floor) {
        for (int i = 0; i < phrase.size(); i++) {
            String kind = phrase.stems[i];
            if (kind.equals("парадн")) kind = "подъезд";
            if (floor ? !kind.equals("этаж") : !kind.equals("подъезд") && !kind.equals("вход")) continue;
            int next = i + 1;
            if (next < phrase.size() && INTEGER.matcher(phrase.words[next]).matches()) {
                return new Qualifier(kind, Integer.parseInt(phrase.words[next]), new Span(i, next + 1, true));
            }
            if (i > 0 && INTEGER.matcher(phrase.words[i - 1]).matches()) {
                return new Qualifier(kind, Integer.parseInt(phrase.words[i - 1]), new Span(i - 1, i + 1, true));
            }
        }
        return null;
    }

    private static Span span(Qualifier qualifier) {
        return qualifier == null ? null : qualifier.span;
    }

    private static final class Scope {
        final Place center;
        final Span span;

        Scope(Place center, Span span) {
            this.center = center;
            this.span = span;
        }

    }

    private Scope mallIn(Phrase phrase) {
        for (Place mall : malls) {
            Span name = mall.nameIn(phrase);
            if (name == null || name.start == 0) continue;
            int before = name.start - 1;
            for (Phrase term : MALL.terms) {
                int start = name.start - term.size();
                if (start > 0 && phrase.at(term, start) != null) before = Math.min(before, start - 1);
            }
            String connector = phrase.words[before];
            if (connector.equals("в") || connector.equals("во") || connector.equals("внутри")) {
                return new Scope(mall, new Span(before, name.end, name.literal));
            }
        }
        return null;
    }

    private static final class Category {
        final String[] keys;
        final Phrase[] terms;

        Category(String keys, String terms) {
            this.keys = keys.split(" ");
            String[] labels = terms.split("\\|");
            this.terms = new Phrase[labels.length];
            for (int i = 0; i < labels.length; i++) this.terms[i] = new Phrase(labels[i]);
        }

        boolean includes(String key) {
            for (String current : keys) if (current.equals(key)) return true;
            return false;
        }
    }

    private static final class CategoryMatch {
        final Category category;
        final Span span;

        CategoryMatch(Category category, Span span) {
            this.category = category;
            this.span = span;
        }
    }

    private static CategoryMatch category(Phrase query) {
        return category(query, null);
    }

    private static CategoryMatch category(Phrase query, Span scope) {
        CategoryMatch best = null;
        for (Category category : CATEGORIES) {
            for (Phrase term : category.terms) {
                Span hit = query.find(term);
                if (hit != null && !hit.overlaps(scope) && (best == null || hit.relevance() > best.span.relevance())) {
                    best = new CategoryMatch(category, hit);
                }
            }
        }
        return best;
    }

    private static String stem(String word) {
        return RUSSIAN.matcher(word).matches() ? ENDING.matcher(word).replaceFirst("") : word;
    }

    private static Map<String, Integer> numerals() {
        Map<String, Integer> values = new LinkedHashMap<>();
        String[] ones = {"ноль нуль ноля нуля", "один одна одно одного одной одному", "два две двух двум",
                "три трех трем", "четыре четырех четырем", "пять пяти", "шесть шести", "семь семи", "восемь восьми", "девять девяти",
                "десять десяти", "одиннадцать одиннадцати", "двенадцать двенадцати", "тринадцать тринадцати",
                "четырнадцать четырнадцати", "пятнадцать пятнадцати", "шестнадцать шестнадцати", "семнадцать семнадцати",
                "восемнадцать восемнадцати", "девятнадцать девятнадцати"};
        String[] tens = {"двадцать двадцати", "тридцать тридцати", "сорок сорока", "пятьдесят пятидесяти", "шестьдесят шестидесяти",
                "семьдесят семидесяти", "восемьдесят восьмидесяти", "девяносто девяноста"};
        String[] hundreds = {"сто ста", "двести двухсот", "триста трехсот", "четыреста четырехсот", "пятьсот пятисот",
                "шестьсот шестисот", "семьсот семисот", "восемьсот восьмисот", "девятьсот девятисот"};
        for (int i = 0; i < ones.length; i++) addNumeral(values, i, ones[i]);
        for (int i = 0; i < tens.length; i++) addNumeral(values, (i + 2) * 10, tens[i]);
        for (int i = 0; i < hundreds.length; i++) addNumeral(values, (i + 1) * 100, hundreds[i]);
        return values;
    }

    private static void addNumeral(Map<String, Integer> values, int number, String forms) {
        for (String form : forms.split(" ")) values.put(form, number);
    }

    private static Map<String, Integer> ordinals() {
        Map<String, Integer> values = new LinkedHashMap<>();
        String[] ones = {"нулевой", "первый", "второй", "третий третья", "четвертый", "пятый", "шестой", "седьмой",
                "восьмой", "девятый", "десятый", "одиннадцатый", "двенадцатый", "тринадцатый", "четырнадцатый", "пятнадцатый",
                "шестнадцатый", "семнадцатый", "восемнадцатый", "девятнадцатый"};
        for (int i = 0; i < ones.length; i++) {
            for (String form : ones[i].split(" ")) values.put(stem(form), i);
        }
        String[] tens = {"двадцатый", "тридцатый", "сороковой", "пятидесятый", "шестидесятый", "семидесятый", "восьмидесятый", "девяностый"};
        for (int i = 0; i < tens.length; i++) values.put(stem(tens[i]), (i + 2) * 10);
        return values;
    }

    private static int numberWord(String word) {
        Integer cardinal = NUMERALS.get(word);
        if (cardinal != null) return cardinal;
        Integer ordinal = ORDINALS.get(stem(word));
        return ordinal == null ? -1 : ordinal;
    }

    private static String[] spokenNumbers(String[] words) {
        List<String> result = new ArrayList<>(words.length);
        for (int i = 0; i < words.length; i++) {
            int number = numberWord(words[i]);
            if (number < 0) {
                result.add(words[i]);
                continue;
            }
            int last = number;
            while (i + 1 < words.length) {
                int next = numberWord(words[i + 1]);
                if (next <= 0 || !(last >= 100 && next < 100 || last >= 20 && last < 100 && next < 10)) break;
                number += next;
                last = next;
                i++;
            }
            result.add(Integer.toString(number));
        }
        for (int i = 0; i + 1 < result.size(); i++) {
            String word = result.get(i);
            String right = result.get(i + 1);
            if (word.equals("номер") && NUMBER.matcher(right).matches()) {
                result.remove(i);
                i--;
            } else if (i > 0 && (word.equals("дробь") || word.equals("тире") || word.equals("дефис"))
                    && INTEGER.matcher(result.get(i - 1)).matches() && INTEGER.matcher(right).matches()) {
                String left = result.get(i - 1);
                result.set(i - 1, left + (word.equals("дробь") ? "/" : "-") + right);
                result.subList(i, i + 2).clear();
            }
        }
        return result.toArray(new String[0]);
    }

    private static String requiredText(JSONObject row, String key) throws JSONException {
        String value = row.getString(key).trim();
        if (value.isEmpty() || row.isNull(key)) throw new JSONException("Missing place " + key);
        return value;
    }

    private static String optionalText(JSONObject row, String key) {
        return row.isNull(key) ? "" : row.optString(key, "").trim();
    }
}
