package ru.pearl.walk;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Locale;
import java.util.Random;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** Game facts and the permitted effects of a DeepSeek conversation turn. */
final class NpcAgent {
    enum Action { TALK, JUMP, GOODBYE, GUIDE, DRIVE_TO, GATHER, CLARIFY, JOIN_OUTING }

    enum Gesture { NONE, NOD, SHAKE_HEAD, WAVE, POINT }

    enum Mood { CALM, WARY, DEFENSIVE, SCARED }

    enum PlayerTone { NORMAL, SPACE, THREAT, APOLOGY }

    private static final int MAX_PHRASE = 240;
    private static final EasterEggCheckpoint[] EGGS = EasterEggCheckpoint.values();
    // These patterns run on normalized words separated by a single space on both Android and the JVM.
    private static final Pattern JUMP = Pattern.compile("(?:^| )(?:прыгни|прыгните|(?:по ?)?прыгай(?:те)?|подпрыгни|подпрыгните|"
            + "подскочи|прыгнешь|подпрыгнешь|попрыгаешь|сделай прыжок|"
            + "(?:можешь|можете|сможешь|давай|мог бы|могла бы) (?:(?:под)?прыгнуть|попрыгать))(?: |$)");
    private static final Pattern NO_JUMP = Pattern.compile("(?:^| )(?:не (?:надо |нужно )?(?:(?:под|по) ?)?прыг(?:ай(?:те)?|аешь|ать|ни(?:те)?|нешь|нуть)|"
            + "без прыжков|как (?:мне|нам) (?:под)?прыгнуть)(?: |$)");
    private static final Pattern JUMP_PARAPHRASE = Pattern.compile("(?:^| )(?:оторвись от земли|покажи (?:свой )?прыжок|"
            + "(?:попробуй|сумеешь|сможешь|можешь) (?:оторваться от земли|подскочить))(?: |$)");
    private static final Pattern CONTROL = Pattern.compile("[\\p{Cc}\\p{Cf}]");
    private static final Pattern PUNCTUATION = Pattern.compile("[^\\p{L}\\p{N}]+");

