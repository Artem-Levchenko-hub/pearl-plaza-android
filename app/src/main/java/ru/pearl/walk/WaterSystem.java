package ru.pearl.walk;

import java.util.Arrays;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import org.json.JSONArray;
import org.json.JSONObject;

/** Canal movement in world metres. Scene and lifecycle callers share the rides lock. */
final class WaterSystem {
    enum Action { NONE, MOUNT, DISMOUNT }

    private static final float RADIUS = .28f;
    private static final float SWIM_DEPTH = .80f;
    private static final float BOARD_LENGTH = 3.10f, BOARD_WIDTH = .80f, BOARD_DECK = .08f;
    private static final float BOARD_SPEED = 2.85f, EXIT_SPEED = .48f, BOARD_REACH = .78f;
    private static final float MOUNT_RISE_SECONDS = .42f, MOUNT_SLIDE_SECONDS = .36f;
    private static final float MOUNT_SECONDS = MOUNT_RISE_SECONDS + MOUNT_SLIDE_SECONDS;
    private static final float MOUNT_CLEARANCE = .10f, DISMOUNT_DROP_SECONDS = .27f;
    private static final int HULL_SLICES = 5;
    private static final float HULL_SLICE = BOARD_LENGTH / HULL_SLICES;
    private static final float HULL_RADIUS = .5f * (float) Math.hypot(BOARD_WIDTH, HULL_SLICE);
    private static final int WORLD_CELL_METRES = 16; // Same grid as World.contact.
    private static final int SAVE_VERSION = 1, SAVE_HEADER = 22;
    private static final int LAND = 0, WADE = 1, SWIM = 2, SUP = 3, LEAVING_SUP = 4, BOARDING_SUP = 5;
    private static final float[] EXIT_SIDE = {-1, 1, -1, 1, 0, 0};
    private static final float[] EXIT_ALONG = {0, 0, .66f, .66f, 1.96f, -1.96f};

    static final class Board {
        float x, z, heading, speed, y;

        Board(float x, float z, float heading, float level) {
            this.x = x;
            this.z = z;
            this.heading = heading;
            y = level;
        }

        float gapSquared(float px, float pz) {
            float dx = px - x, dz = pz - z;
            float s = (float) Math.sin(heading), c = (float) Math.cos(heading);
            float side = Math.max(0, Math.abs(dx * c + dz * s) - BOARD_WIDTH * .5f);
            float along = Math.max(0, Math.abs(dx * s - dz * c) - BOARD_LENGTH * .5f);
            return side * side + along * along;
        }

