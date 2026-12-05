package ru.pearl.walk;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.regex.Pattern;

/** Russian IPA rules adapted from the Apache-2.0 tiny-voca-ru frontend. */
final class NpcRussianPhonemes {
    private static final String VOWELS = "аеёиоуыэюя";
    private static final String[] VOWEL_PHONES = {"a", "e", "o", "i", "o", "u", "ɨ", "e", "u", "a"};
    private static final String CONSONANTS = "бвгджзйклмнпрстфхцчшщ";
    private static final String[] CONSONANT_PHONES = {
            "b", "v", "ɡ", "d", "ʐ", "z", "j", "k", "l", "m", "n", "p", "r", "s", "t", "f", "x", "ts", "tɕ", "ʂ", "ɕ"
    };
    private static final Set<String> SOFTENABLE = words("p b t d k ɡ f v s z x m n l r");
    private static final Set<String> VOICELESS = words("p pʲ t tʲ k kʲ f fʲ s sʲ ʂ ɕ x xʲ ts tɕ");
    private static final Map<String, String> VOICED = pairs("p b pʲ bʲ t d tʲ dʲ k ɡ kʲ ɡʲ f v fʲ vʲ s z sʲ zʲ ʂ ʐ");
    private static final Map<String, String> DEVOICED = pairs("b p bʲ pʲ d t dʲ tʲ ɡ k ɡʲ kʲ v f vʲ fʲ z s zʲ sʲ ʐ ʂ");
    private static final Set<String> KEEP_G = words("ого много немного строго нестрого убого дорого недорого полого отлого разлого");
    private static final Set<String> NONREDUCING = words("но то что чтоб радио какао трио кредо боа");
    private static final Set<String> PROCLITICS = words("без безо в во для до за из изо к ко на над надо о об обо от ото по под подо пред предо при про с со у через сквозь между перед передо не ни");
    private static final Set<String> ENCLITICS = words("бы б же ж ли ль");
    private static final Map<String, String> EXCEPTIONS = pairs("что што чтоб штоб чтобы штобы ничто ништо нечто нешто "
            + "конечно конешно нарочно нарошно бог бох кафе кафэ шоссе шоссэ пюре пюрэ купе купэ тире тирэ "
            + "турне турнэ пенсне пенснэ кабаре кабарэ реле рэлэ резюме резюмэ ателье атэлье фрикасе фрикасэ безе безэ");
    private static final Map<String, String> NOUN_STEMS = pairs("тест тэст интернет интэрнэт модел модэл отел отэл "
            + "компьютер компьютэр менеджер мэнэджэр менеджмент мэнэджмэнт бизнес бизнэс тенденци тэндэнци теннис тэннис "
            + "темп тэмп стенд стэнд свитер свитэр детектив дэтэктив антенн антэнн лидер лидэр рейтинг рэйтинг бренд брэнд "
            + "тренд трэнд сленг слэнг гаджет гаджэт хакер хакэр тостер тостэр постер постэр кластер кластэр бартер бартэр "
            + "блогер блогэр кетчуп кэтчуп кемпинг кэмпинг фейк фэйк модем модэм тембр тэмбр партер партэр диспансер диспансэр "
            + "бутерброд бутэрброд интервал интэрвал интерфейс интэрфэйс тезис тэзис пастел пастэл модерн модэрн демпинг дэмпинг "
            + "бестселлер бэстсэллэр тент тэнт тестировани тэстировани тестировщик тэстировщик сегодн севодн яичниц яишниц скворечник скворешник");
    private static final Map<String, String> ADJECTIVE_STEMS = pairs("скучн скушн прачечн прачешн сегодняшн севодняшн "
            + "тестов тэстов компьютерн компьютэрн модельн модэльн теннисн тэннисн");
    private static final Set<String> NOUN_ENDINGS = words(" а у ом е ы и ов ам ами ах ь ей ю ью я ем ям ями ях");
    private static final Set<String> ADJECTIVE_ENDINGS = words("о а ы ый ий ой ая яя ое ее ые ие ого его ому ему ом ем ую юю их ых им ым ими ей");
    private static final Pattern[] CLUSTERS = {
            Pattern.compile("ть?ся$"), Pattern.compile("вств"), Pattern.compile("стск"), Pattern.compile("н[тд](?=ск|ц)"),
            Pattern.compile("нтг"), Pattern.compile("ндш"), Pattern.compile("стн"), Pattern.compile("здн"),
            Pattern.compile("стл"), Pattern.compile("лнц"), Pattern.compile("рдц"), Pattern.compile("[тд]ств"),
            Pattern.compile("[тд]ск(?=(ий|ая|ое|ие|ого|ому|ом|ой|ую|их|им|ими|а|у|е)?$)")
    };
    private static final String[] CLUSTER_REPLACEMENTS = {"ца", "ств", "ск", "н", "нг", "нш", "сн", "зн", "сл", "нц", "рц", "цтв", "цк"};
    private static final Pattern STRAY_STRESS = Pattern.compile("\\+(?![аеёиоуыэюя])");
    private static final Pattern LOAN = Pattern.compile("[бвгджзклмнпрстфхц]\\+?э");

