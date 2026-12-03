package ru.pearl.walk;

import android.content.Context;

public final class NpcWaterMobilityCheck {
    private static final float DT = 1f / 120f;
    private static final float[][] BAKED_WATER = {
            {756.538f, 275.325f}, {768f, 633f}, {322.010f, -345.435f},
            {-54f, -251f}, {-56.662f, 221.456f}
    };
    private static final float MOORING_X = -49.079f, MOORING_Z = 347.195f;

    private static void require(boolean condition, String message) {
        if (!condition) throw new AssertionError(message);
    }

    private static Runner atShore(World world, WaterSystem.ShoreTransition shore) {
        Runner runner = new Runner(world);
        runner.x = shore.landX;
        runner.y = shore.landY;
        runner.z = shore.landZ;
        return runner;
    }

    private static void steer(WaterSystem water, Runner runner, float x, float z) {
        float dx = x - runner.x, dz = z - runner.z;
        float divisor = Math.max(.36f, (float) Math.hypot(dx, dz));
        water.step(runner, dx / divisor, dz / divisor, DT);
    }

    private static void enterEveryBakedPolygon(World world) throws Exception {
        WaterSystem water = new WaterSystem(world, world.waterData);
        for (int index = 0; index < BAKED_WATER.length; index++) {
            float[] point = BAKED_WATER[index];
            World.Solid area = new World.Solid(world.waterData.getJSONArray("areas").getJSONArray(index));
            require(area.contains(point[0], point[1]), "Incorrect authored fixture for water body " + index);
            WaterSystem.ShoreTransition[] shores = water.residentShoreTransitions(point[0], point[1], 26f);
            require(shores.length > 0, "No safe entry was found for water body " + index);
            WaterSystem.ShoreTransition shore = shores[0];
            require(area.contains(shore.waterX, shore.waterZ) && !area.contains(shore.landX, shore.landZ),
                    "The shore search crossed into another water body");
            WaterSystem swimmer = water.residentSession();
            Runner runner = atShore(world, shore);
            require(swimmer.enterResidentWater(runner, shore), "Safe shore entry was rejected for water body " + index);
            for (int frame = 0; frame < 360 && !swimmer.swimming(); frame++) {
                float x = runner.x, y = runner.y, z = runner.z;
                steer(swimmer, runner, shore.waterX, shore.waterZ);
                require(Math.hypot(runner.x - x, runner.z - z) < .055f && Math.abs(runner.y - y) < .14f,
                        "The resident jumped to the water instead of following the bank");
            }
            require(swimmer.swimming() && !runner.grounded && area.contains(runner.x, runner.z) && !water.ownsRunner(),
                    "The resident did not reach its own swimming state in water body " + index);
            if (index == 4) {
                require(shore.canExit && swimmer.exitResidentWater(runner, shore),
                        "The low Matisov bank offered no climb");
                for (int frame = 0; frame < 240 && swimmer.ownsRunner(); frame++) {
                    steer(swimmer, runner, shore.landX, shore.landZ);
                }
                require(runner.grounded && !swimmer.ownsRunner()
                                && Math.hypot(runner.x - shore.landX, runner.z - shore.landZ) < .04,
                        "The resident failed to climb back onto the low bank");
            } else {
                require(!shore.canExit && !swimmer.exitResidentWater(runner, shore),
                        "The resident pulled through a high embankment");
                int frame = 0;
                for (; frame < 2080 && swimmer.ownsRunner(); frame++) {
                    steer(swimmer, runner, shore.landX, shore.landZ);
                }
                require(frame > 1980 && runner.grounded && !swimmer.ownsRunner()
                                && Math.hypot(runner.x - shore.landX, runner.z - shore.landZ) < 1.5,
                        "Exhaustion did not release the swimmer at the same high bank");
            }
        }
        System.out.println("Resident swimmers entered all five baked water bodies and climbed the low Matisov bank.");
    }

    private static WaterSystem.ShoreTransition plazaRamp(WaterSystem water) {
        for (WaterSystem.ShoreTransition shore : water.residentShoreTransitions(MOORING_X, MOORING_Z, 5f)) {
            if (shore.canExit && Math.hypot(shore.waterX - shore.landX, shore.waterZ - shore.landZ) > 3f) return shore;
        }
        throw new AssertionError("Could not find the baked Plaza ramp");
    }

    private static void stagePlayerInWater(WaterSystem water, Runner player) {
        float[] saved = water.snapshot();
        saved[1] = 2; // The existing swimmer checkpoint format.
        saved[2] = -46.62f;
        saved[3] = 340.12f;
        saved[4] = water.level() - .78f;
        saved[12] = 1f;
        require(water.restore(saved, player), "Could not restore player swimmer near the eastern SUP");
        require(water.action(player) == WaterSystem.Action.MOUNT, "Player swimmer could not reach the eastern SUP");
    }

