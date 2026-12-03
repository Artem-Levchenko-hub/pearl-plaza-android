package ru.pearl.walk;

/** Contacts use simulated movement and verify independent rigid sections of the rendered body. */
public final class NpcPhysicsCheck {
    private static final float DT = 1f / 60f;

    private static final class Ground implements NpcSystem.Environment {
        final float wall;
        Ground(float wall) { this.wall = wall; }
        @Override public float floor(float x, float z) { return 0f; }
        @Override public boolean canOccupy(float x, float z, float radius, float y) {
            return Math.abs(z - wall) > .05f + radius;
        }
        @Override public boolean lineClear(float x, float y, float z, float tx, float ty, float tz) {
            return Float.isInfinite(wall) || (z - wall) * (tz - wall) > 0;
        }
    }

    private static void require(boolean valid, String reason) {
        if (!valid) throw new AssertionError(reason);
    }

    private static NpcSystem.Actor pedestrian(NpcSystem npcs, float x, float z) {
        return npcs.find(npcs.spawn(NpcSystem.Kind.HUMAN, x, z, 0, 8));
    }

    private static void sweep(NpcSystem npcs, float y, float end, float speed) {
        npcs.playerSweep(0, y, 1.00f, 0, y, end, (1f - end) / speed);
    }

    public static void main(String[] args) throws Exception {
        Ground open = new Ground(Float.POSITIVE_INFINITY);
        NpcSystem npcs = new NpcSystem(open);
        NpcSystem.Actor target = pedestrian(npcs, 0, 0);
        sweep(npcs, 3f, .50f, 5f);
        require(!target.reactingToImpact(), "The impact crossed a floor");
        npcs.playerSweep(0, 0, .63f, 0, 0, .57f, .0667f);
        require(!target.reactingToImpact(), "A slow brush launched a pedestrian");
        npcs.playerSweep(0,0,.4f,0,0,1.0f,.12f);
        require(!target.reactingToImpact(), "Moving away caused an impact");
        NpcSystem blocked = new NpcSystem(new Ground(.39f));
        NpcSystem.Actor throughWall = pedestrian(blocked,0,0);
        sweep(blocked,0,.50f,5f);
        require(!throughWall.reactingToImpact(), "A wall did not block the impact");

        sweep(npcs, 0, .50f, 5f);
        require(target.ragdoll != null && target.ragdoll.active(), "A sprint must move the joints under physics");
        NpcRagdoll body = target.ragdoll;
        float[] transforms = new float[NpcRagdoll.TRANSFORM_FLOATS];
        float separation = 0f, launch = 0f, hipPeak = 0f;
        for (int i = 0; i < 144; i++) {
            npcs.step(DT, 0, 0, 6, false);
            if (!body.active()) break;
            body.writeTransforms(transforms);
            for (float value : transforms) require(Float.isFinite(value), "Invalid rendered transformation");
            separation = Math.max(separation, Math.abs(transforms[8*12+5] - transforms[10*12+5]));
            launch = Math.max(launch, -target.z);
            hipPeak = Math.max(hipPeak, body.y());
            require(body.maximumStretch() < .05f, "The limbs stretched beyond their constraints: " + body.maximumStretch());
        }
        require(launch > .8f && hipPeak > 1.0f && separation > .18f,
                "Expected translation, lift and independently rotating arms: " + launch + "/" + hipPeak + "/" + separation);
        require(!body.active() && !target.reactingToImpact() && target.y < .05f,
                "The fallen pedestrian did not settle and recover");

        NpcSystem wallNpcs = new NpcSystem(new Ground(-.94f));
        NpcSystem.Actor nearWall = pedestrian(wallNpcs,0,0);
        sweep(wallNpcs,0,.50f,5f);
        for (int i = 0; i < 180; i++) {
            wallNpcs.step(DT,0,0,6,false);
            require(nearWall.z > -.89f, "The ragdoll crossed the wall");
        }
        require(!nearWall.reactingToImpact(), "The wall left the character disabled");

        NpcSystem cars = new NpcSystem(open);
        NpcSystem.Actor runner = pedestrian(cars,0,0);
        cars.vehicleSweep(0,0,2.30f,0,0,0,.75f,0,.8f,1.0f,.12f);
        require(runner.ragdoll != null && runner.ragdoll.active(), "The vehicle entry point should share the articulated fall");
        for (int i = 0; i < 180; i++) cars.step(DT,0,0,10,false);
        require(!runner.reactingToImpact() && runner.z < -.8f, "The vehicle impact lost movement or recovery");

        NpcSystem bicycle = new NpcSystem(open);
        NpcSystem.Actor courier = bicycle.find(bicycle.spawn(NpcSystem.Kind.RIVAL, 0, 0, 0, 0));
        courier.onBicycle = true;
        sweep(bicycle,0,.50f,5f);
        require(courier.ragdoll != null && courier.ragdoll.active(), "A hard contact should dismount the courier");
        bicycle.leaveBicycle(courier,.75f,0,.15f,0,false,0,1);
        require(Math.abs(courier.ragdoll.x()-.75f)<.01f && Math.abs(courier.ragdoll.z()-.15f)<.01f,
                "The articulated fall returned to the bicycle after a safe dismount");
        checkStorySupport();
        checkContinuousArm(open);
        checkDrivenCarBodyRebound();
        checkDrivenCarCornerAndReverse();
        checkStationaryCarAndWall();
        checkMarkSweep(open);
        checkMarkPassenger(open);
        checkMarkEffects(open);
        checkMarkCyclist(open);
        System.out.printf("NPC physics: %.2f m travel, %.2f m hip peak, independent limbs, terrain, shared vehicle contact and recovery.%n", launch, hipPeak);
    }

