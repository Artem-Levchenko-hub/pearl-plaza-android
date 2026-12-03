package ru.pearl.walk;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Locale;
import java.util.Random;
import java.util.regex.Pattern;

/** Game facts and the permitted effects of a DeepSeek conversation turn. */
final class NpcAgent {
    enum Action { TALK, JUMP, GOODBYE }

    private static final int MAX_PHRASE = 240;
    private static final EasterEggCheckpoint[] EGGS = EasterEggCheckpoint.values();
    // These patterns run on normalized words separated by a single space on both Android and the JVM.
    private static final Pattern JUMP = Pattern.compile("(?:^| )(?:прыгни|прыгните|прыгай|подпрыгни|подпрыгните|"
            + "подскочи|прыгнешь|подпрыгнешь|сделай прыжок|(?:можешь|сможешь|давай|мог бы|могла бы) (?:под)?прыгнуть)(?: |$)");
    private static final Pattern NO_JUMP = Pattern.compile("(?:^| )(?:не (?:надо |нужно )?(?:под)?прыг(?:ай|ать|ни|нуть)|"
            + "без прыжков|как (?:мне|нам) (?:под)?прыгнуть)(?: |$)");
    private static final Pattern JUMP_PARAPHRASE = Pattern.compile("(?:^| )(?:оторвись от земли|покажи (?:свой )?прыжок|"
            + "(?:попробуй|сумеешь|сможешь|можешь) (?:оторваться от земли|подскочить))(?: |$)");
    private static final Pattern CONTROL = Pattern.compile("[\\p{Cc}\\p{Cf}]");
    private static final Pattern PUNCTUATION = Pattern.compile("[^\\p{L}\\p{N}]+");
    private static final Pattern CLUE_LOCATION = Pattern.compile("плаз|матисов|коновалов|школ\\p{L}* 547|decathlon|декатлон|фудкорт|"
            + "трет(?:ий|ьем) этаж|задн\\p{L}* вход|окно отдела полиции");
    private static final Pattern CLUE_ACTION = Pattern.compile("встань в круг|войти в круг|выбей стекло|"
            + "прыг\\p{L}* в стог|дослушай запись");

    static final class Plan {
        final Action action;
        final EasterEggCheckpoint egg;
        final String line, hint, remember;

        Plan(Action action, EasterEggCheckpoint egg, String line, String hint, String remember) {
            this.action = action;
            this.egg = egg;
            this.line = line;
            this.hint = hint;
            this.remember = remember;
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

        Story(String objective) {
            this("", clean(objective), "", "", 0, false, Collections.emptyList());
        }

        private Story(String chapter, String objective, String destination, String interaction,
                      int friends, boolean territories, List<String> facts) {
            this.chapter = chapter;
            this.objective = objective;
            this.destination = destination;
            this.interaction = interaction;
            this.friends = friends;
            this.territories = territories;
            this.facts = facts;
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
            return new Story(stage.name().toLowerCase(Locale.ROOT), stage.objective, stage.marker,
                    stage.action == null ? "" : stage.action, stage.collected, territories, facts);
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

        Context(String phrase, Story story, int discovered, boolean hintGiven, boolean hesitated, Action previous,
                NpcMemory.Snapshot memory, EasterEggCheckpoint assignedHint) {
            this.phrase = phrase;
            this.story = story;
            this.discovered = discovered;
            this.hintGiven = hintGiven;
            this.hesitated = hesitated;
            this.previous = previous;
            this.memory = memory;
            jumpRequested = permitsJump(phrase, previous);
            hint = hintGiven ? null : assignedHint;
        }

        boolean allows(Action action) {
            return action != Action.JUMP || jumpRequested;
        }

        boolean accepts(Plan plan) {
            return plan != null && allows(plan.action) && !spoilsClue(words(plan.line));
        }

        String clueFor(Plan plan, int discoveredNow) {
            return plan.action == Action.TALK && hint != null && plan.egg == hint
                    && (discoveredNow & hint.egg.bit) == 0 ? plan.hint : "";
        }
    }

    static String clean(String line) {
        if (line == null) return "";
        return CONTROL.matcher(line.substring(0, Math.min(line.length(), MAX_PHRASE))).replaceAll(" ").trim();
    }

    private static String words(String input) {
        return PUNCTUATION.matcher(input.toLowerCase(Locale.ROOT).replace('ё', 'е')).replaceAll(" ").trim();
    }

    private static boolean acceptsJump(String words, Action previous) {
        return previous == Action.JUMP && (words.equals("давай") || words.equals("да")
                || words.equals("пожалуйста") || words.equals("ну давай") || words.equals("ну пожалуйста")
                || words.equals("давай пожалуйста") || words.equals("ну давай пожалуйста"));
    }

    static boolean permitsJump(String input, Action previous) {
        String words = words(input);
        return !NO_JUMP.matcher(words).find()
                && (JUMP.matcher(words).find() || JUMP_PARAPHRASE.matcher(words).find() || acceptsJump(words, previous));
    }

    private static boolean spoilsClue(String normalized) {
        return CLUE_ACTION.matcher(normalized).find()
                || (CLUE_LOCATION.matcher(normalized).find() && mentionsKnownClue(normalized));
    }

    private static boolean mentionsKnownClue(String words) {
        for (EasterEggCheckpoint egg : EGGS) {
            for (String alias : egg.aliases) {
                if (words.contains(alias)) return true;
            }
        }
        return false;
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
