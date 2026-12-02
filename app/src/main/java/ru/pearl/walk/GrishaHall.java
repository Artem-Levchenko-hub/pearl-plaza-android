package ru.pearl.walk;

import android.content.Context;
import java.io.BufferedInputStream;
import java.io.DataInputStream;
import java.io.IOException;

/** Room-local movement, combat, and the apartment door on the sixth floor. */
final class GrishaHall {
    static final float CENTER_X = -563.21f, FLOOR = 15.25f, CENTER_Z = 267.87f;
    // The visible face of door 87 in the authored hallway set.
    private static final float DOOR_HALF_WIDTH = .985f / 2f, DOOR_HALF_HEIGHT = 2.15f / 2f;
    private static final float DOOR_Y = FLOOR + DOOR_HALF_HEIGHT, DOOR_Z = CENTER_Z - 3.707f + .075f / 2f;
    private static final float DOOR_REACH = 1.40f, DOOR_HEARING = 3.65f;
    private static final float KNOCK_STANCE_X = CENTER_X - .175f, KNOCK_STANCE_Z = DOOR_Z + .52f;
    private static final int KNOCKS_REQUIRED = 3;
    static final int GRISHA_RESPONSE = KNOCKS_REQUIRED + 1, SERYOGA_RESPONSE = GRISHA_RESPONSE + 1;
    private static final float KNOCK_CONTACT = .23f, KNOCK_HOLD = .281f, KNOCK_END = .46f;
    private static final float RESPONSE_PAUSE = .43f;
    private static final float GRISHA_SECONDS = 2.30f, SERYOGA_SECONDS = 3.20f;
    private static final String GRISHA_LINE = "Гриша: Отойди, я сру!";
    private static final String SERYOGA_LINE = "Серёга: Я знаю, как его выкурить. Пойдём к Владосу.";
    // The two flanks, two front positions and rear position are relative to Denis's spawn.
    private static final float[] START_X = {-2.10f, 2.10f, -.85f, 1.12f, .34f};
    private static final float[] START_Z = {-.45f, -.18f, -2.39f, -2.17f, 2.41f};
    private static final int OPPONENT_HP = 180, BLADE_DAMAGE = 12, CONTACT_DAMAGE = 5;
    private static final float APPROACH_THREAT = 1.55f, ATTACK_SPACING = .24f;
    private static final float PUNCH_STAGGER = .23f, BLADE_STAGGER = .28f, DEFEAT = .49f;
    private static final float IMPACT_STAGGER = .39f, LUNGE_REACH = .97f;
    private static final float POSE_BLEND = .08f;
    private static final float GRAB_DURATION = 1.46f, GRAB_DAMAGE_INTERVAL = .68f;

    private enum Motion { NEUTRAL, CHASE, WINDUP, ATTACK, GRAB, RECOVER, HURT, DEFEATED }
    private enum Clip {
        DIVE_READY, DIVE, HOLD, DIVE_RECOVER, SLAP_READY, SLAP, SLAP_RECOVER, FALL,
        SIDE_READY, SIDE_SWEEP, SIDE_RECOVER
    }
    private static final int[] POSE_ROTATION = {6, 8, 10, 12, 14, 16, 18, 20, 22, 30};
    private static final int POSE_CHANNELS = 17, ROOT_LIFT = 15, FALL_TILT = 16;
    private static final Attack[] OPENERS = {Attack.DIVE, Attack.SIDE, Attack.SLAP, Attack.DIVE, Attack.SIDE};

    private enum Attack {
        DIVE(2.46f, .33f, .43f, .34f, Clip.DIVE_READY, Clip.DIVE, Clip.DIVE_RECOVER),
        SLAP(1.04f, .27f, .27f, .29f, Clip.SLAP_READY, Clip.SLAP, Clip.SLAP_RECOVER),
        SIDE(1.48f, .34f, .32f, .34f, Clip.SIDE_READY, Clip.SIDE_SWEEP, Clip.SIDE_RECOVER);

        final float range, windup, strike, recovery;
        final Clip ready, active, settle;

        Attack(float range, float windup, float strike, float recovery, Clip ready, Clip active, Clip settle) {
            this.range = range;
            this.windup = windup;
            this.strike = strike;
            this.recovery = recovery;
            this.ready = ready;
            this.active = active;
            this.settle = settle;
        }
    }

    private static final class Opponent {
        NpcSystem.Actor actor;
        Motion motion;
        Attack attack, nextAttack;
        Clip poseClip;
        int health;
        float age, cooldown, goalX, goalZ, directionX, directionZ, attackHeading, lift, hurtDuration;
        float fallHeading, fallTurn;
        final float[] pose = new float[POSE_CHANNELS], previousPose = new float[POSE_CHANNELS];
        float poseAge, poseWeight, previousWeight;
    }

