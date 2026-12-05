package ru.pearl.walk;

/** Mark uses the same actor from the park chase through the companion and riding states. */
final class MarkEncounter {
    static final float[][][] ROUTES = {
            {{166.40f, 382.90f}, {162.67f, 382.92f}, {162.55f, 393.85f}, {162.75f, 399.45f},
             {167.8f, 400.54f}, {175.5f, 400.45f}},
            {{175.5f, 400.45f}, {189.0f, 400.5f}, {192.2f, 400.6f}, {193.0f, 391.0f},
             {193.1f, 383.6f}, {183.5f, 382.9f}}
    };
    static final String MOUNT = "Сесть на Марка", DISMOUNT = "Слезть с Марка";
    private static final float CATCH_DISTANCE = 1.6f, MOUNT_DISTANCE = 1.85f;
    private static final float MOUNT_SCALE = 1.52f;
    private static final float REAR_SEAT = .64f, BOARD_SECONDS = .96f;
    private static final float CARRY_SCALE = .93f, CARRY_IN = .20f, CARRY_OUT = .24f;
    private static final float CARRY_X = .47f, CARRY_Y = .55f, CARRY_Z = -.075f;
    private static final float[] FOOTPRINT = {-.72f, .68f};
    private static final float[] SIDE_ANGLES = {(float) Math.PI / 2f, -(float) Math.PI / 2f, (float) Math.PI};

    private final NpcSystem cast;
    private final World.Contact collision = new World.Contact();
    private final float[] riderPose = new float[32];
    private int markId = -1, guestId = -1, nextPoint = 1;
    private boolean riding, webCarry;
    private float carryBlend, webAimX, webAimY = 1f, webAimZ;
    private float boardTime, boardX, boardY, boardZ, boardHeading;

    MarkEncounter(NpcSystem cast) { this.cast = cast; }

    NpcSystem.Actor actor() { return cast.find(markId); }
    NpcSystem.Actor guest() { return cast.find(guestId); }
    boolean riding() { return riding; }
    boolean carryingOnWeb() { return webCarry; }

    float guestSeat(NpcSystem.Actor actor) {
        return riding && actor.id == guestId ? ease(boardTime / BOARD_SECONDS) : 0f;
    }

    void reset() {
        releaseGuest();
        cast.removeStoryActor(markId);
        markId = -1;
        nextPoint = 1;
        riding = webCarry = false;
        carryBlend = 0f;
    }

    void startNextRun() { nextPoint = 1; }
    void stopRiding() {
        riding = webCarry = false;
        carryBlend = 0f;
        boardTime = 0f;
        NpcSystem.Actor guest = guest();
        if (guest != null) guest.storyOnMark = false;
        NpcSystem.Actor dog = actor();
        if (dog != null) {
            dog.storyDogMounted = false;
            dog.storyDogAir = 0f;
            if (dog.storyDogCarry > 0f) dog.storyDogScale = MOUNT_SCALE;
            dog.storyDogCarry = 0f;
            cast.stopStoryActor(dog);
        }
    }

    static float[] bondPlace() {
        float[][] route = ROUTES[ROUTES.length - 1];
        return route[route.length - 1];
    }

    private NpcSystem.Actor spawn(float x, float z, float heading) {
        markId = cast.spawn(NpcSystem.Kind.STORY, x, z, heading, BirthdayScenario.MARK_APPEARANCE);
        NpcSystem.Actor dog = actor();
        if (dog != null) dog.storyDog = true;
        return dog;
    }

    void waitAtPark(Runner runner, float[] spot) {
        if (actor() == null && Math.hypot(runner.x - spot[0], runner.z - spot[1]) < 58f)
            spawn(spot[0], spot[1], .2f);
    }

