package ru.pearl.walk;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;

public final class NpcPlacesCheck {
    private static final String CATALOG = """
            [
              {"id":"market-west","name":"Пятёрочка","category":"supermarket",
               "address":"улица Адмирала Трибуца, 7","aliases":["Пятёрка"],"approaches":[[0,0,0,1]]},
              {"id":"market-east","name":"Пятёрочка","category":"supermarket",
               "address":"улица Адмирала Черокова, 18 к1 литБ","aliases":["Пятёрка"],"approaches":[[120,0,0,1]]},
              {"id":"atm-west","name":"Банкомат","category":"atm","approaches":[[0,0,4,1]]},
              {"id":"atm-east","name":"Сбербанк","category":"atm","site":"plaza","approaches":[[120,0,4,1]]},
              {"id":"pharmacy","name":"Аптека Невис","category":"pharmacy","aliases":["Невис"],
               "address":"Петергофское шоссе, 51А","approaches":[[95,0,0,1]]},
              {"id":"plain-home","name":"Адмирала Трибуца, 10","category":"address",
               "address":"улица Адмирала Трибуца, 10","approaches":[[0,0,10,2]]},
              {"id":"home-second","name":"Адмирала Трибуца, 10, подъезд 2","category":"entrance",
               "address":"улица Адмирала Трибуца, 10","entrance":"Подъезд 2","approaches":[[9,0,10,1]]},
              {"id":"home-sixth","name":"Адмирала Трибуца, 10, подъезд 6","category":"entrance",
               "address":"улица Адмирала Трибуца, 10","entrance":"Подъезд 6","approaches":[[12,0,10,1.25],[13,0,10,1.5]]},
              {"id":"annex","name":"Адмирала Трибуца, 3 с1","category":"address",
               "address":"улица Адмирала Трибуца, 3 с1","approaches":[[9,0,10,1]]},
              {"id":"corpus-one","name":"Черокова, 20 к1","category":"address",
               "address":"улица Адмирала Черокова, 20 к1","approaches":[[100,0,10,1]]},
              {"id":"corpus-two","name":"Черокова, 20 к2","category":"address",
               "address":"улица Адмирала Черокова, 20 к2","approaches":[[30,0,10,1]]},
              {"id":"range","name":"Адмирала Коновалова, 2-4","category":"address",
               "address":"улица Адмирала Коновалова, 2-4","approaches":[[95,0,0,1]]},
              {"id":"bank-of-canal","name":"Набережная Матисова Канала, 3","category":"address",
               "address":"набережная Матисова Канала, 3","approaches":[[90,0,0,1]]},
              {"id":"stop","name":"Остановка «улица Катерников, 8»","category":"stop",
               "aliases":["улица Катерников, 8"],"approaches":[[95,0,0,1]]},
              {"id":"stop-building","name":"Улица Катерников, 8","category":"address",
               "address":"улица Катерников, 8","approaches":[[90,0,0,1]]},
              {"id":"plaza","name":"Жемчужная Плаза","category":"mall","aliases":["Плаза"],
               "address":"Петергофское шоссе, 51А","addressAliases":["Петергофское шоссе, 51"],"approaches":[[100,0,0,1]]},
              {"id":"toys","name":"Детский мир","category":"toys","level":2,"site":"plaza",
               "address":"Петергофское шоссе, 51А","addressAliases":["Петергофское шоссе, 51"],
               "entrance":"Южный вход","access":"До входа в ТЦ",
               "approaches":[[100,0,0,1]]},
              {"id":"toys-other","name":"Детский мир","category":"toys",
               "address":"Петергофское шоссе, 51А","approaches":[[0,0,0,1]]},
              {"id":"school","name":"Школа № 509","category":"school","approaches":[[4,0,8,1]]},
              {"id":"gallery","name":"Галерея маяка","category":"gallery","approaches":[],
               "access":"Доступный проход к точке на игровой карте не найден"}
            ]
            """;

    public static void main(String[] args) throws Exception {
        NpcPlaces catalog = NpcPlaces.read(CATALOG);
        nearestBranches(catalog);
        exactAddressAndEntrance(catalog);
        aliasesAndQualifiers(catalog);
        categoriesAndOpenConversation(catalog);
        shippedCatalog();
        System.out.println("NPC place search checks passed");
    }

    private static void nearestBranches(NpcPlaces catalog) {
        matches(catalog, "Где ближайшая Пятёрочка?", 117, "market-east", "market-west");
        matches(catalog, "Проводи меня до Пятёрочки", 3, "market-west", "market-east");
        matches(catalog, "К Пятёрке на Трибуца", 117, "market-west");
        matches(catalog, "Пятёрочка", 60, "market-east", "market-west");
    }