    final World world;
    final NpcSystem cast;
    final HeroCombat.BladeOcclusion bladeOcclusion = this::blocks;
    final HeroCombat.FantasyContact bladeContact = this::landBlade;
    final HeroMelee.Contact meleeContact = this::landPunch;
    final HeroMelee.Contact areaContact = this::landArea;
    private final Opponent[] opponents = new Opponent[START_X.length];
    private final float[][] clips;
    private final float laneMinX, laneMaxX;
    private Opponent holding;
    private int remaining, escapeTaps, nextAttacker;
    private int knocks, doorCue;
    private boolean provoked;
    private float attackSpacing, nextGrabHit;
    private float knockAge = -1f, responseTime, dialogueTime;

    GrishaHall(Context context) throws Exception {
        world = new World(context, "grisha-hall.json");
        clips = loadPoses(context);
        float left = world.boundary[0], right = left;
        for (int at = 2; at < world.boundary.length; at += 2) {
            left = Math.min(left, world.boundary[at]);
            right = Math.max(right, world.boundary[at]);
        }
        laneMinX = left + NpcSystem.RADIUS + .03f;
        laneMaxX = right - NpcSystem.RADIUS - .03f;
        cast = new NpcSystem(new NpcSystem.Environment() {
            @Override public float floor(float x, float z) { return world.floorNear(x, z, FLOOR); }

            @Override public boolean canOccupy(float x, float z, float radius, float fromY) {
                return world.walkable(x, z, fromY) && !World.near(world.boundary, x, z, radius);
            }

            @Override public boolean lineClear(float x, float y, float z, float tx, float ty, float tz) {
                return World.inside(world.boundary, x, z) && World.inside(world.boundary, tx, tz);
            }
        });
        for (int i = 0; i < opponents.length; i++) opponents[i] = new Opponent();
    }

    Runner enter() {
        for (Opponent opponent : opponents) {
            if (opponent.actor != null) cast.removeStoryActor(opponent.actor.id);
        }
        Runner runner = new Runner(world);
        for (int i = 0; i < opponents.length; i++) {
            Opponent opponent = opponents[i];
            float x = runner.x + START_X[i], z = runner.z + START_Z[i];
            int id = cast.spawn(NpcSystem.Kind.STORY, x, z, (float) Math.PI, 0);
            opponent.actor = cast.find(id);
            if (opponent.actor == null) throw new IllegalStateException("Blocked sixth-floor opponent spawn " + i);
            opponent.actor.storySpectator = i;
            cast.faceStoryActor(opponent.actor, runner);
            opponent.health = OPPONENT_HP;
            opponent.motion = Motion.NEUTRAL;
            Attack opener = OPENERS[i];
            opponent.nextAttack = opener == Attack.SIDE && !hasSideMoves() ? Attack.DIVE : opener;
            opponent.poseClip = null;
            opponent.poseWeight = opponent.previousWeight = 0f;
            opponent.age = opponent.cooldown = 0f;
        }
        remaining = opponents.length;
        provoked = false;
        holding = null;
        escapeTaps = nextAttacker = 0;
        attackSpacing = 0f;
        knocks = doorCue = 0;
        knockAge = -1f;
        responseTime = dialogueTime = 0f;
        return runner;
    }

    int remaining() { return remaining; }

    boolean fighting() { return provoked && remaining > 0; }
    boolean grabbed() { return holding != null; }

    void provokeOnApproach(Runner runner, HeroVitals vitals) {
        if (provoked || !vitals.alive() || runner.world != world || !runner.grounded || runner.fallen) return;
        for (Opponent opponent : opponents) {
            if (cast.storyActorInReach(opponent.actor, runner, APPROACH_THREAT)) {
                startFight();
                return;
            }
        }
    }

    boolean struggle(int presses) {
        if (holding == null) return false;
        escapeTaps += presses;
        if (escapeTaps >= 2) recover(holding);
        return true;
    }

    boolean blocks(float x, float z, float radius, float y) {
        return !World.inside(world.boundary, x, z) || World.near(world.boundary, x, z, radius)
                || world.solidAt(x, z, radius, y) || y + radius > 17.82f;
    }

    boolean nearExit(Runner runner) {
        return doorFinished() && runner.world == world && runner.grounded && !runner.fallen
                && runner.z >= CENTER_Z + 2.60f && Math.abs(runner.x - CENTER_X) < 1.04f;
    }

    boolean knock(Runner runner) {
        if (!canKnock(runner)) return false;
        knocks++;
        return true;
    }

    boolean knocking() { return doorCue < knocks || knockAge >= 0f; }

