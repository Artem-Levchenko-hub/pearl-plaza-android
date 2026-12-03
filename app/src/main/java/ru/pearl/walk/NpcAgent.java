package ru.pearl.walk;

import java.util.List;
import java.util.Locale;
import java.util.regex.Pattern;

/** Game facts and the permitted effects of a DeepSeek conversation turn. */
final class NpcAgent {
    enum Action { TALK, HINT, JUMP, GOODBYE }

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
        final String line;

        Plan(Action action, EasterEggCheckpoint egg, String line) {
            this.action = action;
            this.egg = egg;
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
        final boolean hintGiven, hesitated, jumpRequested;
        final Action previous;
        final List<Exchange> recent;
        final EasterEggCheckpoint hint;

        Context(String phrase, String objective, int discovered, boolean hintGiven, boolean hesitated, Action previous,
                List<Exchange> recent, float x, float y, float z) {
            this.phrase = phrase;
            this.objective = objective;
            this.discovered = discovered;
            this.hintGiven = hintGiven;
            this.hesitated = hesitated;
            this.previous = previous;
            this.recent = recent;
            jumpRequested = permitsJump(phrase, previous);
            EasterEggCheckpoint named = namedEgg(words(phrase));
            hint = hintGiven ? null : named != null ? named : closestUndiscovered(discovered, x, y, z);
        }

        boolean allows(Action action) {
            if (action == Action.HINT) return hint != null;
            if (action == Action.JUMP) return jumpRequested;
            return true;
        }

        boolean accepts(Plan plan) {
            if (plan == null || !allows(plan.action)) return false;
            if (plan.action == Action.HINT) return plan.egg == hint;
            return !spoilsClue(words(plan.line));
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
                || (namedEgg(normalized) != null && CLUE_LOCATION.matcher(normalized).find());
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