    private static final class StreetDrive {
        final World world;
        final RideSystem rides;
        final RideSystem.Vehicle car;
        final NpcSystem npcs;
        final Runner driver;
        private int substeps;

        StreetDrive(float z, float speed, String obstacles) throws Exception {
            world = RideCheck.fixture(obstacles);
            rides = new RideSystem(world);
            car = rides.vehicles[2];
            car.x = 0f;
            car.z = z;
            car.heading = 0f;
            car.speed = speed;
            car.settle(world);
            rides.active = car;
            driver = new Runner(world);
            npcs = new NpcSystem(new NpcSystem.Environment() {
                private final World.Contact bodyContact = new World.Contact();
                @Override public float floor(float x, float z) { return world.floorNear(x, z, 0f); }
                @Override public boolean canOccupy(float x, float z, float radius, float y) {
                    return world.walkable(x, z, y) && !world.solidAt(x, z, radius, y + .4f)
                            && !rides.overlapsParked(x, z, radius);
                }
                @Override public boolean lineClear(float x, float y, float z, float tx, float ty, float tz) {
                    int steps = Math.max(1, (int) Math.ceil(Math.hypot(tx - x, tz - z) / .15f));
                    for (int i = 1; i <= steps; i++) {
                        float t = (float) i / steps;
                        if (world.solidAt(x + (tx - x) * t, z + (tz - z) * t, .08f, y + (ty - y) * t)) return false;
                    }
                    return true;
                }
                @Override public boolean bodyClear(float x, float y, float z, float radius) {
                    return !world.contactHeight(x, z, radius, y - radius + .026f, y - radius, y + radius, bodyContact)
                            && !rides.vehicleSolidAt(x, z, radius, y);
                }
            }, rides);
            rides.pedestrianContacts = npcs::drivenCarSweep;
        }

        void step(float throttle) {
            rides.step(driver, 0f, throttle, false, DT * .5f);
            if ((substeps++ & 1) != 0) tickActors();
        }

        void tickActors() { npcs.step(DT, driver.x, driver.y, driver.z, false); }

        NpcSystem.Actor storyActor(float x, float z) {
            return npcs.find(npcs.spawn(NpcSystem.Kind.STORY, x, z, 0f, 0));
        }
    }

