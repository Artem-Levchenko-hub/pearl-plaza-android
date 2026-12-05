package ru.pearl.walk;

/** Persistent discoveries and the temporary notice shown after a new encounter. */
final class EasterEggProgress {
    enum Egg {
        CLINIC(1), HAT_SHOP(2), BOAT(4), ELEPHANT(8), CHALK_CIRCLE(16), FISHERMAN(32),
        POLICE_WINDOW(64), ROOF_HAY(128), PLAZA_WEB(256);

        final int bit;
        Egg(int bit) { this.bit = bit; }
    }

    private static final int TOTAL = Egg.values().length;
    private static final int VALID_MASK = (1 << TOTAL) - 1;
    private static final long VISIBLE_MILLIS = 3_000;
    private volatile int completed;
    private int shown;
    private long hideAt;
    private String activeNotice;

    synchronized void complete(Egg egg) { completed |= egg.bit; }

    int mask() { return completed; }

    synchronized void restore(int saved, int traversal) {
        if ((traversal & FoodCourtGlass.WEB_LEARNED) != 0) saved |= Egg.PLAZA_WEB.bit;
        completed = shown = saved & VALID_MASK;
        hideAt = 0;
        activeNotice = null;
    }

    synchronized String notice(long now) {
        int current = completed;
        if (current != shown) {
            shown = current;
            activeNotice = "Пасхалки " + Integer.bitCount(current) + " из " + TOTAL;
            hideAt = now + VISIBLE_MILLIS;
        }
        return now < hideAt ? activeNotice : null;
    }
}