    boolean stepDoor(Runner runner, float dt) {
        if (!knocking() || runner.world != world || runner.fallen) return false;
        if (!(dt > 0f)) return true;
        float dx = KNOCK_STANCE_X - runner.x, dz = KNOCK_STANCE_Z - runner.z;
        float distance = (float) Math.hypot(dx, dz);
        float oldHeading = runner.heading;
        if (knockAge < 0f) {
            // Feed a short, damped approach into the ordinary collision and gait solver.
            float aimX = dx - .12f * runner.vx, aimZ = dz - .12f * runner.vz;
            float length = (float) Math.hypot(aimX, aimZ);
            float input = Math.min(.75f, 1.85f * Math.max(0f, length - .024f));
            if (input > 0f) runner.step(input * aimX / length, input * aimZ / length, dt);
            else runner.step(0f, 0f, dt);
        } else runner.step(0f, 0f, dt);

        float turn = (float) Math.atan2(-Math.sin(runner.heading), Math.cos(runner.heading));
        runner.heading += Math.max(-9f * dt, Math.min(9f * dt, turn)) * ease((.46f - distance) / .34f);
        runner.turnRate = (runner.heading - oldHeading) / dt;
        if (knockAge < 0f && distance <= .065f && runner.speed < .19f && runner.grounded
                && Math.abs(Math.sin(runner.heading)) < .13f && Math.cos(runner.heading) > .98f) {
            knockAge = 0f;
        }
        return true;
    }

    void applyKnockPose(Runner runner, float[] rig, float[] hands) {
        hands[3] = 0f;
        if (knockAge < 0f) return;
        float lift = ease(knockAge / .141f);
        float lower = ease((knockAge - .324f) / (KNOCK_END - .324f));
        float strike = ease((knockAge - .124f) / (KNOCK_CONTACT - .124f))
                * (1f - ease((knockAge - KNOCK_HOLD) / (.351f - KNOCK_HOLD)));
        float weight = lift * (1f - lower);
        rig[12] -= .085f * weight + .033f * strike;
        rig[13] -= .095f * weight;
        rig[14] -= .056f * weight;
        rig[19] += .061f * weight;
        rig[29] -= .041f * weight;

        float dx = CENTER_X + .155f + .045f * (1f - strike) * (1f - lower) - runner.x;
        // The right palm sits back from the panel by the extension of its skinned fingertips.
        float dz = DOOR_Z + .266f - .2175f * strike + .074f * lower - runner.z;
        float dy = FLOOR + 1.235f + .305f * lift + .026f * strike - .24f * lower - runner.y;
        float sin = (float) Math.sin(runner.heading), cos = (float) Math.cos(runner.heading);
        float tipSin = (float) Math.sin(-runner.tip), tipCos = (float) Math.cos(runner.tip);
        float localZ = -sin * dx + cos * dz;
        dy -= Math.max(0f, .13f * tipSin - .10f) + .065f * tipSin * (1f - rig[31]);
        hands[0] = cos * dx + sin * dz;
        hands[1] = tipCos * dy + tipSin * localZ;
        hands[2] = -tipSin * dy + tipCos * localZ;
        hands[3] = weight;
    }

    String doorObjective(Runner runner) {
        if (doorFinished()) return "Выйди из подъезда";
        if (knocks == KNOCKS_REQUIRED) return "Послушай у двери";
        return canKnock(runner) ? "Нажми на дверь трижды" : "Подойди к двери квартиры";
    }

    String doorAction(Runner runner) {
        return canKnock(runner) ? "Постучать" : null;
    }

    String doorCaption() {
        if (doorCue == GRISHA_RESPONSE) return GRISHA_LINE;
        return doorCue == SERYOGA_RESPONSE && !doorFinished() ? SERYOGA_LINE : null;
    }

    float doorAudioLevel(Runner runner) {
        if (remaining != 0 || doorCue >= KNOCKS_REQUIRED || runner.world != world || runner.fallen) return 0f;
        float distance = (float) Math.sqrt(distanceToDoorSquared(runner));
        float closeness = Math.max(0f, Math.min(1f, (DOOR_HEARING - distance) / (DOOR_HEARING - .55f)));
        return .67f * closeness * closeness;
    }

    int doorCue() { return doorCue; }

    DoorTarget doorTarget(Runner runner, float[] viewProjection) {
        return canKnock(runner) ? new DoorTarget(viewProjection) : null;
    }

    private boolean canKnock(Runner runner) {
        return remaining == 0 && knocks < KNOCKS_REQUIRED && runner.world == world && runner.grounded
                && !runner.fallen && (knocking() || distanceToDoorSquared(runner) <= DOOR_REACH * DOOR_REACH);
    }

    private static float distanceToDoorSquared(Runner runner) {
        float dx = runner.x - CENTER_X, dz = runner.z - DOOR_Z;
        return dx * dx + dz * dz;
    }

    private boolean doorFinished() {
        return doorCue == SERYOGA_RESPONSE && dialogueTime >= SERYOGA_SECONDS;
    }

    private void advanceDoor(float dt) {
        if (doorCue >= GRISHA_RESPONSE) {
            if (doorFinished()) return;
            dialogueTime += dt;
            if (doorCue == GRISHA_RESPONSE && dialogueTime >= GRISHA_SECONDS) {
                dialogueTime = 0f;
                doorCue = SERYOGA_RESPONSE;
            }
            return;
        }
        if (doorCue == KNOCKS_REQUIRED) {
            responseTime += dt;
            if (responseTime >= RESPONSE_PAUSE) doorCue = GRISHA_RESPONSE;
        }
        if (knockAge < 0f) return;
        float before = knockAge;
        knockAge += dt;
        if (before < KNOCK_CONTACT && knockAge >= KNOCK_CONTACT) {
            doorCue++;
            // Publish the contact pose and its sound together even on a slow frame.
            knockAge = KNOCK_CONTACT;
        }
        if (knockAge >= KNOCK_END) knockAge = -1f;
    }

