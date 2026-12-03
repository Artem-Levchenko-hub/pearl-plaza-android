package ru.pearl.walk;

/** Clip IDs match the baked resident animation tracks. Time is measured in seconds. */
enum NpcDailyClip {
    NONE(0f), COFFEE_PICKUP(1.2f), COFFEE_SIP(2.8f), BENCH_SIT(1.2f), BENCH_REST(3.4f),
    BENCH_RISE(1.1f), PHONE(3.4f), STRETCH(3.2f), NEIGHBOR_WAVE(1.6f), READ_SIGN(2.6f);

    final float duration;

    NpcDailyClip(float duration) { this.duration = duration; }
}
