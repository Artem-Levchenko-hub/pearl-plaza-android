package ru.pearl.walk;

public final class ImpactEffectsCheck {
    private static final float DT = 1f / 120f;

    private static void require(boolean condition, String message) {
        if (!condition) throw new AssertionError(message);
    }

    public static void main(String[] args) throws Exception {
        World world = RideCheck.fixture(RideCheck.box(0, -3, 8, 2));
        World.Solid wall = new World.Solid(new float[][] {{-4,-4, 4,-4, 4,-2, -4,-2, -4,-4}});
        World.Solid post = new World.Solid(new float[][] {{-.1f,6, .1f,6, .1f,6.2f, -.1f,6.2f, -.1f,6}});
        post.height = .9f;
        ImpactEffects impact = new ImpactEffects();
        impact.contact(wall, false, 0, .55f, -2, 0, 1, .8f, false);
        require(impact.visibleDents(0, 1, 0) == 0, "a slow nudge leaves the facade intact");
        impact.contact(wall, false, 0, .55f, -2, 0, 1, 11f, true);
        require(impact.visibleDents(0, 1, 0) == 1 && impact.surface[3] == 1f,
                "a fast facade impact leaves a localized dent");
        float strength = impact.dents[3];
        impact.contact(wall, false, .2f, .56f, -2, 0, 1, 9f, false);
        require(impact.visibleDents(0, 1, 0) == 1 && impact.dents[3] > strength,
                "adjacent contacts deepen the existing mark");
        impact.contact(post, false, 0, .45f, 6, 0, -1, 9f, false);
        require(impact.visibleDents(0, 1, 7) == 2 && impact.surface[3] == 2f,
                "nearby finite fixtures use the bending profile");
        require(impact.visibleDents(0, 1, 400f) == 0 && impact.dents[3] == 0f,
                "imperceptible distant damage does not fill shader slots");

        int flying = 0;
        for (ImpactEffects.Piece piece : impact.pieces) if (piece.life > 0f) flying++;
        require(flying >= 4, "impacts create independent moving fragments");
        for (int i = 0; i < 144; i++) impact.advance(world, DT);
        int grounded = 0;
        for (ImpactEffects.Piece piece : impact.pieces) {
            if (piece.life <= 0f) continue;
            float floor = world.floorBelow(piece.x, piece.z, piece.y + piece.radius);
            require(Float.isFinite(piece.x + piece.y + piece.z), "finite fragments");
            require(piece.y >= floor + piece.radius - .002f, "fragments land above the ground");
            if (Math.abs(piece.y - floor - piece.radius) < .015f) grounded++;
        }
        require(grounded != 0, "fragment ballistics settle on support");
        for (int i = 0; i < 1200; i++) impact.advance(world, DT);
        require(impact.visibleDents(0, 1, 0) == 2, "settling or removing debris keeps marks on the same surfaces");
        for (ImpactEffects.Piece piece : impact.pieces) require(piece.life == 0f, "expired pieces release their slots");
        RideSystem.Vehicle car = new RideSystem(world).vehicles[2];
        car.heading = (float) Math.PI / 2;
        impact.crumple(car, car.x + 2f, car.y + .55f, car.z, -1, 0, 9f);
        ImpactEffects.BodyDent dent = impact.bodyDent(car);
        require(dent != null && Math.abs(dent.x) < .001f && Math.abs(dent.z + 2f) < .001f
                && dent.nz > .99f && dent.strength > 0f, "car damage has chassis-local position and direction");
        car.x += 2f;
        car.heading += .5f;
        require(impact.bodyDent(car) == dent && Math.abs(dent.z + 2f) < .001f,
                "a dent moves and rotates with its car");
        System.out.println("Impact surfaces and debris: shallow touch, repeated contact, orientation, range, landing and bounded lifetime passed.");
    }
}