    private static void checkDrivenCarBodyRebound() throws Exception {
        StreetDrive drive = new StreetDrive(105f, 13f, "");
        RideSystem.Vehicle car = drive.car;
        NpcSystem.Actor target = pedestrian(drive.npcs, 0f, 100f);
        float firstGap = Float.NaN, highestHip = 0f;
        for (int step = 0; step < 90; step++) {
            drive.step(0f);
            NpcRagdoll body = target.ragdoll;
            if (body == null || !body.active()) continue;
            if (Float.isNaN(firstGap)) firstGap = car.z - car.model.length * .5f - body.z();
            highestHip = Math.max(highestHip, body.y());
            require(car.gap2(body.x(), body.z()) > .012f || body.y() > car.y + car.model.height,
                    "The driven chassis ran through the ragdoll pelvis at substep " + step
                            + " (car z=" + car.z + ", pelvis z=" + body.z() + ")");
        }
        require(firstGap >= .25f && firstGap < .41f && target.impactZ < -.8f && highestHip > 1f,
                "A direct hit should start at the bumper and rebound away under the articulated pose");
        car.stop();
        for (int i = 0; i < 170; i++) drive.tickActors();
        require(!target.reactingToImpact() && car.gap2(target.x, target.z) >= .085f,
                "The pedestrian stood back up inside the stationary chassis");
    }

    private static void checkDrivenCarCornerAndReverse() throws Exception {
        StreetDrive corner = new StreetDrive(104f, 9f, "");
        NpcSystem.Actor side = corner.storyActor(1.10f, 100f);
        for (int i = 0; i < 30 && corner.car.z > 102.33f; i++) corner.step(0f);
        require(corner.car.z < 102.35f && !side.reactingToImpact() && side.x == 1.10f,
                "The bumper's empty rectangle corner caused a premature hit");
        float farthest = side.x;
        for (int i = 0; i < 80; i++) {
            corner.step(0f);
            farthest = Math.max(farthest, side.x);
        }
        require(farthest > 1.22f && side.impactX > .5f,
                "The glancing shoulder of the car did not send the pedestrian sideways: " + farthest + "/" + side.impactX);

        StreetDrive reverse = new StreetDrive(96.5f, -2.65f, "");
        NpcSystem.Actor pedestrian = reverse.storyActor(0f, 100f);
        for (int i = 0; i < 170; i++) reverse.step(-1f);
        float rearGap = pedestrian.z - reverse.car.z - reverse.car.model.length * .5f;
        require(pedestrian.z > 100.40f && pedestrian.impactZ > .75f && rearGap > .295f && pedestrian.ragdoll == null,
                "The reverse bumper should push outward without launching a full ragdoll");
    }

    private static void checkStationaryCarAndWall() throws Exception {
        StreetDrive stationary = new StreetDrive(105f, 0f, "");
        NpcSystem.Actor walking = stationary.storyActor(0f, 101.5f);
        for (int i = 0; i < 180; i++) {
            stationary.npcs.moveStoryActor(walking, 0f, 107f, 1.4f, DT, stationary.driver);
        }
        float frontGap = stationary.car.z - stationary.car.model.length * .5f - walking.z;
        require(walking.z > 102.4f && frontGap > .295f && frontGap < .35f && !walking.reactingToImpact(),
                "A walking pedestrian should reach the stationary car boundary without going through it");

        StreetDrive backedByWall = new StreetDrive(104f, 7f, RideCheck.box(0f, 99.55f, 8f, .10f));
        NpcSystem.Actor blocked = backedByWall.storyActor(0f, 100f);
        for (int i = 0; i < 130; i++) {
            backedByWall.step(.6f);
            require(blocked.z >= 99.90f && backedByWall.car.gap2(blocked.x, blocked.z) >= .086f,
                    "The driven car pushed a pedestrian into the wall or through its bumper");
        }
        require(backedByWall.car.z > 102.30f && backedByWall.car.z < 102.46f,
                "The car should reach the trapped pedestrian before keeping the last clear pose");
    }