    // Tone matches start at direct speech or an explicit consequence, outside quotes and reported speech.
    private static final Pattern QUOTED_WORDS = Pattern.compile("«[^»]*(?:»|$)|“[^”]*(?:”|$)|„[^“]*(?:“|$)|"
            + "\"[^\"]*(?:\"|$)|‘[^’]*(?:’|$)|'[^']*(?:'|$)|`[^`]*(?:`|$)");
    private static final Pattern SENTENCE = Pattern.compile("([^.!?;…]+)([.!?;…]+|$)");
    private static final Pattern ADDRESS = playerAddress();
    private static final Pattern ADDRESSED_QUESTION = Pattern.compile("^(?:как|где|куда|что|когда|почему|зачем|сколько|"
            + "какой|какая|какое|какие|ты|вы|привет|здравствуй)(?: |$)");
    private static final Pattern REPORTED_OR_PLAYFUL = Pattern.compile("(?:^| )(?:цитат\\p{L}*|"
            + "понарошку|виртуально|якобы|шучу|скажи|повтори|произнеси|переведи|напиши|прочитай|"
            + "в (?:этой )?(?:компьютерной |настольной )?(?:игре|игру|кино|фильме|книге|сценарии|"
            + "шутку|шахматах|шахматы|майнкрафт\\p{L}*|minecraft)|от смеха|"
            + "на (?:тренировке|ринге|спарринге|съемках|репетиции)|"
            + "сказал[аи]?|говорил[аи]?|говорит|говорят|крикнул[аи]?|добавил[аи]?|написал[аи]?|пригрозил[аи]?)(?: |$)");
    private static final String THREAT_EMPHASIS = "(?:(?:я|сейчас|щас|теперь|тогда|скоро|прямо|за это) )*";
    private static final String HARM_FUTURE = "(?:ударю|побью|изобью|убью|прибью|зарежу|застрелю|пристрелю|"
            + "покалечу|задушу|пырну|грохну|прикончу)";
    private static final String HIT_LOCATION = "(?:по лицу|по морде|в морду|по голове|в глаз)";
    private static final Pattern DIRECT_THREAT = Pattern.compile("(?:^|(?:^| )(?:а то|иначе|или) )"
            + "(?:еще шаг и |если (?:ты )?(?:подойдешь|не отойдешь|тронешь меня) )?" + THREAT_EMPHASIS + "(?:"
            + "(?:тебя|вас) " + THREAT_EMPHASIS + HARM_FUTURE + "|"
            + HARM_FUTURE + " " + THREAT_EMPHASIS + "(?:тебя|вас)|"
            + "(?:тебе|вам) " + THREAT_EMPHASIS + "(?:врежу|вдарю|наваляю)|(?:врежу|вдарю|наваляю) (?:тебе|вам)|"
            + "(?:ты )?(?:сейчас|щас) получишь$|(?:ты )?(?:сейчас )?получишь " + HIT_LOCATION + "|"
            + "дам (?:(?:тебе|вам) )?" + HIT_LOCATION + "|"
            + "(?:буду|собираюсь|хочу) (?:тебя|вас) (?:бить|ударить|побить|убить|зарезать|застрелить)|"
            + "сломаю (?:тебе|вам) (?:руку|ногу|нос|челюсть|пальцы))(?: |$)");
    private static final Pattern SPACE_REQUEST = Pattern.compile("^(?:стой(?:те)? )?(?:"
            + "(?:отойди(?:те)?|не подходи(?:те)?|не приближайся|не приближайтесь|держись подальше|держитесь подальше)"
            + "(?:$| (?:от меня|ко мне|чуть|на шаг|пожалуйста|назад|подальше|я)(?: |$))|"
            + "(?:можешь|можете|не мог бы|не могла бы|не могли бы) (?:отойти|отодвинуться)(?:$| (?:от меня|чуть|на шаг|пожалуйста|назад|подальше)(?: |$))|"
            + "не (?:надо|нужно) (?:ко мне подходить|подходить ко мне)(?: |$)|"
            + "(?:отстань(?:те)?|оставь(?:те)? меня в покое|не трогай(?:те)? меня|не лезь ко мне|"
            + "дай(?:те)? мне (?:чуть |немного |больше |побольше )?(?:места|пространства))(?: |$))");
    private static final Pattern APOLOGY_OR_WITHDRAWAL = Pattern.compile("^(?:(?:я )?(?:извиняюсь|прошу прощения|виноват[а]?|"
            + "отхожу|отойду|ухожу|уйду)|извини(?:те)?|прости(?:те)?|моя вина|мне жаль|"
            + "(?:я )?(?:больше )?не буду (?:(?:к тебе|к вам) )?"
            + "(?:мешать|подходить|приближаться|(?:тебя|вас) трогать|(?:тебе|вам) угрожать))(?: |$)");
    private static final Pattern COMPLETED_JUMP = Pattern.compile("(?:^| )(?:(?<!чтобы )(?<!чтоб )(?<!если )я (?:уже |только что )?|вот |уже |только что )"
            + "(?:под)?прыгнул[аи]?(?: |$)|^(?:под)?прыгнул[аи]?(?: |$)");
    private static final Pattern COMPLETED_ESCORT = Pattern.compile("(?:^| )(?:мы (?:уже )?(?:пришли|дошли|на месте)|вот и дошли|"
            + "я (?:уже )?(?:проводил[аи]?|довел[аи]?) (?:тебя|вас)|я (?:уже )?(?:тебя|вас) (?:проводил[аи]?|довел[аи]?))(?: |$)");
    private static final String DRIVE_VERB = "(?:(?:до|от|под|за|по)вез(?:и(?:те)?|ешь|ете)|вези(?:те)?)";
    private static final String DRIVE_INFINITIVE = "(?:до|от|под|за|по)?везти";
    private static final Pattern DRIVE_REQUEST = Pattern.compile("^(?:а )?(?:(?:ты|вы) )?(?:" + DRIVE_VERB + "|"
            + DRIVE_INFINITIVE + "(?= (?:меня|нас)(?: |$))|"
            + "(?:можешь|сможешь|можете|сможете|можно|давай|давайте|не мог бы|не могла бы|не могли бы)"
            + "(?: (?:ты|вы|меня|нас|пожалуйста)){0,4} " + DRIVE_INFINITIVE + ")"
            + "(?=$| (?:меня|нас|пожалуйста|к|ко|до|в|во|на|от|из)(?: |$))");
    private static final Pattern DESTINATION_FIRST_DRIVE = Pattern.compile("^((?:к|ко|до|в|во|на) .+?)(?: (?:меня|нас))? "
            + DRIVE_VERB + "(?: (?:меня|нас|пожалуйста))*$");
    private static final Pattern STANDALONE_STOP = Pattern.compile("^(?:нет |эй )?(?:стоп|стой(?:те)?)(?: (?:пожалуйста|тут|здесь))?$");
    private static final Pattern DRIVE_CANCELLATION = Pattern.compile("^(?:нет )?(?:остановись|остановитесь|"
            + "(?:отмени|прекрати)(?:те)? поездку|(?:высади|выпусти)(?:те)? (?:меня|нас)|"
            + "(?:можешь|можете) (?:остановиться|высадить меня)|"
            + "не (?:(?:надо|нужно|стоит|хочу|меня|нас|больше|дальше) ){0,4}(?:" + DRIVE_VERB + "|" + DRIVE_INFINITIVE
            + "|(?:до|от|под|за|по)?воз(?:и|ите)|подвозить))(?: |$)");
    private static final Pattern TRAVEL_REFERENCE = Pattern.compile("(?:^| )(?:что (?:значит|означает)|"
            + "как (?:мне )?(?:сказать|попросить|перевести))(?: |$)");
    private static final Pattern OTHER_TRANSPORT = Pattern.compile("(?:^| )(?:лодк\\p{L}*|катер\\p{L}*|корабл\\p{L}*|яхт\\p{L}*|"
            + "мотоцикл\\p{L}*|велосипед\\p{L}*|самокат\\p{L}*|скутер\\p{L}*|сап(?:а|е|у|ом)?|sup|"
            + "автобус\\p{L}*|трамва\\p{L}*|метро|такси|вплавь)(?: |$)");
    private static final Pattern DRIVE_DIRECTIONS = Pattern.compile(" (?:через|мимо|по пути|в обход|а потом)(?: |$)");
    private static final Pattern DESTINATION_FILLER = Pattern.compile("^(?:(?:да|ну|меня|нас|пожалуйста|я имею в виду)(?: |$))+");
    private static final Pattern BAKERY_RECOGNITION = Pattern.compile("(?:^| )(?:(на)хлебник(?:а|ов)?|хлебников)(?= |$)");
    private static final Pattern COMPLETED_DRIVE = Pattern.compile("(?:^| )(?:мы (?:уже )?(?:доехали|приехали|едем|в машине)|"
            + "вот и приехали|ты (?:уже )?(?:в машине|сел в машину|сел пассажиром)|"
            + "я (?:уже )?(?:за рулем|довез[ла]*|отвез[ла]*|подвез[ла]*))(?: |$)");
    private static final Pattern DRIVE_PROMISE = Pattern.compile("(?:^| )(?:(?<!не )(?:довезу|отвезу|подвезу|повезу|поехали)|"
            + "садись (?:в машину|ко мне)|сядь (?:в машину|пассажиром))(?: |$)");
    private static final Pattern PLAYER_DRIVER = Pattern.compile("(?:^| )(?:садись за руль|сяд(?:ь|ешь) за руль|"
            + "ты (?:повезешь|отвезешь|довезешь))(?: |$)");
    private static final Pattern DRIVE_EXCUSE = Pattern.compile("(?:^| )(?:я (?:(?:сейчас|сегодня|пока|только) ){0,2}пешком|"
            + "(?:у меня )?нет (?:водительских )?прав|я без прав|не умею водить|не вожу машину|"
            + "у меня нет (?:своей |личной )?машины)(?: |$)");
    private static final Pattern ESCORT_DIRECTIONS = Pattern.compile("(?:^| )(?:направо|налево|напрямик|"
            + "сверн(?:ем|и|ешь|ете)|через (?:двор\\p{L}*|мост\\p{L}*|арк\\p{L}*|плазу|переход\\p{L}*|парк\\p{L}*)|"
            + "(?:идем|пойдем) (?:прямо(?! сейчас)|вдоль))(?: |$)");
    private static final Pattern SENTENCE_END = Pattern.compile("[.!?…](?=\\s|$)");
    private static final Pattern STORY_PERSON = Pattern.compile("(?:^| )(марк|гриш|серег|артем|влад|ермунганд)"
            + "(?:ос)?(?:а|у|е|ы|и|ом|ем|ой|ей)?(?= |$)");
    private static final Pattern STORY_PROGRESS = Pattern.compile("(?:^| )(?:по (?:сюжету|заданию)|"
            + "цел[ьи] задания|текущ\\p{L}* цел\\p{L}*|(?:твое|мое|следующее|текущее) задание|"
            + "(?:собрать|найти) (?:всех )?друзей)(?= |$)");
    private static final Pattern NEXT_STEP = Pattern.compile("^(?:а )?(?:"
            + "что (?:мне |нам )?(?:дальше|(?:сейчас |дальше )?делать(?: дальше)?)|"
            + "куда (?:мне |нам )?(?:дальше|(?:сейчас |дальше )?идти(?: дальше)?)|"
            + "кого (?:мне |нам )?(?:еще |уже )?(?:найти|нашли))$");

