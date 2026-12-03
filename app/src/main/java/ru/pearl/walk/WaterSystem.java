package ru.pearl.walk;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import org.json.JSONArray;
import org.json.JSONObject;

/** Canal movement in world metres. Scene and lifecycle callers share the rides lock. */
final class WaterSystem {
    enum Action { NONE, MOUNT, DISMOUNT }
    interface LandObstruction { boolean blocks(float x,float z,float radius,float floor); }

    private static final float RADIUS = .28f;
    private static final float SWIM_DEPTH = .80f;
    private static final float BOARD_LENGTH = 3.10f, BOARD_WIDTH = .80f, BOARD_DECK = .08f;
    private static final float BOARD_SPEED = 2.85f, EXIT_SPEED = .48f, BOARD_REACH = .78f;
    private static final float BOAT_X = -48.77f, BOAT_Z = 338.10f;
    private static final float BOAT_LENGTH = 3.46f, BOAT_WIDTH = 1.21f, BOAT_DECK = .108f;
    static final float BOAT_RIDER_Z = .57f, BOAT_PASSENGER_Z = -.86f;
    private static final float MOUNT_RISE_SECONDS = .42f, MOUNT_SLIDE_SECONDS = .36f;
    private static final float MOUNT_SECONDS = MOUNT_RISE_SECONDS + MOUNT_SLIDE_SECONDS;
    private static final float MOUNT_CLEARANCE = .10f, DISMOUNT_DROP_SECONDS = .27f;
    private static final int HULL_SLICES = 5;
    private static final int SAVE_VERSION = 1, BOAT_SAVE_VERSION = 2, SAVE_HEADER = 22;
    private static final int LAND = 0, WADE = 1, SWIM = 2, SUP = 3, LEAVING_SUP = 4, BOARDING_SUP = 5;
    private static final int ENTERING_BANK = 6, LEAVING_BANK = 7;
    private static final float BANK_NEAR = .50f, BANK_REACH = 1.10f, BANK_SAMPLE = .075f;
    private static final float MAX_BANK_DROP = 4.25f, MAX_BANK_EXIT = .60f, GRAVITY = 9.81f;
    private static final float[] SHORE_LAND_OFFSETS = {.35f, .46f, .58f, .69f};
    private static final float[] SHORE_WATER_OFFSETS = {.36f, .48f, .60f};
    private static final float SHORE_STEP = 1.1f;
    private static final byte SHORE_CELL = 1, DRY_CELL = 2, WET_CELL = 3;
    private static final float MAX_ROW_RADIUS = .51f, ROW_MARGIN = .75f, ROW_COORDINATE_LIMIT = 8192f;
    private static final int MAX_INDEX_ROWS = 1024;
    private static final float[][] EMPTY_ROW = new float[0][];
    private static final float[] EXIT_SIDE = {-1, 1, -1, 1, 0, 0};
    private static final float[] EXIT_ALONG = {0, 0, .66f, .66f, 1.96f, -1.96f};

    static final class Board {
        float x, z, heading, speed, y;
        final boolean boat;
        final float length, width, deck, maxSpeed, sliceLength, hullRadius;
        private WaterSystem rider;

        Board(float x, float z, float heading, float level, boolean boat) {
            this.x = x;
            this.z = z;
            this.heading = heading;
            y = level;
            this.boat = boat;
            length = boat ? BOAT_LENGTH : BOARD_LENGTH;
            width = boat ? BOAT_WIDTH : BOARD_WIDTH;
            deck = boat ? BOAT_DECK : BOARD_DECK;
            maxSpeed = boat ? 2.32f : BOARD_SPEED;
            sliceLength = length / HULL_SLICES;
            hullRadius = .5f * (float) Math.hypot(width, sliceLength);
        }

        float seatX() { return boat ? x - BOAT_RIDER_Z * (float) Math.sin(heading) : x; }
        float seatZ() { return boat ? z + BOAT_RIDER_Z * (float) Math.cos(heading) : z; }

        float gapSquared(float px, float pz) {
            float dx = px - x, dz = pz - z;
            float s = (float) Math.sin(heading), c = (float) Math.cos(heading);
            float side = Math.max(0, Math.abs(dx * c + dz * s) - width * .5f);
            float along = Math.max(0, Math.abs(dx * s - dz * c) - length * .5f);
            return side * side + along * along;
        }

        /** Nearest centre among the same slices used to sweep a moving hull. */
        boolean overlapsHullSlice(float px, float pz, float movingRadius) {
            float dx = px - x, dz = pz - z;
            float s = (float) Math.sin(heading), c = (float) Math.cos(heading);
            float side = dx * c + dz * s, along = dx * s - dz * c;
            float first = (sliceLength - length) * .5f;
            int slice = Math.max(0, Math.min(HULL_SLICES - 1, Math.round((along - first) / sliceLength)));
            float gap = along - (first + slice * sliceLength);
            float separation = hullRadius + movingRadius;
            return side * side + gap * gap < separation * separation;
        }
    }

    private static final class Access {
        final float x, z, ux, uz, width, length, rim, edgeY, wetY;

        Access(JSONObject data, World world, float level) throws Exception {
            JSONArray dry = data.getJSONArray("dry"), edge = data.getJSONArray("edge");
            JSONArray wet = data.getJSONArray("wet");
            x = (float) dry.getDouble(0);
            z = (float) dry.getDouble(1);
            float dx = (float) wet.getDouble(0) - x, dz = (float) wet.getDouble(1) - z;
            length = (float) Math.hypot(dx, dz);
            ux = dx / length;
            uz = dz / length;
            width = (float) data.getDouble("width");
            float edgeX = (float) edge.getDouble(0), edgeZ = (float) edge.getDouble(1);
            rim = along(edgeX, edgeZ);
            edgeY = (float) data.optDouble("edgeY", world.floor(x, z));
            wetY = (float) data.optDouble("wetY", level - .89f);
            if (!finite(width) || !finite(length) || !finite(rim) || !finite(edgeY) ||
                    !finite(wetY) || width <= RADIUS * 2 || rim <= RADIUS ||
                    length - rim < .50f || Math.abs(side(edgeX, edgeZ)) > .25f ||
                    wetY >= edgeY || wetY > level - SWIM_DEPTH) {
                throw new IllegalArgumentException("Invalid canal access profile");
            }
        }

        float along(float px, float pz) { return (px - x) * ux + (pz - z) * uz; }
        float side(float px, float pz) { return -(px - x) * uz + (pz - z) * ux; }
        float xAt(float along, float side) { return x + ux * along - uz * side; }
        float zAt(float along, float side) { return z + uz * along + ux * side; }
        boolean inWidth(float px, float pz) { return Math.abs(side(px, pz)) <= width * .5f - RADIUS; }
        float slopeFloor(float along) { return mix(edgeY, wetY, unit((along - rim) / (length - rim))); }
    }

    /** A short swept passage between two fully clear player footprints. */
    private static final class BankCrossing {
        final boolean entering;
        final float startX, startZ, x, z, speed;

        BankCrossing(boolean entering,float startX,float startZ,float x,float z,float speed) {
            this.entering = entering;
            this.startX=startX; this.startZ=startZ;
            this.x = x; this.z = z; this.speed = speed;
        }
    }

    static final class ShoreTransition {
        final float landX, landY, landZ, waterX, waterZ;
        final boolean canExit;
        private final World.Solid body;
        private final Access access;

        private ShoreTransition(float landX, float landY, float landZ, float waterX, float waterZ,
                                boolean canExit, World.Solid body, Access access) {
            this.landX = landX;
            this.landY = landY;
            this.landZ = landZ;
            this.waterX = waterX;
            this.waterZ = waterZ;
            this.canExit = canExit;
            this.body = body;
            this.access = access;
        }
    }

    private static final ShoreTransition[] NO_SHORES = new ShoreTransition[0];

    private final World world;
    private final WaterSystem playerWater;
    private final Set<WaterSystem> residentUsers;
    private final LandObstruction landObstruction;
    private final float level;
    private final World.Solid[] areas;
    private final RingRows[][] areaRows;
    private final boolean extendedShore;
    private final byte[] shoreCells;
    private final Access[] accesses;
    private final Board[] boards;
    private final int supCount;
    private final BoatDialogue boatDialogue = new BoatDialogue();
    private boolean boatDialogueCompleted;
    private final Set<World.Solid> shoreGuards;
    private final World.Contact contact = new World.Contact();
    private Runner player;
    private Access ramp;
    private BankCrossing bank;
    private boolean floating;
    private int occupied = -1, departing = -1, reservedBoard = -1;
    private float stamina = 1, clothingWet, hairWet, swimWeight, stroke, phase, clock;
    private float mountTime, mountX, mountZ, mountY, dismountTime, exitX, exitZ;
    private float dryX, dryZ;
    private boolean haveDryAnchor, reentryLocked;

    WaterSystem(World world, JSONObject data) throws Exception {
        this(world,data,(x,z,radius,floor)->false);
    }

    WaterSystem(World world,JSONObject data,LandObstruction landObstruction) throws Exception {
        this.world = world;
        this.landObstruction=landObstruction;
        playerWater = null;
        residentUsers = new HashSet<>();
        shoreGuards = new HashSet<>();
        if (data == null) {
            level = 0;
            areas = new World.Solid[0];
            areaRows = null;
            extendedShore = false;
            shoreCells = new byte[0];
            accesses = new Access[0];
            boards = new Board[0];
            supCount = 0;
            return;
        }
        level = (float) data.getDouble("level");
        extendedShore = data.optJSONArray("surfaceAreas") != null;
        if (!finite(level)) throw new IllegalArgumentException("Invalid canal level");
        JSONArray shapes = data.getJSONArray("areas");
        areas = new World.Solid[shapes.length()];
        for (int i = 0; i < areas.length; i++) {
            JSONArray polygon = shapes.getJSONArray(i);
            if (polygon.length() == 0) throw new IllegalArgumentException("Empty canal polygon");
            float[][] rings = new float[polygon.length()][];
            for (int j = 0; j < polygon.length(); j++) rings[j] = readRing(polygon.getJSONArray(j));
            areas[i] = new World.Solid(rings);
        }
        areaRows = indexAreaRows();
        shoreCells = extendedShore ? indexShoreCells() : new byte[0];
        JSONArray entries = data.getJSONArray("access");
        accesses = new Access[entries.length()];
        for (int i = 0; i < accesses.length; i++) accesses[i] = new Access(entries.getJSONObject(i), world, level);
        loadShoreGuards(data.optJSONArray("shoreGuards"));

        JSONArray spawns = data.getJSONArray("boards");
        supCount = spawns.length();
        // This mooring is authored beside the mapped rear Plaza slipway.
        boolean plazaSlip = extendedShore && accesses.length != 0
                && distanceSquared(accesses[0].x, accesses[0].z, -49.079f, 347.195f) < .04f;
        boards = new Board[supCount + (plazaSlip ? 1 : 0)];
        for (int i = 0; i < supCount; i++) {
            JSONArray spawn = spawns.getJSONArray(i);
            float x = (float) spawn.getDouble(0), z = (float) spawn.getDouble(1);
            float yaw = (float) spawn.getDouble(2);
            if (!finite(x) || !finite(z) || !finite(yaw)) throw new IllegalArgumentException("Invalid SUP spawn");
            boards[i] = new Board(x, z, wrap(yaw), level, false);
        }
        if (plazaSlip) boards[supCount] = new Board(BOAT_X, BOAT_Z, 0, level, true);
        for (int i = 0; i < boards.length; i++) {
            Board b = boards[i];
            if (!boardFits(boards, i, b.x, b.z, b.heading))
                throw new IllegalArgumentException("Canal craft spawn lacks hull clearance: " + i);
        }
    }

