package ru.pearl.walk;

import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.charset.StandardCharsets;

/** In-memory output for the bundled Russian synthesizer. */
final class NpcRussianVoice {
    private static final int SAMPLE_RATE = 16_000;
    private static final int HEADER_SIZE = 44;

    private static final class NativeLibrary {
        static { System.loadLibrary("pearlrussian"); }
        static void ensureLoaded() {}
    }

    static byte[] synthesize(String phrase, int voiceIndex) {
        NativeLibrary.ensureLoaded();
        char[] normalized = phrase.toCharArray();
        for (int i = 0; i < normalized.length; i++) {
            int digit = Character.digit(normalized[i], 10);
            if (digit >= 0) normalized[i] = (char) ('0' + digit);
        }
        short[] pcm = synthesizeNative(new String(normalized), voiceIndex);
        if (pcm == null || pcm.length == 0) return null;
        return wave(pcm, SAMPLE_RATE);
    }

    static byte[] wave(short[] pcm, int sampleRate) {
        ByteBuffer wave = ByteBuffer.allocate(HEADER_SIZE + pcm.length * 2).order(ByteOrder.LITTLE_ENDIAN);
        wave.put("RIFF".getBytes(StandardCharsets.US_ASCII)).putInt(wave.capacity() - 8);
        wave.put("WAVEfmt ".getBytes(StandardCharsets.US_ASCII)).putInt(16);
        wave.putShort((short) 1).putShort((short) 1); // PCM, mono
        wave.putInt(sampleRate).putInt(sampleRate * 2);
        wave.putShort((short) 2).putShort((short) 16);
        wave.put("data".getBytes(StandardCharsets.US_ASCII)).putInt(pcm.length * 2);
        for (short sample : pcm) wave.putShort(sample);
        return wave.array();
    }

    private static native short[] synthesizeNative(String phrase, int voiceIndex);

    private NpcRussianVoice() {}
}