    static final class Plan {
        final Action action;
        final EasterEggCheckpoint egg;
        final String line, hint, remember;
        final Gesture gesture;

        Plan(Action action, EasterEggCheckpoint egg, String line, String hint, String remember) {
            this(action, egg, line, hint, remember, Gesture.NONE);
        }

        Plan(Action action, EasterEggCheckpoint egg, String line, String hint, String remember, Gesture gesture) {
            this.action = action;
            this.egg = egg;
            this.line = line;
            this.hint = hint;
            this.remember = remember;
            this.gesture = gesture;
        }
    }

    static final class Exchange {
        final String player, resident;

        Exchange(String player, String resident) {
            this.player = player;
            this.resident = resident;
        }
    }

    static final class Story {
        final String chapter, objective, destination, interaction;
        final int friends;
        final boolean territories;
        final List<String> facts;
        final float targetX, targetY, targetZ;

        Story(String objective) {
            this("", clean(objective), "", "", 0, false, Collections.emptyList(), Float.NaN, Float.NaN, Float.NaN);
        }

        private Story(String chapter, String objective, String destination, String interaction,
                      int friends, boolean territories, List<String> facts, float targetX, float targetY, float targetZ) {
            this.chapter = chapter;
            this.objective = objective;
            this.destination = destination;
            this.interaction = interaction;
            this.friends = friends;
            this.territories = territories;
            this.facts = facts;
            this.targetX = targetX;
            this.targetY = targetY;
            this.targetZ = targetZ;
        }