    private WaterSystem(WaterSystem shared) {
        world = shared.world;
        landObstruction = shared.landObstruction;
        playerWater = shared;
        residentUsers = shared.residentUsers;
        level = shared.level;
        areas = shared.areas;
        areaRows = shared.areaRows;
        extendedShore = shared.extendedShore;
        shoreCells = shared.shoreCells;
        accesses = shared.accesses;
        boards = shared.boards;
        supCount = shared.supCount;
        shoreGuards = shared.shoreGuards;
    }

    /** Rider state is separate. Shore geometry and the live craft remain under the Scene's rides lock. */
    WaterSystem residentSession() { return new WaterSystem(playerWater == null ? this : playerWater); }

    float level() { return level; }
    int boardCount() { return supCount; }
    int craftCount() { return boards.length; }
    Board board(int index) { return boards[index]; }
    Board boat() { return supCount < boards.length ? boards[supCount] : null; }
    boolean ridingBoat() { return occupied == supCount && boat() != null; }
    BoatDialogue.Line boatLine() { return ridingBoat() ? boatDialogue.line() : null; }
    float boatLineSeconds() { return ridingBoat() ? boatDialogue.lineSeconds() : 0f; }
    boolean pollBoatDialogueCompleted() {
        boolean completed = boatDialogueCompleted;
        boatDialogueCompleted = false;
        return completed;
    }
    float passengerTime() { return clock; }
    int activeBoard() { return occupied; }
    int poseBoard() { return occupied >= 0 ? occupied : departing; }
    boolean swimming() { return floating; }
    boolean wading() { return ramp != null; }
    float wadeFloor(float x, float z) { return wading() ? rampFloor(ramp, x, z) : world.floor(x, z); }
    boolean riding() { return occupied >= 0; }
    boolean ownsRunner() { return floating || ramp != null || bank != null || riding(); }

    boolean residentHoldsPaddle(int index) {
        if (index < 0 || index >= supCount) return false;
        WaterSystem rider = boards[index].rider;
        return rider != null && rider.playerWater != null && rider.riding() && rider.boardWeight() > .18f;
    }

    int npcBoardCandidate(float x, float z, float maxDistance) {
        if (!finite(x) || !finite(z) || !finite(maxDistance) || maxDistance <= 0) return -1;
        World.Solid body = waterArea(x, z, 0);
        float best = maxDistance * maxDistance;
        int candidate = -1;
        for (int i = 0; i < supCount; i++) {
            Board b = boards[i];
            float distance = distanceSquared(x, z, b.x, b.z);
            boolean available = playerWater == null ? b.rider == null : canClaimBoard(i);
            if (distance >= best || !available || (body != null && body != waterArea(b.x, b.z, 0))) continue;
            best = distance;
            candidate = i;
        }
        return candidate;
    }

    boolean reserveBoard(int index) { return playerWater != null && claimBoard(index); }

    void releaseBoardReservation() {
        if (playerWater == null || occupied >= 0 || departing >= 0) return;
        releaseBoard();
        if (!ownsRunner()) residentUsers.remove(this);
    }

    void resetResident() {
        if (playerWater == null) return;
        boolean inUse = ownsRunner();
        if (occupied >= 0) boards[occupied].speed = 0;
        releaseBoard();
        occupied = departing = -1;
        if (inUse && player != null) rescue(player);
        ramp = null;
        bank = null;
        floating = haveDryAnchor = reentryLocked = false;
        stamina = 1;
        clothingWet = hairWet = swimWeight = stroke = phase = clock = 0;
        player = null;
        residentUsers.remove(this);
    }

    private boolean canClaimBoard(int index) {
        int limit = playerWater == null ? boards.length : supCount;
        return index >= 0 && index < limit && (reservedBoard < 0 || index == reservedBoard)
                && (boards[index].rider == null || boards[index].rider == this);
    }

    private boolean claimBoard(int index) {
        if (!canClaimBoard(index)) return false;
        boards[index].rider = this;
        reservedBoard = index;
        if (playerWater != null) residentUsers.add(this);
        return true;
    }

    private void releaseBoard() {
        if (reservedBoard < 0) return;
        if (boards[reservedBoard].rider == this) boards[reservedBoard].rider = null;
        reservedBoard = -1;
    }
    float stamina() { return stamina; }
    float clothingWet() { return clothingWet; }
    float hairWet() { return hairWet; }
    float swimWeight() { return swimWeight; }
    float stroke() { return stroke; }
    float strokePhase() { return phase; }
    float headDip() {
        if (riding() || departing >= 0) return 0;
        float distanceFromGlide = Math.min(phase, 1 - phase);
        return .35f * smooth((stroke - .10f) / .48f) * smooth(1 - distanceFromGlide / .20f) *
                smooth((swimWeight - .68f) / .32f);
    }
    float boardWeight() {
        if (riding()) return smooth(mountTime / MOUNT_SECONDS);
        if (departing < 0) return 0;
        float slide = dismountSlideSeconds(boards[departing], exitX, exitZ);
        return 1 - .34f * smooth(dismountTime / slide) -
                .66f * smooth((dismountTime - slide) / DISMOUNT_DROP_SECONDS);
    }

    float seatPoseWeight() {
        if (riding()) return smooth(mountTime / (.80f * MOUNT_RISE_SECONDS));
        if (departing < 0) return 0;
        float slide = dismountSlideSeconds(boards[departing], exitX, exitZ);
        return 1 - smooth((dismountTime - slide) / DISMOUNT_DROP_SECONDS);
    }

    float seatFootExtension() {
        if (riding()) return smooth((mountAcross(mountTime) - .47f) / .53f);
        if (departing < 0) return 1;
        float slide = dismountSlideSeconds(boards[departing], exitX, exitZ);
        return 1 - smooth(dismountTime / (.62f * slide));
    }

    boolean cameraSolid(float x, float z, float radius) {
        if (!ownsRunner()) return world.solid(x, z, radius);
        return hitsCollider(x, z, radius, Float.POSITIVE_INFINITY, Float.POSITIVE_INFINITY);
    }

    float cameraFloor(float x,float z,float terrainFloor) {
        return cameraFloor(x,z,terrainFloor,false);
    }

    float cameraFloor(float x,float z,float terrainFloor,boolean vehicleDrop) {
        if (!vehicleDrop && !ownsRunner()) return terrainFloor;
        if (!extendedShore || ramp!=null) return Math.max(terrainFloor,level);
        return cameraWet(x,z) ? level : terrainFloor;
    }

    boolean cameraSolid(float x,float z,float radius,float eyeY) {
        return cameraSolid(x,z,radius,eyeY,false);
    }

    boolean cameraSolid(float x,float z,float radius,float eyeY,boolean vehicleDrop) {
        if (!vehicleDrop && !ownsRunner()) return world.solidAt(x,z,radius,eyeY);
        if (!extendedShore || ramp!=null) return cameraSolid(x,z,radius);
        float floor=cameraWet(x,z)?level:world.interiorAt(x,z)?world.floorNear(x,z,eyeY):GroundRelief.height(x,z);
        float underside=eyeY-radius;
        return underside<floor || hitsCollider(x,z,radius,underside,underside);
    }

    private boolean cameraWet(float x,float z) {
        int cell=localCell(x,z);
        if (cell<0) return false;
        byte state=shoreCells[cell];
        if (state==SHORE_CELL) return inWater(x,z,0);
        // No contour goes through this cell, so its first query classifies all of it.
        if (state==0) shoreCells[cell]=state=inWater(x,z,0)?WET_CELL:DRY_CELL;
        return state==WET_CELL;
    }

    void dryOnLand(float dt) {
        if (ownsRunner() || !finite(dt) || dt <= 0 || areas.length == 0) return;
        timeStep(dt);
        recover(dt, .23f, .037f, .072f);
        swimWeight = approach(swimWeight, 0, 4 * dt);
        stroke = approach(stroke, 0, 4 * dt);
    }

    /** Before Runner.step. Returning true consumes the current physical substep. */
    boolean step(Runner runner, float dx, float dz, float dt) {
        if (playerWater != null && ownsRunner() && player != runner) return false;
        if (!finite(dt) || dt <= 0) return ownsRunner();
        if (!finite(dx) || !finite(dz)) { dx = 0; dz = 0; }
        float raw = (float) Math.hypot(dx, dz);
        float drive = unit((raw - .045f) / .955f);
        if (drive > 0 && finite(raw)) { dx /= raw; dz /= raw; }
        else { dx = 0; dz = 0; drive = 0; }

        if (!ownsRunner()) {
            if (extendedShore && reentryLocked) {
                if (drive > 0) { dryOnLand(dt); return false; }
                reentryLocked = false;
            }
            if (!startAccess(runner, dx * drive, dz * drive) && !startBankEntry(runner, dx * drive, dz * drive)) {
                dryOnLand(dt);
                return false;
            }
        }
        player = runner;
        if (playerWater != null) residentUsers.add(this);
        timeStep(dt);
        if (riding()) stepBoard(runner, dx, dz, drive, dt);
        else if (departing >= 0) stepDismount(runner, dt);
        else if (bank != null || startBankExit(runner, dx, dz, drive)) stepBank(runner, dt);
        else stepSwimmer(runner, dx, dz, drive, dt);
        return true;
    }

    Action action(Runner runner) {
        if (bank != null) return Action.NONE;
        if (riding()) return findExit() ? Action.DISMOUNT : Action.NONE;
        return nearbyBoard(runner) >= 0 ? Action.MOUNT : Action.NONE;
    }

