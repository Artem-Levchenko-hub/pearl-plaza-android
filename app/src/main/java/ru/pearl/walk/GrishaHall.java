package ru.pearl.walk;

import android.content.Context;

/** Room-local movement and combat for the sixth-floor encounter. */
final class GrishaHall {
    static final float CENTER_X = -563.21f, FLOOR = 15.25f, CENTER_Z = 267.87f;
    private static final float[] START_X = {-.62f, .63f, -.95f, .88f, -.08f};
    private static final float[] START_Z = {-.30f, -.72f, -1.55f, -1.94f, -2.55f};
    private static final int OPPONENT_HP = 36, BLADE_DAMAGE = 12, LUNGE_DAMAGE = 5;
    private static final float WINDUP = .36f, LUNGE = .42f, RECOVERY = .49f;
    private static final float PUNCH_STAGGER = .23f, BLADE_STAGGER = .28f, DEFEAT = .36f;
    private static final float LUNGE_RANGE = 2.08f, LUNGE_REACH = .93f, LUNGE_HEIGHT = .55f;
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
    private int remaining, escapeTaps;
    private boolean provoked;
    private float attackSpacing, nextGrabHit;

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
        escapeTaps = 0;
        attackSpacing = 0f;
        return runner;
    }

    int remaining() { return remaining; }

    boolean fighting() { return provoked && remaining > 0; }
    boolean grabbed() { return holding != null; }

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
        return remaining == 0 && runner.world == world && runner.grounded && !runner.fallen
                && runner.z >= CENTER_Z + 2.60f && Math.abs(runner.x - CENTER_X) < 1.04f;
    }

    void step(float dt, Runner runner, HeroVitals vitals, HeroMelee melee) {
        if (!(dt > 0f) || !Float.isFinite(dt) || runner.world != world) return;
        dt = Math.min(dt, .10f);
        vitals.advance(dt);
        attackSpacing = Math.max(0f, attackSpacing - dt);
        for (Opponent opponent : opponents) {
            if (opponent.actor != null) update(opponent, runner, vitals, melee, dt);
        }
        cast.step(dt, runner.x, runner.y, runner.z, false);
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
        if (!provoked) {
            provoked = true;
            for (Opponent opponent : opponents) {
                opponent.motion = Motion.CHASE;
                opponent.actor.state = NpcSystem.State.CHASE;
                opponent.actor.guard = .55f;
            }
        }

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
        if (attackSpacing == 0f && opponent.cooldown == 0f && distance <= LUNGE_RANGE
                && !runner.fallen && activeAttacks() < 2) {
            attackSpacing = .18f;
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
        cast.moveStoryActor(actor, runner.x, runner.z, 3.05f, dt, runner);
        if (actor.x == beforeX && actor.z == beforeZ) {
            float side = (actor.storySpectator & 1) == 0 ? -.84f : .84f;
            float lane = clampRoomX(runner.x + side);
            if (Math.abs(lane - actor.x) < .20f) lane = clampRoomX(runner.x - side);
            cast.moveStoryActor(actor, lane, runner.z, 2.36f, dt, runner);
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
        float stride = Math.max(.55f, Math.min(1.72f, distance - .56f));
        opponent.goalX = actor.x + opponent.directionX * stride;
        opponent.goalZ = actor.z + opponent.directionZ * stride;
        opponent.age = 0f;
        opponent.motion = Motion.LUNGE;
        actor.speed = Math.min(4.4f, stride / LUNGE + .4f);
    }

    private void lunge(Opponent opponent, Runner runner, HeroVitals vitals, HeroMelee melee, float dt) {
        NpcSystem.Actor actor = opponent.actor;
        float phase = Math.min(1f, opponent.age / LUNGE);
        float arc = 4f * phase * (1f - phase);
        // Reuse the walking footprint for horizontal contact, then lift the rendered pose.
        actor.y = FLOOR;
        cast.moveStoryActor(actor, opponent.goalX, opponent.goalZ, 4.4f, dt, runner);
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
