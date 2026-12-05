package ru.pearl.walk;

import java.text.Normalizer;
import java.util.Locale;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** Expands written forms that the model's Russian IPA input cannot represent directly. */
final class NpcRussianNormalization {
    private static final String[] ONES = {"н+оль", "од+ин", "дв+а", "тр+и", "чет+ыре", "п+ять", "ш+есть", "с+емь", "в+осемь", "д+евять",
            "д+есять", "од+иннадцать", "двен+адцать", "трин+адцать", "чет+ырнадцать", "пятн+адцать", "шестн+адцать",
            "семн+адцать", "восемн+адцать", "девятн+адцать"};
    private static final String[] TENS = {"", "", "дв+адцать", "тр+идцать", "с+орок", "пятьдес+ят", "шестьдес+ят",
            "с+емьдесят", "в+осемьдесят", "девян+осто"};
    private static final String[] HUNDREDS = {"", "ст+о", "дв+ести", "тр+иста", "чет+ыреста", "пятьс+от", "шестьс+от",
            "семьс+от", "восемьс+от", "девятьс+от"};
    private static final String[] GENITIVE_ONES = {"нол+я", "одног+о", "дв+ух", "трёх", "четырёх", "пят+и", "шест+и", "сем+и",
            "восьм+и", "девят+и", "десят+и", "од+иннадцати", "двен+адцати", "трин+адцати", "чет+ырнадцати", "пятн+адцати",
            "шестн+адцати", "семн+адцати", "восемн+адцати", "девятн+адцати"};
    private static final String[] GENITIVE_TENS = {"", "", "дв+адцати", "тр+идцати", "сорок+а", "пятидес+яти"};
    private static final String[] ORDINALS = {"нулев+ой", "п+ервый", "втор+ой", "тр+етий", "четвёртый", "п+ятый", "шест+ой",
            "седьм+ой", "восьм+ой", "дев+ятый", "дес+ятый", "од+иннадцатый", "двен+адцатый", "трин+адцатый", "чет+ырнадцатый",
            "пятн+адцатый", "шестн+адцатый", "семн+адцатый", "восемн+адцатый", "девятн+адцатый"};
    private static final String[][] SCALES = {
            {}, {"т+ысяча", "т+ысячи", "т+ысяч"}, {"милли+он", "милли+она", "милли+онов"},
            {"милли+ард", "милли+арда", "милли+ардов"}, {"трилли+он", "трилли+она", "трилли+онов"}
    };
    private static final String[] LATIN_NAMES = ("эй би си ди и эф джи эйч ай джей кей эл эм эн о пи кью ар эс ти ю ви "
            + "дабл-ю экс уай зэд").split(" ");
    private static final String[] RUSSIAN_NAMES = ("а бэ вэ гэ дэ е ё жэ зэ и и-краткое ка эл эм эн о пэ эр эс тэ у эф ха цэ че "
            + "ша ща твёрдый-знак ы мягкий-знак э ю я").split(" ");
    private static final String RUSSIAN_ALPHABET = "абвгдеёжзийклмнопрстуфхцчшщъыьэюя";
    private static final String[] LATIN_LETTERS = {"а", "б", "к", "д", "е", "ф", "г", "х", "и", "дж", "к", "л", "м", "н", "о",
            "п", "к", "р", "с", "т", "у", "в", "в", "кс", "й", "з"};
    private static final Pattern ACUTE = Pattern.compile("([аеёиоуыэюяАЕЁИОУЫЭЮЯ])[\\u0300\\u0301]");
    private static final Pattern TIME = Pattern.compile("(?<![0-9])([01]?[0-9]|2[0-3]):([0-5][0-9])(?![0-9])");
    private static final Pattern GENITIVE_TIME = Pattern.compile("(?iu)(?:^|\\s)(?:до|с|после|около)\\s+$");
    private static final Pattern RANGE = Pattern.compile("([0-9]+)\\s*[–—-]\\s*([0-9]+)(?![0-9])");
    private static final Pattern NUMBER = Pattern.compile("([+−-]?)([0-9]{1,3}(?: [0-9]{3})+|[0-9]+)"
            + "(?:([,.])([0-9]+))?(?:\\s*(%|₽|€|\\$)|-(й|я|е|го|му|м|ю|ую)(?![а-яё]))?", Pattern.CASE_INSENSITIVE | Pattern.UNICODE_CASE);
    private static final Pattern LATIN = Pattern.compile("[A-Za-z]+(?:[-'][A-Za-z]+)*");
    private static final Pattern ABBREVIATION = Pattern.compile("(?<![а-яёА-ЯЁ])[А-ЯЁ]{2,8}(?![а-яёА-ЯЁ])");
    private static final Pattern OUTPUT = Pattern.compile("[^а-яё+.,!?;:\"'()—…\\s-]");
    private static final Pattern HYPHEN = Pattern.compile("(?<![а-яё+])-|-(?![а-яё+])");