    String interactionLabel(Runner runner) {
        if (riding()) return ridingBoat() ? "Выйти из лодки" : "Сойти с SUP";
        if (bank != null) return null;
        int nearby = nearbyBoard(runner);
        if (nearby < 0) return null;
        return boards[nearby].boat ? "Сесть в лодку" : "Сесть на SUP";
    }

    boolean interact(Runner runner) {
        if (bank != null || playerWater != null && player != runner) return false;
        if (riding()) {
            if (!findExit()) return false;
            startDismount(runner);
            return true;
        }
        return interactBoard(runner, nearbyBoard(runner));
    }

    boolean interactBoard(Runner runner, int index) {
        if (bank != null || riding() || playerWater != null && runner != player
                || !mountable(runner, index) || !claimBoard(index)) return false;
        ramp = null;
        floating = false;
        occupied = index;
        mountTime = 0;
        mountX = runner.x;
        mountZ = runner.z;
        mountY = runner.y;
        boatDialogue.restore(0);
        player = runner;
        return true;
    }

    private void startDismount(Runner runner) {
        boards[occupied].speed = 0;
        departing = occupied;
        occupied = -1;
        dismountTime = 0;
        floating = true;
        runner.vx = runner.vz = runner.vy = runner.speed = runner.turnRate = 0;
        boatDialogue.restore(0);
        player = runner;
    }

    boolean dismountResident(Runner runner, ShoreTransition shore) {
        if (playerWater == null || !riding() || runner != player || shore == null || !shore.canExit
                || shore.body != waterArea(runner.x, runner.z, 0) || !dryPoint(shore.landX, shore.landZ)
                || !findExit(shore)) return false;
        startDismount(runner);
        return true;
    }

    /** Nearest checked edges, including each water body's ordinary banks and authored access ramps. */
    ShoreTransition[] residentShoreTransitions(float x, float z, float maxDistance) {
        if (!finite(x) || !finite(z) || !finite(maxDistance) || maxDistance <= 0) return NO_SHORES;
        World.Solid body = waterArea(x, z, 0);
        float limit = maxDistance * maxDistance;
        List<ShoreTransition> shores = new ArrayList<>();
        for (Access access : accesses) {
            float beyondRamp = access.length + .26f;
            float wetX = access.xAt(beyondRamp, 0), wetZ = access.zAt(beyondRamp, 0);
            if (shoreDistance(x, z, body, access.x, access.z, wetX, wetZ) > limit) continue;
            World.Solid rampBody = waterArea(wetX, wetZ, 0);
            if (rampBody == null || (body != null && body != rampBody) || !dryPoint(access.x, access.z)
                    || !swimFits(boards, wetX, wetZ, -1) || !clearRamp(access)) continue;
            shores.add(new ShoreTransition(access.x, world.floor(access.x, access.z), access.z, wetX, wetZ,
                    true, rampBody, access));
        }
        if (extendedShore) {
            for (World.Solid area : areas) {
                if (body != null && area != body) continue;
                if (x < area.minX - maxDistance - BANK_REACH || x > area.maxX + maxDistance + BANK_REACH
                        || z < area.minZ - maxDistance - BANK_REACH || z > area.maxZ + maxDistance + BANK_REACH) continue;
                for (float[] ring : area.rings) collectBanks(shores, ring, area, body, x, z, maxDistance);
            }
        }
        shores.sort((a, b) -> Float.compare(shoreDistance(x, z, body, a.landX, a.landZ, a.waterX, a.waterZ),
                shoreDistance(x, z, body, b.landX, b.landZ, b.waterX, b.waterZ)));
        return shores.toArray(NO_SHORES);
    }

    private boolean clearRamp(Access access) {
        for (float along = 0; along < access.length; along += BANK_SAMPLE * 2) {
            if (!rampFits(access, access.xAt(along, 0), access.zAt(along, 0), boards)) return false;
        }
        return true;
    }

    private void collectBanks(List<ShoreTransition> results, float[] ring, World.Solid area, World.Solid queryBody,
                              float x, float z, float reach) {
        float span = reach + BANK_REACH;
        for (int i = 2; i < ring.length; i += 2) {
            float ax = ring[i - 2], az = ring[i - 1];
            float dx = ring[i] - ax, dz = ring[i + 1] - az;
            float length = (float) Math.hypot(dx, dz);
            if (length < .04f) continue;
            float ux = dx / length, uz = dz / length;
            float nearest = Math.max(0, Math.min(length, (x - ax) * ux + (z - az) * uz));
            if (distanceSquared(x, z, ax + ux * nearest, az + uz * nearest) > span * span) continue;
            int count = Math.max(1, (int) Math.ceil(Math.min(span, length) / SHORE_STEP));
            collectBank(results, area, queryBody, x, z, reach, ax + ux * nearest, az + uz * nearest, -uz, ux);
            for (int step = 1; step <= count; step++) {
                float before = nearest - step * SHORE_STEP, after = nearest + step * SHORE_STEP;
                if (before >= 0) collectBank(results, area, queryBody, x, z, reach, ax + ux * before, az + uz * before, -uz, ux);
                if (after <= length) collectBank(results, area, queryBody, x, z, reach, ax + ux * after, az + uz * after, -uz, ux);
            }
        }
    }

    private void collectBank(List<ShoreTransition> results, World.Solid area, World.Solid queryBody,
                             float x, float z, float reach, float edgeX, float edgeZ, float nx, float nz) {
        float sign = waterArea(edgeX + nx * .2f, edgeZ + nz * .2f, 0) == area ? 1 : -1;
        nx *= sign;
        nz *= sign;
        for (float dry : SHORE_LAND_OFFSETS) {
            float landX = edgeX - nx * dry, landZ = edgeZ - nz * dry;
            float y = world.floor(landX, landZ);
            if (y - level > MAX_BANK_DROP || inWater(landX, landZ, 0) || !dryPoint(landX, landZ)) continue;
            for (float wet : SHORE_WATER_OFFSETS) {
                if (dry + wet > BANK_REACH) break;
                float waterX = edgeX + nx * wet, waterZ = edgeZ + nz * wet;
                if (shoreDistance(x, z, queryBody, landX, landZ, waterX, waterZ) > reach * reach
                        || waterArea(waterX, waterZ, 0) != area || !swimFits(boards, waterX, waterZ, -1)
                        || !bankLineClear(landX, landZ, waterX, waterZ, y)) continue;
                boolean exit = y - level <= MAX_BANK_EXIT && bankClear(waterX, waterZ, y);
                results.add(new ShoreTransition(landX, y, landZ, waterX, waterZ, exit, area, null));
                return;
            }
        }
    }

    private static float shoreDistance(float x, float z, World.Solid queryBody,
                                       float landX, float landZ, float waterX, float waterZ) {
        return queryBody == null ? distanceSquared(x, z, landX, landZ) : distanceSquared(x, z, waterX, waterZ);
    }

    boolean enterResidentWater(Runner runner, ShoreTransition shore) {
        if (playerWater == null || shore == null || ownsRunner() || !runner.grounded || runner.fallen
                || stamina < .15f || Math.abs(runner.y - shore.landY) > .16f
                || distanceSquared(runner.x, runner.z, shore.landX, shore.landZ) > .36f * .36f) return false;
        if (shore.access != null) {
            if (!startAccess(runner, shore.access.ux, shore.access.uz)) return false;
        } else {
            if (!dryPoint(runner.x, runner.z) || inWater(runner.x, runner.z, 0)
                    || distanceSquared(runner.x, runner.z, shore.waterX, shore.waterZ) > BANK_REACH * BANK_REACH
                    || waterArea(shore.waterX, shore.waterZ, 0) != shore.body
                    || !swimFits(boards, shore.waterX, shore.waterZ, -1)
                    || !bankLineClear(runner.x, runner.z, shore.waterX, shore.waterZ, runner.y)) return false;
            bank = new BankCrossing(true, runner.x, runner.z, shore.waterX, shore.waterZ, 1.40f);
            dryX = runner.x;
            dryZ = runner.z;
            haveDryAnchor = true;
        }
        player = runner;
        residentUsers.add(this);
        return true;
    }

    boolean exitResidentWater(Runner runner, ShoreTransition shore) {
        if (playerWater == null || shore == null || !shore.canExit || runner != player
                || bank != null || departing >= 0 || !dryPoint(shore.landX, shore.landZ)) return false;
        if (shore.access != null) {
            if (ramp == shore.access) return true;
            // Steering in toward land will acquire the ramp when the swimmer reaches its slab.
            return floating && shore.access.inWidth(runner.x, runner.z)
                    && distanceSquared(runner.x, runner.z, shore.waterX, shore.waterZ) <= .55f * .55f
                    && rampFits(shore.access, runner.x, runner.z, boards);
        }
        if (!floating || stamina <= 0 || waterArea(runner.x, runner.z, 0) != shore.body
                || distanceSquared(runner.x, runner.z, shore.waterX, shore.waterZ) > .48f * .48f
                || distanceSquared(runner.x, runner.z, shore.landX, shore.landZ) > BANK_REACH * BANK_REACH
                || !bankClear(runner.x, runner.z, shore.landY)
                || !bankLineClear(runner.x, runner.z, shore.landX, shore.landZ, shore.landY)) return false;
        bank = new BankCrossing(false, runner.x, runner.z, shore.landX, shore.landZ, 1.40f);
        return true;
    }

    boolean residentSwimLine(float x, float z, float targetX, float targetZ, int ignoreBoard) {
        return finite(x) && finite(z) && finite(targetX) && finite(targetZ)
                && clearSwimLine(boards, x, z, targetX, targetZ, ignoreBoard);
    }

    boolean vehicleShoreApproach(float x,float z,float y) {
        if (!extendedShore || ownsRunner() || y<level+.04f || y-level>MAX_BANK_DROP) return false;
        int cell=localCell(x,z);
        return cell>=0 && shoreCells[cell]==SHORE_CELL && !inWater(x,z,0);
    }

    boolean vehicleOverWater(float x,float z) {
        return inWater(x,z,0);
    }

    boolean vehicleSplashFits(float x,float z,float radius) {
        if (!inWater(x,z,radius) || !swimFits(boards,x,z,-1)) return false;
        for (Board board:boards) if (board.gapSquared(x,z)<radius*radius) return false;
        return true;
    }

    boolean vehicleShoreContact(float x,float z,float radius,float sole,float step,World.Contact out) {
        return world.contactHeightIgnoring(x,z,radius,sole+step,sole,
                sole+Runner.STANDING_HEIGHT,out,shoreGuards);
    }