    void pursue(float dt, Runner runner, int leg, boolean onFoot) {
        float[][] route = ROUTES[leg];
        waitAtPark(runner, route[0]);
        NpcSystem.Actor dog = actor();
        if (dog == null) return;
        float distance = distance(runner, dog);
        // Mark looks back and waits if Denis falls behind, then takes off again.
        if (!onFoot || Math.abs(runner.y - dog.y) > .65f || distance > 10.8f || nextPoint == route.length) {
            cast.stopStoryActor(dog);
            if (onFoot && distance > .5f && distance < 24f) turnToward(dog, runner.x, runner.z, dt);
            return;
        }
        float[] next = route[nextPoint];
        float pace = nextPoint == route.length - 1 ? 2.2f : 3.65f + leg * .20f;
        if (distance > 7f) pace *= .68f;
        if (cast.moveStoryActor(dog, next[0], next[1], pace, dt, runner)) nextPoint++;
    }

    boolean canCatch(Runner runner, int leg) {
        return nextPoint >= ROUTES[leg].length - 1 && cast.storyActorInReach(actor(), runner, CATCH_DISTANCE);
    }

    float[] snapshotChase() {
        NpcSystem.Actor dog = actor();
        return dog == null ? null : new float[]{dog.x, dog.z, dog.heading, nextPoint};
    }

    void restoreChase(float[] saved, int leg) {
        if (saved == null || saved.length != 4 || actor() != null) return;
        for (float value : saved) if (!Float.isFinite(value)) return;
        int point = (int) saved[3];
        float[][] route = ROUTES[leg];
        if (point != saved[3] || point < 1 || point > route.length) return;
        float[] last = route[point - 1], next = route[Math.min(point, route.length - 1)];
        if (Math.hypot(saved[0] - last[0], saved[1] - last[1]) > Math.hypot(next[0] - last[0], next[1] - last[1]) + 4f) return;
        if (spawn(saved[0], saved[1], saved[2]) != null) nextPoint = point;
    }

    void bond(Runner runner) {
        waitAtPark(runner, bondPlace());
        NpcSystem.Actor dog = actor();
        if (dog != null) cast.stopStoryActor(dog);
    }

    void direct(LiveCutscene shot, Runner runner, float dt) {
        NpcSystem.Actor dog = actor();
        if (dog == null) return;
        if (shot.shot == LiveCutscene.Shot.MARK_MEET) {
            float[] exit = ROUTES[0][1];
            if (shot.position() >= 2300) turnToward(dog, exit[0], exit[1], dt);
            else turnToward(dog, runner.x, runner.z, dt);
        } else {
            float trust = shot.markTrust();
            dog.storyDogScale = 1f + (MOUNT_SCALE - 1f) * trust;
            double heading = Math.atan2(dog.x - runner.x, runner.z - dog.z);
            double turn = (heading + Math.PI * (1.0 - .46 * trust)) - dog.heading;
            dog.heading += (float) Math.IEEEremainder(turn, 2 * Math.PI) * Math.min(1f, 4f * dt);
            runner.heading += (float) Math.IEEEremainder(heading - runner.heading, 2 * Math.PI) * Math.min(1f, 3f * dt);
        }
    }

    void stageForHandoff(float x, float z, float heading) {
        if (riding) return;
        NpcSystem.Actor dog = actor();
        if (dog == null) dog = spawn(x, z, heading);
        else if (!cast.placeStoryActor(dog, x, z, heading)) return;
        if (dog != null) dog.storyDogScale = MOUNT_SCALE;
    }

    void takeGuest(NpcSystem.Actor guest) {
        if (guest != null && guestId < 0) guestId = guest.id;
    }

    void releaseGuest() {
        cast.removeStoryActor(guestId);
        guestId = -1;
        boardTime = 0f;
    }

