#include <jni.h>
#include <stdint.h>
#include <stdlib.h>
#include <string.h>
#include <uchar.h>

#include "ru_tts.h"

enum {
    MAX_TEXT_LENGTH = 240,
    MAX_KOI8_LENGTH = MAX_TEXT_LENGTH * 12,
    CLAUSE_BUDGET = 29,
    MAX_SOURCE_SAMPLES = 10000 * 128
};

/* KOI8-R for the contiguous Unicode letters А through Я. */
static const uint8_t koi8_uppercase[] = {
    0xe1, 0xe2, 0xf7, 0xe7, 0xe4, 0xe5, 0xf6, 0xfa,
    0xe9, 0xea, 0xeb, 0xec, 0xed, 0xee, 0xef, 0xf0,
    0xf2, 0xf3, 0xf4, 0xf5, 0xe6, 0xe8, 0xe3, 0xfe,
    0xfb, 0xfd, 0xff, 0xf9, 0xf8, 0xfc, 0xe0, 0xf1
};

static int russian_letter(jchar c) {
    return (c >= 0x0410 && c <= 0x044f) || c == 0x0401 || c == 0x0451;
}

static uint8_t koi8_russian(jchar c) {
    if (c == 0x0401) return 0xb3;
    if (c == 0x0451) return 0xa3;
    if (c < 0x0430) return koi8_uppercase[c - 0x0410];
    return koi8_uppercase[c - 0x0430] & 0xdf;
}

static size_t append_russian(char *output, const char16_t *word) {
    size_t length = 0;
    for (; *word; word++) {
        output[length++] = *word == ' ' ? ' ' : (char) koi8_russian(*word);
    }
    return length;
}

static char ascii_digit(jchar c) {
    if (c >= '0' && c <= '9') return (char) c;
    if (c >= 0xff10 && c <= 0xff19) return (char) ('0' + c - 0xff10);
    if (c >= 0x0660 && c <= 0x0669) return (char) ('0' + c - 0x0660);
    if (c >= 0x06f0 && c <= 0x06f9) return (char) ('0' + c - 0x06f0);
    return 0;
}

static char ascii_for(jchar c) {
    if (c == '"') return ' ';
    if (c >= 0x20 && c <= 0x7e) return (char) c;
    if (c >= 0x2010 && c <= 0x2015) return '-';
    if (c == 0x2026) return '.';
    if (c == 0x0301) return '+';
    if (c == 0x0300) return '=';
    return ' ';
}

static void encode_text(char *output, const jchar *input, jsize length) {
    size_t position = 0;
    for (jsize i = 0; i < length; i++) {
        jchar c = input[i];
        if (ascii_digit(c)) {
            jsize end = i + 1;
            while (end < length && ascii_digit(input[end])) end++;
            /* Long identifiers read more clearly digit by digit. */
            int spell_out = end - i > 3;
            while (i < end) {
                output[position++] = ascii_digit(input[i++]);
                if (spell_out) output[position++] = ' ';
            }
            i--;
        } else if (c == 0x2116) {
            output[position++] = ' ';
            position += append_russian(output + position, u"номер");
            output[position++] = ' ';
        } else if (russian_letter(c)) {
            jchar lower = c | 0x20;
            if ((lower == 0x044c || lower == 0x044a)
                    && (i == 0 || !russian_letter(input[i - 1]))
                    && (i + 1 == length || !russian_letter(input[i + 1]))) {
                position += append_russian(output + position, lower == 0x044c
                        ? u"мягкий знак" : u"твёрдый знак");
            } else if (i + 1 < length && (c == 0x0415 || c == 0x0435) && input[i + 1] == 0x0308) {
                output[position++] = (char) koi8_russian(c == 0x0415 ? 0x0401 : 0x0451);
                i++;
            } else if (i + 1 < length && (c == 0x0418 || c == 0x0438) && input[i + 1] == 0x0306) {
                output[position++] = (char) koi8_russian(c + 1);
                i++;
            } else {
                output[position++] = (char) koi8_russian(c);
            }
        } else {
            char byte = ascii_for(c);
            if (byte != ' ' || (position > 0 && output[position - 1] != ' ')) {
                output[position++] = byte;
            }
        }
    }
    output[position] = '\0';
}