    /** Immutable projection of the door plane for touch input on the UI thread. */
    static final class DoorTarget {
        private final float[] plane = new float[12];

        private DoorTarget(float[] matrix) {
            for (int row = 0; row < 4; row++) {
                plane[3 * row] = matrix[row];
                plane[3 * row + 1] = matrix[4 + row];
                plane[3 * row + 2] = matrix[row] * CENTER_X + matrix[4 + row] * DOOR_Y
                        + matrix[8 + row] * DOOR_Z + matrix[12 + row];
            }
        }

        boolean hits(float x, float y) {
            if (!(x >= 0f && x <= 1f && y >= 0f && y <= 1f)) return false;
            float u = 2f * x - 1f, v = 1f - 2f * y;
            // Solve clip X = u*W and clip Y = v*W on the door, including perspective.
            float a = plane[0] - u * plane[9], b = plane[1] - u * plane[10];
            float c = plane[3] - v * plane[9], d = plane[4] - v * plane[10];
            float r = u * plane[11] - plane[2], s = v * plane[11] - plane[5];
            float det = a * d - b * c;
            if (Math.abs(det) < 1e-5f) return false;
            float localX = (r * d - b * s) / det, localY = (a * s - r * c) / det;
            float w = localX * plane[9] + localY * plane[10] + plane[11];
            float z = localX * plane[6] + localY * plane[7] + plane[8];
            return Math.abs(localX) <= DOOR_HALF_WIDTH && Math.abs(localY) <= DOOR_HALF_HEIGHT
                    && w > 0f && z >= -w && z <= w;
        }
    }

    void step(float dt, Runner runner, HeroVitals vitals, HeroMelee melee) {
        if (!(dt > 0f) || !Float.isFinite(dt) || runner.world != world) return;
        dt = Math.min(dt, .10f);
        vitals.advance(dt);
        attackSpacing = Math.max(0f, attackSpacing - dt);
        if (fighting() && vitals.alive() && !runner.fallen) offerAttack(runner);
        for (Opponent opponent : opponents) {
            if (opponent.actor != null) update(opponent, runner, vitals, melee, dt);
        }
        cast.step(dt, runner.x, runner.y, runner.z, false);
        advanceDoor(dt);
    }

    private boolean landPunch(Runner runner, float reach, int damage) {
        float closest = Float.POSITIVE_INFINITY;
        Opponent target = null;
        for (Opponent opponent : opponents) {
            if (opponent.health == 0 || opponent.motion == Motion.HURT) continue;
            NpcSystem.Actor actor = opponent.actor;
            if (!NpcSystem.inMeleeReach(runner, actor, reach)) continue;
            float dx = actor.x - runner.x, dz = actor.z - runner.z;
            float distance = dx * dx + dz * dz;
            if (distance >= closest) continue;
            closest = distance;
            target = opponent;
        }
        if (target == null) return false;
        strike(target, runner.x, runner.z, damage, PUNCH_STAGGER);
        return true;
    }

    private boolean landArea(Runner runner, float radius, int damage) {
        if (runner.world != world || !runner.grounded || runner.fallen || damage <= 0
                || !Float.isFinite(radius) || !(radius > 0f) || !world.walkable(runner.x, runner.z, runner.y)) return false;
        boolean hit = false;
        for (Opponent opponent : opponents) {
            NpcSystem.Actor actor = opponent.actor;
            if (opponent.health == 0 || !cast.storyActorInReach(actor, runner, radius)
                    || !clearImpactPath(runner, actor)) continue;
            strike(opponent, runner.x, runner.z, damage, IMPACT_STAGGER);
            hit = true;
        }
        return hit;
    }

    private boolean clearImpactPath(Runner runner, NpcSystem.Actor actor) {
        float dx = actor.x - runner.x, dz = actor.z - runner.z;
        int steps = Math.max(1, (int) Math.ceil(Math.hypot(dx, dz) / .20f));
        for (int step = 1; step <= steps; step++) {
            float t = step / (float) steps;
            if (blocks(runner.x + t * dx, runner.z + t * dz, .11f, runner.y + .55f)) return false;
        }
        return true;
    }

    private boolean landBlade(float heroX, float heroY, float heroZ,
                              float bladeX, float bladeY, float bladeZ, float radius) {
        double closest = Double.POSITIVE_INFINITY;
        Opponent target = null;
        for (Opponent opponent : opponents) {
            if (opponent.health == 0 || opponent.motion == Motion.HURT) continue;
            NpcSystem.Actor actor = opponent.actor;
            double dx = (double) actor.x - bladeX, dz = (double) actor.z - bladeZ;
            double distance = dx * dx + dz * dz;
            if (distance >= closest || !NpcSystem.bladeOverlaps(actor, distance, bladeY, radius)) continue;
            closest = distance;
            target = opponent;
        }
        if (target == null) return false;
        strike(target, heroX, heroZ, BLADE_DAMAGE, BLADE_STAGGER);
        return true;
    }