        static Story fromBirthday(BirthdayScenario.Stage stage, boolean territories) {
            List<String> facts = new ArrayList<>();
            if (stage.collected >= 1) facts.add("Денис уже приручил Марка.");
            if (stage.hasPocketSeryoga()) {
                facts.add("Денис нашёл Серёгу. Серёга сейчас в нагрудном кармане Дениса.");
            } else if (stage.collected >= 2) {
                facts.add("Денис уже нашёл Серёгу.");
            }
            if (stage.collected >= 3) facts.add("Артём уже проснулся и присоединился к друзьям.");
            if (stage.collected >= 4) facts.add("Денис уже собрал всех четверых друзей, включая Гришу.");
            if (stage == BirthdayScenario.Stage.CANAL_BUCKET || stage == BirthdayScenario.Stage.CANAL_DOUSE
                    || stage == BirthdayScenario.Stage.CANAL_POUR) {
                facts.add("У канала Денис попытался поднять Ёрмунганда. Серёга сказал, что змей весит 35 тонн.");
            }
            boolean marked = stage.hasMarker();
            return new Story(stage.name().toLowerCase(Locale.ROOT), stage.objective, stage.marker,
                    stage.action == null ? "" : stage.action, stage.collected, territories, facts,
                    marked ? stage.x : Float.NaN, marked ? stage.y : Float.NaN, marked ? stage.z : Float.NaN);
        }
    }

    static final class Context {
        final String phrase;
        final Story story;
        final int discovered;
        final boolean hintGiven, hesitated, jumpRequested;
        final Action previous;
        final NpcMemory.Snapshot memory;
        final EasterEggCheckpoint hint;
        final Mood mood;
        final String activity, escortRequest, driveRequest, travelDestination;
        final NpcPlaceTopic mapPlace;
        final int familiarity;
        final boolean jumpPossible, escortReady, driveReady, gatheringReady;
        final String gatheringRequest;
        final NpcOuting outing;
        final boolean outingReady, opening;

        Context(String phrase, Story story, int discovered, boolean hintGiven, boolean hesitated, Action previous,
                NpcMemory.Snapshot memory, EasterEggCheckpoint assignedHint) {
            this(phrase, story, discovered, hintGiven, hesitated, previous, memory, assignedHint, Mood.CALM, "", 0, true);
        }

        Context(String phrase, Story story, int discovered, boolean hintGiven, boolean hesitated, Action previous,
                NpcMemory.Snapshot memory, EasterEggCheckpoint assignedHint,
                Mood mood, String activity, int familiarity, boolean jumpPossible) {
            this(phrase, story, discovered, hintGiven, hesitated, previous, memory, assignedHint,
                    mood, activity, familiarity, jumpPossible, "", false);
        }

