package ru.pearl.walk;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.nio.charset.StandardCharsets;
import java.util.Arrays;
import java.util.zip.GZIPOutputStream;

/** Tiny-voca model inputs compared with the upstream phonemizer at its pinned revision. */
public final class NpcNeuralTextCheck {
    public static void main(String[] args) throws Exception {
        NpcNeuralText text = new NpcNeuralText(dictionary());
        expect(text, "М+ира, ид+и дом+ой!",
                new long[]{1, 45, 56, 50, 60, 5, 56, 24, 56, 3, 23, 59, 44, 54, 52, 8, 2},
                new long[]{0, 0, 1, 0, 0, 0, 0, 0, 1, 0, 0, 0, 0, 1, 0, 0, 0});
        expect(text, "Вдоль Мат+исова кан+ала бь+ётся дождь.",
                new long[]{1, 31, 23, 54, 49, 3, 44, 59, 22, 56, 33, 60, 31, 60, 3, 25, 59, 46, 53, 48, 60,
                        3, 20, 52, 54, 42, 60, 3, 23, 54, 37, 22, 6, 2},
                new long[]{0, 0, 0, 1, 0, 0, 0, 0, 0, 1, 0, 0, 0, 0, 0, 0, 0, 0, 1, 0, 0,
                        0, 0, 0, 1, 0, 0, 0, 0, 1, 0, 0, 0, 0});
        expect(text, "С изв+естием в шк+оле?",
                new long[]{1, 33, 58, 35, 32, 55, 34, 22, 56, 52, 56, 44, 3, 29, 37, 25, 54, 49, 56, 7, 2},
                new long[]{0, 0, 0, 0, 0, 1, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 1, 0, 0, 0, 0});
        same(text, "Ми́ра, иди домой!", "М+ира, ид+и дом+ой!");
        same(text, "До школы №547 — 15 минут.", "До шк+олы н+омер пятьс+от с+орок с+емь — пятн+адцать мин+ут.");
        same(text, "Кофе у Плазы до 17:40.", "К+офе у Пл+азы до семн+адцати сорок+а.");
        same(text, "Здесь Wi-Fi и SUP.", "Здесь вай-фай и сап.");
        NpcNeuralText.Tokens unknown = text.encode("Поговорим с суперземлекопчиком?");
        require(unknown.ids.length > 20 && unknown.ids.length <= 512
                && unknown.ids.length == unknown.stress.length, "an unlisted Russian word remains pronounceable");
        System.out.println("NPC neural frontend: upstream IPA and stress, common numbers and open vocabulary passed.");
    }

    private static ByteArrayInputStream dictionary() throws Exception {
        ByteArrayOutputStream bytes = new ByteArrayOutputStream();
        try (GZIPOutputStream gzip = new GZIPOutputStream(bytes)) {
            gzip.write(("пятн+адцать\nшк+олы\nк+офе\nн+омер\nс+орок\nид+и\nдом+ой\nпятьс+от\nс+емь\n"
                    + "семн+адцати\nсорок+а сор+ока\nмин+ут\nздесь\nм+ира\n").getBytes(StandardCharsets.UTF_8));
        }
        return new ByteArrayInputStream(bytes.toByteArray());
    }

    private static void same(NpcNeuralText text, String actual, String expected) {
        NpcNeuralText.Tokens reference = text.encode(expected);
        expect(text, actual, reference.ids, reference.stress);
    }

    private static void expect(NpcNeuralText text, String phrase, long[] ids, long[] stress) {
        NpcNeuralText.Tokens tokens = text.encode(phrase);
        require(Arrays.equals(ids, tokens.ids), phrase + " ids " + Arrays.toString(tokens.ids) + " expected " + Arrays.toString(ids));
        require(Arrays.equals(stress, tokens.stress), phrase + " stresses " + Arrays.toString(tokens.stress)
                + " expected " + Arrays.toString(stress));
    }

    private static void require(boolean passed, String reason) {
        if (!passed) throw new AssertionError(reason);
    }
}
