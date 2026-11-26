package ru.pearl.walk;

/** Exercises the collision data from the shipped map with production player movement. */
public final class RailContract {
    private static int assertions;
    private static Runner at(World world, float x, float z) {
        Runner runner = new Runner(world);
        runner.x = x;
        runner.z = z;
        runner.y = world.floor(x, z);
        return runner;
    }

    private static void require(boolean condition, String message) {
        assertions++;
        if (!condition) throw new AssertionError(message);
    }

    // Start within the approach lane. Check every frame so a stumble or bounce
    // cannot conceal tunnelling. Also require actual travel to the obstacle.
    private static void blocked(World world, String name, float x, float z,
                                float dx, float dz, boolean sprint) {
        float start = .64f;
        Runner runner = at(world, x - dx * start, z - dz * start);
        if (sprint) {
            runner.vx = dx * 5.1f;
            runner.vz = dz * 5.1f;
        }
        float nearest = start;
        for (int i = 0; i < (sprint ? 12 : 80); i++) {
            float stick = sprint ? 1f : .62f;
            runner.step(dx * stick, dz * stick, sprint ? .1f : 1f / 60);
            float remaining = (x - runner.x) * dx + (z - runner.z) * dz;
            nearest = Math.min(nearest, remaining);
            require(remaining >= .27f, name + " crossed at x=" + runner.x + ", z=" + runner.z);
        }
        require(nearest < .48f, name + " did not reach the rail, closest=" + nearest);
    }

    private static void traverse(World world, String name, float x, float z,
                                 float dx, float dz, float metres) {
        Runner runner = at(world, x, z);
        float progress = 0;
        for (int i = 0; i < Math.ceil((metres / 1.4 + 1) * 60); i++) {
            runner.step(dx * .66f, dz * .66f, 1f / 60);
            progress = (runner.x - x) * dx + (runner.z - z) * dz;
            if (progress >= metres) break;
        }
        require(progress >= metres, name + " stopped after " + progress + " m");
    }

    private static void stairs(World world, String label, float left, float right, float centre) {
        for (float z : new float[]{centre - 1.03f, centre + 1.03f}) {
            for (int bay = 0; bay < 4; bay++) {
                float x = left + (right - left) * (bay + .5f) / 4;
                for (float dz : new float[]{-1, 1}) {
                    // The south apron is up to 1.7 m above this sloping rail.
                    // A body already above its top may fall over it; do not
                    // demand an invisible wall above the rendered member.
                    if (z > centre && dz < 0 && world.floor(x, z + .64f) >
                            GroundRelief.height(x, z) + .935f) continue;
                    blocked(world, label + " bay " + bay + " direction " + dz,
                            x, z, 0, dz, bay % 2 == 1);
                }
            }
            for (float[] end : new float[][]{{left, 1}, {right, -1}}) {
                float x = end[0] - end[1] * .29f;
                require(world.contact(x, z, .28f, world.floor(x, z), new World.Contact()),
                        label + " disconnected end cap at " + end[0] + ", " + z);
            }
        }
        // Both entries and the central walking line of each flight remain open.
        traverse(world, label + " eastbound stairs", left - .65f, centre,
                1, 0, right - left + 1.3f);
        traverse(world, label + " westbound stairs", right + .65f, centre,
                -1, 0, right - left + 1.3f);
        for (float x : new float[]{left - .6f, right + .6f})
            traverse(world, label + " around north end", x, centre - 1.55f, 0, 1, 1.1f);
        // At the lower south end the mapped retaining wall meets the rail.
        // Only the exposed upper end has a route around both members.
        float outside = left < -40 ? left - .6f : right + .6f;
        traverse(world, label + " around upper end", outside, centre - 1.55f, 0, 1, 2.95f);
    }

    // A descending shoe must not exploit the curb STEP_UP allowance to enter
    // a thin beam. Dropping the non-step marker, or using only maxFloor for
    // these solids, makes this real Runner movement cross the rail skin.
    private static void descendingContact(World world, String name, float x, float z,
                                          float dx, float dz, float sole) {
        Runner runner = at(world, x - dx * .34f, z - dz * .34f);
        runner.y = sole;
        runner.grounded = false;
        runner.vx = dx * 5.1f;
        runner.vz = dz * 5.1f;
        runner.step(0, 0, 1f / 60);
        float remaining = (x - runner.x) * dx + (z - runner.z) * dz;
        require(remaining >= .295f, name + " shoe entered beam at " + remaining + " m");
    }