        Context(String phrase, Story story, int discovered, boolean hintGiven, boolean hesitated, Action previous,
                NpcMemory.Snapshot memory, EasterEggCheckpoint assignedHint,
                Mood mood, String activity, int familiarity, boolean jumpPossible, String escortRequest, boolean escortReady) {
            this(phrase, story, discovered, hintGiven, hesitated, previous, memory, assignedHint,
                    mood, activity, familiarity, jumpPossible, escortRequest, escortReady, "", false);
        }

        Context(String phrase, Story story, int discovered, boolean hintGiven, boolean hesitated, Action previous,
                NpcMemory.Snapshot memory, EasterEggCheckpoint assignedHint,
                Mood mood, String activity, int familiarity, boolean jumpPossible, String escortRequest, boolean escortReady,
                String driveRequest, boolean driveReady) {
            this(phrase, story, discovered, hintGiven, hesitated, previous, memory, assignedHint,
                    mood, activity, familiarity, jumpPossible, escortRequest, escortReady, driveRequest, driveReady, null);
        }

        Context(String phrase, Story story, int discovered, boolean hintGiven, boolean hesitated, Action previous,
                NpcMemory.Snapshot memory, EasterEggCheckpoint assignedHint,
                Mood mood, String activity, int familiarity, boolean jumpPossible, String escortRequest, boolean escortReady,
                String driveRequest, boolean driveReady, NpcPlaceTopic mapPlace) {
            this(phrase, story, discovered, hintGiven, hesitated, previous, memory, assignedHint, mood,
                    activity, familiarity, jumpPossible, escortRequest, escortReady, driveRequest, driveReady,
                    mapPlace, "", false);
        }

        Context(String phrase, Story story, int discovered, boolean hintGiven, boolean hesitated, Action previous,
                NpcMemory.Snapshot memory, EasterEggCheckpoint assignedHint,
                Mood mood, String activity, int familiarity, boolean jumpPossible, String escortRequest, boolean escortReady,
                String driveRequest, boolean driveReady, NpcPlaceTopic mapPlace, String gatheringRequest, boolean gatheringReady) {
            this(phrase, story, discovered, hintGiven, hesitated, previous, memory, assignedHint, mood, activity,
                    familiarity, jumpPossible, escortRequest, escortReady, driveRequest, driveReady, mapPlace,
                    gatheringRequest, gatheringReady, null, false, false);
        }

        Context(String phrase, Story story, int discovered, boolean hintGiven, boolean hesitated, Action previous,
                NpcMemory.Snapshot memory, EasterEggCheckpoint assignedHint,
                Mood mood, String activity, int familiarity, boolean jumpPossible, String escortRequest, boolean escortReady,
                String driveRequest, boolean driveReady, NpcPlaceTopic mapPlace, String gatheringRequest, boolean gatheringReady,
                NpcOuting outing, boolean outingReady, boolean opening) {
            this(phrase, story, discovered, hintGiven, hesitated, previous, memory, assignedHint, mood, activity,
                    familiarity, jumpPossible, escortRequest, escortReady, driveRequest, driveReady, mapPlace,
                    gatheringRequest, gatheringReady, outing, outingReady, opening, "");
        }

        Context(String phrase, Story story, int discovered, boolean hintGiven, boolean hesitated, Action previous,
                NpcMemory.Snapshot memory, EasterEggCheckpoint assignedHint,
                Mood mood, String activity, int familiarity, boolean jumpPossible, String escortRequest, boolean escortReady,
                String driveRequest, boolean driveReady, NpcPlaceTopic mapPlace, String gatheringRequest, boolean gatheringReady,
                NpcOuting outing, boolean outingReady, boolean opening, String travelDestination) {
            this.phrase = clean(phrase);
            this.story = story;
            this.mapPlace = mapPlace;
            this.discovered = discovered;
            this.hintGiven = hintGiven;
            this.hesitated = hesitated;
            this.previous = previous;
            this.memory = memory;
            this.mood = mood;
            this.activity = clean(activity);
            this.travelDestination = clean(travelDestination);
            this.familiarity = Math.max(0, familiarity);
            this.driveRequest = clean(driveRequest);
            this.driveReady = mood == Mood.CALM && !this.driveRequest.isEmpty() && driveReady;
            this.escortRequest = this.driveRequest.isEmpty() ? clean(escortRequest) : "";
            this.escortReady = mood == Mood.CALM && !this.escortRequest.isEmpty() && escortReady;
            this.gatheringRequest = clean(gatheringRequest);
            this.gatheringReady = mood == Mood.CALM && !this.gatheringRequest.isEmpty() && gatheringReady;
            this.outing = outing;
            this.outingReady = mood == Mood.CALM && outing != null && outingReady;
            this.opening = opening;
            jumpRequested = this.travelDestination.isEmpty() && outing == null && permitsJump(this.phrase, previous);
            boolean travelRequested = outing != null || !this.driveRequest.isEmpty() || !this.escortRequest.isEmpty()
                    || !this.gatheringRequest.isEmpty();
            this.jumpPossible = mood == Mood.CALM && !travelRequested && jumpRequested && jumpPossible;
            hint = this.travelDestination.isEmpty() && mood == Mood.CALM && !travelRequested && !jumpRequested
                    && mapPlace == null && !hintGiven && assignedHint != null
                    && (discovered & assignedHint.egg.bit) == 0 ? assignedHint : null;
        }