        /** Nearest centre among the same slices used to sweep a moving hull. */
        boolean overlapsHullSlice(float px, float pz) {
            float dx = px - x, dz = pz - z;
            float s = (float) Math.sin(heading), c = (float) Math.cos(heading);
            float side = dx * c + dz * s, along = dx * s - dz * c;
            float first = (HULL_SLICE - BOARD_LENGTH) * .5f;
            int slice = Math.max(0, Math.min(HULL_SLICES - 1, Math.round((along - first) / HULL_SLICE)));
            float gap = along - (first + slice * HULL_SLICE);
            return side * side + gap * gap < 4 * HULL_RADIUS * HULL_RADIUS;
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

    private final World world;
    private final float level;
    private final float[][][] areas;
    private final Access[] accesses;
    private final Board[] boards;
    private final Set<World.Solid> shoreGuards = new HashSet<>();
    private final World.Contact contact = new World.Contact();
    private Runner player;
    private Access ramp;
    private boolean floating;
    private int occupied = -1, departing = -1;
    private float stamina = 1, clothingWet, hairWet, swimWeight, stroke, phase, clock;
    private float mountTime, mountX, mountZ, mountY, dismountTime, exitX, exitZ;
    private float dryX, dryZ;
    private boolean haveDryAnchor, reentryLocked;

    WaterSystem(World world, JSONObject data) throws Exception {
        this.world = world;
        if (data == null) {
            level = 0;
            areas = new float[0][][];
            accesses = new Access[0];
            boards = new Board[0];
            return;
        }
        level = (float) data.getDouble("level");
        if (!finite(level)) throw new IllegalArgumentException("Invalid canal level");
        JSONArray shapes = data.getJSONArray("areas");
        areas = new float[shapes.length()][][];
        for (int i = 0; i < areas.length; i++) {
            JSONArray polygon = shapes.getJSONArray(i);
            if (polygon.length() == 0) throw new IllegalArgumentException("Empty canal polygon");
            areas[i] = new float[polygon.length()][];
            for (int j = 0; j < polygon.length(); j++) areas[i][j] = readRing(polygon.getJSONArray(j));
        }
        JSONArray entries = data.getJSONArray("access");
        accesses = new Access[entries.length()];
        for (int i = 0; i < accesses.length; i++) accesses[i] = new Access(entries.getJSONObject(i), world, level);
        loadShoreGuards(data.optJSONArray("shoreGuards"));

        JSONArray spawns = data.getJSONArray("boards");
        boards = new Board[spawns.length()];
        for (int i = 0; i < boards.length; i++) {
            JSONArray spawn = spawns.getJSONArray(i);
            float x = (float) spawn.getDouble(0), z = (float) spawn.getDouble(1);
            float yaw = (float) spawn.getDouble(2);
            if (!finite(x) || !finite(z) || !finite(yaw)) throw new IllegalArgumentException("Invalid SUP spawn");
            boards[i] = new Board(x, z, wrap(yaw), level);
        }
        for (int i = 0; i < boards.length; i++) {
            Board b = boards[i];
            if (!boardFits(boards, i, b.x, b.z, b.heading))
                throw new IllegalArgumentException("SUP spawn lacks hull clearance: " + i);
        }
    }

    float level() { return level; }
    int boardCount() { return boards.length; }
    Board board(int index) { return boards[index]; }
    int activeBoard() { return occupied; }
    int poseBoard() { return occupied >= 0 ? occupied : departing; }
    boolean swimming() { return floating; }
    boolean wading() { return ramp != null; }
    float wadeFloor(float x, float z) { return wading() ? rampFloor(ramp, x, z) : world.floor(x, z); }
    boolean riding() { return occupied >= 0; }
    boolean ownsRunner() { return floating || ramp != null || riding(); }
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

    void dryOnLand(float dt) {
        if (ownsRunner() || !finite(dt) || dt <= 0 || areas.length == 0) return;
        timeStep(dt);
        recover(dt, .23f, .037f, .072f);
        swimWeight = approach(swimWeight, 0, 4 * dt);
        stroke = approach(stroke, 0, 4 * dt);
    }

    /** Before Runner.step. Returning true consumes the current physical substep. */
    boolean step(Runner runner, float dx, float dz, float dt) {
        if (!finite(dt) || dt <= 0) return ownsRunner();
        if (!finite(dx) || !finite(dz)) { dx = 0; dz = 0; }
        float raw = (float) Math.hypot(dx, dz);
        float drive = unit((raw - .045f) / .955f);
        if (drive > 0 && finite(raw)) { dx /= raw; dz /= raw; }
        else { dx = 0; dz = 0; drive = 0; }

        if (!ownsRunner() && !startAccess(runner, dx * drive, dz * drive)) {
            dryOnLand(dt);
            return false;
        }
        player = runner;
        timeStep(dt);
        if (riding()) stepBoard(runner, dx, dz, drive, dt);
        else if (departing >= 0) stepDismount(runner, dt);
        else stepSwimmer(runner, dx, dz, drive, dt);
        return true;
    }

    Action action(Runner runner) {
        if (riding()) return findExit() ? Action.DISMOUNT : Action.NONE;
        return nearbyBoard(runner) >= 0 ? Action.MOUNT : Action.NONE;
    }

    boolean interact(Runner runner) {
        if (riding()) {
            if (!findExit()) return false;
            boards[occupied].speed = 0;
            departing = occupied;
            occupied = -1;
            dismountTime = 0;
            floating = true;
            runner.vx = runner.vz = runner.vy = runner.speed = runner.turnRate = 0;
        } else {
            int index = nearbyBoard(runner);
            if (index < 0) return false;
            ramp = null;
            floating = false;
            occupied = index;
            mountTime = 0;
            mountX = runner.x;
            mountZ = runner.z;
            mountY = runner.y;
        }
        player = runner;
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
            float goal = wrap(b.heading + steer * (1.86f - .20f * b.speed) * dt);
            float alignment = Math.max(0, (float) Math.cos(separation));
            float target = BOARD_SPEED * drive * (.18f + .82f * alignment);
            float oldSpeed = b.speed;
            float rate = target > oldSpeed ? 1.46f : .30f + .63f * oldSpeed;
            b.speed = approach(oldSpeed, target, rate * dt);
            float heading = b.heading + wrap(goal - b.heading) * .5f;
            float distance = (oldSpeed + b.speed) * .5f * dt;
            float x = b.x + (float) Math.sin(heading) * distance;
            float z = b.z - (float) Math.cos(heading) * distance;
            if (boardFits(boards, occupied, x, z, goal)) {
                b.x = x;
                b.z = z;
                b.heading = goal;
            } else {
                b.speed = 0;
                if (boardFits(boards, occupied, b.x, b.z, goal)) b.heading = goal;
            }
            r.x = b.x;
            r.z = b.z;
            r.y = b.y + BOARD_DECK;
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
        r.x = mix(mountX, b.x, across);
        r.z = mix(mountZ, b.z, across);
        r.y = mix(mountY, b.y + BOARD_DECK + MOUNT_CLEARANCE, rise) - MOUNT_CLEARANCE * settle;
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
            if (distance < best && clearSwimLine(boards, r.x, r.z, board.x, board.z, i)) {
                best = distance;
                index = i;
            }
        }
        return index;
    }