    private static void aboveSlopingBeam(World world) {
        Runner runner = at(world, -75.979f, 362.605f);
        // The beam connects y=.935 and y=-.765 across its 9.567 m span;
        // at this x the rendered top is -.126 m, below these airborne feet.
        runner.y = -.10f;
        runner.grounded = false;
        runner.vz = -5.1f;
        runner.step(0, 0, 1f / 60);
        require(runner.z < 362.535f, "invisible height above sloping beam blocked a clear foot");
    }

    private static void jumpOver(World world, String name, float x, float z,
                                 float dx, float dz, float top) {
        Runner runner = at(world, x - dx * 1.2f, z - dz * 1.2f);
        runner.vx = dx * 2.5f;
        runner.vz = dz * 2.5f;
        runner.jump(dx, dz);
        float peak = runner.y;
        for (int i = 0; i < 120; i++) {
            runner.step(0, 0, 1f / 120);
            peak = Math.max(peak, runner.y);
        }
        float progress = (runner.x - x) * dx + (runner.z - z) * dz;
        require(peak > top + .045f, name + " did not clear the rendered top");
        require(progress > .4f, name + " was blocked above the finite rail: " + progress);
    }

    private static void roadPanels(World world) {
        // Hand-checked midpoints of each of the eleven rendered verge runs.
        float[][] panels = {{110.503f,341}, {110.486f,350}, {110.451f,370},
                {110.425f,383.7f}, {110.300f,457}, {110.200f,530},
                {126.224f,520}, {126.290f,430}, {126.302f,370},
                {126.304f,350}, {126.304f,341}};
        for (int i = 0; i < panels.length; i++) {
            for (float direction : new float[]{-1, 1})
                blocked(world, "road panel " + i, panels[i][0], panels[i][1],
                        direction, 0, i % 2 == 1);
        }
        for (float direction : new float[]{-1, 1}) {
            descendingContact(world, "road descending " + direction,
                    126.290f, 430, direction, 0, 1.04f);
            jumpOver(world, "road jump " + direction,
                    126.290f, 430, direction, 0, 1.06f);
        }
        for (float z : new float[]{343.5f,361.15f,380.6f})
            traverse(world, "road pedestrian crossing " + z, 109, z, 1, 0, 18.5f);
        traverse(world, "west road access", 109, 507.7f, 1, 0, 3);
        traverse(world, "east road access", 124.8f, 484.6f, 1, 0, 3);
        traverse(world, "bus boarding edge", 105, 415, 1, 0, 7);
    }

    public static void main(String[] args) throws Exception {
        World world = new World(new android.content.Context());
        // The upper-apron beam is below y=0 here. A foot 14 mm below its
        // actual local top must collide; a jump with feet above it stays free.
        descendingContact(world, "north-west upper rim", -75.979f, 362.265f,
                0, -1, -.140f);
        aboveSlopingBeam(world);
        stairs(world, "north-west", -81.915f, -72.418f, 361.235f);
        stairs(world, "north-east", -25.747f, -16.647f, 361.381f);
        roadPanels(world);
        for (float z : new float[]{509.42f, 517.35f}) {
            for (float direction : new float[]{-1, 1})
                blocked(world, "parking ramp " + z, -136.2f, z, 0, direction, true);
        }
        traverse(world, "parking ramp aisle", -160.6f, 513.4f, 1, 0, 49);
        for (float direction : new float[]{-1, 1}) {
            descendingContact(world, "parking descending " + direction,
                    -136.2f, 509.425f, 0, direction, .94f);
            jumpOver(world, "parking jump " + direction,
                    -136.2f, 509.425f, 0, direction, .96f);
        }
        blocked(world, "west closed gate eastbound", -184.39f, 488.4f, 1, 0, true);
        blocked(world, "west closed gate westbound", -184.39f, 488.4f, -1, 0, false);
        traverse(world, "west raised gate route", -174.2f, 465.8f, 0, 1, 2.4f);
        System.out.println("Rail collision passed: " + assertions +
                " assertions for stair handrails, road panels, ramp, gate, openings and finite jumps.");
    }
}
