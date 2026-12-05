package ru.pearl.walk;

import android.content.res.AssetManager;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.zip.GZIPInputStream;

/**
 * Text inputs for egnch/tiny-voca-ru, model revision 406538817cc365e55b6571c12b81ca74e4cb878c.
 * Adapted from its Apache-2.0 frontend. The RUAccent stress dictionary is MIT licensed.
 */
final class NpcNeuralText {
    static final String STRESS_ASSET = "npc_neural/stress.dict";
    static final int MAX_TOKENS = 512;
    private static final int MAX_LEXICON_BYTES = 10_000_000;
    private static final int BOS = 1, EOS = 2, SPACE = 3, FIRST_PHONE = 17;
    private static final String[] SYMBOLS = {"<pad>", "<bos>", "<eos>", "<sp>", "<unk>", ",", ".", "?", "!", ";", ":", "\"",
            "'", "(", ")", "—", "…", "p", "pʲ", "b", "bʲ", "t", "tʲ", "d", "dʲ", "k", "kʲ", "ɡ", "ɡʲ",
            "f", "fʲ", "v", "vʲ", "s", "sʲ", "z", "zʲ", "ʂ", "ʐ", "ɕ", "x", "xʲ", "ts", "tɕ",
            "m", "mʲ", "n", "nʲ", "l", "lʲ", "r", "rʲ", "j", "a", "o", "e", "i", "u", "ɨ", "ɐ", "ə"};
    private static final Map<String, Integer> IDS = new HashMap<>();
    private static final Pattern TOKEN = Pattern.compile("[а-яё+]+(?:-[а-яё+]+)*|[.,!?;:\"'()—…]");
    private static final Set<String> CLITICS = new HashSet<>(Arrays.asList(("без безо в во для до за из изо к ко на над о об обо "
            + "от ото по под подо пред предо при про с со у и а но ни не же ж ли ль бы б").split(" ")));
    private static final Set<String> HYPHEN_CLITICS = new HashSet<>(Arrays.asList("то", "ка", "либо", "нибудь", "таки", "кое", "кой"));
    private static final Map<String, String> PREFERRED = readings("п+осле г+ода год+у д+ома вр+емени вод+ы г+ости с+амого с+амом "
            + "с+амой пот+ом пор+а сад+у берег+у в+ечера моём нём с+емью лес+у семь+и объём подъём п+ятой пол+у ед+ы в+ека "
            + "так+ая том+у должн+о м+ало н+ачал п+ередал светл+о широк+о ч+асти с+оли б+оли к+ости ж+еня");
    private static final Map<String, String> DISTRICT_NAMES = readings("ден+ис ден+иса ден+ису ден+исом ден+исе "
            + "адмир+ала тр+ибуца черок+ова пл+аза пл+азы пл+азе пл+азу пл+азой жемч+ужная жемч+ужной "
            + "мат+исов мат+исова мат+исову мат+исовом мат+исове хл+ебник хл+ебника хл+ебнике хл+ебнику "
            + "декатл+он декатл+она декатл+оне м+ира ж+анна рин+ат т+ихон ол+еся з+оя ёрмунг+анд");
    static {
        for (int i = 0; i < SYMBOLS.length; i++) IDS.put(SYMBOLS[i], i);
    }

    static final class Tokens {
        final long[] ids, stress;

        Tokens(long[] ids, long[] stress) {
            this.ids = ids;
            this.stress = stress;
        }
    }

    private final AccentLexicon accents;

    NpcNeuralText(AssetManager assets) throws IOException {
        this(assets.open(STRESS_ASSET));
    }

    NpcNeuralText(InputStream compressedDictionary) throws IOException {
        accents = new AccentLexicon(compressedDictionary);
    }

    Tokens encode(String text) {
        if (text == null || text.isEmpty()) throw new IllegalArgumentException("Voice text is empty");
        String normalized = NpcRussianNormalization.normalize(text);
        List<Piece> pieces = new ArrayList<>();
        List<String> phrase = new ArrayList<>();
        Matcher matcher = TOKEN.matcher(normalized);
        while (matcher.find()) {
            String token = matcher.group();
            if (token.length() == 1 && IDS.containsKey(token)) {
                flush(pieces, phrase);
                pieces.add(new Piece(token, null));
            } else phrase.add(token);
        }
        flush(pieces, phrase);
        return tokenize(pieces);
    }