    private boolean findExit() {
        Board b = boards[occupied];
        if (mountTime < MOUNT_SECONDS || b.speed > EXIT_SPEED) return false;
        float s = (float) Math.sin(b.heading), c = (float) Math.cos(b.heading);
        float best = Float.POSITIVE_INFINITY;
        for (int i = 0; i < EXIT_SIDE.length; i++) {
            float side = EXIT_SIDE[i] * (BOARD_WIDTH * .5f + RADIUS + .14f);
            float along = EXIT_ALONG[i];
            float x = b.x + c * side + s * along, z = b.z + s * side - c * along;
            float score = exitScore(b, x, z);
            if (score >= best || b.gapSquared(x, z) < RADIUS * RADIUS ||
                    !clearSwimLine(boards, b.x, b.z, x, z, occupied)) continue;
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
            float tx = a.xAt(a.length, 0), tz = a.zAt(a.length, 0);
            float distance = (float) Math.hypot(tx - x, tz - z);
            float candidate = distance;
            // Prefer the side that lets the swimmer head straight for the ramp.
            for (float d = .20f; d < Math.min(distance, BOARD_LENGTH + 1); d += .20f) {
                float t = d / distance;
                if (b.gapSquared(mix(x, tx, t), mix(z, tz, t)) < RADIUS * RADIUS) {
                    candidate += 100;
                    break;
                }
            }
            score = Math.min(score, candidate);
        }
        return score;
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
        float x = mix(b.x, exitX, across), z = mix(b.z, exitZ, across);
        y = mix(b.y + BOARD_DECK, y, drop);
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
            ramp = a;
            floating = a == null;
            r.vx = r.vz = r.vy = r.speed = 0;
        }
    }