    private void strike(Opponent target, float sourceX, float sourceZ, int damage, float hurtDuration) {
        if (!provoked) startFight();

        NpcSystem.Actor struck = target.actor;
        if (holding == target) holding = null;
        cast.stopStoryActor(struck);
        struck.attackPose = struck.storyCheer = struck.storyGrapple = 0f;
        target.age = 0f;
        target.lift = Math.max(0f, struck.y - FLOOR);
        target.health = Math.max(0, target.health - damage);
        if (target.health == 0) {
            remaining--;
            struck.state = NpcSystem.State.DOWN;
            target.motion = Motion.DEFEATED;
            chooseFallDirection(struck, sourceX, sourceZ);
            target.fallHeading = struck.heading;
            float turn = (float) Math.atan2(-struck.impactX, struck.impactZ) - struck.heading;
            target.fallTurn = (float) Math.atan2(Math.sin(turn), Math.cos(turn));
        } else {
            struck.state = NpcSystem.State.STAGGER;
            target.motion = Motion.HURT;
            target.hurtDuration = hurtDuration;
        }
    }

    private void startFight() {
        provoked = true;
        for (Opponent opponent : opponents) {
            opponent.motion = Motion.CHASE;
            opponent.actor.state = NpcSystem.State.CHASE;
            opponent.actor.guard = .55f;
        }
    }

    private void update(Opponent opponent, Runner runner, HeroVitals vitals, HeroMelee melee, float dt) {
        if (opponent.motion == Motion.DEFEATED && opponent.age >= DEFEAT) return;
        NpcSystem.Actor actor = opponent.actor;
        opponent.age += dt;
        switch (opponent.motion) {
            case NEUTRAL:
                cast.faceStoryActor(actor, runner);
                break;
            case CHASE:
                if (vitals.alive()) chase(opponent, runner, dt);
                else cast.stopStoryActor(actor);
                break;
            case WINDUP:
                if (!vitals.alive() || runner.fallen) { recover(opponent); break; }
                if (opponent.age <= .67f * opponent.attack.windup) cast.faceStoryActor(actor, runner);
                actor.attackPose = -ease(opponent.age / opponent.attack.windup);
                if (opponent.age >= opponent.attack.windup) launch(opponent, runner);
                break;
            case ATTACK:
                if (opponent.attack == Attack.DIVE) lunge(opponent, runner, vitals, melee, dt);
                else standingStrike(opponent, runner, vitals, melee, dt);
                break;
            case GRAB:
                cling(opponent, runner, vitals, dt);
                break;
            case RECOVER:
                float recover = 1f - ease(opponent.age / opponent.attack.recovery);
                actor.y = FLOOR + opponent.lift * (1f - ease(opponent.age / .22f));
                actor.attackPose = .30f * recover;
                if (opponent.age >= opponent.attack.recovery) resume(opponent, .11f);
                break;
            case HURT:
                float hurt = 1f - ease(opponent.age / opponent.hurtDuration);
                actor.y = FLOOR + opponent.lift * hurt;
                actor.startle = .88f * hurt;
                actor.storyCrouch = .28f * hurt;
                if (opponent.age >= opponent.hurtDuration) resume(opponent, .24f);
                break;
            case DEFEATED:
                opponent.age = Math.min(opponent.age, DEFEAT);
                float fall = sample(Clip.FALL, opponent.age / DEFEAT, FALL_TILT);
                actor.y = FLOOR + opponent.lift * (1f - fall);
                actor.heading = opponent.fallHeading + opponent.fallTurn * ease(opponent.age / .31f);
                actor.fall = fall;
                actor.startle = .76f * (1f - fall);
                break;
        }
        updatePose(opponent, dt);
    }

    private void chase(Opponent opponent, Runner runner, float dt) {
        NpcSystem.Actor actor = opponent.actor;
        opponent.cooldown = Math.max(0f, opponent.cooldown - dt);
        float dx = runner.x - actor.x, dz = runner.z - actor.z;
        float distance = (float) Math.hypot(dx, dz);
        if (distance <= .74f) {
            cast.stopStoryActor(actor);
            cast.faceStoryActor(actor, runner);
            return;
        }
        float beforeX = actor.x, beforeZ = actor.z;
        float flank = ((actor.storySpectator & 1) == 0 ? -.36f : .36f) * ease((distance - .74f) / .80f);
        float leadX = clampRoomX(runner.x + .12f * runner.vx - flank * dz / distance);
        float leadZ = runner.z + .12f * runner.vz + flank * dx / distance;
        cast.moveStoryActor(actor, leadX, leadZ, 4.05f, dt, runner);
        if (actor.x == beforeX && actor.z == beforeZ) {
            float side = (actor.storySpectator & 1) == 0 ? -1.02f : 1.02f;
            float lane = clampRoomX(runner.x + side);
            if (Math.abs(lane - actor.x) < .20f) lane = clampRoomX(runner.x - side);
            cast.moveStoryActor(actor, lane, runner.z, 3.55f, dt, runner);
            if (actor.x == beforeX && actor.z == beforeZ) {
                cast.moveStoryActor(actor, clampRoomX(actor.x - side), actor.z, 3.10f, dt, runner);
            }
        }
    }

