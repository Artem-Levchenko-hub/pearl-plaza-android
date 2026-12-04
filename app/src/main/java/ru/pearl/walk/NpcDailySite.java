package ru.pearl.walk;

/** Local amenities created for the game at the south approach to Pearl Plaza. */
final class NpcDailySite {
    enum Kind { COFFEE, BENCH, SIGN }

    static final NpcDailySite COFFEE = new NpcDailySite(Kind.COFFEE, "Кофе у Плазы", -43.25f, 0f, 469.70f,
            (float) Math.PI / 2f);
    static final NpcDailySite BENCH = new NpcDailySite(Kind.BENCH, "Скамья у южного входа", -52.80f, 0f, 470.10f,
            (float) Math.PI);
    static final NpcDailySite SIGN = new NpcDailySite(Kind.SIGN, "Указатель у Плазы", -47.20f, 0f, 472.40f,
            (float) Math.PI);
    static final NpcDailySite PLAZA_CAFE = new NpcDailySite(Kind.COFFEE, "Кофейня на первом этаже Плазы",
            -55.40f, 0f, 435.75f, (float) Math.PI / 2f);
    static final NpcDailySite PLAZA_CAFE_GUEST = new NpcDailySite(Kind.COFFEE, PLAZA_CAFE.label,
            PLAZA_CAFE.x, PLAZA_CAFE.y, PLAZA_CAFE.z + 1.36f, PLAZA_CAFE.heading);
    static final NpcDailySite[] ALL = { COFFEE, BENCH, SIGN, PLAZA_CAFE, PLAZA_CAFE_GUEST };

    final Kind kind;
    final String label;
    final float x, y, z, heading;

    NpcDailySite(Kind kind, String label, float x, float y, float z, float heading) {
        this.kind = kind;
        this.label = label;
        this.x = x;
        this.y = y;
        this.z = z;
        this.heading = heading;
    }

    World.Solid fixture() {
        switch (kind) {
            case COFFEE: return rectangle(.61f, -1.03f, -.52f, 1.99f);
            case BENCH: return rectangle(.93f, .31f, .75f, .86f);
            case SIGN: return rectangle(.54f, -1.07f, -.86f, 1.80f);
            default: throw new AssertionError(kind);
        }
    }

    private World.Solid rectangle(float halfWidth, float front, float back, float height) {
        float c = (float)Math.cos(heading), s = (float)Math.sin(heading);
        float[] ring = {-halfWidth, front, halfWidth, front, halfWidth, back, -halfWidth, back};
        for (int i = 0; i < ring.length; i += 2) {
            float localX = ring[i], localZ = ring[i + 1];
            ring[i] = x + c * localX - s * localZ;
            ring[i + 1] = z + s * localX + c * localZ;
        }
        World.Solid fixture = new World.Solid(new float[][]{ring});
        fixture.height = height;
        return fixture;
    }
}
