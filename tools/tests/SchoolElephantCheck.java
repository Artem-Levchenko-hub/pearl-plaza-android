package ru.pearl.walk;

import java.util.Locale;

public final class SchoolElephantCheck {
    private static void require(boolean condition, String detail) {
        if (!condition) throw new AssertionError(detail);
    }

    public static void main(String[] args) throws Exception {
        World world = new World(new android.content.Context());
        SchoolElephant elephant = new SchoolElephant(world);
        require(elephant.present && Math.abs(elephant.floor) < .025f, "stable courtyard ground");
        Runner runner = new Runner(world);
        runner.x = 391.13f;
        runner.z = 163.55f;
        runner.y = world.floorNear(runner.x, runner.z, 0f);
        runner.heading = (float) (Math.PI * .5);
        require(elephant.action(runner) == null && elephant.interact(runner) == null, "doorway outside voice range");
        for (float[] point : new float[][] {{408.33f,163.33f}, {416.13f,163.23f}, {419.50f,161.83f}, {421.35f,160.40f}}) {
            for (int i = 0; i < 2400 && Math.hypot(point[0] - runner.x, point[1] - runner.z) > .16f; i++) {
                float dx = point[0] - runner.x, dz = point[1] - runner.z;
                float magnitude = (float) Math.hypot(dx, dz);
                float speed = Math.min(.64f, magnitude * .9f);
                float x = runner.x, z = runner.z;
                runner.stepOnFoot(dx * speed / magnitude, dz * speed / magnitude, 0f, speed, 1f / 120f);
                elephant.guardWalker(runner, x, z);
            }
            require(Math.hypot(point[0] - runner.x, point[1] - runner.z) <= .16f && runner.grounded,
                    "west drive and courtyard approach " + point[0] + "," + point[1]);
            System.out.printf(Locale.ROOT, "via (%.4f,%.4f), support %.4f%n", runner.x, runner.z, runner.y);
        }
        require(elephant.caption() == null && !elephant.pollCompleted(), "idle offers no automatic credit");
        require(SchoolElephant.LABEL.equals(elephant.action(runner)), "normal interaction label");
        require(SchoolElephant.LINE.equals(elephant.interact(runner)), "the elephant has one line");
        require(elephant.greeting() == 0f, "gentle greeting begins at idle");
        elephant.advance(.51f);
        require(elephant.greeting() > .99f && !elephant.pollCompleted(), "visible gesture while the reply plays");
        require(SchoolElephant.LINE.equals(elephant.caption()), "single on-screen question");
        elephant.interact(runner);
        require(elephant.greeting() > .99f, "repeat press preserves the current line");
        elephant.advance(2.0f);
        require(elephant.greeting() == 0f && elephant.caption() == null, "idle after the reply");
        require(elephant.pollCompleted() && !elephant.pollCompleted(), "credit after the last syllable only");
        elephant.advance(.1f);
        require(!elephant.pollCompleted(), "idle cannot emit extra completion");
        runner.y += 2f;
        require(elephant.action(runner) == null && elephant.interact(runner) == null, "no remote interaction across floors");
        runner.y -= 2f;
        float x = SchoolElephant.worldX(0f, -2.25f), z = SchoolElephant.worldZ(0f, -2.25f);
        runner.x = SchoolElephant.worldX(0f, -1.7f);
        runner.z = SchoolElephant.worldZ(0f, -1.7f);
        elephant.guardWalker(runner, x, z);
        require(runner.x == x && runner.z == z, "walking stops against the body clearance");
        System.out.println("School No. 547 pass-through, all four supports, short greeting and body clearance OK");
    }
}