typedef struct {
    int8_t *samples;
    size_t length;
    int overflow;
} Pcm;

static int collect_wave(void *buffer, size_t size, void *data) {
    Pcm *wave = data;
    if (size > MAX_SOURCE_SAMPLES - wave->length) {
        wave->overflow = 1;
        return 1;
    }
    memcpy(wave->samples + wave->length, buffer, size);
    wave->length += size;
    return 0;
}

/* Split dialogue into short clauses so even expanded numbers and abbreviations
 * fit the original phonetic planner. Prefer pause marks and word boundaries. */
static size_t clause_end(const char *text) {
    size_t length = 0, boundary = 0;
    int budget = 0;
    while (text[length]) {
        unsigned char c = (unsigned char) text[length];
        int cost = c >= '0' && c <= '9' ? 6 : c < 0x80 && c > ' ' ? 3 : 1;
        if (budget + cost > CLAUSE_BUDGET) break;
        budget += cost;
        length++;
        if (c == '.' || c == '?' || c == '!') return length;
        if (c == ' ' || c == ',' || c == ';') boundary = length;
    }
    return text[length] && boundary ? boundary : length;
}

static void speak_clauses(const ru_tts_conf_t *config, char *text, Pcm *wave) {
    int8_t buffer[1024];
    while (*text && !wave->overflow) {
        while (*text == ' ') text++;
        if (!*text) break;
        size_t length = clause_end(text);
        if (!length) break;
        char next = text[length];
        text[length] = '\0';
        ru_tts_transfer(config, text, buffer, sizeof(buffer), collect_wave, wave);
        text[length] = next;
        text += length;
    }
}

static jshortArray pcm16_at_16khz(JNIEnv *env, const Pcm *wave) {
    /* Resample from 10 to 16 kHz and expand signed 8-bit samples to signed PCM16. */
    size_t output_length = wave->length * 8 / 5;
    jshortArray result = (*env)->NewShortArray(env, (jsize) output_length);
    if (!result) return NULL;
    jshort *output = (*env)->GetShortArrayElements(env, result, NULL);
    if (!output) return NULL;
    for (size_t i = 0; i < output_length; i++) {
        size_t source = i * 5 / 8;
        int fraction = (int) (i * 5 % 8);
        int first = wave->samples[source];
        int second = source + 1 < wave->length ? wave->samples[source + 1] : first;
        output[i] = (jshort) ((first * (8 - fraction) + second * fraction) * 32);
    }
    (*env)->ReleaseShortArrayElements(env, result, output, 0);
    return result;
}

JNIEXPORT jshortArray JNICALL
Java_ru_pearl_walk_NpcRussianVoice_synthesizeNative(JNIEnv *env, jclass clazz, jstring phrase, jint voice_index) {
    (void) clazz;
    if (!phrase) return NULL;
    jsize length = (*env)->GetStringLength(env, phrase);
    if (length == 0 || length > MAX_TEXT_LENGTH) return NULL;

    const jchar *input = (*env)->GetStringChars(env, phrase, NULL);
    if (!input) return NULL;
    char text[MAX_KOI8_LENGTH + 1];
    encode_text(text, input, length);
    (*env)->ReleaseStringChars(env, phrase, input);

    Pcm wave = { .samples = malloc(MAX_SOURCE_SAMPLES) };
    if (!wave.samples) return NULL;

    static const int rate[] = {94, 92, 96, 98, 95, 91, 100, 94, 92, 103, 98, 88, 93};
    static const int pitch[] = {103, 96, 100, 98, 105, 92, 102, 101, 97, 104, 99, 91, 103};
    int profiles = (int) (sizeof(rate) / sizeof(rate[0]));
    int profile = voice_index % profiles;
    if (profile < 0) profile += profiles;
    ru_tts_conf_t config;
    ru_tts_config_init(&config);
    config.speech_rate = rate[profile];
    config.voice_pitch = pitch[profile];
    if (profile % 2 == 0) config.flags |= USE_ALTERNATIVE_VOICE;

    speak_clauses(&config, text, &wave);
    jshortArray result = NULL;
    if (wave.length != 0 && !wave.overflow) result = pcm16_at_16khz(env, &wave);
    free(wave.samples);
    return result;
}
