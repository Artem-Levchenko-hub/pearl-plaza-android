package ru.pearl.walk;

import android.content.Context;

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
    private static final float[] START_X = {-.62f, .63f, -.95f, .88f, -.08f};
    private static final float[] START_Z = {-.30f, -.72f, -1.55f, -1.94f, -2.55f};
    private static final int OPPONENT_HP = 60, BLADE_DAMAGE = 12, LUNGE_DAMAGE = 5;
    private static final float APPROACH_THREAT = 1.55f;
    private static final float WINDUP = .28f, LUNGE = .42f, RECOVERY = .39f;
    private static final float PUNCH_STAGGER = .23f, BLADE_STAGGER = .28f, DEFEAT = .36f;
    private static final float LUNGE_RANGE = 2.32f, LUNGE_REACH = .97f, LUNGE_HEIGHT = .55f;
    private static final float GRAB_DURATION = 1.46f, GRAB_DAMAGE_INTERVAL = .68f;

    private enum Motion { NEUTRAL, CHASE, WINDUP, LUNGE, GRAB, RECOVER, HURT, DEFEATED }

    private static final class Opponent {
        NpcSystem.Actor actor;
        Motion motion;
        int health;
        float age, cooldown, goalX, goalZ, directionX, directionZ, lift, fallExtent, hurtDuration;
    }

    final World world;
    final NpcSystem cast;
    final HeroCombat.BladeOcclusion bladeOcclusion = this::blocks;
    final HeroCombat.FantasyContact bladeContact = this::landBlade;
    final HeroMelee.Contact meleeContact = this::landPunch;
    private final Opponent[] opponents = new Opponent[START_X.length];
    private Opponent holding;
    private int remaining, escapeTaps, nextAttacker;
    private int knocks, doorCue;
    private boolean provoked;
    private float attackSpacing, nextGrabHit;
    private float knockAge = -1f, responseTime, dialogueTime;

    GrishaHall(Context context) throws Exception {
        world = new World(context, "grisha-hall.json");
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
            float x = CENTER_X + START_X[i], z = CENTER_Z + START_Z[i];
            int id = cast.spawn(NpcSystem.Kind.STORY, x, z, (float) Math.PI, 0);
            opponent.actor = cast.find(id);
            if (opponent.actor == null) throw new IllegalStateException("Blocked sixth-floor opponent spawn " + i);
            opponent.actor.storySpectator = i;
            cast.faceStoryActor(opponent.actor, runner);
            opponent.health = OPPONENT_HP;
            opponent.motion = Motion.NEUTRAL;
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
        if (fighting() && vitals.alive() && !runner.fallen) offerLunge(runner);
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
            struck.state = NpcSystem.State.FALL;
            target.motion = Motion.DEFEATED;
            target.fallExtent = fallClearance(struck, sourceX, sourceZ);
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
                if (!vitals.alive()) { recover(opponent); break; }
                cast.faceStoryActor(actor, runner);
                float windup = ease(opponent.age / WINDUP);
                actor.attackPose = -windup;
                actor.storyCrouch = .37f * windup;
                if (opponent.age >= WINDUP) launch(opponent, runner);
                break;
            case LUNGE:
                lunge(opponent, runner, vitals, melee, dt);
                break;
            case GRAB:
                cling(opponent, runner, vitals, dt);
                break;
            case RECOVER:
                float recover = 1f - ease(opponent.age / RECOVERY);
                actor.y = FLOOR + opponent.lift * (1f - ease(opponent.age / .22f));
                actor.attackPose = .30f * recover;
                actor.storyCrouch = .28f * recover;
                if (opponent.age >= RECOVERY) resume(opponent, .16f);
                break;
            case HURT:
                float hurt = 1f - ease(opponent.age / opponent.hurtDuration);
                actor.y = FLOOR + opponent.lift * hurt;
                actor.startle = .88f * hurt;
                actor.storyCrouch = .28f * hurt;
                if (opponent.age >= opponent.hurtDuration) resume(opponent, .24f);
                break;
            case DEFEATED:
                float fall = ease(opponent.age / DEFEAT);
                actor.y = FLOOR + opponent.lift * (1f - fall);
                actor.fall = opponent.fallExtent * fall;
                actor.kneel = (1f - opponent.fallExtent) * fall;
                actor.startle = .76f * (1f - fall);
                if (opponent.age >= DEFEAT) {
                    cast.removeStoryActor(actor.id);
                    opponent.actor = null;
                }
                break;
        }
    }

    private void chase(Opponent opponent, Runner runner, float dt) {
        NpcSystem.Actor actor = opponent.actor;
        opponent.cooldown = Math.max(0f, opponent.cooldown - dt);
        float distance = (float) Math.hypot(runner.x - actor.x, runner.z - actor.z);
        if (distance <= .82f) {
            cast.stopStoryActor(actor);
            cast.faceStoryActor(actor, runner);
            return;
        }
        float beforeX = actor.x, beforeZ = actor.z;
        cast.moveStoryActor(actor, runner.x, runner.z, 3.72f, dt, runner);
        if (actor.x == beforeX && actor.z == beforeZ) {
            float side = (actor.storySpectator & 1) == 0 ? -.84f : .84f;
            float lane = clampRoomX(runner.x + side);
            if (Math.abs(lane - actor.x) < .20f) lane = clampRoomX(runner.x - side);
            cast.moveStoryActor(actor, lane, runner.z, 3.20f, dt, runner);
            if (actor.x == beforeX && actor.z == beforeZ) {
                cast.moveStoryActor(actor, clampRoomX(actor.x - side), actor.z, 2.80f, dt, runner);
            }
        }
    }

    private void offerLunge(Runner runner) {
        if (attackSpacing > 0f || activeAttacks() >= 2) return;
        for (int offset = 0; offset < opponents.length; offset++) {
            int index = (nextAttacker + offset) % opponents.length;
            Opponent candidate = opponents[index];
            if (candidate.motion != Motion.CHASE || candidate.cooldown > 0f
                    || !cast.storyActorInReach(candidate.actor, runner, LUNGE_RANGE)) continue;
            nextAttacker = (index + 1) % opponents.length;
            attackSpacing = .13f;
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
            if (motion == Motion.WINDUP || motion == Motion.LUNGE || motion == Motion.GRAB) count++;
        }
        return count;
    }

    private void launch(Opponent opponent, Runner runner) {
        NpcSystem.Actor actor = opponent.actor;
        float distance = (float) Math.hypot(runner.x - actor.x, runner.z - actor.z);
        opponent.directionX = (float) Math.sin(actor.heading);
        opponent.directionZ = -(float) Math.cos(actor.heading);
        float stride = Math.max(.55f, Math.min(1.82f, distance - .56f));
        opponent.goalX = actor.x + opponent.directionX * stride;
        opponent.goalZ = actor.z + opponent.directionZ * stride;
        opponent.age = 0f;
        opponent.motion = Motion.LUNGE;
        actor.speed = Math.min(4.8f, stride / LUNGE + .4f);
    }

    private void lunge(Opponent opponent, Runner runner, HeroVitals vitals, HeroMelee melee, float dt) {
        NpcSystem.Actor actor = opponent.actor;
        float phase = Math.min(1f, opponent.age / LUNGE);
        float arc = 4f * phase * (1f - phase);
        // Reuse the walking footprint for horizontal contact, then lift the rendered pose.
        actor.y = FLOOR;
        cast.moveStoryActor(actor, opponent.goalX, opponent.goalZ, 4.8f, dt, runner);
        actor.y = FLOOR + LUNGE_HEIGHT * arc;
        actor.attackPose = .75f * arc;
        actor.storyGrapple = .81f * arc;
        actor.storyCrouch = .32f * arc;
        if (holding == null && phase >= .42f && vitals.alive() && runner.grounded && !runner.fallen) {
            float dx = runner.x - actor.x, dz = runner.z - actor.z;
            if (dx * dx + dz * dz <= LUNGE_REACH * LUNGE_REACH && Math.abs(runner.y - actor.y) <= .64f
                    && dx * opponent.directionX + dz * opponent.directionZ >= -.12f) {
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
        }
        if (phase >= 1f || !vitals.alive()) recover(opponent);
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
        actor.storyCrouch = .25f;
        actor.storyGrapple = .87f + .13f * (float) Math.sin(16f * opponent.age);
        actor.attackPose = .54f;
        if (opponent.age >= nextGrabHit) {
            nextGrabHit += GRAB_DAMAGE_INTERVAL;
            damageHero(actor, runner, vitals);
            if (!vitals.alive()) recover(opponent);
        }
    }

    private static boolean damageHero(NpcSystem.Actor actor, Runner runner, HeroVitals vitals) {
        if (!vitals.damage(LUNGE_DAMAGE)) return false;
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
        opponent.cooldown = cooldown + .04f * actor.storySpectator;
    }

    private float fallClearance(NpcSystem.Actor actor, float sourceX, float sourceZ) {
        float dx = actor.x - sourceX, dz = actor.z - sourceZ;
        float distance = (float) Math.hypot(dx, dz);
        actor.impactX = distance > .01f ? dx / distance : -(float) Math.sin(actor.heading);
        actor.impactZ = distance > .01f ? dz / distance : (float) Math.cos(actor.heading);
        float clear = 0f;
        for (int i = 1; i <= 8; i++) {
            float tilt = i / 8f;
            float length = 1.78f * (float) Math.sin(NpcSystem.FALL_ANGLE * tilt);
            if (!world.walkable(actor.x + actor.impactX * length, actor.z + actor.impactZ * length, FLOOR)) break;
            clear = tilt;
        }
        return clear;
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

    private static float clampRoomX(float x) { return Math.max(CENTER_X - 1.22f, Math.min(CENTER_X + 1.22f, x)); }

    private static float ease(float value) {
        float t = Math.max(0f, Math.min(1f, value));
        return t * t * (3f - 2f * t);
    }

}
