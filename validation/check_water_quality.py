"""Run the canal route against the packaged map with JDK 17, without Gradle."""

import hashlib
import os
from pathlib import Path
import shutil
import subprocess
import sys
import tempfile
import urllib.request


ROOT = Path(__file__).resolve().parents[1]
JAVA = ROOT / 'app/src/main/java/ru/pearl/walk'
SOURCES = [
    'World.java', 'IndoorSupport.java', 'GroundRelief.java', 'Runner.java', 'FenceClimb.java',
    'StrideDynamics.java', 'FootPlacement.java', 'GaitPose.java', 'RideSystem.java', 'BikeRig.java',
    'WaterSystem.java', 'SwimPose.java', 'BoatDialogue.java',
]
JSON_URL = 'https://repo.maven.apache.org/maven2/org/json/json/20240303/json-20240303.jar'
JSON_SHA256 = '3cf6cd6892e32e2b4c1c39e0f52f5248a2f5b37646fdfbb79a66b46b618414ed'

TEST = r'''
package ru.pearl.walk;

import android.content.Context;
import org.json.JSONArray;
import org.json.JSONObject;

public final class WaterQualityCheck {
    private static final float DT = 1f / 120f;
    private static final float[][] STREET = {
        {-48, 477}, {-24, 470}, {88, 470}, {89, 469}, {90, 463}, {91, 436},
        {91, 373}, {8, 369}, {-15.5f, 365},
        // The upper terrace has a continuous guardrail. Use the mapped east flight.
        {-15.5f, 361.381f}, {-27.4f, 361.381f}, {-49.08f, 361.381f}
    };

    private final World world;
    private final JSONObject data;
    private final WaterSystem water;
    private final Runner runner;
    private final RideSystem rides;
    private final float edgeX, edgeZ, dryZ, wetZ;

    private WaterQualityCheck(World world) throws Exception {
        this(world, world.waterData);
    }

    private WaterQualityCheck(World world, JSONObject data) throws Exception {
        this.world = world;
        this.data = data;
        require(data != null, "the packaged map must contain water metadata");
        water = new WaterSystem(world, data);
        runner = new Runner(world);
        rides = new RideSystem(world);
        JSONObject access = data.getJSONArray("access").getJSONObject(0);
        JSONArray edge = access.getJSONArray("edge");
        edgeX = (float) edge.getDouble(0);
        edgeZ = (float) edge.getDouble(1);
        dryZ = (float) access.getJSONArray("dry").getDouble(1);
        wetZ = (float) access.getJSONArray("wet").getDouble(1);
    }

    private static void require(boolean condition, String message) {
        if (!condition) throw new AssertionError(message);
    }

    private void step(float dx, float dz) {
        boolean wasWater = water.ownsRunner();
        if (water.step(runner, dx, dz, DT)) {
            if (!wasWater && water.ownsRunner()) runner.clearBufferedJump();
        } else {
            float x = runner.x, z = runner.z;
            runner.step(dx, dz, DT);
            rides.guardWalker(runner, x, z);
        }
        require(Float.isFinite(runner.y), "nonfinite height");
    }

    private void aim(float x, float z, float power) {
        float dx = x - runner.x, dz = z - runner.z;
        float distance = (float) Math.hypot(dx, dz);
        if (distance < .001f) step(0, 0);
        else step(dx * power / distance, dz * power / distance);
    }

    private void approach(float x, float z, float tolerance, int frames) {
        for (int i = 0; i < frames; ++i) {
            float distance = (float) Math.hypot(x - runner.x, z - runner.z);
            if (distance <= tolerance) return;
            aim(x, z, Math.min(.82f, .13f + .70f * distance));
        }
        throw new AssertionError("route stalled at " + runner.x + "," + runner.z
                + " towards " + x + "," + z);
    }

    private void enter() {
        require(water.boardCount() == 2, "two SUP");
        for (float[] point : STREET) approach(point[0], point[1], .16f, 22000);
        require(runner.grounded && !runner.fallen && runner.y < -1.5f, "east flight to the lower landing");
        for (int i = 0; i < 3600 && (!water.swimming() || runner.z > wetZ - .65f); ++i) {
            float previousY = runner.y;
            float previousX = runner.x, previousZ = runner.z;
            aim(edgeX, wetZ - 2.5f, .60f);
            require(Math.abs(runner.y - previousY) < .18f
                    && Math.hypot(runner.x - previousX, runner.z - previousZ) < .08f,
                    "water entry must move continuously");
        }
        require(water.swimming() && runner.y < water.level(), "street to open water at "
                + runner.x + "," + runner.y + "," + runner.z);
        require(!water.cameraSolid(runner.x, runner.z, .12f), "water cannot block its own camera");
        System.out.println("East staircase to the pier and continuous entry into the canal passed");
    }

    private void boardAndReturn(int index, float[] swimming) throws Exception {
        require(water.restore(swimming, runner), "restore before SUP " + index);
        WaterSystem.Board board = water.board(index);
        float startX = board.x, startZ = board.z;
        for (int i = 0; i < 2200 && water.action(runner) != WaterSystem.Action.MOUNT; ++i)
            aim(startX, startZ, .83f);
        require(water.interact(runner) && water.activeBoard() == index, "board " + index);
        int savedDuringMount = 0;
        for (int i = 0; i < 150 && water.boardWeight() < 1; ++i) {
            require(water.action(runner) != WaterSystem.Action.DISMOUNT, "exit during boarding");
            step(0, 0);
            if (board.gapSquared(runner.x, runner.z) < .0001f)
                require(runner.y >= board.y + .079f, "boarding crosses below hull on SUP " + index);
            if (i % 11 == 0 && water.boardWeight() < 1) {
                WaterSystem restored = new WaterSystem(world, data);
                Runner position = new Runner(world);
                require(restored.restore(water.snapshot(), position), "boarding restore");
                require(restored.activeBoard() == index && Math.abs(restored.boardWeight() - water.boardWeight()) < .0001f,
                        "boarding progress must survive restore");
                require(Math.hypot(position.x - runner.x, position.z - runner.z) < .002f
                        && Math.abs(position.y - runner.y) < .002f, "boarding restore moved the player");
                ++savedDuringMount;
            }
        }
        require(savedDuringMount >= 4 && water.boardWeight() == 1, "seat reached");
        for (int i = 0; i < 480; ++i) step(0, -1);
        require(Math.hypot(board.x - startX, board.z - startZ) > 4, "board did not travel");
        require(!water.interact(runner), "exit allowed at speed");
        approach(startX, startZ, 2.3f, 3600);
        for (int i = 0; i < 900 && water.action(runner) != WaterSystem.Action.DISMOUNT; ++i) step(0, 0);
        require(water.interact(runner), "no safe dismount");
        for (int i = 0; i < 140 && water.boardWeight() > 0; ++i) {
            step(0, 0);
            if (board.gapSquared(runner.x, runner.z) < .0001f)
                require(runner.y >= board.y + .015f, "dismount crosses below hull on SUP " + index);
        }
        require(!water.riding() && water.boardWeight() == 0, "still on the board");
        approach(edgeX, wetZ - .9f, .25f, 4000);
        require(water.ownsRunner(), "canal route used a rescue instead of swimming");
        for (int i = 0; i < 2400 && water.ownsRunner(); ++i) {
            float y = runner.y;
            aim(edgeX, dryZ + 1.5f, .75f);
            require(Math.abs(runner.y - y) < .15f, "return jumped up to the shore");
        }
        require(world.walkable(runner.x, runner.z) && runner.z >= edgeZ + .28f && !water.ownsRunner(),
                "no return via the access");
        System.out.println("SUP " + index + ": boarding, " + savedDuringMount + " restores, ride, dismount, shore");
    }

    private void bowBoarding(float[] swimming) {
        WaterSystem.Board board = water.board(0);
        float[] save = swimming.clone();
        // Approach the high touring bow facing the board, almost at collision distance.
        float distance = 1.55f + .282f;
        float c = (float) Math.cos(board.heading), s = (float) Math.sin(board.heading);
        save[2] = board.x + s * distance;
        save[3] = board.z - c * distance;
        save[4] = water.level() - .80f;
        save[5] = board.heading + (float) Math.PI;
        save[6] = save[7] = save[8] = 0;
        save[12] = 1;
        save[13] = save[14] = 0;
        require(water.restore(save, runner) && water.interact(runner) && water.activeBoard() == 0, "bow approach");

        SwimPose pose = new SwimPose();
        float[] land = new float[32];
        land[0] = .114f;
        land[4] = -.114f;
        land[1] = land[5] = .108f;
        land[2] = land[6] = .005f;
        for (int tick = 0; tick < 120 && water.boardWeight() < 1; ++tick) {
            step(0, 0);
            pose.update(water, runner, DT, land);
            checkBowSoles(board, pose, c, s);
        }
        require(water.boardWeight() == 1, "bow boarding did not finish");
    }

    private void checkBowSoles(WaterSystem.Board board, SwimPose pose, float c, float s) {
        double originX = c * (runner.x - board.x) + s * (runner.z - board.z);
        double originZ = -s * (runner.x - board.x) + c * (runner.z - board.z);
        double heading = runner.heading - board.heading;
        double scale = 1.82 / (1243 - 16);
        for (int foot = 0; foot <= 4; foot += 4) {
            int side = foot == 0 ? 1 : -1;
            float[] rig = pose.uniforms;
            for (int sample = 0; sample < 32; ++sample) {
                // Outsole ring from photohuman.py, with the shoe and water transforms from world.vert.
                double angle = sample * Math.PI / 16 - Math.PI / 2;
                double shoeX = (side * 86 - 33 * Math.sin(angle)) * scale - side * .114;
                double shoeY = 2 * scale - .108;
                double shoeZ = (-35 - 75 * Math.cos(angle)) * scale - .005;
                double p = rig[foot + 3], yaw = rig[24 + foot / 4];
                double y = rotatedFirst(shoeY, shoeZ, p) + rig[foot + 1] - .90;
                double z = rotatedSecond(shoeY, shoeZ, p);
                double x = rotatedFirst(shoeX, z, yaw) + rig[foot];
                z = rotatedSecond(shoeX, z, yaw) + rig[foot + 2];
                double footY = rotatedFirst(y, z, pose.pitch()) + .90 + pose.lift() + runner.y - board.y;
                z = rotatedSecond(y, z, pose.pitch());
                double footX = rotatedFirst(x, z, heading) + originX;
                double footZ = rotatedSecond(x, z, heading) + originZ;
                // This narrow volume is inside the touring hull nose, including its raised deck.
                boolean inNose = Math.abs(footX) < .033 && footZ > -1.55 && footZ < -1.45;
                require(!inNose || footY < .019 || footY > .12, "rendered sole inside the touring bow");
            }
        }
    }

    private static double rotatedFirst(double a, double b, double angle) {
        return a * Math.cos(angle) - b * Math.sin(angle);
    }

    private static double rotatedSecond(double a, double b, double angle) {
        return a * Math.sin(angle) + b * Math.cos(angle);
    }

    private void fatigueAndDrying(float[] swimming) throws Exception {
        require(water.restore(swimming, runner), "restore for fatigue");
        int i = 0;
        while (i++ < 4200 && water.ownsRunner()) step(0, -1);
        require(i > 600 && i < 3000 && !water.ownsRunner() && world.walkable(runner.x, runner.z),
                "fatigue failed to return on foot");
        float clothes = water.clothingWet(), hair = water.hairWet();
        require(clothes > .7f && hair > .08f, "swimming should wet both materials");
        for (int t = 0; t < 120; ++t) {
            step(0, -1);
            require(!water.ownsRunner(), "held input after rescue re-entered the water");
        }
        for (int t = 0; t < 2400; ++t) step(0, 0);
        require(water.clothingWet() < clothes && water.hairWet() / hair < water.clothingWet() / clothes,
                "hair and textile should dry at separate rates");
        float[] malformed = swimming.clone();
        malformed[0] = Float.NaN;
        require(!water.restore(malformed, runner) && !water.ownsRunner(), "bad save changed the position");
        require(!new WaterSystem(world, null).step(runner, 0, -1, DT), "old maps must remain walkable");
    }

    private void barrier() {
        runner.x = edgeX + 6f;
        runner.z = dryZ;
        runner.y = world.floor(runner.x, runner.z);
        require(world.walkable(runner.x, runner.z), "off-axis probe not on land");
        for (int i = 0; i < 420; ++i) {
            step(0, -.62f);
            require(!water.ownsRunner(), "access opened outside the ramp");
        }
        require(runner.z > edgeZ && world.walkable(runner.x, runner.z), "shore barrier outside ramp");
    }

    public static void main(String[] args) throws Exception {
        World world = new World(new Context());
        WaterQualityCheck check = new WaterQualityCheck(world);
        check.enter();
        float[] swimming = check.water.snapshot();
        check.boardAndReturn(0, swimming);
        check.boardAndReturn(1, swimming);
        check.bowBoarding(swimming);
        check.fatigueAndDrying(swimming);
        JSONObject legacy = new JSONObject(world.waterData.toString());
        if (legacy.has("surfaceAreas")) {
            legacy.put("areas", legacy.remove("surfaceAreas"));
            if (legacy.has("surfaceShoreGuards")) legacy.put("shoreGuards", legacy.remove("surfaceShoreGuards"));
        }
        new WaterQualityCheck(world, legacy).barrier();
        System.out.println("Canal route, legacy off-axis barrier, fatigue and separate drying passed");
    }
}
'''