    private void offerAttack(Runner runner) {
        if (attackSpacing > 0f || activeAttacks() >= 2) return;
        for (int offset = 0; offset < opponents.length; offset++) {
            int index = (nextAttacker + offset) % opponents.length;
            Opponent candidate = opponents[index];
            if (candidate.motion != Motion.CHASE || candidate.cooldown > 0f) continue;
            Attack attack = candidate.nextAttack;
            if ((attack == Attack.DIVE && holding != null)
                    || !cast.storyActorInReach(candidate.actor, runner, attack.range)) continue;
            candidate.attack = attack;
            candidate.nextAttack = attack == Attack.DIVE ? Attack.SLAP
                    : attack == Attack.SLAP && hasSideMoves() ? Attack.SIDE : Attack.DIVE;
            nextAttacker = (index + 1) % opponents.length;
            attackSpacing = ATTACK_SPACING;
            candidate.motion = Motion.WINDUP;
            candidate.age = 0f;
            candidate.actor.state = NpcSystem.State.WINDUP;
            cast.stopStoryActor(candidate.actor);
            cast.faceStoryActor(candidate.actor, runner);
            return;
        }
    }

    private int activeAttacks() {
        int count = 0;
        for (Opponent opponent : opponents) {
            Motion motion = opponent.motion;
            if (motion == Motion.WINDUP || motion == Motion.ATTACK || motion == Motion.GRAB) count++;
        }
        return count;
    }

    private void launch(Opponent opponent, Runner runner) {
        NpcSystem.Actor actor = opponent.actor;
        float distance = (float) Math.hypot(runner.x - actor.x, runner.z - actor.z);
        opponent.attackHeading = actor.heading;
        opponent.directionX = (float) Math.sin(opponent.attackHeading);
        opponent.directionZ = -(float) Math.cos(opponent.attackHeading);
        float limit = .24f, offset = .70f, lateral = 0f;
        if (opponent.attack == Attack.DIVE) {
            limit = 1.90f;
            offset = .63f;
        } else if (opponent.attack == Attack.SIDE) {
            limit = .58f;
            offset = .63f;
            lateral = .42f;
        }
        float stride = Math.max(0f, Math.min(limit, distance - offset));
        opponent.goalX = clampRoomX(actor.x + opponent.directionX * stride - opponent.directionZ * lateral);
        opponent.goalZ = actor.z + opponent.directionZ * stride + opponent.directionX * lateral;
        opponent.age = 0f;
        opponent.motion = Motion.ATTACK;
        float travel = (float) Math.hypot(opponent.goalX - actor.x, opponent.goalZ - actor.z);
        actor.speed = Math.min(5.4f, travel / opponent.attack.strike + .55f);
    }

    private void lunge(Opponent opponent, Runner runner, HeroVitals vitals, HeroMelee melee, float dt) {
        NpcSystem.Actor actor = opponent.actor;
        float phase = Math.min(1f, opponent.age / Attack.DIVE.strike);
        // Reuse the walking footprint for horizontal contact, then lift the rendered pose.
        actor.y = FLOOR;
        cast.moveStoryActor(actor, opponent.goalX, opponent.goalZ, 5.4f, dt, runner);
        actor.y = FLOOR + sample(Clip.DIVE, phase, ROOT_LIFT);
        actor.attackPose = .70f;
        if (holding == null && phase >= .45f && phase <= .92f && inAttackReach(opponent, runner, LUNGE_REACH)) {
            if (melee.blocks(runner, actor.x, actor.z)) {
                recover(opponent);
                return;
            }
            if (damageHero(actor, runner, vitals) && vitals.alive()) {
                holding = opponent;
                escapeTaps = 0;
                nextGrabHit = GRAB_DAMAGE_INTERVAL;
                opponent.lift = actor.y - FLOOR;
                opponent.motion = Motion.GRAB;
                opponent.age = 0f;
                return;
            }
        }
        if (phase >= 1f || !vitals.alive()) recover(opponent);
    }

    private void standingStrike(Opponent opponent, Runner runner, HeroVitals vitals, HeroMelee melee, float dt) {
        NpcSystem.Actor actor = opponent.actor;
        boolean side = opponent.attack == Attack.SIDE;
        float contactTime = side ? .17f : .13f;
        float reach = side ? 1.12f : .93f;
        actor.y = FLOOR;
        cast.moveStoryActor(actor, opponent.goalX, opponent.goalZ, side ? 3.25f : 2.30f, dt, runner);
        actor.heading = opponent.attackHeading;
        if (side) actor.y = FLOOR + sample(Clip.SIDE_SWEEP, opponent.age / Attack.SIDE.strike, ROOT_LIFT);
        actor.attackPose = .56f;
        if (opponent.age - dt < contactTime && opponent.age >= contactTime
                && inAttackReach(opponent, runner, reach) && !melee.blocks(runner, actor.x, actor.z)) {
            damageHero(actor, runner, vitals);
        }
        if (opponent.age >= opponent.attack.strike || !vitals.alive()) recover(opponent);
    }