    private static void exactAddressAndEntrance(NpcPlaces catalog) {
        matches(catalog, "К Пятёрочке на Черокова, дом восемнадцать, корпус один, литера Б", 0, "market-east");
        matches(catalog, "К Пятёрочке на Черокова 18 к1 литера бэ", 0, "market-east");
        missing(catalog, "Пятёрочка на Черокова 18 к. 2 литБ");
        missing(catalog, "Пятёрочка на Ленина 15");
        missing(catalog, "Пятёрочка Ленина 15");
        missing(catalog, "Пушкина 547");
        missing(catalog, "Пятёрочка на Трибуца 70");
        missing(catalog, "Пятёрочка на Черокова 18 корпус");
        matches(catalog, "к дому десять на Трибуца", 12, "plain-home");
        matches(catalog, "на улицу Адмирала Трибуца, дом десять, подъезд номер шесть", 0, "home-sixth");
        matches(catalog, "к шестому подъезду дома десять по улице Адмирала Трибуца", 0, "home-sixth");
        matches(catalog, "Трибуца д. №10, 6-й подъезд", 0, "home-sixth");
        missing(catalog, "Трибуца 10, подъезд 8");
        missing(catalog, "Трибуца 10, вход 6");
        matches(catalog, "Адмирала Трибуца, дом три строение один", 0, "annex");
        matches(catalog, "Адмирала Трибуца 3с1", 0, "annex");
        missing(catalog, "Адмирала Трибуца, дом три корпус один");
        missing(catalog, "Черокова 20");
        matches(catalog, "Черокова 20 к2", 0, "corpus-two");
        matches(catalog, "На улицу Коновалова два тире четыре", 0, "range");
        matches(catalog, "На набережную Матисова канала, дом три", 0, "bank-of-canal");
        matches(catalog, "К остановке улица Катерников восемь", 0, "stop");
        matches(catalog, "Улица Катерников, восемь", 0, "stop-building");
        matches(catalog, "Аптека у Петергофского шоссе, пятьдесят один а", 0, "pharmacy");
        NpcPlaces.Place entry = catalog.find("Трибуца 10, подъезд 6", 0, 0, 0).candidates.get(0);
        if (entry.approaches.size() != 2 || entry.approaches.get(0).approachRadius != 1.25f
                || entry.approaches.get(1).x != 13f) {
            throw new AssertionError("The planner needs each of the mapped approach points");
        }
    }

    private static void aliasesAndQualifiers(NpcPlaces catalog) {
        matches(catalog, "Как пройти до Детского мира в Жемчужной Плазе на втором этаже?", 0, "toys");
        matches(catalog, "Где в Жемчужной Плазе Детский мир?", 0, "toys");
        matches(catalog, "Где Детский мир в торговом центре Жемчужная Плаза?", 0, "toys");
        matches(catalog, "Детский мир на Петергофском шоссе 51", 0, "toys");
        matches(catalog, "Детский мир на Петергофском шоссе 51А", 0, "toys-other", "toys");
        matches(catalog, "Школа номер пятьсот девять", 0, "school");
        matches(catalog, "Галерея маяка", 0, "gallery");
        missing(catalog, "Детский мир в Плазе на третьем этаже");
        NpcPlaces.Place toys = catalog.find("Детский мир в Плазе", 0, 0, 0).candidates.get(0);
        if (!toys.address.equals("Петергофское шоссе, 51А") || toys.level != 2
                || !toys.entrance.equals("Южный вход") || !toys.access.equals("До входа в ТЦ")) {
            throw new AssertionError("The result lost a grounded location fact");
        }
    }

    private static void categoriesAndOpenConversation(NpcPlaces catalog) {
        matches(catalog, "К ближайшему банкомату", 115, "atm-east", "atm-west");
        matches(catalog, "Где банкомат в торговом центре Жемчужная Плаза", 0, "atm-east");
        matches(catalog, "Где здесь аптека?", 0, "pharmacy");
        matches(catalog, "Где ближайшая аптека?", 0, "pharmacy");
        matches(catalog, "Где можно купить лекарства?", 0, "pharmacy");
        matches(catalog, "где снять деньги", 115, "atm-east", "atm-west");
        matches(catalog, "Где аптека Невис?", 0, "pharmacy");
        missing(catalog, "Проводи к аптеке Ромашка");
        missing(catalog, "Пекарня Ромашка");
        missing(catalog, "Проводи к банкомату у Адмирала Трибуца 10");
        for (String conversation : List.of("Я был в Пятёрочке вчера, а ты чем занят?",
                "Мы вчера ходили в аптеку", "Проведи урок про аптеки", "Почему у Пятёрочки выросли цены?")) {
            NpcPlaces.Lookup result = catalog.find(conversation, 0, 0, 0);
            if (result.handled || !result.candidates.isEmpty()) throw new AssertionError("Took conversation as a destination: " + conversation);
        }
    }

    private static void shippedCatalog() throws Exception {
        NpcPlaces catalog = NpcPlaces.read(Files.readString(Path.of("app/src/main/assets/npc-places.json")));
        matches(catalog, "К дому десять на Трибуца, шестой подъезд", 0, "game-denis-entrance");
        matches(catalog, "Черокова двадцать два подъезд пять", 0, "game-grisha-entrance");
        matches(catalog, "Петергофское шоссе 51 а", 0, "w168301122-address");
        matches(catalog, "Петергофское шоссе 51", 0, "w168301122-address");
        NpcPlaces.Lookup cafe = catalog.find("Просто Вася в Плазе", -48, 0, 465);
        if (cafe.candidates.size() != 1 || cafe.candidates.get(0).id.equals("n8579514125")) {
            throw new AssertionError("The branch outside the mall shares its address only");
        }
    }

    private static void matches(NpcPlaces catalog, String query, float x, String... ids) {
        NpcPlaces.Lookup result = catalog.find(query, x, 0, 0);
        List<String> actual = result.candidates.stream().map(place -> place.id).toList();
        if (!result.handled || !actual.equals(List.of(ids))) {
            throw new AssertionError(query + " matched " + actual + ", expected " + List.of(ids));
        }
    }

    private static void missing(NpcPlaces catalog, String query) {
        NpcPlaces.Lookup result = catalog.find(query, 0, 0, 0);
        if (!result.handled || !result.candidates.isEmpty()) throw new AssertionError("Expected no exact match for " + query);
    }
}