    private static float dismountSlideSeconds(Board b, float x, float z) {
        return .09f + .24f * (float) Math.hypot(x - b.x, z - b.z);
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
        float s = (float) Math.sin(heading), c = (float) Math.cos(heading);
        for (int i = 0; i < HULL_SLICES; i++) {
            float along = (i + .5f) * HULL_SLICE - BOARD_LENGTH * .5f;
            float px = x + s * along, pz = z - c * along;
            if (!inWater(px, pz, HULL_RADIUS) ||
                    hitsCollider(px, pz, HULL_RADIUS, level - .06f, level - .12f)) return false;
            for (Access a : accesses) {
                float position = a.along(px, pz) - HULL_RADIUS;
                if (position < a.length && Math.abs(a.side(px, pz)) < a.width * .5f + HULL_RADIUS &&
                        a.slopeFloor(position) > level - .11f) return false;
            }
            for (int j = 0; j < fleet.length; j++) {
                if (j != moving && fleet[j].overlapsHullSlice(px, pz)) return false;
            }
        }
        return true;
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
        if (!World.inside(world.boundary, x, z) || World.near(world.boundary, x, z, radius)) return false;
        for (float[][] polygon : areas) {
            if (!World.inside(polygon[0], x, z) || World.near(polygon[0], x, z, radius)) continue;
            boolean hole = false;
            for (int i = 1; i < polygon.length && !hole; i++) {
                hole = World.inside(polygon[i], x, z) || World.near(polygon[i], x, z, radius);
            }
            if (!hole) return true;
        }
        return false;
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
        if (!world.walkable(x, z)) return false;
        float y = world.floor(x, z);
        return y >= level + .015f && !world.contact(x, z, RADIUS, y + .17f, y, contact);
    }

    private void rescue(Runner r) {
        float best = Float.POSITIVE_INFINITY, targetX = world.spawnX, targetZ = world.spawnZ;
        if (haveDryAnchor && dryPoint(dryX, dryZ)) {
            targetX = dryX;
            targetZ = dryZ;
            best = distanceSquared(r.x, r.z, dryX, dryZ);
        }
        for (Access a : accesses) {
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
        }
    }

    private void finishDry(Runner r, float x, float z, boolean walking) {
        ramp = null;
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
    }

    private static void publishStance(Runner r) {
        r.comOffset = r.comVelocity = r.stepOffset = r.runBlend = r.compression = r.landingImpact = 0;
        r.strideAir = !r.grounded;
        r.leftSupport = r.rightSupport = r.grounded;
        r.supportForce = r.grounded ? 1 : 0;
        r.leftLoad = r.rightLoad = r.supportForce * .5f;
    }

    private boolean hitsCollider(float x, float z, float radius, float maxFloor, float sole) {
        int cx = (int) Math.floor((x - world.originX) / WORLD_CELL_METRES);
        int cz = (int) Math.floor((z - world.originZ) / WORLD_CELL_METRES);
        if (cx >= 0 && cx < world.columns && cz >= 0 && cz < world.rows) {
            List<World.Solid> solids = world.cells.get(cz * world.columns + cx);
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
        float[] out = new float[SAVE_HEADER + boards.length * 4];
        out[0] = SAVE_VERSION;
        boolean boarding = riding() && mountTime < MOUNT_SECONDS;
        out[1] = boarding ? BOARDING_SUP : riding() ? SUP :
                departing >= 0 ? LEAVING_SUP : floating ? SWIM : ramp != null ? WADE : LAND;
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
        } else if (!ownsRunner()) {
            out[21] = reentryLocked ? 1 : 0;
        }
        for (int i = 0; i < accesses.length; i++) if (accesses[i] == ramp) out[15] = i;
        for (int i = 0; i < boards.length; i++) {
            Board b = boards[i];
            int p = SAVE_HEADER + i * 4;
            out[p] = b.x; out[p + 1] = b.z; out[p + 2] = b.heading; out[p + 3] = b.speed;
        }
        return out;
    }