    private static void checkStorySupport() {
        NpcSystem npcs = new NpcSystem(new NpcSystem.Environment() {
            @Override public float floor(float x, float z) { return z < -.80f ? -.82f : 0f; }
            @Override public boolean canOccupy(float x, float z, float radius, float y) { return true; }
            @Override public boolean lineClear(float x, float y, float z, float tx, float ty, float tz) { return true; }
        });
        NpcSystem.Actor actor = npcs.find(npcs.spawn(NpcSystem.Kind.STORY, 0, 0, 0, 0));
        sweep(npcs,0,.50f,5f);
        require(actor.ragdoll != null && actor.ragdoll.active(), "A story character can fall when pushed");
        for (int i = 0; i < 660; i++) npcs.step(DT,0,0,8,false);
        require(actor.y == 0f && Math.abs(actor.z) < .18f && !actor.reactingToImpact(),
                "A story character was stranded below the interaction level");
    }

    private static void checkContinuousArm(Ground ground) {
        NpcRagdoll body = new NpcRagdoll();
        body.launch(0,0,0,(float)(59*Math.PI/36),.50f,.55f,0,2.62f,-3.84f,0,-1,1,0,false);
        float[] a = new float[NpcRagdoll.TRANSFORM_FLOATS], b = a.clone();
        body.writeTransforms(a);
        for (int frame = 0; frame < 180; frame++) {
            body.advance(1f/90f,ground);
            body.writeTransforms(b);
            for (int part = 7; part <= 10; part++) {
                int i = part * 12;
                float continuity = a[i]*b[i] + a[i+4]*b[i+4] + a[i+8]*b[i+8];
                require(continuity > .30f, "An arm flipped axially in one fixed step");
            }
            float[] previous = a;
            a = b;
            b = previous;
        }
    }

    private static void markSweep(NpcSystem npcs, float x, float y, float z, float dt, ImpactEffects impacts) {
        npcs.markSweep(x, y, z + 1.58f, 0f, x, y, z + 1.19f, 0f, dt, impacts);
    }

    private static void checkMarkSweep(Ground open) {
        ImpactEffects impacts = new ImpactEffects();
        NpcSystem npcs = new NpcSystem(open);
        NpcSystem.Actor target = pedestrian(npcs, 0f, 0f);
        int id = target.id;
        markSweep(npcs, 0f, 1f, 0f, .06f, impacts);
        require(npcs.find(id) == target && !target.reactingToImpact(), "Mark hit a pedestrian on another level");

        NpcSystem behindWall = new NpcSystem(new Ground(.39f));
        NpcSystem.Actor blocked = pedestrian(behindWall, 0f, 0f);
        markSweep(behindWall, 0f, 0f, 0f, .06f, impacts);
        require(blocked.livingHuman() && !blocked.reactingToImpact(), "Mark hit through a wall");

        npcs.markSweep(0f, 0f, 1.19f, 0f, 0f, 0f, 1.19f, 0f, DT, impacts);
        markSweep(npcs, 0f, 0f, 0f, .24f, impacts);
        require(npcs.find(id) == target && !impacts.hasPieces(), "A stationary or slow mounted contact removed a pedestrian");

        NpcSystem story = new NpcSystem(open);
        NpcSystem.Actor character = story.find(story.spawn(NpcSystem.Kind.STORY, 0f, 0f, 0f, 0));
        NpcSystem.Actor mount = story.find(story.spawn(NpcSystem.Kind.STORY, .64f, 0f, 0f, 0));
        mount.storyDog = mount.storyDogMounted = true;
        markSweep(story, 0f, 0f, 0f, .06f, impacts);
        require(story.find(character.id) == character && !character.reactingToImpact()
                && story.find(mount.id) == mount && !mount.reactingToImpact() && !impacts.hasPieces(),
                "A mounted sweep displaced the story cast or Mark");
    }

