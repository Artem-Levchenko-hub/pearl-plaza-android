package ru.pearl.walk;

/** Exercises the opening of the birthday story on the shipped collision map. */
public final class BirthdayScenarioCheck {
    private static final float DT = 1f / 60f;

    private static void require(boolean condition, String message) {
        if (!condition) throw new AssertionError(message);
    }

    private static boolean lineClear(World world, float x, float y, float z, float tx, float ty, float tz) {
        int probes = Math.max(1, (int) Math.ceil(Math.hypot(tx - x, tz - z) / .15));
        for (int sample = 1; sample <= probes; sample++) {
            float t = (float) sample / probes;
            if (world.solidAt(x + (tx - x) * t, z + (tz - z) * t, .08f, y + (ty - y) * t)) return false;
        }
        return true;
    }

    private static void stand(World world, Runner runner, float x, float z) {
        runner.x = x;
        runner.z = z;
        runner.y = world.floorNear(x, z, 0f);
        require(world.walkable(x, z, runner.y), "Story approach is inside a collision at " + x + ", " + z);
    }

    private static NpcSystem.Actor findStoryActor(NpcSystem cast, int appearance) {
        for (int slot = 0; slot < NpcSystem.CAPACITY; slot++) {
            NpcSystem.Actor actor = cast.actorAt(slot);
            if (actor != null && actor.kind == NpcSystem.Kind.STORY && actor.appearance == appearance) return actor;
        }
        throw new AssertionError("Story actor did not spawn: " + appearance);
    }

    private static void standBy(World world, Runner runner, NpcSystem.Actor actor) {
        for (int turn = 0; turn < 8; turn++) {
            float x = actor.x + (float) Math.cos(turn * Math.PI / 4) * 1.2f;
            float z = actor.z + (float) Math.sin(turn * Math.PI / 4) * 1.2f;
            float y = world.floorNear(x, z, 0f);
            if (world.walkable(x, z, y) && lineClear(world, x, y + 1.2f, z, actor.x, actor.y + 1.2f, actor.z)) {
                stand(world, runner, x, z);
                return;
            }
        }
        throw new AssertionError("Story actor has no clear place to stand nearby");
    }

    public static void main(String[] args) throws Exception {
        World world = new World(new android.content.Context());
        NpcSystem cast = new NpcSystem(new NpcSystem.Environment() {
            @Override public float floor(float x, float z) { return world.floorNear(x, z, 0f); }
            @Override public boolean canOccupy(float x, float z, float radius, float y) {
                return world.walkable(x, z, y) && !world.solidAt(x, z, radius, y + .4f);
            }
            @Override public boolean lineClear(float x, float y, float z, float tx, float ty, float tz) {
                return BirthdayScenarioCheck.lineClear(world, x, y, z, tx, ty, tz);
            }
        });
        BirthdayScenario story = new BirthdayScenario(cast);
        Runner runner = new Runner(world);
        require(story.stage().collected == 0 && story.stage() == BirthdayScenario.Stage.VLAD, "New save must start at 0/5");
        story.update(DT, runner, true);
        require(story.action(runner, true) == null && !story.interact(runner, true), "Vlad was reachable from the spawn");

        BirthdayScenario.Stage vlad = BirthdayScenario.Stage.VLAD;
        stand(world, runner, vlad.x, vlad.z);
        story.update(DT, runner, true);
        NpcSystem.Actor vladActor = findStoryActor(cast, BirthdayScenario.VLAD_APPEARANCE);
        standBy(world, runner, vladActor);
        require(story.action(runner, false) == null && !story.interact(runner, false), "Talk was allowed from a vehicle");
        runner.y += 4f;
        require(!story.interact(runner, true), "The conversation jumped between floors");
        runner.y -= 4f;
        require(story.interact(runner, true) && story.stage().collected == 1, "Vlad did not give the park objective");
        require(!story.interact(runner, true), "Vlad's interaction counted twice");

        BirthdayScenario.Stage park = BirthdayScenario.Stage.MARK;
        stand(world, runner, park.x, park.z);
        story.update(DT, runner, true);
        NpcSystem.Actor mark = findStoryActor(cast, BirthdayScenario.MARK_APPEARANCE);
        float oldX = mark.x, oldZ = mark.z;
        standBy(world, runner, mark);
        require(story.interact(runner, true), "Couldn't try to feed Mark");
        require(story.stage().collected == 1, "Mark was counted before talking to Nastya");
        require(!story.interact(runner, true), "Repeated feeding skipped the park scene");
        for (int i = 0; i < 240; i++) {
            story.update(DT, runner, true);
            cast.step(DT, runner.x, runner.y, runner.z, true);
        }
        require(Math.hypot(mark.x - oldX, mark.z - oldZ) > 1f, "Mark never ran away on the mapped ground");
        NpcSystem.Actor nastya = findStoryActor(cast, BirthdayScenario.NASTYA_APPEARANCE);
        standBy(world, runner, nastya);
        require(story.interact(runner, true), "Nastya did not resolve the park encounter");
        require(story.stage() == BirthdayScenario.Stage.SERYOGA && story.stage().collected == 2,
                "The park should open the ashtray objective at 2/5");
        require(!story.interact(runner, true), "The ashtray objective completed without finding it");
        int saved = story.saveState();
        story.restoreState(-99);
        require(story.stage() == BirthdayScenario.Stage.VLAD, "An unknown save must return to the opening");
        story.restoreState(saved);
        require(story.stage() == BirthdayScenario.Stage.SERYOGA && story.stage().collected == 2,
                "Restoring the story lost a friend or repeated a scene");
        System.out.println("Birthday opening passed: proximity, walkable actors, park chase and saved 2/5.");
    }
}