    private enum Context { INITIAL, HARD, SOFT, HUSH }

    private static final class Unit {
        final String marked, plain;
        final boolean hyphen, stressed;

        Unit(String marked, boolean hyphen) {
            this.marked = marked;
            this.hyphen = hyphen;
            plain = marked.replace("+", "");
            stressed = marked.indexOf('+') >= 0 || marked.indexOf('ё') >= 0;
        }
    }

    static final class Segment {
        String phone;
        char letter;
        Context context = Context.INITIAL;
        int word;
        boolean stressed, full, lastVowel, initial, last, loan;

        Segment(String phone, char letter) {
            this.phone = phone;
            this.letter = letter;
        }
    }

    static List<List<Segment>> phrase(List<String> markedWords) {
        List<List<Unit>> groups = new ArrayList<>();
        List<Unit> pending = new ArrayList<>();
        for (String written : markedWords) {
            String[] parts = written.split("-");
            for (int i = 0; i < parts.length; i++) {
                Unit unit = new Unit(STRAY_STRESS.matcher(parts[i]).replaceAll(""), i > 0);
                if (unit.plain.isEmpty()) continue;
                if (unit.stressed) {
                    pending.add(unit);
                    groups.add(pending);
                    pending = new ArrayList<>();
                } else if (!groups.isEmpty() && pending.isEmpty()) {
                    List<Unit> group = groups.get(groups.size() - 1);
                    Unit previous = group.get(group.size() - 1);
                    if (unit.hyphen || ENCLITICS.contains(unit.plain) || previous.stressed && PROCLITICS.contains(previous.plain))
                        group.add(unit);
                    else pending.add(unit);
                } else pending.add(unit);
            }
        }
        if (!pending.isEmpty()) {
            if (groups.isEmpty()) groups.add(pending);
            else groups.get(groups.size() - 1).addAll(pending);
        }
        List<List<Segment>> result = new ArrayList<>();
        for (List<Unit> group : groups) {
            List<Segment> segments = spellGroup(group);
            velar(segments);
            assimilateVoice(segments);
            soften(segments);
            segments = merge(segments);
            reduce(segments);
            if (!segments.isEmpty()) result.add(segments);
        }
        return result;
    }

    private static List<Segment> spellGroup(List<Unit> group) {
        List<Segment> result = new ArrayList<>();
        for (int number = 0; number < group.size(); number++) {
            Unit unit = group.get(number);
            String marked = respell(unit);
            List<Segment> letters = spell(marked);
            boolean keepVowel = !unit.hyphen && NONREDUCING.contains(unit.plain);
            boolean loan = LOAN.matcher(marked).find();
            for (Segment segment : letters) {
                segment.word = number;
                segment.loan = loan;
                segment.full |= keepVowel && segment.phone.equals("o");
            }
            if (!letters.isEmpty() && !result.isEmpty()) {
                Segment first = letters.get(0), previous = result.get(result.size() - 1);
                if (isVowel(first.phone) && !isVowel(previous.phone) && !isSoft(previous.phone)) {
                    first.context = Context.HARD;
                    if (first.phone.equals("i")) first.phone = "ɨ";
                }
            }
            result.addAll(letters);
        }
        return result;
    }