    boolean enterFromVehicle(Runner r,float bankX,float bankZ,float directionX,float directionZ) {
        if (!extendedShore || ownsRunner() || !swimFits(boards,r.x,r.z,-1)) return false;
        World.Solid body=waterArea(r.x,r.z,0);
        haveDryAnchor=false;
        for (int i=2;i<=7;i++) {
            float x=bankX-directionX*i*BANK_SAMPLE,z=bankZ-directionZ*i*BANK_SAMPLE;
            if (!sharesBank(body,x,z) || !dryPoint(x,z)) continue;
            dryX=x;dryZ=z;haveDryAnchor=true;
            break;
        }
        floating=true;player=r;reentryLocked=false;
        swimWeight=.48f;stroke=0;
        clothingWet=Math.max(clothingWet,.48f);
        hairWet=Math.max(hairWet,.18f);
        r.y=level-.045f;r.vy=r.turnRate=r.stride=0;
        r.vx=directionX*.42f;r.vz=directionZ*.42f;r.speed=.42f;
        r.grounded=false;r.fallen=false;
        r.clearBufferedJump();r.resetBackwardRun();
        publishStance(r);
        return true;
    }

    private boolean startAccess(Runner r, float dx, float dz) {
        if (reentryLocked) {
            for (Access a : accesses) if (dx * a.ux + dz * a.uz >= .04f) return false;
            reentryLocked = false;
        }
        if (!r.grounded || r.fallen || r.strideAir || r.tip > .12f) return false;
        for (Access a : accesses) {
            float along = a.along(r.x, r.z);
            if (along < -.10f || along >= a.rim || !a.inWidth(r.x, r.z)) continue;
            if (dx * a.ux + dz * a.uz < .04f) continue;
            if (!dryPoint(r.x, r.z) || Math.abs(r.y - world.floor(r.x, r.z)) > .10f) continue;
            ramp = a;
            dryX = r.x;
            dryZ = r.z;
            haveDryAnchor = true;
            return true;
        }
        return false;
    }

    private boolean startBankEntry(Runner r, float dx, float dz) {
        if (!extendedShore || r.fallen || r.tip > .12f || r.climb.active()) return false;
        if (!r.grounded) { dx = r.vx; dz = r.vz; }
        float direction = (float) Math.hypot(dx,dz);
        if (direction < .10f || !nearShoreGuard(r.x,r.z) || !dryPoint(r.x,r.z)) return false;
        float floor = world.floor(r.x,r.z);
        if (floor - level > MAX_BANK_DROP || r.y < floor - .04f)
            return false;
        float speed = Math.max(1.25f, Math.min(3.1f, (float) Math.hypot(r.vx,r.vz)));
        bank = findBank(r,dx/direction,dz/direction,true,speed);
        if (bank == null) return false;
        dryX = r.x; dryZ = r.z; haveDryAnchor = true;
        return true;
    }

    private boolean startBankExit(Runner r, float dx, float dz, float drive) {
        if (!extendedShore || !floating || drive < .10f || stamina <= 0 ||
                inWater(r.x+dx*BANK_NEAR,r.z+dz*BANK_NEAR,0)) return false;
        bank = findBank(r,dx,dz,false,1.40f);
        return bank != null;
    }

    private boolean nearShoreGuard(float x, float z) {
        int cell = localCell(x,z);
        if (cell<0 || shoreCells[cell]!=SHORE_CELL) return false;
        List<World.Solid> solids=world.cells.get(cell);
        for (int i=0;i<solids.size();i++) {
            World.Solid s=solids.get(i);
            if (shoreGuards.contains(s) && s.hit(x,z,BANK_NEAR)) return true;
        }
        return false;
    }

    private byte[] indexShoreCells() {
        byte[] marked=new byte[world.columns*world.rows];
        for (World.Solid area:areas) for (float[] ring:area.rings) {
            for (int i=2;i<ring.length;i+=2) {
                int left=Math.max(0,column(Math.min(ring[i-2],ring[i])-BANK_NEAR));
                int right=Math.min(world.columns-1,column(Math.max(ring[i-2],ring[i])+BANK_NEAR));
                int top=Math.max(0,row(Math.min(ring[i-1],ring[i+1])-BANK_NEAR));
                int bottom=Math.min(world.rows-1,row(Math.max(ring[i-1],ring[i+1])+BANK_NEAR));
                for (int z=top;z<=bottom;z++) {
                    for (int x=left;x<=right;x++) marked[z*world.columns+x]=SHORE_CELL;
                }
            }
        }
        return marked;
    }

    private BankCrossing findBank(Runner r, float dx, float dz, boolean entering, float speed) {
        boolean across = false;
        for (float distance = BANK_SAMPLE; distance <= BANK_REACH; distance += BANK_SAMPLE) {
            float x = r.x + dx * distance, z = r.z + dz * distance;
            if (inWater(x,z,0) != entering) {
                if (across || distance >= BANK_NEAR) return null;
                continue;
            }
            across = true;
            if (entering ? !swimFits(boards,x,z,-1) : !dryPoint(x,z)) continue;
            float landing = entering ? r.y : world.floor(x,z);
            if (!entering && landing - level > MAX_BANK_EXIT) return null;
            if (bankLineClear(r.x,r.z,x,z,landing) && (entering || bankClear(r.x,r.z,landing)))
                return new BankCrossing(entering,r.x,r.z,x,z,speed);
            return null;
        }
        return null;
    }

    private boolean bankLineClear(float x,float z,float endX,float endZ,float y) {
        int count=Math.max(1,(int)Math.ceil(Math.hypot(endX-x,endZ-z)/BANK_SAMPLE));
        for (int i=1;i<=count;i++) {
            float t=(float)i/count;
            if (!bankClear(mix(x,endX,t),mix(z,endZ,t),y)) return false;
        }
        return true;
    }

    private boolean bankClear(float x, float z, float y) {
        return !landObstruction.blocks(x,z,RADIUS,y) &&
                !world.contactHeightIgnoring(x,z,RADIUS,y+.17f,y,y+Runner.STANDING_HEIGHT,contact,shoreGuards);
    }

    private void stepBank(Runner r, float dt) {
        BankCrossing crossing = bank;
        float distance = (float) Math.hypot(crossing.x - r.x,crossing.z - r.z);
        float t = distance == 0 ? 1 : Math.min(1, crossing.speed * dt / distance);
        float y = r.y, vy = r.vy;
        if (!crossing.entering) {
            float floor = world.floor(crossing.x,crossing.z);
            y = approach(r.y,floor,2.8f*dt);
            if (y < floor) t = 0; // Pull up before moving over the dry rim.
        }
        float x = mix(r.x,crossing.x,t), z = mix(r.z,crossing.z,t);
        boolean wet = inWater(x,z,0);
        if (crossing.entering) {
            if (wet || !r.grounded) {
                y += vy*dt - .5f*GRAVITY*dt*dt;
                vy -= GRAVITY*dt;
            }
            float support = wet ? level-SWIM_DEPTH : world.floor(x,z);
            if (y <= support) { y = support; vy = 0; }
        }
        if (!bankClear(x,z,y) || (wet && t == 1 && crossing.entering && !swimFits(boards,x,z,-1))) {
            if (crossing.entering) rescue(r);
            else abortBankExit(r,crossing);
            return;
        }
        r.vx=(x-r.x)/dt; r.vz=(z-r.z)/dt; r.vy=(y-r.y)/dt;
        r.x=x; r.z=z; r.y=y;
        if (crossing.entering) r.vy = vy;
        r.grounded=!wet && Math.abs(y-world.floor(x,z))<.008f;
        r.speed=(float)Math.hypot(r.vx,r.vz);
        float turn=r.speed>.04f?turn(r.heading,yaw(r.vx,r.vz),3.6f,dt):0;
        r.heading=wrap(r.heading+turn); r.turnRate=turn/dt;
        publishStance(r);
        swimWeight=approach(swimWeight,smooth((level-y-.13f)/.62f),dt*2.8f);
        stroke=approach(stroke,0,dt*3.5f);
        updateWetness(r,dt);
        if (t == 1 && crossing.entering && y <= level-SWIM_DEPTH+.012f) {
            bank=null; floating=true;
        } else if (t == 1 && !crossing.entering) {
            finishDry(r,x,z,true);
        }
    }

    private void abortBankExit(Runner r,BankCrossing crossing) {
        bank=null;
        if (!swimFits(boards,r.x,r.z,-1)) {
            if (!swimFits(boards,crossing.startX,crossing.startZ,-1)) { rescue(r); return; }
            r.x=crossing.startX; r.z=crossing.startZ;
        }
        r.y=Math.min(r.y,level+.1f);
        r.vx=r.vz=r.vy=r.speed=0;
        r.grounded=false;
        publishStance(r);
    }

