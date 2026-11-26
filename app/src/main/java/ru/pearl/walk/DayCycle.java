package ru.pearl.walk;

/** The local game clock advances only with the simulation. */
final class DayCycle {
    static final float DEFAULT_HOUR = 12f;
    private static final int MINUTES_PER_HOUR = 60;
    private static final int MINUTES_PER_DAY = 24 * MINUTES_PER_HOUR;
    private static final double MINUTES_PER_REAL_SECOND = 1.0;

    private volatile double minutes = DEFAULT_HOUR * MINUTES_PER_HOUR;

    synchronized void advance(float elapsedSeconds) {
        if (!(elapsedSeconds > 0f) || Float.isInfinite(elapsedSeconds)) return;
        minutes = (minutes + elapsedSeconds * MINUTES_PER_REAL_SECOND) % MINUTES_PER_DAY;
    }

    synchronized void setHour(float hour) {
        if (Float.isNaN(hour) || Float.isInfinite(hour)) hour = DEFAULT_HOUR;
        double minute = (hour % 24.0) * MINUTES_PER_HOUR;
        if (minute < 0.0) minute += MINUTES_PER_DAY;
        minutes = minute >= MINUTES_PER_DAY ? 0.0 : minute;
    }

    /** A float save value that preserves the displayed minute after restoration. */
    float hour() {
        double currentMinutes = minutes;
        float result = (float) (currentMinutes / MINUTES_PER_HOUR);
        int savedMinute = (int) (result * (double) MINUTES_PER_HOUR);
        if (savedMinute < (int) currentMinutes) return Math.nextAfter(result, Double.POSITIVE_INFINITY);
        if (savedMinute > (int) currentMinutes) return Math.nextAfter(result, Double.NEGATIVE_INFINITY);
        return result;
    }

    int minuteOfDay() {
        return (int) minutes;
    }

    String clockText() {
        int minute = minuteOfDay();
        int hours = minute / MINUTES_PER_HOUR;
        int remaining = minute % MINUTES_PER_HOUR;
        return new String(new char[]{(char) ('0' + hours / 10), (char) ('0' + hours % 10),
            ':', (char) ('0' + remaining / 10), (char) ('0' + remaining % 10)});
    }

    /** Writes night, twilight, and the horizontal sun direction (world X and Z). */
    void sampleLighting(float[] out) {
        double phase = (minutes - 6 * MINUTES_PER_HOUR) * (2.0 * Math.PI / MINUTES_PER_DAY);
        float sunHeight = (float) Math.sin(phase);
        out[0] = 1f - smoothstep(-.24f, .36f, sunHeight);
        out[1] = smoothstep(-.31f, -.04f, sunHeight) * (1f - smoothstep(.05f, .36f, sunHeight));
        out[2] = (float) Math.cos(phase);
        out[3] = sunHeight;
    }

    private static float smoothstep(float min, float max, float value) {
        float fraction = Math.max(0f, Math.min(1f, (value - min) / (max - min)));
        return fraction * fraction * (3f - 2f * fraction);
    }
}
