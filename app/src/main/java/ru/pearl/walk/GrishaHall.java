package ru.pearl.walk;

import android.content.Context;

/** Room-local movement and combat for the sixth-floor encounter. */
final class GrishaHall {
    static final float CENTER_X = -563.21f, FLOOR = 15.25f, CENTER_Z = 267.87f;
    private static final float[] START_X = {-.62f, .63f, -.95f, .88f, -.08f};
    private static final float[] START_Z = {-.30f, -.72f, -1.55f, -1.94f, -2.55f};
    private static final int OPPONENT_HP = 20, HIT_DAMAGE = 10, LUNGE_DAMAGE = 5;
    private static final float PUNCH_CONTACT = .15f, PUNCH_DURATION = .43f, PUNCH_REACH = 1.22f;
    private static final float WINDUP = .29f, LUNGE = .38f, RECOVERY = .56f;
    private static final float PUNCH_STAGGER = .23f, BLADE_STAGGER = .28f, DEFEAT = .36f;
    private static final float LUNGE_RANGE = 1.43f, LUNGE_REACH = 1.00f, LUNGE_HEIGHT = .46f;

    private enum Motion { NEUTRAL, CHASE, WINDUP, LUNGE, RECOVER, HURT, DEFEATED }

    private static final class Opponent {
        NpcSystem.Actor actor;
        Motion motion;
        int health;
        float age, cooldown, goalX, goalZ, directionX, directionZ, lift, fallExtent, hurtDuration;
        boolean contact;
    }