    private void stepSwimmer(Runner r, float dx, float dz, float drive, float dt) {
        float oldX = r.x, oldZ = r.z;
        float depth = floating ? SWIM_DEPTH : level - rampFloor(ramp, r.x, r.z);
        float afloat = smooth((depth - .13f) / .62f);
        // The arms pull between the catch and recovery keys, then the body glides.
        float pull = smooth((phase - .08f) / .12f) * smooth((.65f - phase) / .23f);
        float swimSpeed = (.72f + .48f * (float) Math.sqrt(stamina)) *
                (1 + stroke * (.18f * pull - .09f));
        float wish = mix(1.55f, swimSpeed, afloat) * drive;
        float oldVX = r.vx, oldVZ = r.vz;
        if (drive > 0) {
            float changeX = dx * wish - r.vx, changeZ = dz * wish - r.vz;
            float change = (float) Math.hypot(changeX, changeZ);
            float impulse = mix(4.8f, 1.15f + .48f * pull, afloat) * dt;
            float scale = change > impulse ? impulse / change : 1;
            r.vx += changeX * scale;
            r.vz += changeZ * scale;
        } else {
            float drag = (float) Math.exp(-mix(6.8f, 1.55f, afloat) * dt);
            r.vx *= drag;
            r.vz *= drag;
        }

        float mx = (oldVX + r.vx) * .5f * dt, mz = (oldVZ + r.vz) * .5f * dt;
        if (!moveSwimmer(r, oldX + mx, oldZ + mz)) {
            if (!moveSwimmer(r, oldX + mx, oldZ)) r.vx = 0;
            if (ownsRunner() && !moveSwimmer(r, r.x, oldZ + mz)) r.vz = 0;
        }
        if (!ownsRunner()) {
            recover(dt, .23f, .037f, .072f);
            return;
        }

        depth = floating ? SWIM_DEPTH : level - rampFloor(ramp, r.x, r.z);
        float targetY = floating ? level - SWIM_DEPTH : Math.max(level - SWIM_DEPTH, level - depth);
        afloat = smooth((depth - .13f) / .62f);
        swimWeight = approach(swimWeight, afloat, dt * 2.8f);
        stroke = approach(stroke, drive * afloat * (.62f + .38f * stamina), dt * 3.5f);
        phase = unitPhase(phase + dt * (.45f + .53f * stroke));
        float wave = .022f * (float) Math.sin(clock * 3.2f + r.x * .31f - r.z * .24f);
        float oldY = r.y;
        r.y = mix(r.y, targetY + wave * swimWeight, response(10, dt));
        r.vy = (r.y - oldY) / dt;
        r.grounded = !floating && depth < .18f;
        r.speed = (float) Math.hypot(r.vx, r.vz);
        float turn = drive > .04f ? turn(r.heading, yaw(dx, dz), mix(5.0f, 2.8f, afloat), dt) : 0;
        r.heading = wrap(r.heading + turn);
        r.turnRate = turn / dt;
        publishStance(r);
        r.stride = mix(r.stride, r.grounded ? unit(r.speed / 1.25f) : 0, response(10, dt));
        if (r.grounded) r.phase += (float) Math.hypot(r.x - oldX, r.z - oldZ) * 5.05f;

        updateWetness(r, dt);
        float effort = .007f + .052f * drive;
        if (floating) {
            stamina = Math.max(0, stamina - effort * dt);
            if (stamina == 0) rescue(r);
        } else if (depth < .015f) {
            recover(dt, .17f, .030f, .060f);
        } else {
            // The submerged slab can support a tired wader during the climb.
            float effortOnSlope = smooth((depth - .25f) / .50f);
            stamina = unit(stamina + mix(.12f, -effort * .4f, effortOnSlope) * dt);
            if (stamina == 0 && r.vx * ramp.ux + r.vz * ramp.uz >= -.04f) rescue(r);
        }
    }

    private void updateWetness(Runner r, float dt) {
        float contactDepth = Math.max(0, level - r.y);
        clothingWet = mix(clothingWet, 1, response(1.8f * unit(contactDepth / .60f), dt));
        // SwimPose applies the same blended dive to the rendered head.
        float hairY = r.y + mix(1.72f, SWIM_DEPTH + .25f, swimWeight) - headDip() * swimWeight;
        float hairContact = unit((level - hairY) / .075f);
        hairWet = mix(hairWet, 1, response(1.8f * hairContact, dt));
    }

    private boolean moveSwimmer(Runner r, float x, float z) {
        if (ramp != null) {
            float along = ramp.along(x, z);
            if (playerWater != null && along <= .07f && r.vx * ramp.ux + r.vz * ramp.uz < -.02f
                    && dryPoint(x, z) && Math.abs(r.y - world.floor(x, z)) < .035f) {
                finishDry(r, x, z, true);
                return true;
            }
            if (along >= -.10f && along < ramp.length && ramp.inWidth(x, z) && rampFits(ramp, x, z, boards)) {
                r.x = x;
                r.z = z;
                return true;
            }
            if (along < ramp.rim - RADIUS && dryPoint(x, z) &&
                    Math.abs(r.y - world.floor(x, z)) < .035f) {
                finishDry(r, x, z, true);
                return true;
            }
            if (along < ramp.length) return false;
        } else {
            Access next = wetAccess(x, z);
            if (next != null) {
                ramp = next;
                floating = false;
                r.x = x;
                r.z = z;
                return true;
            }
        }
        if (!swimFits(boards, x, z, -1)) return false;
        ramp = null;
        floating = true;
        r.x = x;
        r.z = z;
        return true;
    }

    private void stepBoard(Runner r, float dx, float dz, float drive, float dt) {
        Board b = boards[occupied];
        float oldY = r.y, oldHeading = r.heading;
        r.grounded = false;
        swimWeight = approach(swimWeight, 0, dt / MOUNT_SECONDS);
        if (mountTime < MOUNT_SECONDS) {
            mountTime = Math.min(MOUNT_SECONDS, mountTime + dt);
            placeBoardingRunner(r, b);
            r.heading = wrap(r.heading + turn(r.heading, b.heading, 8, dt));
            r.vx = r.vz = r.speed = 0;
            stroke = approach(stroke, 0, 4 * dt);
        } else {
            float separation = drive > 0 ? wrap(yaw(dx, dz) - b.heading) : 0;
            float steer = Math.max(-1, Math.min(1, separation * 2.1f));
            float goal = wrap(b.heading + steer * (1.86f - .20f * b.speed) * (b.boat ? .85f : 1f) * dt);
            float alignment = Math.max(0, (float) Math.cos(separation));
            float target = b.maxSpeed * drive * (.18f + .82f * alignment);
            float oldSpeed = b.speed;
            float rate = target > oldSpeed ? (b.boat ? 1.17f : 1.46f) : .30f + .63f * oldSpeed;
            b.speed = approach(oldSpeed, target, rate * dt);
            float heading = b.heading + wrap(goal - b.heading) * .5f;
            float distance = (oldSpeed + b.speed) * .5f * dt;
            float x = b.x + (float) Math.sin(heading) * distance;
            float z = b.z - (float) Math.cos(heading) * distance;
            boolean moved = boardFits(boards, occupied, x, z, goal);
            if (moved) {
                b.x = x;
                b.z = z;
                b.heading = goal;
            } else {
                b.speed = 0;
                if (boardFits(boards, occupied, b.x, b.z, goal)) b.heading = goal;
            }
            if (b.boat && !boatDialogue.finished()) {
                boatDialogue.step(dt, moved && drive > .12f && b.speed > .35f);
                boatDialogueCompleted |= boatDialogue.finished();
            }
            r.x = b.seatX();
            r.z = b.seatZ();
            r.y = b.y + b.deck;
            r.heading = b.heading;
            r.vx = (float) Math.sin(b.heading) * b.speed;
            r.vz = -(float) Math.cos(b.heading) * b.speed;
            r.speed = b.speed;
            stroke = approach(stroke, drive * (.45f + .55f * alignment), 3.3f * dt);
            phase = unitPhase(phase + dt * (.38f + .67f * stroke));
        }
        r.vy = (r.y - oldY) / dt;
        r.turnRate = wrap(r.heading - oldHeading) / dt;
        r.stride = 0;
        publishStance(r);
        if (r.y >= level) recover(dt, .105f, .016f, .028f);
    }

    private void placeBoardingRunner(Runner r, Board b) {
        // Rise beside the hull before moving over its raised ends.
        float rise = smooth(mountTime / MOUNT_RISE_SECONDS);
        float slide = (mountTime - MOUNT_RISE_SECONDS) / MOUNT_SLIDE_SECONDS;
        float across = mountAcross(mountTime);
        float settle = smooth((slide - .55f) / .45f);
        float clearance = b.boat ? .20f : MOUNT_CLEARANCE;
        r.x = mix(mountX, b.seatX(), across);
        r.z = mix(mountZ, b.seatZ(), across);
        r.y = mix(mountY, b.y + b.deck + clearance, rise) - clearance * settle;
    }

    private static float mountAcross(float elapsed) {
        return smooth((elapsed - MOUNT_RISE_SECONDS) / MOUNT_SLIDE_SECONDS);
    }

    private int nearbyBoard(Runner r) {
        if (departing >= 0 || !floating && (ramp == null || swimWeight < .66f)) return -1;
        int index = -1;
        float best = BOARD_REACH * BOARD_REACH;
        for (int i = 0; i < boards.length; i++) {
            Board board = boards[i];
            float distance = board.gapSquared(r.x, r.z);
            if (distance < best && mountable(r, i)) {
                best = distance;
                index = i;
            }
        }
        return index;
    }

    private boolean mountable(Runner r, int index) {
        if (!canClaimBoard(index) || departing >= 0 || !floating && (ramp == null || swimWeight < .66f)) return false;
        Board b = boards[index];
        return b.gapSquared(r.x, r.z) < BOARD_REACH * BOARD_REACH
                && clearSwimLine(boards, r.x, r.z, b.seatX(), b.seatZ(), index);
    }

    private boolean findExit() { return findExit(null); }

    private boolean findExit(ShoreTransition shore) {
        Board b = boards[occupied];
        if (mountTime < MOUNT_SECONDS || b.speed > EXIT_SPEED) return false;
        float s = (float) Math.sin(b.heading), c = (float) Math.cos(b.heading);
        float best = Float.POSITIVE_INFINITY;
        for (int i = 0; i < EXIT_SIDE.length; i++) {
            float side = EXIT_SIDE[i] * (b.width * .5f + RADIUS + .14f);
            float along = EXIT_ALONG[i];
            if (EXIT_SIDE[i] == 0) along += Math.copySign((b.length - BOARD_LENGTH) * .5f, along);
            float x = b.x + c * side + s * along, z = b.z + s * side - c * along;
            float score = shore == null ? exitScore(b, x, z) : exitToward(b, x, z, shore.waterX, shore.waterZ);
            if (score >= best || b.gapSquared(x, z) < RADIUS * RADIUS ||
                    !clearSwimLine(boards, b.seatX(), b.seatZ(), x, z, occupied)) continue;
            best = score;
            exitX = x;
            exitZ = z;
        }
        return best < Float.POSITIVE_INFINITY;
    }

    private float exitScore(Board b, float x, float z) {
        if (accesses.length == 0) return distanceSquared(b.x, b.z, x, z);
        float score = Float.POSITIVE_INFINITY;
        for (Access a : accesses) {
            score = Math.min(score, exitToward(b, x, z, a.xAt(a.length, 0), a.zAt(a.length, 0)));
        }
        return score;
    }

    private float exitToward(Board b, float x, float z, float targetX, float targetZ) {
        float distance = (float) Math.hypot(targetX - x, targetZ - z);
        // Prefer the side that lets the swimmer head straight for shore.
        for (float d = .20f; d < Math.min(distance, b.length + 1); d += .20f) {
            float t = d / distance;
            if (b.gapSquared(mix(x, targetX, t), mix(z, targetZ, t)) < RADIUS * RADIUS) return distance + 100;
        }
        return distance;
    }