    private void flush(List<Piece> pieces, List<String> phrase) {
        if (phrase.isEmpty()) return;
        for (int i = 0; i < phrase.size(); i++) {
            String word = phrase.get(i);
            if (word.equals("не") && i + 1 < phrase.size()
                    && ("был".equals(phrase.get(i + 1)) || "было".equals(phrase.get(i + 1)) || "были".equals(phrase.get(i + 1))))
                phrase.set(i, "н+е");
            else phrase.set(i, accent(word));
        }
        List<List<NpcRussianPhonemes.Segment>> words = NpcRussianPhonemes.phrase(phrase);
        if (!words.isEmpty()) pieces.add(new Piece(null, words));
        phrase.clear();
    }

    private String accent(String word) {
        if (word.indexOf('+') >= 0) return word;
        String reading = known(word);
        if (reading != null) return reading;
        if (word.indexOf('-') >= 0) {
            String[] parts = word.split("-");
            StringBuilder result = new StringBuilder();
            for (int i = 0; i < parts.length; i++) {
                if (i != 0) result.append('-');
                result.append(HYPHEN_CLITICS.contains(parts[i]) ? parts[i] : stressWord(parts[i]));
            }
            return result.toString();
        }
        return stressUnknown(word);
    }

    private String stressWord(String word) {
        String reading = known(word);
        return reading != null ? reading : stressUnknown(word);
    }

    private String known(String word) {
        if (word.isEmpty() || CLITICS.contains(word)) return word;
        String key = fold(word);
        String district = DISTRICT_NAMES.get(key);
        if (district != null) return district;
        return accents.reading(key, word, PREFERRED.get(key));
    }

    private static String stressUnknown(String word) {
        if (word.indexOf('ё') >= 0) return word;
        int last = -1, previous = -1;
        for (int i = 0; i < word.length(); i++) {
            if (!NpcRussianPhonemes.isVowelLetter(word.charAt(i))) continue;
            previous = last;
            last = i;
        }
        if (last < 0) return word;
        int stress = previous < 0 ? last : previous;
        return word.substring(0, stress) + "+" + word.substring(stress);
    }

    private static final class Piece {
        final String punctuation;
        final List<List<NpcRussianPhonemes.Segment>> phones;

        Piece(String punctuation, List<List<NpcRussianPhonemes.Segment>> phones) {
            this.punctuation = punctuation;
            this.phones = phones;
        }
    }

    private static Tokens tokenize(List<Piece> pieces) {
        int lastSpeech = -1;
        for (int i = 0; i < pieces.size(); i++) if (pieces.get(i).phones != null) lastSpeech = i;
        if (lastSpeech < 0) throw new IllegalArgumentException("Voice text has nothing to pronounce");
        TokenBuffer buffer = new TokenBuffer();
        buffer.add(BOS, false);
        boolean seenSpeech = false;
        for (int i = 0; i < pieces.size(); i++) {
            Piece piece = pieces.get(i);
            if (piece.phones != null) {
                for (List<NpcRussianPhonemes.Segment> word : piece.phones) {
                    if (buffer.last() >= FIRST_PHONE) buffer.add(SPACE, false);
                    for (NpcRussianPhonemes.Segment segment : word) {
                        Integer id = IDS.get(segment.phone);
                        buffer.add(id == null ? 4 : id, segment.stressed);
                    }
                }
                seenSpeech = true;
                continue;
            }
            String punctuation = piece.punctuation;
            boolean speechFollows = i < lastSpeech;
            if (punctuation.equals("'")) continue;
            if (punctuation.equals("(") || punctuation.equals(")") || punctuation.equals("—")
                    || speechFollows && (punctuation.equals("…") || terminal(IDS.get(punctuation)))) {
                if (!seenSpeech || !speechFollows || pauseOrTerminal(buffer.lastSignificant())) continue;
                punctuation = ",";
            } else if (punctuation.equals("…")) {
                if (laterQuestionOrExclamation(pieces, i)) continue;
                punctuation = ".";
            }
            int id = IDS.get(punctuation);
            if (pause(id)) {
                if (!seenSpeech) continue;
                if ((id == 9 || id == 10) && buffer.last() == 5) buffer.size--;
                if (pauseOrTerminal(buffer.lastSignificant())) continue;
            } else if (terminal(id)) {
                while (pause(buffer.last())) buffer.size--;
                if (terminal(buffer.lastSignificant())) continue;
            }
            if (buffer.last() != id) buffer.add(id, false);
        }
        while (pause(buffer.last())) buffer.size--;
        if (!terminal(buffer.lastSignificant())) buffer.add(6, false);
        buffer.add(EOS, false);
        return new Tokens(Arrays.copyOf(buffer.ids, buffer.size), Arrays.copyOf(buffer.stress, buffer.size));
    }