    void prepareDeparture(Runner runner, RideSystem rides, WaterSystem water, float dt) {
        if (riding) return;
        NpcSystem.Actor dog = actor();
        if (!canMount(runner) || !clearRide(runner.world, rides, water, dog.x, dog.y, dog.z, dog.heading)) {
            for (float side : SIDE_ANGLES) {
                float direction = runner.heading + side;
                float x = runner.x + 1.32f * (float) Math.sin(direction);
                float z = runner.z - 1.32f * (float) Math.cos(direction);
                float y = runner.world.floorNear(x, z, runner.y);
                if (Math.abs(y - runner.y) > .18f || !clearRide(runner.world, rides, water, x, y, z, runner.heading)
                        || !clearTransfer(runner, rides, water, x, y, z)) continue;
                if (dog == null) dog = spawn(x, z, runner.heading);
                else cast.moveStoryActor(dog, x, z, 2.6f, dt, runner);
                if (dog != null) break;
            }
        }
        if (dog != null) {
            dog.storyDogScale = MOUNT_SCALE;
            NpcSystem.Actor guest = guest();
            if (guest != null) approachSaddle(guest, dog, runner, dt);
        }
    }

    void updateGuest(Runner runner, RideSystem rides, WaterSystem water, float dt, boolean follow) {
        updateGuest(runner, rides, water, dt, follow, 0);
    }

    void updateGrishaGuest(Runner runner, RideSystem rides, WaterSystem water, float dt,
                           boolean follow, NpcSystem.Actor landingActor) {
        NpcSystem.Actor passenger = guest();
        if (passenger != null && passenger.appearance != NpcSystem.GRISHA_APPEARANCE) releaseGuest();
        if (guest() == null) {
            guestId = -1;
            takeGuest(landingActor);
        }
        updateGuest(runner, rides, water, dt, follow, NpcSystem.GRISHA_APPEARANCE);
    }

    private void updateGuest(Runner runner, RideSystem rides, WaterSystem water, float dt,
                             boolean follow, int appearance) {
        NpcSystem.Actor guest = guest();
        if (riding) {
            if (guest == null || !guest.storyOnMark) return;
            boardTime = Math.min(BOARD_SECONDS, boardTime + dt);
            float blend = guestSeat(guest);
            float s = (float) Math.sin(runner.heading), c = (float) Math.cos(runner.heading);
            guest.x = boardX + (runner.x - s * REAR_SEAT - boardX) * blend;
            guest.y = boardY + (runner.y + saddleBounce(runner) - boardY) * blend
                    + .25f * (float) Math.sin(Math.PI * blend);
            guest.z = boardZ + (runner.z + c * REAR_SEAT - boardZ) * blend;
            guest.heading = boardHeading + (float) Math.IEEEremainder(runner.heading - boardHeading, 2 * Math.PI) * blend;
            return;
        }
        if (!follow || !runner.grounded || runner.fallen) return;
        if (guest != null && (distance(runner, guest) > 28f || Math.abs(runner.y - guest.y) > 1.6f)) {
            releaseGuest();
            guest = null;
        }
        if (guest == null) {
            for (float side : SIDE_ANGLES) {
                float direction = runner.heading + side;
                float x = runner.x + 1.65f * (float) Math.sin(direction);
                float z = runner.z - 1.65f * (float) Math.cos(direction);
                float y = runner.world.floorNear(x, z, runner.y);
                if (Math.abs(y - runner.y) > .25f || !clearTransfer(runner, rides, water, x, y, z)) continue;
                guestId = cast.spawn(NpcSystem.Kind.STORY, x, z, runner.heading, appearance);
                guest = guest();
                if (guest != null) {
                    if (appearance == 0) guest.storySpectator = VladCrowd.GUEST;
                    break;
                }
            }
        }
        if (guest == null) return;
        NpcSystem.Actor dog = actor();
        if (dog != null && distance(runner, dog) < 2.65f) {
            approachSaddle(guest, dog, runner, dt);
            return;
        }
        float behindX = runner.x - 1.42f * (float) Math.sin(runner.heading);
        float behindZ = runner.z + 1.42f * (float) Math.cos(runner.heading);
        cast.moveStoryActor(guest, behindX, behindZ, Math.max(1.8f, runner.speed + .36f), dt, runner);
    }