    private static boolean inAttackReach(Opponent opponent, Runner runner, float reach) {
        NpcSystem.Actor actor = opponent.actor;
        float dx = runner.x - actor.x, dz = runner.z - actor.z;
        float distanceSquared = dx * dx + dz * dz;
        return runner.grounded && !runner.fallen && Math.abs(runner.y - actor.y) <= .64f
                && distanceSquared <= reach * reach
                && dx * opponent.directionX + dz * opponent.directionZ >= .55f * Math.sqrt(distanceSquared);
    }

    private void cling(Opponent opponent, Runner runner, HeroVitals vitals, float dt) {
        NpcSystem.Actor actor = opponent.actor;
        if (!vitals.alive() || opponent.age >= GRAB_DURATION) {
            recover(opponent);
            return;
        }
        actor.y = FLOOR;
        cast.moveStoryActor(actor, runner.x - .65f * opponent.directionX,
                runner.z - .65f * opponent.directionZ, 4.1f, dt, runner);
        actor.y = FLOOR + opponent.lift * (1f - ease(opponent.age / .24f));
        cast.faceStoryActor(actor, runner);
        actor.attackPose = .54f;
        if (opponent.age >= nextGrabHit) {
            nextGrabHit += GRAB_DAMAGE_INTERVAL;
            damageHero(actor, runner, vitals);
            if (!vitals.alive()) recover(opponent);
        }
    }

    private static boolean damageHero(NpcSystem.Actor actor, Runner runner, HeroVitals vitals) {
        if (!vitals.damage(CONTACT_DAMAGE)) return false;
        runner.compression = Math.max(runner.compression, .32f);
        if (!vitals.alive()) runner.collapseAwayFrom(actor.x, actor.z);
        return true;
    }

    private void recover(Opponent opponent) {
        if (holding == opponent) holding = null;
        opponent.motion = Motion.RECOVER;
        opponent.age = 0f;
        NpcSystem.Actor actor = opponent.actor;
        opponent.lift = Math.max(0f, actor.y - FLOOR);
        actor.state = NpcSystem.State.RECOVERY;
        actor.storyGrapple = 0f;
        cast.stopStoryActor(actor);
    }

    private static void resume(Opponent opponent, float cooldown) {
        NpcSystem.Actor actor = opponent.actor;
        actor.state = NpcSystem.State.CHASE;
        actor.startle = actor.storyCrouch = actor.attackPose = 0f;
        opponent.motion = Motion.CHASE;
        opponent.cooldown = cooldown + .025f * actor.storySpectator;
    }

    private void chooseFallDirection(NpcSystem.Actor actor, float sourceX, float sourceZ) {
        float dx = actor.x - sourceX, dz = actor.z - sourceZ;
        float distance = (float) Math.hypot(dx, dz);
        actor.impactX = distance > .01f ? dx / distance : -(float) Math.sin(actor.heading);
        actor.impactZ = distance > .01f ? dz / distance : (float) Math.cos(actor.heading);
        float headX = actor.x + 1.78f * actor.impactX;
        float headZ = actor.z + 1.78f * actor.impactZ;
        if (!world.walkable(headX, headZ, FLOOR) || World.near(world.boundary, headX, headZ, .22f)) {
            // The room's long axis leaves space to lie down beside either wall.
            actor.impactX = 0f;
            actor.impactZ = actor.z < CENTER_Z ? 1f : -1f;
        }
    }

    private void updatePose(Opponent opponent, float dt) {
        Clip clip = null;
        float phase = 0f;
        switch (opponent.motion) {
            case WINDUP:
                clip = opponent.attack.ready;
                phase = opponent.age / opponent.attack.windup;
                break;
            case ATTACK:
                clip = opponent.attack.active;
                phase = opponent.age / opponent.attack.strike;
                break;
            case GRAB:
                clip = Clip.HOLD;
                phase = opponent.age / GRAB_DURATION;
                break;
            case RECOVER:
                clip = opponent.attack.settle;
                phase = opponent.age / opponent.attack.recovery;
                break;
            case DEFEATED:
                clip = Clip.FALL;
                phase = opponent.age / DEFEAT;
                break;
            default:
                break;
        }
        if (clip != opponent.poseClip) {
            opponent.poseClip = clip;
            opponent.poseAge = 0f;
            opponent.previousWeight = opponent.poseWeight;
            System.arraycopy(opponent.pose, 0, opponent.previousPose, 0, POSE_CHANNELS);
        }
        if (clip == null && opponent.poseWeight == 0f) return;
        opponent.poseAge = Math.min(POSE_BLEND, opponent.poseAge + dt);
        float blend = ease(opponent.poseAge / POSE_BLEND);
        if (clip == null) {
            opponent.poseWeight = opponent.previousWeight * (1f - blend);
            return;
        }

        opponent.poseWeight = mix(opponent.previousWeight, 1f, blend);
        float[] keys = clips[clip.ordinal()];
        float frame = poseFrame(keys, phase);
        for (int channel = 0; channel < POSE_CHANNELS; channel++) {
            float value = interpolate(keys, frame, channel);
            opponent.pose[channel] = opponent.previousWeight == 0f
                    ? value : mix(opponent.previousPose[channel], value, blend);
        }
    }