    private void stepDismount(Runner r, float dt) {
        Board b = boards[departing];
        float slide = dismountSlideSeconds(b, exitX, exitZ);
        float duration = slide + DISMOUNT_DROP_SECONDS;
        dismountTime = Math.min(duration, dismountTime + dt);
        float across = smooth(dismountTime / slide);
        // The feet stay on deck until the root clears the entire hull.
        float drop = smooth((dismountTime - slide) / DISMOUNT_DROP_SECONDS);
        Access a = wetAccess(exitX, exitZ);
        float depth = a == null ? SWIM_DEPTH : level - rampFloor(a, exitX, exitZ);
        float y = Math.max(level - SWIM_DEPTH, level - depth);
        float x = mix(b.seatX(), exitX, across), z = mix(b.seatZ(), exitZ, across);
        y = mix(b.y + b.deck, y, drop);
        r.vx = (x - r.x) / dt;
        r.vz = (z - r.z) / dt;
        r.vy = (y - r.y) / dt;
        r.x = x; r.z = z; r.y = y;
        r.speed = (float) Math.hypot(r.vx, r.vz);
        swimWeight = drop * smooth((depth - .13f) / .62f);
        stroke = approach(stroke, 0, 4 * dt);
        updateWetness(r, dt);
        if (dismountTime >= duration) {
            departing = -1;
            releaseBoard();
            ramp = a;
            floating = a == null;
            r.vx = r.vz = r.vy = r.speed = 0;
        }
    }

    private static float dismountSlideSeconds(Board b, float x, float z) {
        return .09f + .24f * (float) Math.hypot(x - b.seatX(), z - b.seatZ());
    }

    private boolean clearSwimLine(Board[] fleet, float x, float z, float endX, float endZ, int ignoreBoard) {
        int steps = Math.max(1, (int) Math.ceil(Math.hypot(endX - x, endZ - z) / .18f));
        for (int i = 1; i <= steps; i++) {
            float t = (float) i / steps;
            if (!swimFits(fleet, mix(x, endX, t), mix(z, endZ, t), ignoreBoard)) return false;
        }
        return true;
    }

    private boolean boardFits(Board[] fleet, int moving, float x, float z, float heading) {
        Board hull = fleet[moving];
        float radius = hull.hullRadius;
        float s = (float) Math.sin(heading), c = (float) Math.cos(heading);
        for (int i = 0; i < HULL_SLICES; i++) {
            float along = (i + .5f) * hull.sliceLength - hull.length * .5f;
            float px = x + s * along, pz = z - c * along;
            if (!inWater(px, pz, radius) ||
                    hitsCollider(px, pz, radius, level - .06f, level - .12f)) return false;
            if (fleet == boards && blocksOtherSwimmer(px, pz, radius)) return false;
            for (Access a : accesses) {
                float position = a.along(px, pz) - radius;
                if (position < a.length && Math.abs(a.side(px, pz)) < a.width * .5f + radius &&
                        a.slopeFloor(position) > level - .11f) return false;
            }
            for (int j = 0; j < fleet.length; j++) {
                if (j != moving && fleet[j].overlapsHullSlice(px, pz, radius)) return false;
            }
        }
        return true;
    }

    private boolean blocksOtherSwimmer(float x, float z, float radius) {
        if (playerWater != null && playerWater.blocksSwimmer(x, z, radius)) return true;
        for (WaterSystem resident : residentUsers) {
            if (resident != this && resident.blocksSwimmer(x, z, radius)) return true;
        }
        return false;
    }

    private boolean blocksSwimmer(float x, float z, float radius) {
        if (player == null || !ownsRunner() || occupied >= 0 && mountTime >= MOUNT_SECONDS) return false;
        float reach = radius + RADIUS;
        return (player.y <= level + .28f && distanceSquared(x, z, player.x, player.z) < reach * reach)
                || departing >= 0 && distanceSquared(x, z, exitX, exitZ) < reach * reach;
    }

    private boolean swimFits(Board[] fleet, float x, float z, int ignoreBoard) {
        if (!inWater(x, z, RADIUS) || hitsCollider(x, z, RADIUS, level - .12f, level - .38f)) return false;
        for (int i = 0; i < fleet.length; i++) {
            if (i != ignoreBoard && fleet[i].gapSquared(x, z) < RADIUS * RADIUS) return false;
        }
        return true;
    }

    boolean blocksFenceClimb(float x,float z,float radius){
        if(areas.length==0)return false;
        return inWater(x,z,0f)||inWater(x-radius,z,0f)||inWater(x+radius,z,0f)||
                inWater(x,z-radius,0f)||inWater(x,z+radius,0f);
    }

    private boolean inWater(float x, float z, float radius) {
        return waterArea(x,z,radius) != null;
    }

    private World.Solid waterArea(float x, float z, float radius) {
        if (!World.inside(world.boundary, x, z) || (radius>0&&World.near(world.boundary, x, z, radius))) return null;
        int row = areaRow(x,z,radius);
        for (int i = 0; i < areas.length; i++) {
            World.Solid area = areas[i];
            RingRows[] rings = row < 0 ? null : areaRows[i];
            if (!(rings == null ? area.contains(x,z) : containsInRow(area,rings,row,x,z))) continue;
            if (radius > 0 && nearArea(area,rings,row,x,z,radius)) continue;
            return area;
        }
        return null;
    }

    private int areaRow(float x,float z,float radius) {
        if (areaRows == null || !(radius >= 0 && radius <= MAX_ROW_RADIUS
                && Math.abs(x) <= ROW_COORDINATE_LIMIT && Math.abs(z) <= ROW_COORDINATE_LIMIT)) return -1;
        int row = row(z);
        return row >= 0 && row < world.rows ? row : -1;
    }

    private RingRows[][] indexAreaRows() {
        if (!extendedShore || world.rows > MAX_INDEX_ROWS || !(Math.abs(world.originZ) <= ROW_COORDINATE_LIMIT))
            return null;
        RingRows[][] index = new RingRows[areas.length][];
        for (int i = 0; i < areas.length; i++) {
            float[][] rings = areas[i].rings;
            index[i] = new RingRows[rings.length];
            for (int j = 0; j < rings.length; j++) index[i][j] = new RingRows(rings[j]);
        }
        return index;
    }

    private static boolean containsInRow(World.Solid area,RingRows[] rings,int row,float x,float z) {
        if (x < area.minX || x > area.maxX || z < area.minZ || z > area.maxZ || !rings[0].inside(row,x,z)) return false;
        for (int i = 1; i < rings.length; i++) if (rings[i].inside(row,x,z)) return false;
        return true;
    }

    private static boolean nearArea(World.Solid area,RingRows[] rings,int row,float x,float z,float radius) {
        for (int i = 0; i < area.rings.length; i++) {
            if (rings == null ? World.near(area.rings[i],x,z,radius) : rings[i].near(row,x,z,radius)) return true;
        }
        return false;
    }

    /** Candidate edges for a horizontal ray or a radius query within one World row. */
    private final class RingRows {
        final float[] ring;
        final float[][][] rows;

        RingRows(float[] ring) {
            this.ring = ring;
            for (float point : ring) {
                if (!(Math.abs(point) <= ROW_COORDINATE_LIMIT)) {
                    rows = null;
                    return;
                }
            }
            List<ArrayList<float[]>> pending = new ArrayList<>(world.rows);
            for (int i = 0; i < world.rows; i++) pending.add(null);
            for (int i = 2; i < ring.length; i += 2) {
                // The extra margin covers float rounding in the segment projection on bounded maps.
                int first = Math.max(0,row(Math.min(ring[i-1],ring[i+1]) - ROW_MARGIN));
                int last = Math.min(world.rows-1,row(Math.max(ring[i-1],ring[i+1]) + ROW_MARGIN));
                if (first > last) continue;
                float[] edge = {ring[i-2],ring[i-1],ring[i],ring[i+1]};
                for (int j = first; j <= last; j++) {
                    ArrayList<float[]> edges = pending.get(j);
                    if (edges == null) {
                        edges = new ArrayList<>();
                        pending.set(j,edges);
                    }
                    edges.add(edge);
                }
            }
            rows = new float[world.rows][][];
            for (int i = 0; i < rows.length; i++) {
                ArrayList<float[]> edges = pending.get(i);
                rows[i] = edges == null ? EMPTY_ROW : edges.toArray(EMPTY_ROW);
            }
        }

        boolean inside(int row,float x,float z) {
            if (rows == null) return World.inside(ring,x,z);
            boolean inside = false;
            for (float[] edge : rows[row]) inside ^= World.inside(edge,x,z);
            return inside;
        }

        boolean near(int row,float x,float z,float radius) {
            if (rows == null) return World.near(ring,x,z,radius);
            for (float[] edge : rows[row]) if (World.near(edge,x,z,radius)) return true;
            return false;
        }
    }

    private Access wetAccess(float x, float z) {
        for (Access a : accesses) {
            float along = a.along(x, z);
            if (along > a.rim + .48f && along < a.length && a.inWidth(x, z) && rampFits(a, x, z, boards))
                return a;
        }
        return null;
    }

    private boolean rampFits(Access a, float x, float z, Board[] fleet) {
        if (!World.inside(world.boundary, x, z) || World.near(world.boundary, x, z, RADIUS)) return false;
        float y = rampFloor(a, x, z);
        if (hitsCollider(x, z, RADIUS, y + .17f, y)) return false;
        if (y < level) {
            for (Board b : fleet) if (b.gapSquared(x, z) < RADIUS * RADIUS) return false;
        }
        return true;
    }

    private float rampFloor(Access a, float x, float z) {
        float along = a.along(x, z);
        return along < a.rim ? world.floor(x, z) : a.slopeFloor(along);
    }

    private boolean dryPoint(float x, float z) {
        return dryTerrain(x,z) && !landObstruction.blocks(x,z,RADIUS,world.floor(x,z));
    }

    private boolean dryTerrain(float x, float z) {
        if (!world.walkable(x, z)) return false;
        float y = world.floor(x, z);
        return y >= level + .015f && !world.contact(x, z, RADIUS, y + .17f, y, contact);
    }