    private void approachSaddle(NpcSystem.Actor guest, NpcSystem.Actor dog, Runner runner, float dt) {
        float s = (float) Math.sin(dog.heading), c = (float) Math.cos(dog.heading);
        float side = (guest.x - dog.x) * c + (guest.z - dog.z) * s >= 0f ? 1f : -1f;
        float x = dog.x - .41f * s + side * .95f * c;
        float z = dog.z + .41f * c + side * .95f * s;
        cast.moveStoryActor(guest, x, z, 2.28f, dt, runner);
    }

    void follow(float dt, Runner runner, boolean onFoot) {
        if (riding || !onFoot) return;
        NpcSystem.Actor dog = actor();
        if (dog != null && (distance(runner, dog) > 28f || Math.abs(runner.y - dog.y) > 2f)) {
            cast.removeStoryActor(markId);
            markId = -1;
            dog = null;
        }
        if (dog == null && runner.grounded && !runner.world.interiorAt(runner.x, runner.z)) {
            for (float side : SIDE_ANGLES) {
                float heading = runner.heading + side;
                dog = spawn(runner.x + 1.55f * (float) Math.sin(heading),
                            runner.z - 1.55f * (float) Math.cos(heading), runner.heading);
                if (dog != null) break;
            }
        }
        if (dog == null) return;
        dog.storyDogScale = MOUNT_SCALE;
        if (distance(runner, dog) <= 2.15f || Math.abs(runner.y - dog.y) > .45f) {
            cast.stopStoryActor(dog);
            return;
        }
        float behindX = runner.x - 1.35f * (float) Math.sin(runner.heading);
        float behindZ = runner.z + 1.35f * (float) Math.cos(runner.heading);
        cast.moveStoryActor(dog, behindX, behindZ, Math.max(1.72f, Math.min(5.25f, runner.speed + .55f)), dt, runner);
    }

    boolean canMount(Runner runner) {
        return runner.grounded && !runner.fallen && !runner.climb.active()
                && cast.storyActorInReach(actor(), runner, MOUNT_DISTANCE);
    }

    boolean mount(Runner runner, RideSystem rides, WaterSystem water) {
        return mount(runner, rides, water, false);
    }

    boolean mount(Runner runner, RideSystem rides, WaterSystem water, boolean withGrisha) {
        if (riding || !canMount(runner)) return false;
        NpcSystem.Actor dog = actor();
        if (!clearTransfer(runner, rides, water, dog.x, dog.y, dog.z)
                || !clearRide(runner.world, rides, water, dog.x, dog.y, dog.z, dog.heading)) return false;
        NpcSystem.Actor guest = guest();
        if (withGrisha && (guest == null || guest.appearance != NpcSystem.GRISHA_APPEARANCE)) return false;
        if (guest != null) {
            if (Math.abs(guest.y - dog.y) > .25f || Math.hypot(guest.x - dog.x, guest.z - dog.z) > 1.82f
                    || guest.reactingToImpact() || !clearTransfer(runner.world, rides, water,
                    guest.x, guest.y, guest.z, dog.x, dog.y, dog.z)) return false;
            cast.stopStoryActor(guest);
            guest.storyCheer = 0f;
            guest.storyOnMark = true;
            boardTime = 0f;
            boardX = guest.x;
            boardY = guest.y;
            boardZ = guest.z;
            boardHeading = guest.heading;
        }
        place(runner, dog.x, dog.y, dog.z);
        runner.heading = dog.heading;
        runner.resetBackwardRun();
        runner.clearBufferedJump();
        dog.storyDogScale = MOUNT_SCALE;
        dog.storyDogMounted = true;
        dog.speed = 0f;
        riding = true;
        return true;
    }

