package ru.pearl.walk;

import java.io.FileInputStream;
import java.util.Locale;

/** Exercises the camera-relative on-foot entry point with the packaged gait. */
final class BackwardRunCheck {
    private static final float DT = 1f / 120;

    static void run(World world) throws Exception {
        Runner runner = runnerAt(world, 0);
        GaitPose pose = new GaitPose(new FileInputStream("app/src/main/assets/gait.bin"));
        float[] lastX = new float[2], lastZ = new float[2];
        boolean[] planted = new boolean[2], previousSupport = new boolean[2];
        int plantedFrames = 0, toeStrikes = 0, flight = 0;
        float largestSlide = 0, largestPelvisStep = 0, previousPelvis = 0;
        for (int i = 0; i < 480; i++) {
            drive(runner, 0, -1, 0);
            pose.update(world, runner, DT);
            check(Math.abs(runner.heading) < .001f && runner.grounded, "Heading or terrain contact changed while backing");
            for (float value : pose.uniforms) check(Float.isFinite(value), "Non-finite backward pose");
            float pelvis = pose.uniforms[9];
            if (i > 0) largestPelvisStep = Math.max(largestPelvisStep, Math.abs(pelvis - previousPelvis));
            previousPelvis = pelvis;
            if (i > 120 && runner.strideAir) flight++;
            for (int side = 0; side < 2; side++) {
                int at = side * 4;
                float pitch = pose.uniforms[at + 3];
                float yaw = runner.heading + pose.uniforms[24 + side];
                float roll = FootPlacement.roll(pitch);
                float px = runner.x + pose.uniforms[at] + (float) Math.sin(yaw) * roll;
                float pz = runner.z + pose.uniforms[at + 2] - (float) Math.cos(yaw) * roll;
                boolean firm = pose.uniforms[26 + side] > .96f;
                boolean support = side == 0 ? runner.leftSupport : runner.rightSupport;
                if (i > 120 && firm && planted[side]) {
                    plantedFrames++;
                    largestSlide = Math.max(largestSlide, (float) Math.hypot(px - lastX[side], pz - lastZ[side]));
                }
                if (i > 120 && support && !previousSupport[side] && pitch < -.25f && pose.uniforms[at + 2] > .10f)
                    toeStrikes++;
                planted[side] = firm;
                previousSupport[side] = support;
                lastX[side] = px;
                lastZ[side] = pz;
            }
        }
        float pace = runner.speed;
        check(pace > 3.45f && pace < 3.56f && runner.z > 475 && Math.abs(runner.x - 79) < .001f,
            "Backward sprint pace or direction: " + pace + ", z " + runner.z);
        check(plantedFrames > 60 && largestSlide < .0015f && flight > 60 && toeStrikes > 6 && largestPelvisStep < .045f,
            "Backward gait: plants " + plantedFrames + ", slide " + largestSlide + ", flight " + flight +
                ", toe strikes " + toeStrikes + ", pelvis step " + largestPelvisStep);

        float brakeStart = runner.z;
        for (int i = 0; i < 240; i++) {
            drive(runner, 0, 0, 0);
            pose.update(world, runner, DT);
        }
        float brakingDistance = runner.z - brakeStart;
        check(runner.speed == 0 && brakingDistance > 0 && brakingDistance < 1f && Math.abs(runner.heading) < .001f,
            "Backward stop: " + brakingDistance + " m, speed " + runner.speed + ", heading " + runner.heading);
        check(Math.abs(pose.uniforms[2] - .005f) < .09f && Math.abs(pose.uniforms[6] - .005f) < .09f &&
                pose.uniforms[26] > .98f && pose.uniforms[27] > .98f,
            "Backward stop did not settle both shoes");

        float takeoff = runner.z, maxY = runner.y;
        runner.jump(0, 1);
        for (int i = 0; i < 144; i++) {
            drive(runner, 0, -1, 0);
            maxY = Math.max(maxY, runner.y);
            check(Math.abs(runner.heading) < .001f, "Backward jump changed heading");
        }
        check(runner.jumps == 1 && runner.grounded && maxY > 1.0f && runner.z > takeoff + 1.65f,
            "Backward jump lost height, momentum or landing");

        float reverseStart = runner.z;
        for (int i = 0; i < 360; i++) {
            drive(runner, 0, 1, 0);
            check(Math.abs(runner.heading) < .001f, "Forward input during backing spun the player");
        }
        check(runner.speed > 5f && runner.z < reverseStart - 8,
            "Forward speed after backward jump: " + runner.speed + ", displacement " + (runner.z - reverseStart));

        testAnalogAndLateral(world);
        float stair = testStairAndWall(world);
        System.out.printf(Locale.ROOT,
            "Backward running: %.3f m/s, %.3f m stop, %d toe strikes, %d planted frames, %.3f mm slide, %.2f m stair%n",
            pace, brakingDistance, toeStrikes, plantedFrames, largestSlide * 1000, stair);
    }

    private static void testAnalogAndLateral(World world) {
        float yaw = .8f;
        Runner slow = runnerAt(world, yaw);
        for (int i = 0; i < 240; i++) drive(slow, 0, -.5f, yaw);
        check(slow.speed > .95f && slow.speed < 1.05f && slow.z > 466 && slow.x < 78 &&
            Math.abs(slow.heading - yaw) < .001f && !slow.strideAir,
            "Backward analog walk did not respect camera, speed or footing");

        Runner lateral = runnerAt(world, yaw);
        for (int i = 0; i < 240; i++) drive(lateral, .8f, 0, yaw);
        check(lateral.x > 81 && lateral.z > 467 && Math.abs(lateral.heading - yaw - Math.PI / 2) < .01f,
            "Lateral stick behavior changed");
    }

    private static float testStairAndWall(World world) {
        float[] tread = {77, 466.5f, 81, 468.5f, .14f};
        float[] wall = {77, 471, 81, 472, 2f};
        System.arraycopy(tread, 0, world.supports[0], 0, tread.length);
        System.arraycopy(wall, 0, world.supports[1], 0, wall.length);
        Runner runner = runnerAt(world, 0);
        float highest = runner.y;
        for (int i = 0; i < 480; i++) {
            drive(runner, 0, -1, 0);
            highest = Math.max(highest, runner.y);
            check(runner.grounded && Math.abs(runner.heading) < .001f, "Backing over the tread lost ground or heading");
        }
        check(highest >= .139f && runner.z > 470.65f && runner.z < 470.721f && runner.speed == 0f,
            "Backward stair/wall collision: height " + highest + ", z " + runner.z + ", speed " + runner.speed);
        return highest;
    }

    private static Runner runnerAt(World world, float yaw) {
        Runner runner = new Runner(world);
        runner.x = 79;
        runner.z = 465;
        runner.y = world.floor(runner.x, runner.z);
        runner.heading = yaw;
        return runner;
    }

    private static void drive(Runner runner, float right, float forward, float yaw) {
        float c = (float) Math.cos(yaw), s = (float) Math.sin(yaw);
        runner.stepOnFoot(right * c + forward * s, right * s - forward * c, right, forward, DT);
    }

    private static void check(boolean value, String message) {
        if (!value) throw new AssertionError(message);
    }
}
