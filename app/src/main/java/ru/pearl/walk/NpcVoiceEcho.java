package ru.pearl.walk;

import java.util.Locale;
import java.util.regex.Pattern;

/** Drops recognizer text that could have come from the currently audible NPC line. */
final class NpcVoiceEcho {
    private static final Pattern BOUNDARIES = Pattern.compile("[^\\p{L}\\p{N}]+");

    static String playerWords(String heard, String played) {
        if (heard.isEmpty() || played.isEmpty()) return heard;
        String[] input = words(heard);
        String[] output = words(played);
        int overlap = 0;
        for (int start = 0; start < output.length; start++) {
            int count = 0;
            while (count < input.length && start + count < output.length && input[count].equals(output[start + count]))
                count++;
            overlap = Math.max(overlap, count);
        }
        if (overlap == input.length) return "";
        if (overlap < 2) return heard;
        return String.join(" ", java.util.Arrays.copyOfRange(input, overlap, input.length));
    }

    private static String[] words(String line) {
        return BOUNDARIES.matcher(line.toLowerCase(Locale.ROOT).replace('ё', 'е')).replaceAll(" ").trim().split(" ");
    }
}