    boolean dismount(Runner runner, RideSystem rides, WaterSystem water) {
        if (!riding || webCarry || !runner.grounded || runner.speed > .62f) return false;
        for (float side : SIDE_ANGLES) {
            float direction = runner.heading + side;
            float x = runner.x + 1.16f * (float) Math.sin(direction);
            float z = runner.z - 1.16f * (float) Math.cos(direction);
            float y = runner.world.floorNear(x, z, runner.y);
            if (Math.abs(y - runner.y) > .26f || !clearTransfer(runner, rides, water, x, y, z)) continue;
            if (!landGuest(runner, rides, water, x, z)) continue;
            if (carryBlend > 0f) {
                carryBlend = 0f;
                syncMountedActor(runner, 0f);
            }
            place(runner, x, y, z);
            stopRiding();
            return true;
        }
        return false;
    }

    private boolean landGuest(Runner runner, RideSystem rides, WaterSystem water, float playerX, float playerZ) {
        NpcSystem.Actor guest = guest();
        if (guest == null) return true;
        for (float side : SIDE_ANGLES) {
            float direction = runner.heading + side;
            float x = runner.x + 1.23f * (float) Math.sin(direction);
            float z = runner.z - 1.23f * (float) Math.cos(direction);
            if (Math.hypot(x - playerX, z - playerZ) < .75f) continue;
            float y = runner.world.floorNear(x, z, runner.y);
            if (Math.abs(y - runner.y) <= .26f && clearTransfer(runner, rides, water, x, y, z)
                    && cast.placeStoryActor(guest, x, z, runner.heading)) return true;
        }
        return false;
    }

    void stepRiding(Runner runner, RideSystem rides, WaterSystem water, float dx, float dz, float dt) {
        NpcSystem.Actor dog = actor();
        if (dog == null) { stopRiding(); return; }
        float x = runner.x, y = runner.y, z = runner.z, heading = runner.heading, vy = runner.vy;
        boolean grounded = runner.grounded;
        runner.stepMounted(dx, dz, dt);
        if (!clearRide(runner.world, rides, water, runner.x, runner.y, runner.z, runner.heading,runner.mountedHeight())) {
            runner.x = x;
            runner.z = z;
            runner.heading = heading;
            runner.vx = runner.vz = runner.speed = 0f;
            boolean centerClear=runner.mountedVault()&&!runner.world.contactHeight(x,z,Runner.MOUNT_RADIUS,
                    runner.y+.17f,runner.y,runner.y+runner.mountedHeight(),collision,true);
            if (!centerClear&&!clearRide(runner.world, rides, water, x, runner.y, z, heading,runner.mountedHeight())) {
                runner.y = y;
                runner.vy = grounded ? 0f : Math.min(0f, vy);
                runner.grounded = grounded;
            }
        }
        syncMountedActor(dog, runner, dt);
    }

    boolean beginWebCarry(Runner runner) {
        if (!riding || runner.grounded || runner.fallen || actor() == null) return false;
        if (!webCarry && carryBlend == 0f) {
            webAimX = webAimZ = 0f;
            webAimY = 1f;
        }
        webCarry = true;
        return true;
    }

    void stepWebCarry(Runner runner, float dt) {
        if (webCarry) syncMountedActor(runner, dt);
    }

    void finishWebCarry(Runner runner) {
        if (!webCarry) return;
        webCarry = false;
        syncMountedActor(runner, 0f);
    }

    /** Follows a position already committed by the jump or web solver. */
    void syncMountedActor(Runner runner, float dt) {
        if (!riding) return;
        NpcSystem.Actor dog = actor();
        if (dog == null) { stopRiding(); return; }
        syncMountedActor(dog, runner, dt);
    }