    private static String respell(Unit unit) {
        String spelled = EXCEPTIONS.get(unit.plain);
        if (spelled == null) {
            spelled = unit.plain;
            for (int cut = unit.plain.length(); cut > 0; cut--) {
                String stem = unit.plain.substring(0, cut);
                String ending = unit.plain.substring(cut);
                String replacement = NOUN_ENDINGS.contains(ending) ? NOUN_STEMS.get(stem) : null;
                if (replacement == null && (ending.isEmpty() || ADJECTIVE_ENDINGS.contains(ending)))
                    replacement = ADJECTIVE_STEMS.get(stem);
                if (replacement != null) {
                    spelled = replacement + ending;
                    break;
                }
            }
        }
        for (int i = 0; i < CLUSTERS.length; i++)
            spelled = CLUSTERS[i].matcher(spelled).replaceAll(CLUSTER_REPLACEMENTS[i]);
        if ((spelled.endsWith("ого") || spelled.endsWith("его")) && !KEEP_G.contains(unit.plain))
            spelled = spelled.substring(0, spelled.length() - 2) + "во";
        if (spelled.equals(unit.plain)) return unit.marked;

        boolean[] stressedVowels = new boolean[unit.marked.length()];
        int vowel = 0;
        for (int i = 0; i < unit.marked.length(); i++) {
            if (isVowelLetter(unit.marked.charAt(i))) stressedVowels[vowel++] = i > 0 && unit.marked.charAt(i - 1) == '+';
        }
        StringBuilder restressed = new StringBuilder(spelled.length() + 1);
        vowel = 0;
        for (int i = 0; i < spelled.length(); i++) {
            char letter = spelled.charAt(i);
            if (isVowelLetter(letter) && stressedVowels[vowel++]) restressed.append('+');
            restressed.append(letter);
        }
        return restressed.toString();
    }

    private static List<Segment> spell(String marked) {
        String letters = marked.replace("+", "");
        boolean[] stress = new boolean[letters.length()];
        boolean explicit = marked.indexOf('+') >= 0;
        int position = 0;
        boolean mark = false;
        for (int i = 0; i < marked.length(); i++) {
            char c = marked.charAt(i);
            if (c == '+') mark = true;
            else {
                stress[position++] = mark || !explicit && c == 'ё';
                mark = false;
            }
        }
        List<Segment> result = new ArrayList<>();
        Segment lastVowel = null;
        for (int i = 0; i < letters.length(); i++) {
            char c = letters.charAt(i), before = i == 0 ? 0 : letters.charAt(i - 1);
            char after = i + 1 == letters.length() ? 0 : letters.charAt(i + 1);
            int consonant = CONSONANTS.indexOf(c), vowel = VOWELS.indexOf(c);
            if (consonant >= 0) {
                String phone = CONSONANT_PHONES[consonant];
                if (SOFTENABLE.contains(phone) && "еёиюяь".indexOf(after) >= 0) phone += "ʲ";
                result.add(new Segment(phone, c));
            } else if (vowel >= 0) {
                Segment segment = new Segment(VOWEL_PHONES[vowel], c);
                if (CONSONANTS.indexOf(before) >= 0) {
                    if ("жшц".indexOf(before) >= 0) {
                        segment.context = c == 'э' ? Context.HARD : Context.HUSH;
                        if (c == 'и') segment.phone = "ɨ";
                    } else segment.context = isSoft(result.get(result.size() - 1).phone) ? Context.SOFT : Context.HARD;
                } else if ("яюеё".indexOf(c) >= 0 || (before == 'ь' || before == 'ъ') && (c == 'и' || c == 'о')) {
                    result.add(new Segment("j", (char) 0));
                    segment.context = Context.SOFT;
                }
                segment.stressed = stress[i];
                segment.full = c == 'ё' && !stress[i];
                result.add(segment);
                lastVowel = segment;
            }
        }
        if (lastVowel != null) lastVowel.lastVowel = true;
        if (!result.isEmpty()) {
            result.get(0).initial = true;
            result.get(result.size() - 1).last = true;
        }
        return result;
    }

    private static void velar(List<Segment> segments) {
        for (int i = 0; i + 1 < segments.size(); i++) {
            Segment c = segments.get(i), next = segments.get(i + 1);
            if (c.word == next.word && (c.phone.equals("ɡ") || c.phone.equals("ɡʲ"))
                    && (next.phone.equals("k") || next.phone.equals("kʲ") || next.phone.equals("tɕ")))
                c.phone = c.phone.equals("ɡ") ? "x" : "xʲ";
        }
    }

    private static void assimilateVoice(List<Segment> segments) {
        int voice = -1;  // A word-final obstruent is unvoiced.
        for (int i = segments.size() - 1; i >= 0; i--) {
            Segment c = segments.get(i);
            if (!VOICELESS.contains(c.phone) && !DEVOICED.containsKey(c.phone)) {
                voice = 0;
                continue;
            }
            if (voice != 0) {
                String partner = (voice < 0 ? DEVOICED : VOICED).get(c.phone);
                if (partner != null) c.phone = partner;
            }
            if (c.letter != 'в') voice = VOICELESS.contains(c.phone) ? -1 : 1;
        }
    }