    private static boolean laterQuestionOrExclamation(List<Piece> pieces, int after) {
        for (int i = after + 1; i < pieces.size(); i++) {
            String token = pieces.get(i).punctuation;
            if ("?".equals(token) || "!".equals(token)) return true;
        }
        return false;
    }

    private static boolean pause(int id) { return id == 5 || id == 9 || id == 10 || id == 15; }
    private static boolean terminal(int id) { return id >= 6 && id <= 8; }
    private static boolean pauseOrTerminal(int id) { return pause(id) || terminal(id); }

    private static final class TokenBuffer {
        final long[] ids = new long[MAX_TOKENS], stress = new long[MAX_TOKENS];
        int size;

        void add(int id, boolean stressed) {
            if (size == MAX_TOKENS) throw new IllegalArgumentException("Voice text exceeds the phoneme limit");
            ids[size] = id;
            stress[size++] = stressed ? 1 : 0;
        }

        int last() { return (int) ids[size - 1]; }

        int lastSignificant() {
            for (int i = size - 1; i >= 0; i--) if (ids[i] != 11) return (int) ids[i];
            return BOS;
        }
    }

    private static String fold(String word) { return word.replace("+", "").replace('ё', 'е'); }

    private static Map<String, String> readings(String source) {
        Map<String, String> readings = new HashMap<>();
        for (String marked : source.split(" ")) readings.put(fold(marked), marked);
        return readings;
    }

    /** Holds the upstream readings in UTF-8 with a primitive open-addressed index. */
    private static final class AccentLexicon {
        private final byte[] entries;
        private final int[] index;

        AccentLexicon(InputStream compressed) throws IOException {
            try (InputStream source = compressed; GZIPInputStream gzip = new GZIPInputStream(source)) {
                ByteArrayOutputStream output = new ByteArrayOutputStream();
                byte[] chunk = new byte[8192];
                for (int count; (count = gzip.read(chunk)) != -1;) {
                    if (output.size() + count > MAX_LEXICON_BYTES) throw new IOException("Russian stress dictionary is too large");
                    output.write(chunk, 0, count);
                }
                entries = output.toByteArray();
            }
            int lines = 1;
            for (byte value : entries) if (value == '\n') lines++;
            int capacity = 1;
            while (capacity < lines * 2) capacity <<= 1;
            index = new int[capacity];
            for (int start = 0; start < entries.length;) {
                int end = start;
                while (end < entries.length && entries[end] != '\n') end++;
                if (entries[start] != '\n') {
                    String key = fold(first(start));
                    int slot = slot(key.hashCode());
                    while (index[slot] != 0) slot = (slot + 1) & (index.length - 1);
                    index[slot] = start + 1;
                }
                start = end + 1;
            }
        }

        String reading(String key, String original, String preferred) {
            for (int slot = slot(key.hashCode()); index[slot] != 0; slot = (slot + 1) & (index.length - 1)) {
                int start = index[slot] - 1;
                String first = first(start);
                if (!fold(first).equals(key)) continue;
                boolean explicitYo = original.indexOf('ё') >= 0;
                if (preferred == null && !explicitYo) return first;
                int end = start;
                while (end < entries.length && entries[end] != '\n') end++;
                String row = new String(entries, start, end - start, StandardCharsets.UTF_8);
                for (String marked : row.split(" ")) {
                    if (marked.equals(preferred) && (!explicitYo || marked.replace("+", "").equals(original))) return marked;
                }
                if (!explicitYo) return first;
                for (String marked : row.split(" ")) if (marked.replace("+", "").equals(original)) return marked;
                return original;
            }
            return null;
        }

        private int slot(int hash) { return (hash ^ (hash >>> 16)) & (index.length - 1); }

        private String first(int start) {
            int end = start;
            while (end < entries.length && entries[end] != ' ' && entries[end] != '\n') end++;
            return new String(entries, start, end - start, StandardCharsets.UTF_8);
        }
    }
}