    private void syncMountedActor(NpcSystem.Actor dog, Runner runner, float dt) {
        if (dt > 0f) carryBlend = webCarry ? Math.min(1f, carryBlend + dt / CARRY_IN)
                : Math.max(0f, carryBlend - dt / CARRY_OUT);
        float carry = ease(carryBlend);
        dog.x = runner.x;
        dog.y = runner.y + carry * CARRY_Y;
        dog.z = runner.z;
        if (carry > 0f) {
            float sin = (float) Math.sin(runner.heading), cos = (float) Math.cos(runner.heading);
            dog.x += carry * (cos * CARRY_X - sin * CARRY_Z);
            dog.z += carry * (sin * CARRY_X + cos * CARRY_Z);
        }
        dog.heading = runner.heading + .11f * carry;
        dog.storyDogScale = MOUNT_SCALE + carry * (CARRY_SCALE - MOUNT_SCALE);
        dog.storyDogCarry = carry;
        dog.speed = runner.speed;
        if (runner.grounded) dog.phase = (dog.phase + runner.speed * dt / 2.35f) % 1f;
        dog.storyDogAir = runner.grounded ? 0f : Math.min(1f, Math.abs(runner.vy) * .18f + .46f);
    }

    float[] webCarryPose(Runner runner, float anchorX, float anchorY, float anchorZ) {
        float sin = (float) Math.sin(runner.heading), cos = (float) Math.cos(runner.heading);
        float dx = anchorX - runner.x, dz = anchorZ - runner.z;
        float x = cos * dx + sin * dz + .238f;
        float y = anchorY - (runner.y + 1.456f);
        float z = cos * dz - sin * dx + .03f;
        float span = (float) Math.sqrt(x * x + y * y + z * z);
        if (span > .001f && Float.isFinite(span)) {
            webAimX = x / span;
            webAimY = y / span;
            webAimZ = z / span;
        }
        return pose(runner);
    }

    float[] pose(Runner runner) {
        float gallop = Math.min(1f, runner.speed / 4f);
        float body = saddleBounce(runner);
        float lean = -.22f - .11f * gallop;
        float roll = .030f * Math.max(-1f, Math.min(1f, runner.turnRate / 3f));
        riderPose[9] = .34f + body;
        riderPose[10] = .095f;
        riderPose[12] = lean;
        riderPose[14] = roll;
        riderPose[28] = roll * .5f;
        for (int i = 0; i < 2; i++) {
            float side = i == 0 ? 1f : -1f;
            int foot = i * 4, hand = 16 + i * 4;
            riderPose[foot] = .34f * side;
            riderPose[foot + 1] = .59f + .38f * body;
            riderPose[foot + 2] = .15f - side * .04f;
            riderPose[hand] = .205f * side;
            riderPose[hand + 1] = 1.35f + .55f * body;
            riderPose[hand + 2] = -.53f;
        }
        if(runner.mountedVault()&&carryBlend==0f){
            riderPose[9]-=.20f;
            riderPose[12]-=.61f;
            riderPose[17]-=.22f;riderPose[21]-=.22f;
            riderPose[18]-=.14f;riderPose[22]-=.14f;
        }
        if (carryBlend > 0f) carryPose(runner);
        return riderPose;
    }

    private void carryPose(Runner runner) {
        float carry = ease(carryBlend);
        float flex = .009f * Math.max(-8f, Math.min(8f, runner.vy));
        blendPose(9, .015f, carry);
        blendPose(10, .014f, carry);
        blendPose(12, -.08f, carry);
        blendPose(14, .105f, carry);
        blendPose(28, .043f, carry);
        blendTarget(0, .155f, .195f + flex, .095f, carry);
        blendTarget(4, -.18f, .31f - flex, .25f, carry);
        // The left palm meets Mark's ribs while the other hand reaches for the tether.
        blendTarget(16, CARRY_X + .17f, CARRY_Y + .60f, CARRY_Z - .065f, carry);
        blendTarget(20, Math.min(-.10f, -.238f + .58f * webAimX), 1.456f + .58f * webAimY,
                -.03f + .58f * webAimZ, carry);
    }

