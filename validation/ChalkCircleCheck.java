package ru.pearl.walk;

import android.content.Context;
import java.nio.ByteBuffer;

/** Tests distinct escape attempts on the shipped Decathlon entrance apron. */
public final class ChalkCircleCheck {
    private static final float DT = 1f / 120f;

    public static void main(String[] args) throws Exception {
        World world = new World(new Context());
        ChalkCircle circle = new ChalkCircle(world);
        float y = circle.floor();
        RideSystem rides = new RideSystem(world);
        WaterSystem water = new WaterSystem(world, world.waterData, rides::overlapsVehicles);
        require(Math.abs(ChalkCircle.RADIUS - .75f) < .001f && Math.abs(y - .10f) < .015f,
                "the 1.5 m circle should follow the shop's front paving");
        require(world.solidAt(53.35f, -235.10f, .12f, 1.2f),
                "the circle must be beside the mapped Decathlon storefront");
        for (int i = 0; i < 16; i++) {
            double a = Math.PI * i / 8;
            float reach = ChalkCircle.RADIUS + Runner.RADIUS;
            float x = ChalkCircle.X + reach * (float) Math.sin(a);
            float z = ChalkCircle.Z + reach * (float) Math.cos(a);
            require(Math.abs(world.floorNear(x, z, y) - y) < .015f && world.walkable(x, z, y)
                            && !rides.overlapsVehicles(x, z, Runner.RADIUS, y)
                            && !water.blocksFenceClimb(x, z, Runner.RADIUS),
                    "the paved ring and its approaches must be open to walking");
        }

        Runner hero = new Runner(world);
        hero.x = ChalkCircle.X;
        hero.z = ChalkCircle.Z;
        hero.y = y;
        require(!circle.advance(hero, 1f, 0f, false) && !circle.trapped(),
                "an ineligible frame must not close the trap");
        hero.y += 5.1f;
        require(!circle.advance(hero, 1f, 0f, true) && !circle.trapped(),
                "another deck may not trigger the ring");
        hero.y = y;
        hero.x = ChalkCircle.X - 1.3f;
        require(!circle.advance(hero, .65f, 0f, true) && !circle.trapped(),
                "being near the chalk does not capture the player");
        for (int i = 0; i < 180 && !circle.trapped(); i++) {
            hero.step(.65f, 0f, DT);
            require(!circle.advance(hero, .65f, 0f, true), "entry may not teleport the player");
        }
        require(circle.trapped() && circle.poll() == null, "walking into the chalk must capture Denis");

        require(walk(hero, circle, .9f, 0f, 300) == 1 && circle.poll() == null,
                "holding the stick through the first escape must count only once");
        require(inside(hero), "the trap let the player walk out after their first attempt");
        require(walk(hero, circle, 0f, -.9f, 200) == 0 && circle.poll() == null,
                "turning a constantly held stick must not manufacture new attempts");
        require(inside(hero), "the trap let continuous steering cross the outline");
        walk(hero, circle, 0f, 0f, 18);
        require(walk(hero, circle, -.9f, 0f, 300) == 1 && circle.poll() == null,
                "the second separate escape must teleport but keep the scene pending");
        walk(hero, circle, 0f, 0f, 18);
        require(walk(hero, circle, 0f, .9f, 300) == 1, "the third escape must teleport once");
        require(ChalkCircle.SHOT_ID.equals(circle.poll()) && circle.poll() == null && circle.trapped(),
                "the third attempt must queue exactly one local scene and hold the player until it ends");
        require(Math.hypot(hero.x - ChalkCircle.X, hero.z - ChalkCircle.Z) < .001f,
                "held input must leave Denis centered while the native scene starts");
        circle.finishCutscene();
        require(!circle.trapped() && walk(hero, circle, .72f, 0f, 200) == 0 && !inside(hero)
                        && circle.poll() == null,
                "finishing the scene must release Denis to walk out normally");

        float[] view = new float[6];
        float[] ward = new float[32];
        LiveCutscene.Shot shot = LiveCutscene.Shot.forClip(ChalkCircle.SHOT_ID);
        require(shot != null && !shot.authored && shot.duration == ChalkCircle.DURATION,
                "the third escape must open the registered native side scene");
        LiveCutscene speaking = new LiveCutscene(shot, 3_100);
        require(!speaking.followsAudio() && !speaking.inGameplay() && speaking.speaker() == LiveCutscene.Speaker.WOMAN
                        && ("Женщина: " + ChalkCircle.LINE).equals(speaking.caption()),
                "the native side scene should caption the recorded voice");
        require(ChalkCircle.LINE.equals("Ну ты и тряпка") && ChalkCircle.LINE_START > .65f
                        && ChalkCircle.LINE_END < ChalkCircle.DURATION,
                "the native shot must follow the smoke beat with the requested line");
        require(new LiveCutscene(shot, 2_240).caption() == null
                        && ("Женщина: " + ChalkCircle.LINE).equals(new LiveCutscene(shot, 2_260).caption())
                        && ("Женщина: " + ChalkCircle.LINE).equals(new LiveCutscene(shot, 3_630).caption())
                        && new LiveCutscene(shot, 3_860).caption() == null,
                "the caption should cover the memo's words and clear after a short reading beat");
        for (int i = 0; i < 12; i++) {
            float time = ChalkCircle.DURATION * i / 12f;
            ChalkCircle.compose(time, hero, view);
            ChalkCircle.poseDenis(time, 1f, ward);
            for (float component : view) require(Float.isFinite(component), "nonfinite camera");
            for (float angle : ward) require(Float.isFinite(angle), "nonfinite Denis pose");
            for (int j = 0; j <= 16; j++) {
                float t = j / 16f;
                float x = view[0] + t * (view[3] - view[0]), z = view[2] + t * (view[5] - view[2]);
                require(!world.solidAt(x, z, .11f, view[1] + t * (view[4] - view[1])),
                        "camera travels through the Decathlon building");
            }
        }
        checkFigure();
        System.out.println("Decathlon chalk circle passed capture, three deliberate attempts, one native scene, and walk-out.");
    }