    static String normalize(String input) {
        String text = ACUTE.matcher(Normalizer.normalize(input, Normalizer.Form.NFC)).replaceAll("+$1")
                .replace('«', '"').replace('»', '"').replace('„', '"').replace('“', '"').replace('”', '"')
                .replace('‘', '\'').replace('’', '\'').replace('[', '(').replace(']', ')').replace('{', '(').replace('}', ')')
                .replace('\u00a0', ' ').replace('\u202f', ' ').replace('\u2009', ' ')
                .replace('‑', '-').replace('‐', '-').replaceAll("\\.{3,}", "…");
        text = text.replaceAll("(?iu)\\bт\\s*\\.\\s*д\\s*\\.", " и так далее ")
                .replaceAll("(?iu)\\bт\\s*\\.\\s*п\\s*\\.", " и тому подобное ")
                .replaceAll("(?iu)\\b(ул|наб|пл|просп|мин|сек|км|руб)\\.(?=\\s|$)", "$1 ")
                .replaceAll("(?iu)(?<!\\p{L})(?:wi-fi|wifi)(?!\\p{L})", "вай-фай")
                .replaceAll("(?iu)(?<!\\p{L})sup(?!\\p{L})", "сап")
                .replaceAll("(?iu)(?<!\\p{L})decathlon(?!\\p{L})", "декатлон")
                .replace("№", " н+омер ");
        text = times(text);
        text = RANGE.matcher(text).replaceAll("$1 — $2");
        text = numbers(text);
        text = abbreviations(text);
        text = latin(text).toLowerCase(Locale.ROOT)
                .replaceAll("(?<![а-яё+])ул(?![а-яё+])", "+улица")
                .replaceAll("(?<![а-яё+])наб(?![а-яё+])", "н+абережная")
                .replaceAll("(?<![а-яё+])пл(?![а-яё+])", "пл+ощадь")
                .replaceAll("(?<![а-яё+])просп(?![а-яё+])", "просп+ект")
                .replaceAll("(?<![а-яё+])мин(?![а-яё+])", "мин+ут")
                .replaceAll("(?<![а-яё+])сек(?![а-яё+])", "сек+унд")
                .replaceAll("(?<![а-яё+])км(?![а-яё+])", "килом+етров")
                .replaceAll("(?<![а-яё+])руб(?![а-яё+])", "рубл+ей");
        return OUTPUT.matcher(HYPHEN.matcher(text.replace('–', '—')).replaceAll(" — ")).replaceAll(" ")
                .replaceAll("\\s+", " ").trim();
    }

    private static String times(String text) {
        Matcher matcher = TIME.matcher(text);
        StringBuffer result = new StringBuffer();
        while (matcher.find()) {
            int hour = Integer.parseInt(matcher.group(1)), minute = Integer.parseInt(matcher.group(2));
            boolean genitive = GENITIVE_TIME.matcher(text.substring(0, matcher.start())).find();
            String replacement = genitive ? genitiveClock(hour) : cardinal(hour);
            if (minute > 0) replacement += " " + (genitive ? genitiveClock(minute) : cardinal(minute));
            matcher.appendReplacement(result, Matcher.quoteReplacement(replacement));
        }
        return matcher.appendTail(result).toString();
    }

    private static String genitiveClock(int number) {
        if (number < 20) return GENITIVE_ONES[number];
        return GENITIVE_TENS[number / 10] + (number % 10 == 0 ? "" : " " + GENITIVE_ONES[number % 10]);
    }

    private static String numbers(String text) {
        StringBuffer result = new StringBuffer();
        Matcher matcher = NUMBER.matcher(text);
        while (matcher.find()) {
            String sign = matcher.group(1), digits = matcher.group(2).replace(" ", "");
            String fraction = matcher.group(4), unit = matcher.group(5), ordinal = matcher.group(6);
            String signName = sign.isEmpty() ? "" : sign.equals("+") ? "пл+юс " : "м+инус ";
            String replacement;
            if (digits.length() > 15 || digits.length() > 1 && digits.startsWith("0")) replacement = digitNames(digits);
            else {
                long value = Long.parseLong(digits);
                replacement = ordinal == null ? cardinal(value) : ordinal(value, ordinal);
                if (fraction != null) replacement += " з+апятая " + digitNames(fraction);
                if (unit != null) {
                    int plural = plural(value);
                    if (unit.equals("%")) replacement += " " + new String[]{"проц+ент", "проц+ента", "проц+ентов"}[plural];
                    else if (unit.equals("₽")) replacement += " " + new String[]{"руб+ль", "рубл+я", "рубл+ей"}[plural];
                    else if (unit.equals("$")) replacement += " " + new String[]{"д+оллар", "д+оллара", "д+олларов"}[plural];
                    else replacement += " +евро";
                }
            }
            matcher.appendReplacement(result, Matcher.quoteReplacement(signName + replacement));
        }
        return matcher.appendTail(result).toString();
    }

