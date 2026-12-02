package ru.pearl.walk;

import java.util.Locale;

/** Checks the upper-floor booth against the shipped map and cutscene clock. */
public final class HatShopCheck {
    private static final float DT = 1f / 60f;

    private static void require(boolean value, String label) {
        if (!value) throw new AssertionError(label);
    }

    private static Runner stand(World world, float x, float y, float z) {
        Runner runner = new Runner(world);
        runner.x = x;
        runner.y = world.floorNear(x, z, y);
        runner.z = z;
        require(Math.abs(runner.y - y) < .01f && world.walkable(x, z, y), "Unsupported mall pose");
        return runner;
    }

    private static void walk(Runner runner, float x, float z) {
        for (int frame = 0; frame < 2200; ++frame) {
            float dx = x - runner.x, dz = z - runner.z;
            float d = (float) Math.hypot(dx, dz);
            if (d < .10f) return;
            float gain = Math.min(.72f, d) / d;
            float oldX = runner.x, oldY = runner.y, oldZ = runner.z;
            runner.step(dx * gain, dz * gain, DT);
            HatShop.guardWalker(runner, oldX, oldY, oldZ);
        }
        throw new AssertionError("A shopper could not reach " + x + ", " + z);
    }

    private static void arrivals(World world) {
        for (int side : new int[]{-1, 1}) for (int depth : new int[]{-1, 1}) {
            float x = HatShop.X + side * HatShop.HALF_WIDTH;
            float z = HatShop.Z + depth * HatShop.HALF_DEPTH;
            require(world.walkable(x, z, HatShop.Y) && Math.abs(world.floorNear(x, z, HatShop.Y) - HatShop.Y) < .01f
                    && !world.solidAt(x, z, .09f, HatShop.Y + HatShop.CANOPY_TOP), "Unsupported booth corner");
        }
        for (float escalator : new float[]{-21.60f, -83.20f}) {
            float side = escalator > HatShop.X ? 1.83f : -1.83f;
            Runner runner = stand(world, escalator, HatShop.Y, 416f);
            walk(runner, HatShop.X + side, HatShop.Z - 1.9f);
            walk(runner, HatShop.X + side, HatShop.Z + 1.50f);
            walk(runner, HatShop.X - .17f, HatShop.Z + 1.30f);
            require(HatShop.inReach(runner), "Escalator route does not reach the shop interaction");
            for (int frame = 0; frame < 100; ++frame) {
                float oldX = runner.x, oldY = runner.y, oldZ = runner.z;
                runner.step(0f, -.71f, DT);
                HatShop.guardWalker(runner, oldX, oldY, oldZ);
            }
            require(runner.z >= HatShop.Z + .99f && HatShop.inReach(runner), "The player crossed the display counter");
        }
    }

    private static void clip(World world) {
        HatShop shop = new HatShop();
        Runner runner = stand(world, HatShop.X - .17f, HatShop.Y, HatShop.Z + 1.30f);
        for (float level : new float[]{0f, 5.1f}) {
            require(!shop.request(stand(world, runner.x, level, runner.z), true), "Talk through another floor");
        }
        require(!shop.request(stand(world, runner.x, HatShop.Y, HatShop.Z - 1.30f), true), "Talk through the rear of the booth");
        runner.grounded = false;
        require(!shop.request(runner, true), "Airborne prompt");
        runner.grounded = true;
        require(!shop.request(runner, false), "Disabled player must not start a side scene");
        require(shop.request(runner, true) && !shop.request(runner, true), "One pending conversation per interaction");
        String id = shop.poll();
        require("hat_shop".equals(id) && shop.poll() == null, "The side clip must be consumed once");
        require(shop.request(runner, true), "The same vendor can speak again when approached");
        shop.clear();
        require(shop.poll() == null, "Leaving the area must drop a stale request");
        LiveCutscene.Shot shot = LiveCutscene.Shot.forClip(id);
        require(shot != null && !shot.authored && shot.cues.length == 3 && shot.duration == 11.5f, "Wrong live hat shop timeline");
        require(shot.cues[0].caption.equals("Денис: Я хочу какую-то шапку, там не въебательскую, необычную очень.")
                && shot.cues[1].caption.equals("Продавщица: Есть папаха. Хотите купить?")
                && shot.cues[2].caption.equals("Денис: По пизде себе дай, дура."), "The subtitles must match the script verbatim");
        float x = runner.x, z = runner.z;
        HatShop.faceVendor(runner);
        require(runner.x == x && runner.z == z && runner.y == HatShop.Y, "The handoff moved the player");
        LiveCutscene scene = new LiveCutscene(shot, 0);
        require(!scene.inGameplay(), "Gameplay input must pause during the conversation");
        for (int frame = 0; frame < 710; ++frame) { scene.advance(DT); scene.frameRendered(); }
        require(scene.finished() && HatShop.inReach(runner),
                "The conversation must return to play at the stall");
    }

    private static void cameras(World world) {
        require(world.walkable(HatShop.VENDOR_X, HatShop.VENDOR_Z, HatShop.Y), "The vendor is inside a void");
        for (float offset : new float[]{-.95f, -.17f, .95f}) {
            Runner hero = stand(world, HatShop.X + offset, HatShop.Y, HatShop.Z + 1.30f);
            float[] camera = new float[6];
            for (int frame = 0; frame <= 138; ++frame) {
                float t = frame / 12f;
                HatShop.compose(t, hero, camera);
                for (int step = 0; step <= 32; ++step) {
                    float u = step / 32f;
                    float x = camera[0] + u * (camera[3] - camera[0]);
                    float y = camera[1] + u * (camera[4] - camera[1]);
                    float z = camera[2] + u * (camera[5] - camera[2]);
                    require(!world.solidAt(x, z, ChaseCamera.RADIUS, y)
                                    && !HatShop.blocksCamera(x, z, ChaseCamera.RADIUS, y),
                            String.format(Locale.ROOT, "Camera obstruction at %.2fs, player x offset %.2f, ray %.2f, local %.2f/%.2f/%.2f",
                                    t, offset, u, x-HatShop.X,y-HatShop.Y,z-HatShop.Z));
                }
            }
        }
    }

    public static void main(String[] args) throws Exception {
        World world = new World(new android.content.Context());
        arrivals(world);
        clip(world);
        cameras(world);
        System.out.println("Hat shop: both escalators, third-floor prompt, solid counter, exact three lines and safe cameras passed.");
    }
}
