package ru.pearl.walk;

import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** A resolved district question or destination, retained for follow-up turns with the same resident. */
final class NpcPlaceTopic {
    private static final Pattern DIRECTIONS = Pattern.compile(
            "(?:как (?:мне )?(?:дойти|пройти|добраться|доехать|найти)(?: до| к| в| на)?|по какому адресу)",
            Pattern.CASE_INSENSITIVE | Pattern.UNICODE_CASE);
    private static final String ASK = "^(?:(?:а|ну|пожалуйста)[ ,]+)*(?:(?:подскажи(?:те)?|скажи(?:те)?|напомни(?:те)?)"
            + "(?: мне)?[ ,]+)?";
    private static final Pattern QUESTION = Pattern.compile(ASK + "(?:" + DIRECTIONS.pattern()
            + "|где(?: (?:находится|находятся|найти|тут|здесь|есть|поблизости))*"
            + "|какие (?:тут|здесь|рядом|поблизости)|адрес)[ ,]+(.+)",
            Pattern.CASE_INSENSITIVE | Pattern.UNICODE_CASE);
    private static final Pattern EXPLICIT_LOCATION = Pattern.compile(ASK + "(?:" + DIRECTIONS.pattern()
            + "|где (?:находится|находятся)|адрес)(?!\\p{L})", Pattern.CASE_INSENSITIVE | Pattern.UNICODE_CASE);
    private static final Pattern PREVIOUS = Pattern.compile(
            "^(?:а )?(?:туда|там|это место|(?:к )?этому месту|до него|до нее|до неё|до них|него|не[её]|нему|ней"
                    + "|где это|где он[аои]?|(?:какой |точный )?адрес)(?:[ ,.?!]+)?$",
            Pattern.CASE_INSENSITIVE | Pattern.UNICODE_CASE);

    private static final Pattern CONFIRM = Pattern.compile(
            "^(?:да(?:[ ,]+да)?|угу|ага|точно|именно|верно|правильно)"
                    + "(?:[ ,]+(?:это (?:он|она|тот|та|магазин|точка)|(?:тот|этот|тот самый) магазин))?[ ,.!?]*$",
            Pattern.CASE_INSENSITIVE | Pattern.UNICODE_CASE);

    private static final Pattern GATHER = Pattern.compile(
            "^(?:(?:пожалуйста|давай|можешь|помоги)[ ,]+)*(?:позови|собери|созови|пригласи|подговори)"
                    + "[ ,]+(?:всех(?: (?:жителей|людей|прохожих|нпс))?|жителей|людей|ребят|народ|прохожих)"
                    + "(?:[ ,]+(.*))?[.!?]*$",
            Pattern.CASE_INSENSITIVE | Pattern.UNICODE_CASE);

    final NpcPlaces.Place place;
    final NpcNavigation.Destination destination;

    NpcPlaceTopic(NpcPlaces.Place place, NpcNavigation.Destination destination) {
        this.place = place;
        this.destination = destination;
    }

    static String questionTarget(String phrase) {
        String spoken = NpcAgent.clean(phrase);
        if (previous(spoken)) return spoken;
        Matcher question = QUESTION.matcher(spoken);
        return question.matches() ? question.group(1) : null;
    }

    static boolean directionsQuestion(String phrase) {
        return EXPLICIT_LOCATION.matcher(NpcAgent.clean(phrase)).find();
    }

    static String gatheringTarget(String phrase) {
        Matcher request = GATHER.matcher(NpcAgent.clean(phrase));
        return request.matches() ? NpcAgent.clean(request.group(1)) : null;
    }

    static boolean confirms(String phrase) {
        return CONFIRM.matcher(NpcAgent.clean(phrase)).matches();
    }

    static boolean previous(String target) {
        return target != null && PREVIOUS.matcher(target.trim()).matches();
    }
}