    final World world;
    final NpcSystem cast;
    final HeroCombat.BladeOcclusion bladeOcclusion = this::blocks;
    final HeroCombat.FantasyContact bladeContact = this::landBlade;
    private final Opponent[] opponents = new Opponent[START_X.length];
    private Opponent attacker;
    private int remaining;
    private boolean provoked, leftPunch;
    private float punchAge = PUNCH_DURATION;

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
        provoked = leftPunch = false;
        attacker = null;
        punchAge = PUNCH_DURATION;
        return runner;
    }

    int remaining() { return remaining; }

    boolean fighting() { return provoked && remaining > 0; }

    boolean blocks(float x, float z, float radius, float y) {
        return !World.inside(world.boundary, x, z) || World.near(world.boundary, x, z, radius)
                || world.solidAt(x, z, radius, y) || y + radius > 17.82f;
    }

    boolean nearExit(Runner runner) {
        return remaining == 0 && runner.world == world && runner.grounded && !runner.fallen
                && runner.z >= CENTER_Z + 2.60f && Math.abs(runner.x - CENTER_X) < 1.04f;
    }

    void step(float dt, Runner runner, boolean attackPressed, boolean bladesEquipped, HeroVitals vitals) {
        if (!(dt > 0f) || !Float.isFinite(dt) || runner.world != world) return;
        dt = Math.min(dt, .10f);
        vitals.advance(dt);
        boolean canPunch = !bladesEquipped && vitals.alive() && !runner.fallen;
        if (!canPunch) punchAge = PUNCH_DURATION;
        if (canPunch && attackPressed && punchAge >= PUNCH_DURATION) {
            punchAge = 0f;
            leftPunch = !leftPunch;
        }
        float previousPunch = punchAge;
        punchAge = Math.min(PUNCH_DURATION, punchAge + dt);
        if (previousPunch < PUNCH_CONTACT && punchAge >= PUNCH_CONTACT) landPunch(runner);

        for (Opponent opponent : opponents) {
            if (opponent.actor != null) update(opponent, runner, vitals, dt);
        }
        cast.step(dt, runner.x, runner.y, runner.z, false);
    }

    private void landPunch(Runner runner) {
        float facingX = (float) Math.sin(runner.heading), facingZ = -(float) Math.cos(runner.heading);
        float closest = PUNCH_REACH * PUNCH_REACH;
        Opponent target = null;
        for (Opponent opponent : opponents) {
            if (opponent.health == 0) continue;
            NpcSystem.Actor actor = opponent.actor;
            float dx = actor.x - runner.x, dz = actor.z - runner.z;
            float distance = dx * dx + dz * dz;
            if (distance >= closest || Math.abs(actor.y - runner.y) > .63f) continue;
            if (distance > .055f && facingX * dx + facingZ * dz < .50f * (float) Math.sqrt(distance)) continue;
            closest = distance;
            target = opponent;
        }
        if (target != null) strike(target, runner.x, runner.z, PUNCH_STAGGER);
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
        strike(target, heroX, heroZ, BLADE_STAGGER);
        return true;
    }

    private void strike(Opponent target, float sourceX, float sourceZ, float hurtDuration) {
        if (!provoked) {
            provoked = true;
            for (Opponent opponent : opponents) {
                opponent.motion = Motion.CHASE;
                opponent.actor.state = NpcSystem.State.CHASE;
                opponent.actor.guard = .55f;
            }
        }

        NpcSystem.Actor struck = target.actor;
        if (attacker == target) attacker = null;
        cast.stopStoryActor(struck);
        struck.attackPose = struck.storyCheer = 0f;
        target.age = 0f;
        target.lift = Math.max(0f, struck.y - FLOOR);
        target.health -= HIT_DAMAGE;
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

    private void update(Opponent opponent, Runner runner, HeroVitals vitals, float dt) {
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
                cast.faceStoryActor(actor, runner);
                float windup = ease(opponent.age / WINDUP);
                actor.attackPose = -windup;
                actor.storyCrouch = .37f * windup;
                if (opponent.age >= WINDUP) launch(opponent, runner);
                break;
            case LUNGE:
                lunge(opponent, runner, vitals, dt);
                break;
            case RECOVER:
                float recover = 1f - ease(opponent.age / RECOVERY);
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
        if (attacker == null && opponent.cooldown == 0f && distance <= LUNGE_RANGE && !runner.fallen) {
            attacker = opponent;
            opponent.motion = Motion.WINDUP;
            opponent.age = 0f;
            actor.state = NpcSystem.State.WINDUP;
            cast.stopStoryActor(actor);
            cast.faceStoryActor(actor, runner);
            return;
        }
        if (distance <= .82f) {
            cast.stopStoryActor(actor);
            cast.faceStoryActor(actor, runner);
            return;
        }
        float beforeX = actor.x, beforeZ = actor.z;
        cast.moveStoryActor(actor, runner.x, runner.z, 2.68f, dt, runner);
        if (actor.x == beforeX && actor.z == beforeZ) {
            float side = (actor.storySpectator & 1) == 0 ? -.84f : .84f;
            float lane = clampRoomX(runner.x + side);
            if (Math.abs(lane - actor.x) < .20f) lane = clampRoomX(runner.x - side);
            cast.moveStoryActor(actor, lane, runner.z, 2.36f, dt, runner);
        }
    }

    private void launch(Opponent opponent, Runner runner) {
        NpcSystem.Actor actor = opponent.actor;
        float distance = (float) Math.hypot(runner.x - actor.x, runner.z - actor.z);
        opponent.directionX = (float) Math.sin(actor.heading);
        opponent.directionZ = -(float) Math.cos(actor.heading);
        float stride = Math.max(.64f, Math.min(1.22f, distance - .26f));
        opponent.goalX = actor.x + opponent.directionX * stride;
        opponent.goalZ = actor.z + opponent.directionZ * stride;
        opponent.age = 0f;
        opponent.contact = false;
        opponent.motion = Motion.LUNGE;
        actor.speed = 3.35f;
    }

    private void lunge(Opponent opponent, Runner runner, HeroVitals vitals, float dt) {
        NpcSystem.Actor actor = opponent.actor;
        float phase = Math.min(1f, opponent.age / LUNGE);
        float arc = 4f * phase * (1f - phase);
        // Reuse the walking footprint for horizontal contact, then lift the rendered pose.
        actor.y = FLOOR;
        cast.moveStoryActor(actor, opponent.goalX, opponent.goalZ, 3.45f, dt, runner);
        actor.y = FLOOR + LUNGE_HEIGHT * arc;
        actor.attackPose = .94f * arc;
        actor.storyCheer = .44f * arc;
        actor.storyCrouch = .30f * arc;
        if (!opponent.contact && phase >= .46f && phase <= .94f && vitals.alive() && !runner.fallen) {
            float dx = runner.x - actor.x, dz = runner.z - actor.z;
            if (dx * dx + dz * dz <= LUNGE_REACH * LUNGE_REACH && Math.abs(runner.y - actor.y) <= .64f
                    && dx * opponent.directionX + dz * opponent.directionZ >= -.12f) {
                opponent.contact = true;
                if (vitals.damage(LUNGE_DAMAGE)) {
                    runner.compression = Math.max(runner.compression, .24f);
                    if (!vitals.alive()) runner.collapseAwayFrom(actor.x, actor.z);
                }
            }
        }
        if (phase >= 1f) {
            attacker = null;
            opponent.motion = Motion.RECOVER;
            opponent.age = 0f;
            actor.state = NpcSystem.State.RECOVERY;
            actor.storyCheer = 0f;
            cast.stopStoryActor(actor);
        }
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

    void applyPose(float[] heroRig) {
        if (punchAge >= PUNCH_DURATION) return;
        float extension = ease(punchAge / PUNCH_CONTACT);
        float weight = ease(punchAge / .07f) * (1f - ease((punchAge - .22f) / (PUNCH_DURATION - .22f)));
        int arm = leftPunch ? 20 : 16, guard = leftPunch ? 16 : 20;
        float side = leftPunch ? -1f : 1f;
        float turn = .31f * side * extension * weight;
        heroRig[12] += .18f * extension * weight;
        heroRig[13] += turn;
        heroRig[19] -= .58f * turn;
        heroRig[arm] = blend(heroRig[arm], .36f + 1.16f * extension, weight);
        heroRig[arm + 1] = blend(heroRig[arm + 1], 1.94f - 1.82f * extension, weight);
        heroRig[arm + 2] = blend(heroRig[arm + 2], side * .10f, weight);
        heroRig[guard] = blend(heroRig[guard], .51f, .82f * weight);
        heroRig[guard + 1] = blend(heroRig[guard + 1], 1.74f, .82f * weight);
        heroRig[guard + 2] = blend(heroRig[guard + 2], -side * .23f, .82f * weight);
    }

    private static float clampRoomX(float x) { return Math.max(CENTER_X - 1.22f, Math.min(CENTER_X + 1.22f, x)); }

    private static float ease(float value) {
        float t = Math.max(0f, Math.min(1f, value));
        return t * t * (3f - 2f * t);
    }

    private static float blend(float from, float to, float weight) { return from + (to - from) * weight; }
}