    private static void checkMarkEffects(Ground open) throws Exception {
        World world = RideCheck.fixture("");
        NpcSystem npcs = new NpcSystem(open);
        ImpactEffects impacts = new ImpactEffects();
        int id = pedestrian(npcs, 0f, 0f).id;
        markSweep(npcs, 0f, 0f, 0f, .06f, impacts);
        require(npcs.find(id) == null, "A direct gallop contact left the pedestrian model in place");
        int remains = 0, stains = 0, spray = 0;
        for (ImpactEffects.Piece piece : impacts.pieces) {
            if (piece.life <= 0f) continue;
            if (piece.kind == ImpactEffects.PieceKind.REMAINS) remains++;
            if (piece.kind == ImpactEffects.PieceKind.STAIN) stains++;
            if (piece.kind == ImpactEffects.PieceKind.SPRAY) spray++;
        }
        require(remains >= 2 && stains == 1 && spray > remains, "A gallop impact should leave chunks, a stain and spray");

        for (int i = 0; i < 480; i++) impacts.advance(world, DT);
        for (int i = 0; i < 20; i++) impacts.contact(null, false, 2f, .55f, -5f, 0f, 1f, 9f, false);
        for (ImpactEffects.Piece piece : impacts.pieces) {
            if (piece.life <= 0f) continue;
            require(piece.kind != ImpactEffects.PieceKind.SPRAY, "Blood spray stayed visible after the burst");
            if (piece.kind == ImpactEffects.PieceKind.REMAINS) {
                float floor = world.floor(piece.x, piece.z);
                require(piece.resting && Math.abs(piece.y - floor - piece.radius) < .004f,
                        "A persistent piece did not settle on the ground");
                remains--;
            }
            if (piece.kind == ImpactEffects.PieceKind.STAIN) {
                require(piece.resting && Math.abs(piece.y - world.floor(piece.x, piece.z)) < .04f,
                        "The persistent blood stain left its impact floor");
                stains--;
            }
        }
        require(remains == 0 && stains == 0, "Time or unrelated debris erased the mounted impact effects");
    }

    private static void checkMarkPassenger(Ground open) {
        NpcSystem npcs = new NpcSystem(open);
        NpcSystem.Actor passenger = npcs.find(npcs.spawn(NpcSystem.Kind.STORY, 0f, 0f, 0f, 0));
        passenger.storyOnMark = true;
        sweep(npcs, 0f, .50f, 5f);
        npcs.vehicleSweep(0, 0, 2.3f, 0, 0, 0, .75f, 0, .8f, 1f, .12f);
        require(!passenger.reactingToImpact(), "An attached passenger was knocked out of the mounted pose");
        npcs.removeStoryActor(passenger.id);
        NpcSystem.Actor next = npcs.find(npcs.spawn(NpcSystem.Kind.STORY, 0f, 0f, 0f, 0));
        require(next == passenger && !next.storyOnMark, "The mounted attachment leaked into a recycled actor slot");
    }

    private static void checkMarkCyclist(Ground open) throws Exception {
        World world = RideCheck.fixture("");
        RideSystem rides = new RideSystem(world);
        NpcSystem npcs = new NpcSystem(open);
        RideSystem.Vehicle bike = rides.vehicles[0];
        int id = npcs.spawn(NpcSystem.Kind.RIVAL, bike.x - 2f, bike.z, 0f, 0);
        NpcSystem.Actor courier = npcs.find(id);
        CourierCyclist cyclist = new CourierCyclist(world, rides, npcs, open);
        require(cyclist.mount(courier, bike.x, bike.z), "The test courier did not board the bike");
        markSweep(npcs, bike.x, bike.y, bike.z, .06f, new ImpactEffects());
        require(npcs.find(id) == courier && courier.defeated(), "The mounted hit lost territory defeat progress");
        for (int i = 0; i < NpcSystem.CAPACITY; i++) {
            require(npcs.actorAt(i) != courier, "A defeated courier model is still rendered beside its remains");
        }
        Runner hero = new Runner(world);
        hero.x = bike.x;
        hero.z = bike.z + 1.19f;
        cyclist.step(DT, hero, false, null);
        require(!courier.onBicycle && !bike.courier && cyclist.bicycleFor(courier) == null,
                "The mounted hit left a reserved bicycle behind");
        require(npcs.spawn(NpcSystem.Kind.HUMAN, courier.x, courier.z, 0f, 0) >= 0,
                "The replaced model still blocks other actors");
    }
}