    private void rescue(Runner r) {
        float best = Float.POSITIVE_INFINITY, targetX = world.spawnX, targetZ = world.spawnZ;
        World.Solid body=extendedShore?waterArea(r.x,r.z,0):null;
        if (extendedShore && body==null && bank!=null && bank.entering) body=waterArea(bank.x,bank.z,0);
        float[] anchor=safeAnchor(body);
        if (anchor!=null) {
            targetX = anchor[0];
            targetZ = anchor[1];
            best = distanceSquared(r.x, r.z, targetX, targetZ);
        }
        for (Access a : accesses) {
            if (body!=null && body!=waterArea(a.xAt(a.length,0),a.zAt(a.length,0),0)) continue;
            float limit = a.width * .5f - RADIUS - .03f;
            float side = Math.max(-limit, Math.min(limit, a.side(r.x, r.z)));
            for (int i = 0; i < 2; i++) {
                float across = i == 0 ? side : 0;
                float x = a.xAt(0, across), z = a.zAt(0, across);
                float distance = distanceSquared(r.x, r.z, x, z);
                if (distance < best && dryPoint(x, z) && dryPoint(a.xAt(-.38f, across), a.zAt(-.38f, across))) {
                    best = distance;
                    targetX = x;
                    targetZ = z;
                }
            }
        }
        if (best < Float.POSITIVE_INFINITY || dryPoint(targetX, targetZ)) {
            finishDry(r, targetX, targetZ, false);
            reentryLocked = true;
            return;
        }
        // A vehicle may have taken the usual fallback point since the swimmer entered.
        for (float offset:new float[]{1,2,4,6}) {
            for (int i=0;i<8;i++) {
                double angle=i*(Math.PI/4);
                float x=world.spawnX+offset*(float)Math.cos(angle),z=world.spawnZ+offset*(float)Math.sin(angle);
                if (!dryPoint(x,z)) continue;
                finishDry(r,x,z,false);
                reentryLocked = true;
                return;
            }
        }
    }

    private float[] safeAnchor(World.Solid body) {
        if (!haveDryAnchor || (body!=null && !sharesBank(body,dryX,dryZ))) return null;
        if (dryPoint(dryX,dryZ)) return new float[]{dryX,dryZ};
        if (body==null) return null;
        for (float offset:new float[]{.45f,.8f,1.25f,1.8f,2.6f,3.8f,5.4f}) {
            for (int i=0;i<12;i++) {
                double angle=i*(Math.PI/6);
                float x=dryX+offset*(float)Math.cos(angle),z=dryZ+offset*(float)Math.sin(angle);
                if (sharesBank(body,x,z) && dryPoint(x,z)) return new float[]{x,z};
            }
        }
        return null;
    }

    private boolean sharesBank(World.Solid body, float x, float z) {
        if (body==null || !nearShoreGuard(x,z) || !dryTerrain(x,z)) return false;
        for (int i=0;i<12;i++) {
            double heading=i*(Math.PI/6);
            float px=x+.76f*(float)Math.cos(heading),pz=z+.76f*(float)Math.sin(heading);
            if (body==waterArea(px,pz,0)) return true;
        }
        return false;
    }

    private void finishDry(Runner r, float x, float z, boolean walking) {
        ramp = null;
        bank = null;
        floating = false;
        r.x = x;
        r.z = z;
        r.y = world.floor(x, z);
        if (!walking) r.vx = r.vz = r.stride = 0;
        r.vy = r.tip = r.tipSpeed = r.turnRate = 0;
        r.fallen = false;
        r.grounded = true;
        r.speed = (float) Math.hypot(r.vx, r.vz);
        publishStance(r);
        swimWeight = stroke = 0;
        if (playerWater != null) releaseBoardReservation();
    }

    private static void publishStance(Runner r) {
        r.comOffset = r.comVelocity = r.stepOffset = r.runBlend = r.compression = r.landingImpact = 0;
        r.strideAir = !r.grounded;
        r.leftSupport = r.rightSupport = r.grounded;
        r.supportForce = r.grounded ? 1 : 0;
        r.leftLoad = r.rightLoad = r.supportForce * .5f;
    }

    private int column(float x) { return (int)Math.floor((x-world.originX)/World.CELL); }
    private int row(float z) { return (int)Math.floor((z-world.originZ)/World.CELL); }

    private int localCell(float x,float z) {
        int cx=column(x),cz=row(z);
        return cx>=0 && cx<world.columns && cz>=0 && cz<world.rows ? cz*world.columns+cx : -1;
    }

    private boolean hitsCollider(float x, float z, float radius, float maxFloor, float sole) {
        int cell = localCell(x,z);
        if (cell>=0) {
            List<World.Solid> solids = world.cells.get(cell);
            for (int i = 0; i < solids.size(); i++) {
                World.Solid s = solids.get(i);
                if (Float.isInfinite(s.height)) {
                    if (!shoreGuards.contains(s) && s.hit(x, z, radius)) return true;
                } else if (!Float.isInfinite(maxFloor) && s.hit(x, z, radius)) {
                    float top = s.step ? GroundRelief.height(x, z) + s.height : s.railTop(x, z);
                    if (top > (s.step ? maxFloor : sole) + .001f) return true;
                }
            }
        }
        if (Float.isInfinite(maxFloor)) return false;
        contact.depth = 0;
        for (float[] box : world.supports) {
            if (box[4] > maxFloor + .001f) contact.box(box, x, z, radius);
        }
        return contact.depth > 0;
    }

    private void loadShoreGuards(JSONArray explicit) throws Exception {
        float[][] rings = new float[explicit == null ? 0 : explicit.length()][];
        for (int i = 0; i < rings.length; i++) rings[i] = readRing(explicit.getJSONArray(i));
        Set<World.Solid> checked = new HashSet<>();
        for (List<World.Solid> cell : world.cells) {
            for (World.Solid s : cell) {
                if (!Float.isInfinite(s.height) || !checked.add(s)) continue;
                if (explicit == null && inferredShoreGuard(s)) shoreGuards.add(s);
                for (float[] ring : rings) {
                    if (Arrays.equals(ring, s.rings[0])) shoreGuards.add(s);
                }
            }
        }
    }

    /** Older baked metadata can identify the canal block via the shoreline and distributed wet probes. */
    private boolean inferredShoreGuard(World.Solid s) {
        if (s.maxX - s.minX < 10 || s.maxZ - s.minZ < 10) return false;
        for (Access a : accesses) {
            if (!s.hit(a.x, a.z, RADIUS) && !s.contains(a.xAt(a.rim - .22f, 0), a.zAt(a.rim - .22f, 0)) &&
                    guardProbe(s, a, a.rim + .22f, 0) && guardProbe(s, a, a.length, 0) &&
                    guardProbe(s, a, a.length + 3, 0) && guardProbe(s, a, a.length + 7, -2.4f) &&
                    guardProbe(s, a, a.length + 7, 2.4f)) return true;
        }
        return false;
    }

    private boolean guardProbe(World.Solid s, Access a, float along, float side) {
        float x = a.xAt(along, side), z = a.zAt(along, side);
        return s.contains(x, z) && inWater(x, z, 0);
    }

    float[] snapshot() {
        boolean hasBoat = boat() != null;
        float[] out = new float[SAVE_HEADER + boards.length * 4 + (hasBoat ? 1 : 0)];
        out[0] = hasBoat ? BOAT_SAVE_VERSION : SAVE_VERSION;
        boolean boarding = riding() && mountTime < MOUNT_SECONDS;
        out[1] = boarding ? BOARDING_SUP : riding() ? SUP :
                departing >= 0 ? LEAVING_SUP : bank != null ? (bank.entering ? ENTERING_BANK : LEAVING_BANK) :
                floating ? SWIM : ramp != null ? WADE : LAND;
        if (ownsRunner() && player != null) {
            out[2] = player.x; out[3] = player.z; out[4] = player.y; out[5] = player.heading;
            out[6] = player.vx; out[7] = player.vz; out[8] = player.vy;
        }
        out[9] = stamina; out[10] = clothingWet; out[11] = hairWet;
        out[12] = swimWeight; out[13] = stroke; out[14] = phase;
        out[15] = -1; out[16] = departing >= 0 ? departing : occupied; out[17] = clock;
        if (boarding) {
            out[18] = mountTime; out[19] = mountX; out[20] = mountZ; out[21] = mountY;
        } else if (departing >= 0) {
            out[18] = dismountTime; out[19] = exitX; out[20] = exitZ;
        } else if (bank != null) {
            out[18] = bank.startX; out[19] = bank.x; out[20] = bank.z; out[21] = bank.startZ;
        } else if (extendedShore && floating && haveDryAnchor) {
            out[18] = dryX; out[19] = dryZ; out[21] = 1;
        } else if (!ownsRunner()) {
            out[21] = reentryLocked ? 1 : 0;
        }
        for (int i = 0; i < accesses.length; i++) if (accesses[i] == ramp) out[15] = i;
        for (int i = 0; i < boards.length; i++) {
            Board b = boards[i];
            int p = SAVE_HEADER + i * 4;
            out[p] = b.x; out[p + 1] = b.z; out[p + 2] = b.heading; out[p + 3] = b.speed;
        }
        if (hasBoat) out[out.length - 1] = boatDialogue.snapshot();
        return out;
    }