    private static String digitNames(String digits) {
        StringBuilder result = new StringBuilder();
        for (int i = 0; i < digits.length(); i++) append(result, ONES[digits.charAt(i) - '0']);
        return result.toString();
    }

    private static String cardinal(long number) {
        if (number == 0) return ONES[0];
        String output = "";
        for (int scale = 0; number != 0 && scale < SCALES.length; scale++, number /= 1_000) {
            int group = (int) (number % 1_000);
            if (group == 0) continue;
            String part = group(group, scale == 1);
            if (scale != 0) part += " " + SCALES[scale][plural(group)];
            output = output.isEmpty() ? part : part + " " + output;
        }
        return output;
    }

    private static String group(int number, boolean feminine) {
        int ending = number % 100, one = ending % 10;
        StringBuilder text = new StringBuilder();
        if (number >= 100) append(text, HUNDREDS[number / 100]);
        if (ending >= 20) append(text, TENS[ending / 10]);
        if (ending > 0 && ending < 20 || ending >= 20 && one != 0) {
            int digit = ending < 20 ? ending : one;
            append(text, feminine && digit == 1 ? "одн+а" : feminine && digit == 2 ? "дв+е" : ONES[digit]);
        }
        return text.toString();
    }

    private static void append(StringBuilder output, String word) {
        if (output.length() > 0) output.append(' ');
        output.append(word);
    }

    private static int plural(long number) {
        long last = number % 10, pair = number % 100;
        if (last == 1 && pair != 11) return 0;
        return last >= 2 && last <= 4 && (pair < 12 || pair > 14) ? 1 : 2;
    }

    private static String ordinal(long number, String suffix) {
        long tail = number % 100;
        long unit = tail < ORDINALS.length ? tail : tail % 10;
        if (number >= 20 && unit == 0) return cardinal(number);
        String last = ORDINALS[(int) unit];
        String ending = suffix.toLowerCase(Locale.ROOT);
        if (!ending.equals("й") && !ending.equals("м")) {
            boolean soft = last.endsWith("ий");
            String stem = last.substring(0, last.length() - 2);
            switch (ending) {
                case "я": last = stem + (soft ? "ья" : "ая"); break;
                case "е": last = stem + (soft ? "ье" : "ое"); break;
                case "го": last = stem + (soft ? "ьего" : "ого"); break;
                case "му": last = stem + (soft ? "ьему" : "ому"); break;
                case "ую": case "ю": last = stem + (soft ? "ью" : "ую"); break;
                default: break;
            }
        }
        return number < 20 ? last : cardinal(number - unit) + " " + last;
    }

    private static String abbreviations(String text) {
        StringBuffer result = new StringBuffer();
        Matcher matcher = ABBREVIATION.matcher(text);
        while (matcher.find()) {
            String word = matcher.group().toLowerCase(Locale.ROOT);
            if (containsVowel(word)) continue;
            StringBuilder spelled = new StringBuilder();
            for (int i = 0; i < word.length(); i++) append(spelled, RUSSIAN_NAMES[RUSSIAN_ALPHABET.indexOf(word.charAt(i))]);
            matcher.appendReplacement(result, Matcher.quoteReplacement(spelled.toString()));
        }
        return matcher.appendTail(result).toString();
    }

    private static boolean containsVowel(String word) {
        for (int i = 0; i < word.length(); i++) if (NpcRussianPhonemes.isVowelLetter(word.charAt(i))) return true;
        return false;
    }

    private static String latin(String text) {
        Matcher matcher = LATIN.matcher(text);
        StringBuffer result = new StringBuffer();
        while (matcher.find()) {
            String word = matcher.group(), lower = word.toLowerCase(Locale.ROOT);
            StringBuilder spoken = new StringBuilder();
            if (word.length() <= 6 && word.equals(word.toUpperCase(Locale.ROOT))) {
                for (int i = 0; i < lower.length(); i++) {
                    char c = lower.charAt(i);
                    if (c >= 'a' && c <= 'z') append(spoken, LATIN_NAMES[c - 'a']);
                }
            } else {
                String translated = lower.replace("shch", "щ").replace("sch", "ш").replace("ch", "ч").replace("sh", "ш")
                        .replace("zh", "ж").replace("kh", "х").replace("ph", "ф").replace("yo", "ё").replace("yu", "ю")
                        .replace("ya", "я").replace("th", "т").replace("ck", "к").replace("qu", "кв");
                for (int i = 0; i < translated.length(); i++) {
                    char c = translated.charAt(i);
                    spoken.append(c >= 'a' && c <= 'z' ? LATIN_LETTERS[c - 'a'] : String.valueOf(c));
                }
            }
            matcher.appendReplacement(result, Matcher.quoteReplacement(spoken.toString()));
        }
        return matcher.appendTail(result).toString();
    }

    private NpcRussianNormalization() {}
}