    private static void sharedPaddleboard(World world) throws Exception {
        boolean[] blockedRamp = {false};
        WaterSystem water = new WaterSystem(world, world.waterData,
                (x, z, radius, floor) -> blockedRamp[0] && Math.hypot(x - MOORING_X, z - MOORING_Z) < .5);
        WaterSystem first = water.residentSession(), second = water.residentSession();
        Runner player = new Runner(world);
        stagePlayerInWater(water, player);
        float[] stillSwimming = water.snapshot();
        WaterSystem.Board sup = water.board(0);
        require(first.board(0) == sup && second.board(0) == sup && first != second,
                "Residents need independent swim state and the same live SUP");
        require(first.npcBoardCandidate(sup.x, sup.z, 2f) == 0 && first.reserveBoard(0),
                "A resident failed to reserve the nearest free SUP");
        require(!water.residentHoldsPaddle(0), "A reservation hid the unused board paddle");
        require(!second.reserveBoard(0) && second.npcBoardCandidate(sup.x, sup.z, 2f) == -1
                        && !water.interactBoard(player, 0),
                "Two characters could claim the same SUP");
        require(!second.reserveBoard(water.boardCount()), "A resident reserved Denis's rowboat");

        WaterSystem.ShoreTransition ramp = plazaRamp(water);
        Runner resident = atShore(world, ramp);
        require(first.enterResidentWater(resident, ramp), "The resident could not use the player ramp");
        for (int frame = 0; frame < 780 && !first.swimming(); frame++) {
            steer(first, resident, ramp.waterX, ramp.waterZ);
        }
        require(first.swimming(), "The planner's ramp entry waypoint did not reach open water");
        boolean boarded = false;
        for (int frame = 0; frame < 660 && !boarded; frame++) {
            steer(first, resident, -46.37f, 340.38f);
            boarded = first.interactBoard(resident, 0);
        }
        require(boarded && first.activeBoard() == 0 && water.activeBoard() == -1 && second.activeBoard() == -1,
                "The resident could not board its reserved SUP from the water");
        float beforeZ = sup.z;
        for (int frame = 0; frame < 300; frame++) {
            water.step(player, 0f, 0f, DT);
            first.step(resident, 0f, -1f, DT);
        }
        require(water.residentHoldsPaddle(0) && sup.z < beforeZ - 1.5f
                        && Math.hypot(resident.x - sup.x, resident.z - sup.z) < .015
                        && Math.abs(resident.y - sup.y - sup.deck) < .02,
                "The rider and the renderer did not move together on the shared SUP");
        for (int frame = 0; frame < 360; frame++) {
            water.step(player, 0f, 0f, DT);
            first.step(resident, 0f, 0f, DT);
        }
        blockedRamp[0] = true;
        require(!first.dismountResident(resident, ramp) && first.activeBoard() == 0,
                "The resident committed the dismount toward a blocked dry landing");
        blockedRamp[0] = false;
        require(first.dismountResident(resident, ramp), "The clear ramp could not be used to dismount");
        require(first.poseBoard() == 0 && first.activeBoard() == -1 && !water.residentHoldsPaddle(0)
                        && !second.reserveBoard(0),
                "The board became available before the resident cleared the hull");
        for (int frame = 0; frame < 1750 && first.ownsRunner(); frame++) {
            boolean canWalkToDry = first.poseBoard() < 0 && first.exitResidentWater(resident, ramp);
            if (canWalkToDry || first.wading()) steer(first, resident, ramp.landX, ramp.landZ);
            else steer(first, resident, ramp.waterX, ramp.waterZ);
        }
        require(!first.ownsRunner() && resident.grounded
                        && Math.hypot(resident.x - ramp.landX, resident.z - ramp.landZ) < 1.1,
                "The resident failed to swim and wade from the SUP back onto the ramp");
        require(second.reserveBoard(0), "The SUP remained reserved after the rider dismounted");
        second.releaseBoardReservation();
        require(first.reserveBoard(0), "Cancelling a reservation left a stale board owner");
        require(!water.restore(new float[0], player) && !second.reserveBoard(0),
                "An invalid player checkpoint freed a live resident reservation");
        require(water.restore(stillSwimming, player) && second.reserveBoard(0),
                "Restoring a valid checkpoint kept a stale resident reservation");
        second.resetResident();
        require(first.reserveBoard(0), "Resetting a resident kept its board reserved");
        first.resetResident();
        System.out.println("Shared SUP approached, boarded, paddled, dismounted, returned dry and released.");
    }

    public static void main(String[] args) throws Exception {
        World world = new World(new Context());
        enterEveryBakedPolygon(world);
        sharedPaddleboard(world);
    }
}