    private void blendTarget(int index, float x, float y, float z, float weight) {
        blendPose(index, x, weight);
        blendPose(index + 1, y, weight);
        blendPose(index + 2, z, weight);
    }

    private void blendPose(int index, float target, float weight) {
        riderPose[index] += (target - riderPose[index]) * weight;
    }

    private float saddleBounce(Runner runner) {
        NpcSystem.Actor dog = actor();
        float swing = dog == null ? 0f : (float) Math.sin(dog.phase * (float) (2 * Math.PI));
        return .062f * Math.min(1f, runner.speed / 4f) * swing - .063f * Math.min(1f, runner.compression);
    }

    private static float ease(float t) {
        return t * t * (3f - 2f * t);
    }

    private boolean clearRide(World world, RideSystem rides, WaterSystem water,
                              float x, float y, float z, float heading) {
        return clearRide(world,rides,water,x,y,z,heading,Runner.MOUNT_HEIGHT);
    }

    private boolean clearRide(World world,RideSystem rides,WaterSystem water,
                              float x,float y,float z,float heading,float height) {
        if (!clear(world, rides, water, x, y, z, Runner.MOUNT_RADIUS, height, true)) return false;
        float sin = (float) Math.sin(heading), cos = (float) Math.cos(heading);
        for (float length : FOOTPRINT) {
            float probeX = x + sin * length, probeZ = z - cos * length;
            float probeY = world.mountedProbeY(x, z, y, probeX, probeZ);
            if (!clear(world, rides, water, probeX, probeY, probeZ, .34f, 1.31f, true)) return false;
        }
        return true;
    }

    private boolean clearTransfer(Runner runner, RideSystem rides, WaterSystem water, float x, float y, float z) {
        return clearTransfer(runner.world, rides, water, runner.x, runner.y, runner.z, x, y, z);
    }

    private boolean clearTransfer(World world, RideSystem rides, WaterSystem water, float fromX, float fromY, float fromZ,
                                  float x, float y, float z) {
        float dx = x - fromX, dz = z - fromZ, dy = y - fromY;
        int samples = Math.max(1, (int) Math.ceil(Math.hypot(dx, dz) / .12f));
        float previousY = fromY;
        for (int i = 1; i <= samples; i++) {
            float t = (float) i / samples;
            float px = fromX + dx * t, pz = fromZ + dz * t;
            float floor = world.floorNear(px, pz, fromY + dy * t);
            if (Math.abs(floor - previousY) > .17f || !clear(world, rides, water, px, floor, pz,
                    Runner.RADIUS, Runner.STANDING_HEIGHT, false)) return false;
            previousY = floor;
        }
        return true;
    }

    private boolean clear(World world, RideSystem rides, WaterSystem water,
                          float x, float y, float z, float radius, float height, boolean mounted) {
        if (!Float.isFinite(y) || !World.inside(world.boundary, x, z)
                || world.contactHeight(x, z, radius, y + .17f, y, y + height, collision, mounted)) return false;
        // Parked vehicles are indexed by their support level, including during a jump.
        float floor = world.floorBelow(x, z, y + .17f, radius);
        return !rides.overlapsVehicles(x, z, radius, floor)
                && (!water.blocksFenceClimb(x, z, radius) || floor > water.level() + .25f);
    }

    private static void place(Runner runner, float x, float y, float z) {
        runner.x = x;
        runner.y = y;
        runner.z = z;
        runner.vx = runner.vy = runner.vz = runner.speed = 0f;
        runner.grounded = true;
    }

    private static float distance(Runner runner, NpcSystem.Actor dog) {
        return (float) Math.hypot(runner.x - dog.x, runner.z - dog.z);
    }

    private static void turnToward(NpcSystem.Actor dog, float x, float z, float dt) {
        double delta = Math.IEEEremainder(Math.atan2(x - dog.x, dog.z - z) - dog.heading, 2 * Math.PI);
        dog.heading += (float) delta * Math.min(1f, 5f * dt);
    }
}