    private static void soften(List<Segment> segments) {
        for (int i = segments.size() - 2; i >= 0; i--) {
            Segment c = segments.get(i), next = segments.get(i + 1);
            if (!SOFTENABLE.contains(c.phone)) continue;
            boolean cluster = c.word == next.word && (c.phone.equals("n") && (next.phone.equals("tɕ") || next.phone.equals("ɕ"))
                    || (c.phone.equals("s") || c.phone.equals("z")) && !c.initial && !c.loan
                    && (next.phone.equals("tʲ") || next.phone.equals("dʲ") || next.phone.equals("nʲ")));
            if (cluster || next.phone.equals(c.phone + "ʲ")) c.phone += "ʲ";
        }
    }

    private static List<Segment> merge(List<Segment> segments) {
        List<Segment> result = new ArrayList<>(segments.size());
        for (Segment current : segments) {
            Segment previous = result.isEmpty() ? null : result.get(result.size() - 1);
            if (previous != null && !isVowel(previous.phone) && !isVowel(current.phone)) {
                String left = previous.phone, right = current.phone;
                boolean sibilant = left.equals("s") || left.equals("sʲ") || left.equals("ʂ");
                boolean assimilates = sibilant && (right.equals("tɕ") || right.equals("ɕ"))
                        || (left.equals("s") || left.equals("sʲ")) && right.equals("ʂ")
                        || (left.equals("z") || left.equals("zʲ")) && right.equals("ʐ");
                boolean affricate = (left.equals("t") || left.equals("tʲ") || left.equals("d") || left.equals("dʲ"))
                        && (right.equals("ts") || right.equals("tɕ"));
                if (previous.word == current.word && left.equals(right)) continue;
                if (assimilates || previous.word == current.word && affricate) {
                    previous.phone = sibilant && right.equals("tɕ") ? "ɕ" : right;
                    if (previous.word == current.word) continue;
                }
            }
            result.add(current);
        }
        return result;
    }

    private static void reduce(List<Segment> segments) {
        int firstStress = -1, precedingVowel = -1;
        for (int i = 0; i < segments.size(); i++) {
            Segment segment = segments.get(i);
            if (!isVowel(segment.phone)) continue;
            if (segment.stressed) {
                firstStress = i;
                break;
            }
            precedingVowel = i;
        }
        if (firstStress < 0) return;
        for (int i = 0; i < segments.size(); i++) {
            Segment current = segments.get(i);
            if (!isVowel(current.phone) || current.stressed || current.full) continue;
            Segment next = i + 1 < segments.size() ? segments.get(i + 1) : null;
            Segment end = i + 2 < segments.size() ? segments.get(i + 2) : null;
            boolean finalJe = next != null && next.phone.equals("j") && end != null && end.last
                    && end.letter == 'е' && end.word == current.word;
            current.phone = reduced(current, i > firstStress, i == precedingVowel, next != null && isSoft(next.phone), finalJe);
        }
    }

    private static String reduced(Segment c, boolean after, boolean immediatelyBefore, boolean beforeSoft, boolean finalJe) {
        String vowel = c.phone;
        if (vowel.equals("u") || vowel.equals("i") || vowel.equals("ɨ")) return vowel;
        if (vowel.equals("e") && after && (c.last && c.context == Context.HUSH
                || finalJe && (c.context == Context.SOFT || c.context == Context.HUSH))) return "ə";
        if (c.context == Context.SOFT)
            return vowel.equals("a") && after && c.lastVowel && !beforeSoft ? "ə" : "i";
        if (vowel.equals("e")) return c.context == Context.HUSH ? "ɨ" : "e";
        return immediatelyBefore || !after && c.context == Context.INITIAL ? "ɐ" : "ə";
    }

    private static boolean isSoft(String phone) {
        return phone.endsWith("ʲ") || phone.equals("tɕ") || phone.equals("ɕ") || phone.equals("j");
    }

    private static boolean isVowel(String phone) {
        return phone.length() == 1 && "aoeiuɨɐə".indexOf(phone.charAt(0)) >= 0;
    }

    static boolean isVowelLetter(char letter) { return VOWELS.indexOf(letter) >= 0; }

    private static Set<String> words(String source) { return new HashSet<>(Arrays.asList(source.split(" "))); }

    private static Map<String, String> pairs(String source) {
        String[] words = source.split(" ");
        Map<String, String> result = new HashMap<>();
        for (int i = 0; i < words.length; i += 2) result.put(words[i], words[i + 1]);
        return result;
    }

    private NpcRussianPhonemes() {}
}