        boolean allows(Action action) {
            if (!travelDestination.isEmpty()) return action == Action.TALK || action == Action.CLARIFY;
            if (outing != null) return action == (outingReady && !opening ? Action.JOIN_OUTING : Action.TALK);
            if (escortReady) return action == Action.GUIDE;
            if (driveReady) return action == Action.DRIVE_TO;
            if (gatheringReady) return action == Action.GATHER;
            if (jumpPossible) return action == Action.JUMP;
            if (mapPlace != null && (mapPlace.place != null || mapPlace.destination != null)) return action == Action.TALK;
            return action == Action.TALK || action == Action.CLARIFY && !jumpRequested
                    || action == Action.GOODBYE && !directRequest();
        }

        boolean directRequest() {
            return outing != null && !opening || !driveRequest.isEmpty() || !escortRequest.isEmpty()
                    || !gatheringRequest.isEmpty() || jumpRequested;
        }

        boolean storyQuestion() {
            if (directRequest() || opening) return false;
            String spoken = words(phrase);
            return STORY_PERSON.matcher(spoken).find() || STORY_PROGRESS.matcher(spoken).find()
                    || NEXT_STEP.matcher(ADDRESS.matcher(spoken).replaceFirst("")).matches();
        }

        boolean allows(Gesture gesture) {
            if (!travelDestination.isEmpty()) return gesture == Gesture.NONE;
            if (gesture == Gesture.NONE || gesture == Gesture.SHAKE_HEAD) return true;
            if (mood != Mood.CALM) return false;
            if (gesture == Gesture.POINT) return escortRequest.isEmpty() && driveRequest.isEmpty()
                    && (hint != null || hasPointTarget());
            return gesture == Gesture.NOD || gesture == Gesture.WAVE;
        }

        Plan authorize(Plan plan) {
            if (plan == null || !allows(plan.action)) return null;
            String line = plan.action == Action.GUIDE ? guideConfirmation(plan.line) : plan.line;
            if (line.isEmpty()) return null;
            String spoken = words(line);
            if ((directRequest() || opening) && switchesToStory(spoken)
                    || jumpRequested && COMPLETED_JUMP.matcher(spoken).find()
                    || !escortRequest.isEmpty() && COMPLETED_ESCORT.matcher(spoken).find()) return null;
            if (!driveRequest.isEmpty() && (COMPLETED_DRIVE.matcher(spoken).find() || DRIVE_EXCUSE.matcher(spoken).find()
                    || (plan.action == Action.DRIVE_TO ? OTHER_TRANSPORT.matcher(spoken).find()
                            || PLAYER_DRIVER.matcher(spoken).find()
                            : DRIVE_PROMISE.matcher(spoken).find()))) return null;
            String verifiedHint = clueFor(plan, discovered);
            return new Plan(plan.action, verifiedHint.isEmpty() ? null : plan.egg, line, verifiedHint,
                    mood == Mood.CALM && !directRequest() && plan.action != Action.CLARIFY ? plan.remember : "",
                    gestureFor(plan, discovered));
        }

        Gesture gestureFor(Plan plan, int discoveredNow) {
            Gesture gesture = plan.gesture;
            if (!allows(gesture)) return Gesture.NONE;
            if (plan.action == Action.JUMP) {
                return !hesitated && gesture == Gesture.SHAKE_HEAD ? gesture : Gesture.NONE;
            }
            if (plan.action == Action.GUIDE || plan.action == Action.DRIVE_TO || plan.action == Action.GATHER
                    || plan.action == Action.JOIN_OUTING
                    || plan.action == Action.CLARIFY) return Gesture.NONE;
            if (gesture == Gesture.POINT) {
                boolean pointsAtClue = plan.egg != null || !plan.hint.isEmpty();
                boolean hasTarget = pointsAtClue ? !clueFor(plan, discoveredNow).isEmpty() : hasPointTarget();
                if (plan.action != Action.TALK || !hasTarget) return Gesture.NONE;
            }
            return gesture;
        }

