package ru.pearl.walk;

import android.content.Context;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;

/** Exercises the actual dry approach and the packaged fisherman animation. */
public final class CanalFishermanCheck {
    private static final float[][] APPROACH = {{-82.42f, 359.70f}, {-76.80f, 356f}, {-66.20f, 353f},
            {-60.40f, 351.16f}, {-54.30f, 349.40f}, {-40.90f, 349.55f}};

    private static void require(boolean condition, String message) {
        if (!condition) throw new AssertionError(message);
    }

    private static void reachPier(World world) throws Exception {
        WaterSystem water = new WaterSystem(world, world.waterData);
        Runner runner = new Runner(world);
        runner.x = -82.15f;
        runner.z = 364.20f;
        runner.y = world.floor(runner.x, runner.z);
        runner.grounded = true;
        CanalFisherman fisher = new CanalFisherman();
        require(!fisher.request(runner, true), "The action must stay hidden away from the pier");
        for (float[] point : APPROACH) {
            boolean arrived = false;
            for (int step = 0; step < 2_800; step++) {
                float dx = point[0] - runner.x, dz = point[1] - runner.z;
                float distance = (float) Math.hypot(dx, dz);
                if (distance < .16f) {
                    arrived = true;
                    break;
                }
                runner.step(dx / distance * .82f, dz / distance * .82f, 1f / 120f);
                require(!water.vehicleOverWater(runner.x, runner.z), "The approach must be dry end to end");
            }
            require(arrived, "Could not reach dry waypoint " + point[0] + ", " + point[1]);
        }
        require(CanalFisherman.inReach(runner) && !fisher.request(runner, false),
                "The fisherman is reachable on foot and does not interrupt another activity");
        require(fisher.request(runner, true) && !fisher.request(runner, true)
                        && CanalFisherman.ID.equals(fisher.poll()) && fisher.poll() == null,
                "One interaction opens one conversation");
        require(runner.vx == 0f && runner.vz == 0f, "The player remains at the interaction position");
        runner.y = 0f;
        require(!CanalFisherman.inReach(runner), "The action must not reach through the upper embankment");
    }

    private static float[] cap(BirthdayStageData.Frame frame) {
        for (int i = 0; i < frame.propCount; i++) {
            BirthdayStageData.Prop prop = frame.props[i];
            if (!paint(prop, 0x37535A)) continue;
            float[] a = prop.affine;
            float size2 = a[0] * a[0] + a[1] * a[1] + a[2] * a[2]
                    + a[4] * a[4] + a[5] * a[5] + a[6] * a[6]
                    + a[8] * a[8] + a[9] * a[9] + a[10] * a[10];
            if (size2 < .004f) return new float[] {a[3], a[7], a[11]};
        }
        return null;
    }

    private static boolean paint(BirthdayStageData.Prop prop, int rgb) {
        for (int channel = 0; channel < 3; channel++) {
            float expected = ((rgb >> (16 - 8 * channel)) & 255) / 255f;
            if (Math.abs(prop.rgba[channel] - expected) > .001f) return false;
        }
        return true;
    }

    private static List<float[]> tineTips(BirthdayStageData.Frame frame) {
        List<float[]> tips = new ArrayList<>(4);
        for (int i = 0; i < frame.propCount; i++) {
            BirthdayStageData.Prop prop = frame.props[i];
            if (!paint(prop, 0xC2D3D9)) continue;
            float[] a = prop.affine;
            double width = Math.hypot(Math.hypot(a[0], a[4]), a[8]);
            if (width > .009 && width < .014)
                tips.add(new float[] {a[3] + .5f * a[1], a[7] + .5f * a[5], a[11] + .5f * a[9]});
        }
        return tips;
    }

    private static float[] vestPad(BirthdayStageData.Frame frame) {
        for (int i = 0; i < frame.propCount; i++) {
            BirthdayStageData.Prop prop = frame.props[i];
            if (paint(prop, 0x988F6C)) return prop.affine;
        }
        throw new AssertionError("The clothed contact pad must be visible");
    }

    private static float coordinate(float[] point, float[] affine, int axis) {
        float x = affine[axis], y = affine[axis + 4], z = affine[axis + 8];
        return ((point[0] - affine[3]) * x + (point[1] - affine[7]) * y + (point[2] - affine[11]) * z)
                / (x * x + y * y + z * z);
    }

    private static double distance(float[] a, float[] b) {
        return Math.hypot(Math.hypot(a[0] - b[0], a[1] - b[1]), a[2] - b[2]);
    }

    private static List<float[]> contactFlecks(BirthdayStageData.Frame frame) {
        List<float[]> points = new ArrayList<>();
        for (int i = 0; i < frame.propCount; i++) {
            BirthdayStageData.Prop prop = frame.props[i];
            if (paint(prop, 0xA22939) || paint(prop, 0xC53643) || paint(prop, 0xD84F53)
                    || paint(prop, 0xAD2536) || paint(prop, 0xB83240) || paint(prop, 0x822C37)) {
                require(prop.rgba[3] > 0f && prop.rgba[3] < 1f, "Contact flecks should blend with the scene");
                points.add(new float[] {prop.affine[3], prop.affine[7], prop.affine[11]});
            }
        }
        return points;
    }

