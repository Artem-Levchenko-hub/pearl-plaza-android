package ru.pearl.walk;

/** Persistent state for the fictional courier territories. Modified on the simulation thread. */
final class TerritorySystem {
    enum Stage { GUARDED, PAINT_HIDDEN, PAINT_READY, CAPTURED }

    static final int GUARDS = 6;
    static final float ACTIVE_RANGE = 86f;
    static final float INTERACT_RANGE = 1.7f;
    static final String CAPTURED_NAME = "Яндекс Лавка";
    static final int CAPTURED_COLOR = 0xff237fef;

    static final class Site {
        final String name;
        final String[] guardCounts = new String[GUARDS + 1];
        final int color;
        final boolean countsForBirthday;
        final float x, z, paintX, paintZ;

        Site(String name, int color, float x, float z, float paintX, float paintZ,
             boolean countsForBirthday) {
            this.name = name;
            this.color = color;
            this.countsForBirthday = countsForBirthday;
            this.x = x;
            this.z = z;
            this.paintX = paintX;
            this.paintZ = paintZ;
            for (int i = 1; i <= GUARDS; i++) guardCounts[i] = name + "  ·  Охрана у вывески " + i;
        }
    }

    // Game locations on public approaches in the baked district. The signs are fictional.
    private static final Site[] SITES = {
        new Site("ВкусВилл", 0xff437844, -49f, 505f, -55f, 501f, true),
        new Site("Самокат", 0xffa14365, -344f, 541f, -353f, 537f, false),
        new Site("Ozon Fresh", 0xff395e92, 490f, 473f, 497f, 479f, true)
    };
    private static final int DEFEATED = (1 << GUARDS) - 1;
    private static final int HAS_PAINT = 1 << GUARDS;
    private static final int CLAIMED = HAS_PAINT << 1;
    private static final int SITE_MASK = DEFEATED | HAS_PAINT | CLAIMED;
    private static final int SITE_BITS = GUARDS + 2;
    private static final int SAVE_MARK = 1 << 30;
    private static final float PAINT_SECONDS = 2.4f;

    private volatile int progress;
    private int paintingSite = -1;
    private float paintedSeconds;

    static int count() { return SITES.length; }
    static Site site(int index) { return SITES[index]; }

    static int nearest(float x, float z, float range) {
        float best = range * range;
        int index = -1;
        for (int i = 0; i < count(); i++) {
            Site site = site(i);
            float dx = site.x - x, dz = site.z - z;
            float distance = dx * dx + dz * dz;
            if (distance < best) {
                index = i;
                best = distance;
            }
        }
        return index;
    }

    boolean hasBirthdayTerritories() {
        for (int i = 0; i < count(); i++) {
            if (SITES[i].countsForBirthday && stage(i) != Stage.CAPTURED) return false;
        }
        return true;
    }

    int snapshot() { return SAVE_MARK | progress; }

    void restore(int saved) {
        int clean = 0;
        for (int i = 0; i < count(); i++) {
            int bits = (saved & SAVE_MARK) != 0 ? (saved >>> (i * SITE_BITS)) & SITE_MASK : legacySite(saved, i);
            if ((bits & DEFEATED) != DEFEATED) bits &= DEFEATED;
            if ((bits & HAS_PAINT) == 0) bits &= ~CLAIMED;
            clean |= bits << (i * SITE_BITS);
        }
        progress = clean;
        cancelPaint();
    }

    private static int legacySite(int saved, int site) {
        int previous = (saved >>> (site * 5)) & 31;
        int defeated = previous & 7;
        if (defeated < 7) return defeated;
        // Territories already cleared in older saves stay cleared.
        return DEFEATED | ((previous & 24) << (GUARDS - 3));
    }

    private int state(int site) { return (progress >>> (site * SITE_BITS)) & SITE_MASK; }
    private void set(int site, int bits) { progress |= bits << (site * SITE_BITS); }

    Stage stage(int site) {
        int bits = state(site);
        if ((bits & CLAIMED) != 0) return Stage.CAPTURED;
        if ((bits & HAS_PAINT) != 0) return Stage.PAINT_READY;
        return (bits & DEFEATED) == DEFEATED ? Stage.PAINT_HIDDEN : Stage.GUARDED;
    }

    int remaining(int site) { return GUARDS - Integer.bitCount(state(site) & DEFEATED); }
    boolean isDefeated(int site, int guard) { return (state(site) & (1 << guard)) != 0; }
    void defeat(int site, int guard) { set(site, 1 << guard); }

    boolean pickUpPaint(int site) {
        if (stage(site) != Stage.PAINT_HIDDEN) return false;
        set(site, HAS_PAINT);
        return true;
    }

    boolean paint(int site, boolean held, float dt) {
        if (!held || site < 0 || stage(site) != Stage.PAINT_READY) {
            cancelPaint();
            return false;
        }
        if (paintingSite != site) {
            paintingSite = site;
            paintedSeconds = 0f;
        }
        paintedSeconds += dt;
        if (paintedSeconds < PAINT_SECONDS) return false;
        set(site, CLAIMED);
        cancelPaint();
        return true;
    }

    float paintFraction(int site) {
        return site == paintingSite ? paintedSeconds / PAINT_SECONDS : 0f;
    }

    void cancelPaint() {
        paintingSite = -1;
        paintedSeconds = 0f;
    }
}