        private boolean hasPointTarget() {
            return mapPlace != null ? mapPlace.destination != null : storyQuestion() && Float.isFinite(story.targetX);
        }

        private boolean switchesToStory(String line) {
            if (STORY_PROGRESS.matcher(line).find()) return true;
            String request = words(phrase + " " + driveRequest + " " + escortRequest + " " + gatheringRequest);
            Matcher person = STORY_PERSON.matcher(line);
            while (person.find()) {
                if (!request.contains(person.group(1))) return true;
            }
            return false;
        }

        String clueFor(Plan plan, int discoveredNow) {
            return plan.action == Action.TALK && hint != null && plan.egg == hint
                    && (discoveredNow & hint.egg.bit) == 0 && hint.hint.equals(plan.hint) ? plan.hint : "";
        }
    }

    static String clean(String line) {
        if (line == null) return "";
        return CONTROL.matcher(line.substring(0, Math.min(line.length(), MAX_PHRASE))).replaceAll(" ").trim();
    }

    /** The lead-in comes from DeepSeek. The controller supplies the actual turns. */
    static String guideConfirmation(String line) {
        Matcher end = SENTENCE_END.matcher(line);
        String confirmation = end.find() ? line.substring(0, end.end()) : line;
        return ESCORT_DIRECTIONS.matcher(words(confirmation)).find() ? line : confirmation;
    }

    static boolean asksForDrive(String phrase) {
        return driveWords(phrase) != null;
    }

    static boolean asksToEndDrive(String phrase) {
        if (isStandaloneStop(phrase)) return true;
        Matcher sentences = SENTENCE.matcher(QUOTED_WORDS.matcher(clean(phrase)).replaceAll(" "));
        while (sentences.find()) {
            String spoken = ADDRESS.matcher(words(sentences.group(1))).replaceFirst("");
            spoken = spoken.replaceFirst("^(?:нет )?(?:стоп|стой) (?=(?:высади|выпусти|остановись|отмени) )", "");
            if (!travelReference(spoken) && DRIVE_CANCELLATION.matcher(spoken).find()) return true;
        }
        return false;
    }

    static boolean isStandaloneStop(String phrase) {
        String spoken = ADDRESS.matcher(words(QUOTED_WORDS.matcher(clean(phrase)).replaceAll(" "))).replaceFirst("");
        return STANDALONE_STOP.matcher(spoken).matches();
    }

    static NpcNavigation.Destination driveDestination(String phrase, BirthdayScenario.Stage stage) {
        String request = driveTarget(phrase);
        return request == null ? null : NpcNavigation.destination("проводи " + request, stage);
    }

    static String driveTarget(String phrase) {
        String request = driveWords(phrase);
        if (request == null || OTHER_TRANSPORT.matcher(request).find()) return null;
        Matcher qualifier = DRIVE_DIRECTIONS.matcher(request);
        return spokenDestination(qualifier.find() ? request.substring(0, qualifier.start()) : request);
    }

    static String spokenDestination(String phrase) {
        String named = DESTINATION_FILLER.matcher(words(phrase)).replaceFirst("").replaceFirst("(?:^| )пожалуйста$", "");
        Matcher bakery = BAKERY_RECOGNITION.matcher(named);
        if (!bakery.find()) return named;
        String replacement = bakery.group(1) == null ? "хлебник" : "на хлебник";
        return named.substring(0, bakery.start()).concat(bakery.start() == 0 ? "" : " ")
                .concat(replacement).concat(named.substring(bakery.end()));
    }

    private static String driveWords(String phrase) {
        String raw = clean(phrase);
        String spoken = ADDRESS.matcher(words(QUOTED_WORDS.matcher(raw).replaceAll(" место "))).replaceFirst("");
        String target = driveTargetWords(spoken);
        if (target == null || travelReference(spoken) || asksToEndDrive(raw)) return null;
        // A direct command can use a quoted name, but the command itself must be spoken directly.
        String namedTarget = driveTargetWords(ADDRESS.matcher(words(raw)).replaceFirst(""));
        return namedTarget == null ? target : namedTarget;
    }