    /** Blends the Blender-authored angles with the cast's normal walking rig. */
    void applyOpponentPose(NpcSystem.Actor actor, float[] rig, float[] extra) {
        extra[0] = extra[1] = extra[2] = extra[3] = extra[4] = 0f;
        int index = actor.storySpectator;
        if (index < 0 || index >= opponents.length) return;
        Opponent opponent = opponents[index];
        float weight = opponent.poseWeight;
        if (opponent.actor != actor || weight <= 0f) return;

        float[] pose = opponent.pose;
        if (opponent.motion == Motion.DEFEATED) {
            // The baked floor offset only affects the mesh, not the room-local body footprint.
            rig[1] += sample(Clip.FALL, opponent.age / DEFEAT, ROOT_LIFT);
        }
        rig[5] = mix(rig[5], pose[0], weight);
        for (int channel = 0; channel < POSE_ROTATION.length; channel++) {
            int indexAt = POSE_ROTATION[channel];
            float angle = pose[channel + 1];
            if (weight < 1f) angle = mix((float) Math.atan2(rig[indexAt + 1], rig[indexAt]), angle, weight);
            rig[indexAt] = (float) Math.cos(angle);
            rig[indexAt + 1] = (float) Math.sin(angle);
        }
        extra[0] = pose[11] * weight; // shoulder splay
        extra[1] = pose[12] * weight; // head pitch
        extra[2] = pose[13] * weight; // body roll
        extra[3] = -.42f * actor.fall * weight; // bring the back down to the floor
        extra[4] = pose[14] * weight; // right arm sweep
    }

    private float sample(Clip clip, float phase, int channel) {
        float[] keys = clips[clip.ordinal()];
        return interpolate(keys, poseFrame(keys, phase), channel);
    }

    private static float poseFrame(float[] keys, float phase) {
        return Math.max(0f, Math.min(1f, phase)) * (keys.length / POSE_CHANNELS - 1);
    }

    private static float interpolate(float[] keys, float frame, int channel) {
        int row = (int) frame;
        int index = row * POSE_CHANNELS + channel;
        return mix(keys[index], keys[Math.min(index + POSE_CHANNELS, keys.length - POSE_CHANNELS + channel)],
                frame - row);
    }

    private static float mix(float from, float to, float weight) {
        return from + (to - from) * weight;
    }

    private static float[][] loadPoses(Context context) throws IOException {
        // The editable source and its exporter are in tools/art/grisha-hall-fight.blend.
        // The side sweep was appended without changing the original GHP1 strips.
        try (DataInputStream input = new DataInputStream(
                new BufferedInputStream(context.getAssets().open("grisha-hall-poses.bin")))) {
            int format = input.readInt(), count = input.readUnsignedShort();
            if (format != 0x47485031 || (count != Clip.SIDE_READY.ordinal() && count != Clip.values().length)
                    || input.readUnsignedShort() != POSE_CHANNELS)
                throw new IOException("Invalid Grisha hall pose table");
            float[][] poses = new float[count][];
            for (int clip = 0; clip < poses.length; clip++) {
                int frames = input.readUnsignedShort();
                if (frames < 2 || frames > 120) throw new IOException("Invalid Grisha hall pose count");
                float[] keys = new float[frames * POSE_CHANNELS];
                for (int i = 0; i < keys.length; i++) {
                    keys[i] = input.readFloat();
                    if (!Float.isFinite(keys[i])) throw new IOException("Nonfinite Grisha hall pose");
                }
                poses[clip] = keys;
            }
            if (input.read() != -1) throw new IOException("Unexpected data in Grisha hall poses");
            return poses;
        }
    }

    void applyGrabPose(float[] rig) {
        if (holding == null) return;
        float struggle = .05f * (float) Math.sin(17f * holding.age);
        rig[12] -= .19f;
        rig[13] += struggle;
        rig[16] = .71f + struggle;
        rig[20] = .73f - struggle;
        rig[17] = rig[21] = 1.40f;
    }

    private boolean hasSideMoves() { return clips.length > Clip.SIDE_READY.ordinal(); }

    private float clampRoomX(float x) { return Math.max(laneMinX, Math.min(laneMaxX, x)); }

    private static float ease(float value) {
        float t = Math.max(0f, Math.min(1f, value));
        return t * t * (3f - 2f * t);
    }

}
