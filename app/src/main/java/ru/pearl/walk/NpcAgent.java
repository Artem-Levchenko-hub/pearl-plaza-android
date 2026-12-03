package ru.pearl.walk;

import java.util.Collections;
import java.util.List;
import java.util.Locale;
import java.util.regex.Pattern;

/** Local interpretation and the game-owned effects and facts available to a conversation. */
final class NpcAgent {
    enum Action { TALK, GREET, INTRODUCE, DIRECTIONS, OBJECTIVE, HELP, WARN, HINT, JUMP, GOODBYE }
    enum Tone { PLAIN, WARM }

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
        final Tone tone;
        final String line;

        Plan(Action action, EasterEggCheckpoint egg, Tone tone) {
            this(action, egg, tone, "");
        }

        Plan(Action action, EasterEggCheckpoint egg, Tone tone, String line) {
            this.action = action;
            this.egg = egg;
            this.tone = tone;
            this.line = line;
        }
    }

    static final class Exchange {
        final String player, resident;

        Exchange(String player, String resident) {
            this.player = player;
            this.resident = resident;
        }
    }

    static final class Context {
        final String phrase, objective;
        final int discovered;
        final boolean hintGiven, hesitated;
        final Action previous;
        final List<Exchange> recent;

        Context(String phrase, String objective, int discovered, boolean hintGiven, boolean hesitated, Action previous) {
            this(phrase, objective, discovered, hintGiven, hesitated, previous, Collections.emptyList());
        }

        Context(String phrase, String objective, int discovered, boolean hintGiven, boolean hesitated, Action previous,
                List<Exchange> recent) {
            this.phrase = phrase;
            this.objective = objective;
            this.discovered = discovered;
            this.hintGiven = hintGiven;
            this.hesitated = hesitated;
            this.previous = previous;
            this.recent = recent;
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
                || words.equals("пожалуйста") || words.equals("ну давай") || words.equals("ну пожалуйста"));
    }

    static boolean permitsJump(String input, Action previous) {
        String words = words(input);
        return !NO_JUMP.matcher(words).find()
                && (JUMP.matcher(words).find() || JUMP_PARAPHRASE.matcher(words).find() || acceptsJump(words, previous));
    }

    static Plan local(Context context) {
        String words = words(context.phrase);
        EasterEggCheckpoint named = namedEgg(words);
        if (words.equals("пока") || words.startsWith("до свидания") || words.contains("закончим разговор"))
            return plain(Action.GOODBYE);
        if (named != null && (words.contains("где") || words.contains("найти") || words.contains("расскажи")
                || words.contains("подскажи") || words.contains("пасхал"))) return new Plan(Action.HINT, named, Tone.PLAIN);
        if (permitsJump(context.phrase, context.previous)
                && (JUMP.matcher(words).find() || acceptsJump(words, context.previous))) return plain(Action.JUMP);
        if (words.contains("пасхал") || words.contains("секрет") || words.contains("подсказк") || words.contains("намек")
                || words.contains("что интересн") || words.contains("что необычн")
                || words.contains("куда сходить") || words.contains("что посмотреть"))
            return new Plan(Action.HINT, named, Tone.PLAIN);
        if (words.contains("как тебя зовут") || words.contains("кто ты")) return plain(Action.INTRODUCE);
        if (words.contains("что делать") || words.contains("куда дальше") || words.contains("какая цель"))
            return plain(Action.OBJECTIVE);
        if (words.contains("где плаза") || words.contains("куда я попал") || words.contains("что за район"))
            return plain(Action.DIRECTIONS);
        if (words.contains("курьер") || words.contains("опасн") || words.contains("осторож")) return plain(Action.WARN);
        if (words.contains("помо") || words.contains("укры") || words.contains("выход")) return plain(Action.HELP);
        if (words.contains("привет") || words.contains("здравств") || words.contains("добрый")) return plain(Action.GREET);
        return plain(Action.TALK);
    }

    private static Plan plain(Action action) { return new Plan(action, null, Tone.PLAIN); }

    static boolean needsInterpretation(Plan local) {
        return local.action != Action.JUMP && local.action != Action.GOODBYE;
    }

    static String reply(Plan plan, NpcDialogue.Actor character, String objective) {
        String normalized = words(plan.line);
        if (!normalized.isEmpty() && plan.action != Action.OBJECTIVE && plan.action != Action.DIRECTIONS
                && !spoilsClue(normalized)) return plan.line;
        return reply(plan.action, plan.tone, character, objective);
    }

    private static boolean spoilsClue(String normalized) {
        return CLUE_ACTION.matcher(normalized).find()
                || (namedEgg(normalized) != null && CLUE_LOCATION.matcher(normalized).find());
    }

    static String reply(Action action, Tone tone, NpcDialogue.Actor character, String objective) {
        boolean warm = tone == Tone.WARM;
        switch (action) {
            case GREET: return warm ? "Привет, Денис. Как дела?" : character.greeting;
            case INTRODUCE: return "Я " + character.displayName() + ". " + character.routine;
            case DIRECTIONS: return "Мы в Балтийской Жемчужине. Торговый центр стоит у Матисова канала.";
            case OBJECTIVE: return objective.isEmpty() ? "Загляни в задания Дениса." : objective;
            case HELP: return warm ? "Я рядом. Скажи, чем помочь." : "Слушаю. Чем помочь?";
            case WARN: return "Спасибо, что предупредил. Буду начеку.";
            case GOODBYE: return warm ? "Увидимся, Денис." : "До встречи.";
            default: return warm ? "Расскажи подробнее. Я слушаю." : "Я тебя слышу. О чём хочешь поговорить?";
        }
    }

    private static EasterEggCheckpoint namedEgg(String words) {
        EasterEggCheckpoint result = null;
        int longest = 0;
        for (EasterEggCheckpoint egg : EGGS) {
            for (String alias : egg.aliases) {
                if (alias.length() > longest && words.contains(alias)) {
                    result = egg;
                    longest = alias.length();
                }
            }
        }
        return result;
    }

    static EasterEggCheckpoint closestUndiscovered(int discovered, float x, float y, float z) {
        EasterEggCheckpoint result = null;
        float closest = Float.POSITIVE_INFINITY;
        for (EasterEggCheckpoint egg : EGGS) {
            if ((discovered & egg.egg.bit) != 0) continue;
            float dx = x - egg.x, dy = 3f * (y - egg.y), dz = z - egg.z;
            float distance = dx * dx + dy * dy + dz * dz;
            if (distance < closest) {
                result = egg;
                closest = distance;
            }
        }
        return result;
    }
}