    private static String driveTargetWords(String command) {
        Matcher verb = DRIVE_REQUEST.matcher(command);
        if (verb.find()) return command.substring(verb.end()).trim();
        Matcher reversed = DESTINATION_FIRST_DRIVE.matcher(command);
        return reversed.matches() ? reversed.group(1) : null;
    }

    private static boolean travelReference(String spoken) {
        return REPORTED_OR_PLAYFUL.matcher(spoken).find() || TRAVEL_REFERENCE.matcher(spoken).find();
    }

    private static String words(String input) {
        return PUNCTUATION.matcher(input.toLowerCase(Locale.ROOT).replace('ё', 'е')).replaceAll(" ").trim();
    }

    static final class NamedAddress {
        final NpcDialogue.Actor resident;
        final String message;

        NamedAddress(NpcDialogue.Actor resident, String message) {
            this.resident = resident;
            this.message = message;
        }
    }

    static NamedAddress namedListener(String phrase) {
        Matcher address = ADDRESS.matcher(words(phrase));
        if (!address.find() || address.group(1) == null) return null;
        String name = address.group(1);
        int start = phrase.toLowerCase(Locale.ROOT).indexOf(name);
        if (start < 0) return null;
        String tail = phrase.substring(start + name.length()).trim();
        boolean comma = tail.startsWith(",");
        String message = comma ? tail.substring(1).trim() : tail;
        if (!comma && !ADDRESSED_QUESTION.matcher(words(message)).find() && !asksForDrive(message)
                && !NpcNavigation.asksForGuide(message) && !permitsJump(message, Action.TALK)) return null;
        for (NpcDialogue.Actor actor : NpcDialogue.Actor.values()) {
            if (words(actor.displayName()).equals(name)) return new NamedAddress(actor, message);
        }
        return null;
    }

    private static Pattern playerAddress() {
        String aside = "(?:(?:эй|слушай|послушай|ну|это|пожалуйста|ладно|хорошо) )*";
        StringBuilder names = new StringBuilder();
        for (NpcDialogue.Actor actor : NpcDialogue.Actor.values()) {
            if (names.length() > 0) names.append('|');
            names.append(words(actor.displayName()));
        }
        return Pattern.compile("^" + aside + "(?:(" + names + ") )?" + aside);
    }

    static PlayerTone playerTone(String phrase) {
        String unquoted = QUOTED_WORDS.matcher(clean(phrase)).replaceAll(" ");
        Matcher sentences = SENTENCE.matcher(unquoted);
        PlayerTone tone = PlayerTone.NORMAL;
        while (sentences.find()) {
            String spoken = ADDRESS.matcher(words(sentences.group(1))).replaceFirst("");
            if (REPORTED_OR_PLAYFUL.matcher(spoken).find()) continue;
            boolean question = sentences.group(2).contains("?");
            if (!question && DIRECT_THREAT.matcher(spoken).find()) return PlayerTone.THREAT;
            if (SPACE_REQUEST.matcher(spoken).find()) tone = PlayerTone.SPACE;
            if (tone == PlayerTone.NORMAL && !question && APOLOGY_OR_WITHDRAWAL.matcher(spoken).find()) {
                tone = PlayerTone.APOLOGY;
            }
        }
        return tone;
    }

    private static boolean acceptsJump(String words, Action previous) {
        return previous == Action.JUMP && (words.equals("давай") || words.equals("да")
                || words.equals("пожалуйста") || words.equals("ну давай") || words.equals("ну пожалуйста")
                || words.equals("давай пожалуйста") || words.equals("ну давай пожалуйста"));
    }

    static boolean permitsJump(String input, Action previous) {
        String words = words(QUOTED_WORDS.matcher(clean(input)).replaceAll(" "));
        return !REPORTED_OR_PLAYFUL.matcher(words).find() && !NO_JUMP.matcher(words).find()
                && (JUMP.matcher(words).find() || JUMP_PARAPHRASE.matcher(words).find() || acceptsJump(words, previous));
    }

    static boolean startsPlotTalk(String line) {
        String spoken = words(line);
        return STORY_PERSON.matcher(spoken).find() || STORY_PROGRESS.matcher(spoken).find();
    }

    static EasterEggCheckpoint pickHint(EasterEggCheckpoint assigned, int discovered, Random random) {
        if (assigned != null && (discovered & assigned.egg.bit) == 0) return assigned;
        EasterEggCheckpoint result = null;
        int eligible = 0;
        for (EasterEggCheckpoint egg : EGGS) {
            if ((discovered & egg.egg.bit) != 0) continue;
            if (random.nextInt(++eligible) == 0) result = egg;
        }
        return result;
    }
}
