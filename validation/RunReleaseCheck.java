package ru.pearl.walk;

import java.io.FileInputStream;
import java.util.Locale;

/** Replays jogging and sprinting on the level service lane at 120 physics Hz. */
public final class RunReleaseCheck {
    private static void check(float stick) throws Exception {
        World world = new World(new android.content.Context());
        Runner runner = new Runner(world);
        runner.x = 79;
        runner.z = 465;
        runner.y = world.floor(runner.x, runner.z);
        runner.heading = 0;
        GaitPose pose = new GaitPose(new FileInputStream("app/src/main/assets/gait.bin"));
        boolean[] planted = new boolean[2];
        float[] lastY = new float[2];
        float[] lastZ = new float[2], previousSpeedZ = new float[2];
        int[] steps = new int[2];
        float[] largestChange = new float[2];
        float[] largestVelocityChange = new float[2];
        for (int frame = 0; frame < 1460; frame++) {
            runner.step(0, -stick, 1f / 120);
            pose.update(world, runner, 1f / 120);
            for (int side = 0; side < 2; side++) {
                boolean support = side == 0 ? runner.leftSupport : runner.rightSupport;
                float ankle = runner.y + pose.uniforms[side * 4 + 1];
                float forwardPosition = runner.z + pose.uniforms[side * 4 + 2];
                float speedZ = (forwardPosition-lastZ[side])*120;
                if (frame > 160 && runner.speed > 2 && planted[side] && !support) {
                    largestChange[side] = Math.max(largestChange[side], Math.abs(ankle - lastY[side]));
                    largestVelocityChange[side]=Math.max(largestVelocityChange[side],Math.abs(speedZ-previousSpeedZ[side]));
                    steps[side]++;
                }
                lastY[side] = ankle;
                lastZ[side]=forwardPosition;
                previousSpeedZ[side]=speedZ;
                planted[side] = support;
            }
        }
        for (int side = 0; side < 2; side++) {
            if (steps[side] < 12 || largestChange[side] > .010f || largestVelocityChange[side]>3.3f)
                throw new AssertionError("Toe-off discontinuity at input " + stick + ", foot " + side
                    + ", steps " + steps[side] + ", metres in one tick " + largestChange[side]
                    + ", forward velocity change " + largestVelocityChange[side]);
        }
        System.out.printf(Locale.ROOT,"toe-off %.2f stick: %d/%d steps, max %.2f/%.2f mm%n",
                          stick,steps[0],steps[1],largestChange[0]*1000,largestChange[1]*1000);
    }

    public static void main(String[] args) throws Exception {
        check(.80f);
        check(1f);
    }
}