    /** Call after the host's land restore. A false result leaves its Runner position alone. */
    boolean restore(float[] src, Runner r) {
        if (areas.length == 0 || src == null || src.length != SAVE_HEADER + boards.length * 4 ||
                src[0] != SAVE_VERSION) return false;
        for (float value : src) if (!finite(value)) return false;
        int mode = (int) src[1], accessIndex = (int) src[15], boardIndex = (int) src[16];
        boolean boarding = mode == BOARDING_SUP;
        boolean onBoard = mode == SUP || boarding, leaving = mode == LEAVING_SUP;
        if (src[1] != mode || mode < LAND || mode > BOARDING_SUP ||
                src[15] != accessIndex || src[16] != boardIndex ||
                (mode == WADE ? accessIndex < 0 || accessIndex >= accesses.length : accessIndex != -1) ||
                (onBoard || leaving ? boardIndex < 0 || boardIndex >= boards.length : boardIndex != -1)) return false;

        Board[] restored = new Board[boards.length];
        for (int i = 0; i < boards.length; i++) {
            int p = SAVE_HEADER + i * 4;
            restored[i] = new Board(src[p], src[p + 1], wrap(src[p + 2]), level);
            restored[i].speed = mode == SUP && i == boardIndex ? Math.max(0, Math.min(BOARD_SPEED, src[p + 3])) : 0;
        }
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
        if (boarding) {
            Board b = restored[boardIndex];
            float fromX = src[19], fromZ = src[20], fromY = src[21];
            float gap = b.gapSquared(fromX, fromZ);
            float across = mountAcross(src[18]);
            if (src[18] < 0 || src[18] >= MOUNT_SECONDS ||
                    gap < (RADIUS - .001f) * (RADIUS - .001f) || gap >= BOARD_REACH * BOARD_REACH ||
                    fromY < level - 1.1f || fromY > level + .14f ||
                    !swimFits(restored, fromX, fromZ, boardIndex) ||
                    !clearSwimLine(restored, fromX, fromZ, b.x, b.z, boardIndex) ||
                    distanceSquared(x, z, mix(fromX, b.x, across), mix(fromZ, b.z, across)) > .0004f ||
                    y < level - 1.1f || y > level + .21f) return false;
        }
        if (leaving) {
            Board b = restored[boardIndex];
            float slide = dismountSlideSeconds(b, src[19], src[20]);
            float t = smooth(src[18] / slide);
            if (src[18] < 0 || src[18] >= slide + DISMOUNT_DROP_SECONDS ||
                    distanceSquared(b.x, b.z, src[19], src[20]) > 4.1f ||
                    b.gapSquared(src[19], src[20]) < RADIUS * RADIUS ||
                    !clearSwimLine(restored, b.x, b.z, src[19], src[20], boardIndex) ||
                    distanceSquared(x, z, mix(b.x, src[19], t), mix(b.z, src[20], t)) > .0004f ||
                    y < level - 1.1f || y > level + .14f) return false;
        }

        for (int i = 0; i < boards.length; i++) {
            Board b = boards[i], saved = restored[i];
            b.x = saved.x; b.z = saved.z; b.heading = saved.heading; b.speed = saved.speed;
        }
        stamina = unit(src[9]); clothingWet = unit(src[10]); hairWet = unit(src[11]);
        swimWeight = unit(src[12]); stroke = unit(src[13]); phase = unitPhase(src[14]);
        clock = Math.max(0, Math.min(86400, src[17]));
        ramp = a;
        floating = mode == SWIM || leaving;
        occupied = onBoard ? boardIndex : -1;
        departing = leaving ? boardIndex : -1;
        dismountTime = src[18]; exitX = src[19]; exitZ = src[20];
        haveDryAnchor = false;
        reentryLocked = mode == LAND && src[21] == 1;
        timeStep(0);
        if (mode == LAND) return false;

        player = r;
        r.x = x; r.z = z; r.y = y; r.heading = wrap(src[5]);
        r.vx = clampSpeed(src[6]); r.vz = clampSpeed(src[7]); r.vy = clampSpeed(src[8]);
        r.grounded = a != null && level - rampFloor(a, r.x, r.z) < .18f;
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
            r.x = b.x; r.z = b.z; r.y = b.y + BOARD_DECK; r.heading = b.heading;
            r.vx = (float) Math.sin(b.heading) * b.speed;
            r.vz = -(float) Math.cos(b.heading) * b.speed;
            r.vy = 0;
        }
        r.speed = (float) Math.hypot(r.vx, r.vz);
        publishStance(r);
        return true;
    }

    private void timeStep(float dt) {
        clock += dt;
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