    private static void checkScene(World world) throws Exception {
        Path asset = Path.of("app/src/main/assets/story", CanalFisherman.ID + ".bin");
        require(Files.isRegularFile(asset), "The fisherman must be seated in a packaged game scene");
        BirthdayStageData data = BirthdayStageData.read(Files.newInputStream(asset));
        BirthdayStageData.Frame idle = data.sample(0f);
        require(data.duration() == CanalFisherman.DURATION && (idle.flags & BirthdayStageData.WORLD) != 0
                        && idle.npcCount == 1 && !idle.hero.present,
                "The optional scene keeps the real canal and Denis's position");
        float[] root = idle.npcs[0].pose;
        require(root[0] == CanalFisherman.X && root[1] == CanalFisherman.Y && root[2] == CanalFisherman.Z
                        && Math.abs(root[1] - world.floor(root[0], root[2])) < .008f
                        && Math.abs(root[5] - .34f) < .01f && cap(idle) == null,
                "The gameplay opening actor is seated on the dry landing, with the fork put away");
        float lastTap = 70f / 24f;
        for (float time : new float[] {46f / 24f, 58f / 24f, lastTap}) {
            List<float[]> windup = tineTips(data.sample(time - .16f));
            List<float[]> recoil = tineTips(data.sample(time + .17f));
            BirthdayStageData.Frame contact = data.sample(time);
            List<float[]> tips = tineTips(contact);
            float[] pad = vestPad(contact).clone(), handle = cap(contact);
            float leanAtContact = contact.npcs[0].pose[7];
            BirthdayStageData.Frame follow = data.sample(time + 1f / 24f);
            List<float[]> loweredTips = tineTips(follow);
            float[] loweredPad = vestPad(follow);
            require(windup.size() == 4 && tips.size() == 4 && recoil.size() == 4 && handle != null,
                    "Each fork tap keeps all four tines and the handle visible");
            require(loweredTips.size() == 4, "Follow-through keeps the entire fork visible");
            for (int i = 0; i < tips.size(); i++) {
                float[] tip = tips.get(i);
                require(Math.abs(coordinate(tip, pad, 0)) < .5f && Math.abs(coordinate(tip, pad, 1)) < .5f
                                && Math.abs(coordinate(tip, pad, 2) + .5f) < .16f,
                        "Each tine meets the exterior face of the clothed pad at " + time);
                require(coordinate(handle, pad, 2) < -3f && distance(windup.get(i), tip) > .055
                                && distance(recoil.get(i), tip) > .055,
                        "Each tap has room for the grip, a distinct approach and a distinct recoil");
                require(coordinate(loweredTips.get(i), loweredPad, 1) < coordinate(tip, pad, 1) - .16f
                                && Math.abs(coordinate(loweredTips.get(i), loweredPad, 2) + .5f) < .18f,
                        "The fork settles down along the vest during follow-through at " + time);
            }
            require(data.sample(time + .17f).npcs[0].pose[7] - leanAtContact > .055f,
                    "The torso should also recoil from each tap");
        }
        require(contactFlecks(data.sample(lastTap - .05f)).isEmpty(), "No flecks before the last contact");
        List<float[]> firstFlecks = contactFlecks(data.sample(lastTap));
        List<float[]> spreadFlecks = contactFlecks(data.sample(lastTap + .15f));
        require(firstFlecks.size() == 6 && spreadFlecks.size() == 6,
                "One brief effect should start exactly at the final contact");
        for (int i = 0; i < spreadFlecks.size(); i++)
            require(distance(firstFlecks.get(i), spreadFlecks.get(i)) > .040f,
                    "Contact particles should spread beyond their origin");
        require(contactFlecks(data.sample(lastTap + .39f)).isEmpty(), "The effect must clear during the reply");
        require(cap(data.sample(CanalFisherman.DURATION)) == null,
                "The fork is put back before returning to normal controls");
        LiveCutscene.Shot shot = LiveCutscene.Shot.forClip(CanalFisherman.ID);
        require(shot != null && shot.authored && shot.easterEgg() == EasterEggProgress.Egg.FISHERMAN,
                "The pier interaction opens the 3D scene for the fisherman Easter egg");
        LiveCutscene live = new LiveCutscene(shot, 0);
        live.followAudio();
        live.frameRendered();
        live.setAudioPosition(3_060);
        live.advance(.016f);
        require(live.caption() == null && CanalFisherman.mouth(live.seconds()) == 0f,
                "The caption and mouth should wait for the recorded voice onset");
        live.setAudioPosition(3_520);
        live.advance(.016f);
        require(CanalFisherman.CAPTION.equals(live.caption()) && CanalFisherman.mouth(live.seconds()) > .7f,
                "The requested line and mouth should be visible during the recorded reply");
        live.setAudioPosition(4_875);
        live.advance(.016f);
        require(live.caption() == null && CanalFisherman.mouth(live.seconds()) == 0f,
                "The caption and mouth should clear when the recorded reply is over");
    }

    public static void main(String[] args) throws Exception {
        World world = new World(new Context());
        reachPier(world);
        checkScene(world);
        System.out.println("Fisherman: dry approach, one action, vest contact, recoil, flecks and timed delivery passed.");
    }
}