    private static void checkFigure() {
        ChalkCircleFigure figure = new ChalkCircleFigure();
        ByteBuffer mesh = figure.vertices.duplicate().order(figure.vertices.order());
        int size = 0;
        for (int i = 0; i < ChalkCircleFigure.PARTS; i++) {
            require(figure.first[i] == size && figure.count[i] > 0 && figure.count[i] % 3 == 0,
                    "each robe, arm, hand and face mesh must be a contiguous triangle group");
            size += figure.count[i];
        }
        require(size * ChalkCircleFigure.STRIDE == mesh.remaining(), "figure upload size");
        while (mesh.hasRemaining()) {
            for (int axis = 0; axis < 6; axis++) require(Float.isFinite(mesh.getFloat()), "nonfinite figure mesh");
            mesh.getInt();
        }
        figure.pose(1.25f);
        require(Math.abs(figure.wristX - .024f) < .04f
                        && Math.abs(figure.wristY + ChalkCircleFigure.EMBER_Y - ChalkCircleFigure.MOUTH_Y) < .015f,
                "the cigarette filter must reach the mouth during the inhale");
        figure.pose(3.1f);
        require(figure.wristY < 1.23f && figure.mouth > 1.1f,
                "the hand lowers and the woman talks during the subtitle");
    }

    private static int walk(Runner hero, ChalkCircle circle, float x, float z, int frames) {
        int teleports = 0;
        for (int i = 0; i < frames; i++) {
            hero.step(x, z, DT);
            if (circle.advance(hero, x, z, true)) {
                teleports++;
                require(Math.hypot(hero.x - ChalkCircle.X, hero.z - ChalkCircle.Z) < .001f
                                && hero.speed == 0f && hero.vy == 0f && hero.grounded,
                        "a teleport must return Denis to the centre without carrying momentum");
            }
        }
        return teleports;
    }

    private static boolean inside(Runner hero) {
        return Math.hypot(hero.x - ChalkCircle.X, hero.z - ChalkCircle.Z) <= ChalkCircle.RADIUS + .001f;
    }

    private static void require(boolean condition, String detail) {
        if (!condition) throw new AssertionError(detail);
    }
}