    /** Call after the host's land restore. A false result leaves its Runner position alone. */
    boolean restore(float[] src, Runner r) {
        if (playerWater != null || areas.length == 0 || src == null || src.length < SAVE_HEADER) return false;
        boolean legacy = src.length == SAVE_HEADER + supCount * 4 && src[0] == SAVE_VERSION;
        boolean hasBoat = boat() != null;
        if (!legacy && (!hasBoat || src.length != SAVE_HEADER + boards.length * 4 + 1 ||
                src[0] != BOAT_SAVE_VERSION)) return false;
        for (float value : src) if (!finite(value)) return false;
        int savedCraft = legacy ? supCount : boards.length;
        int mode = (int) src[1], accessIndex = (int) src[15], boardIndex = (int) src[16];
        boolean boarding = mode == BOARDING_SUP;
        boolean onBoard = mode == SUP || boarding, leaving = mode == LEAVING_SUP;
        boolean crossing = mode == ENTERING_BANK || mode == LEAVING_BANK;
        if (src[1] != mode || mode < LAND || mode > LEAVING_BANK || (crossing && !extendedShore) ||
                src[15] != accessIndex || src[16] != boardIndex ||
                (mode == WADE ? accessIndex < 0 || accessIndex >= accesses.length : accessIndex != -1) ||
                (onBoard || leaving ? boardIndex < 0 || boardIndex >= savedCraft : boardIndex != -1)) return false;

        Board[] restored = new Board[boards.length];
        for (int i = 0; i < savedCraft; i++) {
            int p = SAVE_HEADER + i * 4;
            Board b = new Board(src[p], src[p + 1], wrap(src[p + 2]), level, boards[i].boat);
            b.speed = mode == SUP && i == boardIndex ? Math.max(0, Math.min(b.maxSpeed, src[p + 3])) : 0;
            restored[i] = b;
        }
        if (legacy && hasBoat && !placeLegacyBoat(restored, src, mode)) return false;
        for (int i = 0; i < restored.length; i++) {
            Board b = restored[i];
            if (!boardFits(restored, i, b.x, b.z, b.heading)) return false;
        }
        float x = src[2], z = src[3], y = src[4];
        Access a = accessIndex < 0 ? null : accesses[accessIndex];
        if (a != null && (!a.inWidth(x, z) || a.along(x, z) < -.10f || a.along(x, z) >= a.length ||
                !rampFits(a, x, z, restored) || y < level - 1.1f ||
                y > Math.max(a.edgeY, world.floor(x, z)) + .25f)) return false;
        if (mode == SWIM && (!swimFits(restored, x, z, -1) || y < level - 1.1f || y > level + .14f)) return false;
        BankCrossing restoredBank = crossing ? restoreBank(src,restored,mode==ENTERING_BANK) : null;
        if (crossing && restoredBank==null) return false;
        if (boarding) {
            Board b = restored[boardIndex];
            float fromX = src[19], fromZ = src[20], fromY = src[21];
            float gap = b.gapSquared(fromX, fromZ);
            float across = mountAcross(src[18]);
            if (src[18] < 0 || src[18] >= MOUNT_SECONDS ||
                    gap < (RADIUS - .001f) * (RADIUS - .001f) || gap >= BOARD_REACH * BOARD_REACH ||
                    fromY < level - 1.1f || fromY > level + .14f ||
                    !swimFits(restored, fromX, fromZ, boardIndex) ||
                    !clearSwimLine(restored, fromX, fromZ, b.seatX(), b.seatZ(), boardIndex) ||
                    distanceSquared(x, z, mix(fromX, b.seatX(), across), mix(fromZ, b.seatZ(), across)) > .0004f ||
                    y < level - 1.1f || y > level + (b.boat ? .34f : .21f)) return false;
        }
        if (leaving) {
            Board b = restored[boardIndex];
            float slide = dismountSlideSeconds(b, src[19], src[20]);
            float t = smooth(src[18] / slide);
            if (src[18] < 0 || src[18] >= slide + DISMOUNT_DROP_SECONDS ||
                    distanceSquared(b.x, b.z, src[19], src[20]) > (b.boat ? 4.63f : 4.1f) ||
                    b.gapSquared(src[19], src[20]) < RADIUS * RADIUS ||
                    !clearSwimLine(restored, b.seatX(), b.seatZ(), src[19], src[20], boardIndex) ||
                    distanceSquared(x, z, mix(b.seatX(), src[19], t), mix(b.seatZ(), src[20], t)) > .0004f ||
                    y < level - 1.1f || y > level + .14f) return false;
        }

        while (!residentUsers.isEmpty()) residentUsers.iterator().next().resetResident();
        releaseBoard();
        if (onBoard || leaving) claimBoard(boardIndex);
        for (int i = 0; i < boards.length; i++) {
            Board b = boards[i], saved = restored[i];
            b.x = saved.x; b.z = saved.z; b.heading = saved.heading; b.speed = saved.speed;
        }
        stamina = unit(src[9]); clothingWet = unit(src[10]); hairWet = unit(src[11]);
        swimWeight = unit(src[12]); stroke = unit(src[13]); phase = unitPhase(src[14]);
        clock = Math.max(0, Math.min(86400, src[17]));
        ramp = a;
        bank = restoredBank;
        floating = mode == SWIM || mode == LEAVING_BANK || leaving;
        occupied = onBoard ? boardIndex : -1;
        departing = leaving ? boardIndex : -1;
        boatDialogue.restore(!legacy && ridingBoat() ? src[src.length - 1] : 0);
        boatDialogueCompleted = false;
        dismountTime = src[18]; exitX = src[19]; exitZ = src[20];
        haveDryAnchor = false;
        if (bank!=null) {
            dryX=bank.entering?bank.startX:bank.x; dryZ=bank.entering?bank.startZ:bank.z; haveDryAnchor=true;
        } else if (extendedShore && mode==SWIM && src[21]==1 && sharesBank(waterArea(x,z,0),src[18],src[19])) {
            dryX=src[18]; dryZ=src[19]; haveDryAnchor=true;
        }
        reentryLocked = mode == LAND && src[21] == 1;
        timeStep(0);
        if (mode == LAND) return false;

        player = r;
        r.x = x; r.z = z; r.y = y; r.heading = wrap(src[5]);
        r.vx = clampSpeed(src[6]); r.vz = clampSpeed(src[7]); r.vy = clampSpeed(src[8]);
        r.grounded = a != null && level - rampFloor(a, r.x, r.z) < .18f;
        if (bank!=null && bank.entering) {
            r.vy=Math.max(-11,Math.min(5.3f,src[8]));
            r.grounded=!inWater(x,z,0) && Math.abs(y-world.floor(x,z))<.008f && Math.abs(r.vy)<.01f;
        }
        r.fallen = false;
        r.tip = r.tipSpeed = r.stride = r.turnRate = 0;
        if (boarding) {
            mountTime = src[18]; mountX = src[19]; mountZ = src[20]; mountY = src[21];
            placeBoardingRunner(r, boards[occupied]);
            r.vx = r.vz = 0;
        } else if (riding()) {
            Board b = boards[occupied];
            mountTime = MOUNT_SECONDS;
            swimWeight = 0;
            r.x = b.seatX(); r.z = b.seatZ(); r.y = b.y + b.deck; r.heading = b.heading;
            r.vx = (float) Math.sin(b.heading) * b.speed;
            r.vz = -(float) Math.cos(b.heading) * b.speed;
            r.vy = 0;
        }
        r.speed = (float) Math.hypot(r.vx, r.vz);
        publishStance(r);
        return true;
    }

    /** Retain legacy swimmers and SUP positions when adding the new mooring. */
    private boolean placeLegacyBoat(Board[] fleet, float[] source, int mode) {
        Board boat = new Board(BOAT_X, BOAT_Z, 0, level, true);
        fleet[supCount] = boat;
        float radiusSquared = RADIUS * RADIUS;
        for (float offsetZ : new float[] {0, -2.75f, -5.5f, 2f, -8.25f}) {
            for (float offsetX : new float[] {0, -1.85f, 1.85f, -3.7f, 3.7f}) {
                boat.x = BOAT_X + offsetX;
                boat.z = BOAT_Z + offsetZ;
                if (!boardFits(fleet, supCount, boat.x, boat.z, boat.heading)) continue;
                if (mode != LAND && boat.gapSquared(source[2], source[3]) < radiusSquared) continue;
                if (mode != BOARDING_SUP && mode != LEAVING_SUP && mode != ENTERING_BANK && mode != LEAVING_BANK)
                    return true;
                if (boat.gapSquared(source[19], source[20]) >= radiusSquared) {
                    if (mode != BOARDING_SUP && mode != LEAVING_SUP) return true;
                    Board board = fleet[(int) source[16]];
                    if (clearSwimLine(fleet, source[19], source[20], board.x, board.z, (int) source[16]))
                        return true;
                }
            }
        }
        return false;
    }

    private BankCrossing restoreBank(float[] src, Board[] fleet, boolean entering) {
        float x=src[2],z=src[3],y=src[4],endX=src[19],endZ=src[20];
        if (distanceSquared(x,z,endX,endZ)>BANK_REACH*BANK_REACH || !bankClear(x,z,y) ||
                y<level-1.1f || y>level+MAX_BANK_DROP+1.6f || !nearShoreGuard(x,z))
            return null;
        float ax=src[18],az=src[21],dx=endX-ax,dz=endZ-az,d=(float)Math.hypot(dx,dz);
        if (d<.40f || d>BANK_REACH) return null;
        float along=((x-ax)*dx+(z-az)*dz)/d;
        float sideways=((z-az)*dx-(x-ax)*dz)/d;
        if (along<-.006f || along>d+.006f || Math.abs(sideways)>.012f) return null;
        if (!entering) {
            float landing=world.floor(endX,endZ);
            if (!swimFits(fleet,ax,az,-1) || !dryPoint(endX,endZ) || landing-level>MAX_BANK_EXIT || y>landing+.01f ||
                    (!inWater(x,z,0) && y<world.floor(x,z)-.05f) ||
                    !bankLineClear(x,z,endX,endZ,landing)) return null;
            return new BankCrossing(false,ax,az,endX,endZ,1.40f);
        }
        if (!dryTerrain(ax,az) || world.floor(ax,az)-level>MAX_BANK_DROP ||
                !swimFits(fleet,endX,endZ,-1) || !bankLineClear(x,z,endX,endZ,y)) return null;
        float speed=Math.max(1.25f,Math.min(3.1f,(float)Math.hypot(src[6],src[7])));
        return new BankCrossing(true,ax,az,endX,endZ,speed);
    }

    private void timeStep(float dt) {
        clock += dt;
        if (playerWater != null) return;
        for (int i = 0; i < boards.length; i++) {
            Board b = boards[i];
            b.y = level + .018f * (float) Math.sin(clock * 2.5f + b.x * .28f - b.z * .23f + i);
        }
    }

    private void recover(float dt, float strength, float textile, float hair) {
        stamina = unit(stamina + strength * dt);
        clothingWet *= (float) Math.exp(-textile * dt);
        hairWet *= (float) Math.exp(-hair * dt);
    }

    private static float[] readRing(JSONArray data) throws Exception {
        float[] ring = World.points(data);
        if (ring.length < 8 || ring[0] != ring[ring.length - 2] || ring[1] != ring[ring.length - 1])
            throw new IllegalArgumentException("Canal ring must be closed");
        for (float coordinate : ring) if (!finite(coordinate))
            throw new IllegalArgumentException("Nonfinite canal coordinate");
        return ring;
    }

    private static boolean finite(float x) { return !Float.isNaN(x) && !Float.isInfinite(x); }
    private static float unit(float x) { return Math.max(0, Math.min(1, x)); }
    private static float unitPhase(float x) { return x - (float) Math.floor(x); }
    private static float smooth(float x) { x = unit(x); return x * x * (3 - 2 * x); }
    private static float mix(float a, float b, float x) { return a + (b - a) * x; }
    private static float response(float rate, float dt) { return (float) -Math.expm1(-rate * dt); }
    private static float approach(float a, float b, float delta) {
        return a < b ? Math.min(b, a + delta) : Math.max(b, a - delta);
    }
    private static float clampSpeed(float x) { return Math.max(-3, Math.min(3, x)); }
    private static float yaw(float x, float z) { return (float) Math.atan2(x, -z); }
    private static float wrap(float radians) { return (float) Math.IEEEremainder(radians, 2 * Math.PI); }
    private static float turn(float from, float to, float speed, float dt) {
        float delta = wrap(to - from) * response(7, dt);
        return Math.max(-speed * dt, Math.min(speed * dt, delta));
    }
    private static float distanceSquared(float x, float z, float x2, float z2) {
        float dx = x - x2, dz = z - z2;
        return dx * dx + dz * dz;
    }
}