def jdk(tool):
    java_home = os.environ.get('JAVA_HOME')
    if java_home:
        return str(Path(java_home) / 'bin' / (tool + '.exe' if os.name == 'nt' else tool))
    return shutil.which(tool) or tool


def main():
    with tempfile.TemporaryDirectory() as scratch:
        tmp = Path(scratch)
        json_jar = Path(sys.argv[1]).resolve() if len(sys.argv) > 1 else tmp / 'json.jar'
        if len(sys.argv) == 1:
            urllib.request.urlretrieve(JSON_URL, json_jar)
        if hashlib.sha256(json_jar.read_bytes()).hexdigest() != JSON_SHA256:
            raise ValueError('Expected org.json:json:20240303')
        source = tmp / 'WaterQualityCheck.java'
        source.write_text(TEST, encoding='utf-8')
        stubs = sorted((ROOT / 'validation/android').rglob('*.java'))
        subprocess.run([jdk('javac'), '-encoding', 'UTF-8', '-cp', str(json_jar), '-d', str(tmp),
                        *map(str, stubs), *(str(JAVA / path) for path in SOURCES), str(source)],
                       cwd=ROOT, check=True)
        subprocess.run([jdk('java'), '-cp', os.pathsep.join((str(tmp), str(json_jar))),
                        'ru.pearl.walk.WaterQualityCheck'], cwd=ROOT, check=True)


if __name__ == '__main__':
    main()
