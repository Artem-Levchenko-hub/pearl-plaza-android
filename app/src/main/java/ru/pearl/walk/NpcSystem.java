package ru.pearl.walk;

/** Local pedestrian simulation. Positions and distances use the world's metre coordinates. */
final class NpcSystem {
    enum Kind { HUMAN, ZOMBIE }
    enum State { PAUSE, TURN, WALK, STARTLED, RETREAT, LURK, ALERT, CHASE, RETURN, STAGGER, FALL, DOWN }

    interface Environment {
        float floor(float x, float z);
        boolean canOccupy(float x, float z, float radius, float fromY);
        boolean lineClear(float fromX, float fromY, float fromZ, float toX, float toY, float toZ);
    }

    static final int MAX_HUMANS = 6;
    static final int MAX_ZOMBIES = 3;
    static final int CAPACITY = MAX_HUMANS + MAX_ZOMBIES;
    static final float RADIUS = .30f;
    static final float FALL_ANGLE = 1.53f;
    private static final float PI = (float) Math.PI;
    private static final float TAU = 2f * PI;
    private static final float ALERT_SECONDS = .43f;
    private static final float STAGGER_SECONDS = .56f;
    private static final float FALL_SECONDS = .68f;
    private static final float DOWN_SECONDS = 2.4f;
    private static final float IMPACT_SPEED = 1.2f;
    private static final float FALL_ROOT_TRAVEL = IMPACT_SPEED * FALL_SECONDS / 3f;
    private static final float FALL_BODY_HEIGHT = 1.87f;
    private static final float FALL_BODY_DEPTH = .76f;
    private static final float FALL_BODY_REACH = (float) Math.hypot(FALL_BODY_HEIGHT, FALL_BODY_DEPTH);
    private static final float FALL_BODY_ANGLE = (float) Math.atan2(FALL_BODY_DEPTH, FALL_BODY_HEIGHT);
    private static final int FALL_PROBES = 15;
    private static final float DETECT_RADIUS = 12f;
    private static final float LEASH_RADIUS = 17f;

    static final class Actor {
        int id = -1, appearance;
        Kind kind;
        State state;
        float x, y, z, heading;
        float phase, swing, aggression, elapsed, recoil, fall, kneel;
        float impactX, impactZ;
        float startle, guard;
        private float awayHeading, alarm, responseDuration, responseSpeed;
        private float homeX, homeZ, goalX, goalZ;
        private float speed, timer, senseIn, unseen, detour, detourTime, fallExtent;
        private int random, contactsLeft;

        private float nextFloat() {
            random ^= random << 13;
            random ^= random >>> 17;
            random ^= random << 5;
            return (random >>> 8) * 0x1.0p-24f;
        }
    }

    private final Environment environment;
    private final Actor[] actors = new Actor[CAPACITY];
    private int nextId;

    NpcSystem(Environment environment) {
        this.environment = environment;
        for (int i = 0; i < CAPACITY; i++) actors[i] = new Actor();
    }

    /** Returns a stable ID, or -1 if the location or kind cannot be spawned. Heading zero faces -Z. */
    int spawn(Kind kind, float x, float z, float heading, int appearance) {
        if (kind == null || !finite(x) || !finite(z) || !finite(heading) || nextId < 0) return -1;
        int count = 0;
        Actor slot = null;
        for (Actor actor : actors) {
            if (actor.id < 0) {
                if (slot == null) slot = actor;
            } else if (actor.kind == kind) {
                count++;
            }
        }
        if (slot == null || count >= (kind == Kind.HUMAN ? MAX_HUMANS : MAX_ZOMBIES)) return -1;
        float y = environment.floor(x, z);
        if (!finite(y) || !environment.canOccupy(x, z, RADIUS, y) || occupied(null, x, y, z, RADIUS)) return -1;

        slot.id = nextId++;
        slot.kind = kind;
        slot.appearance = appearance;
        slot.x = slot.homeX = slot.goalX = x;
        slot.z = slot.homeZ = slot.goalZ = z;
        slot.y = y;
        slot.heading = wrapAngle(heading);
        slot.random = (slot.id * 0x9e3779b9 + 0x64b41d67) ^ appearance;
        if (slot.random == 0) slot.random = 1;
        slot.phase = slot.nextFloat();
        slot.elapsed = 10f * slot.nextFloat();
        slot.speed = slot.swing = slot.aggression = slot.unseen = slot.detour = slot.detourTime = 0f;
        slot.recoil = slot.fall = slot.kneel = slot.impactX = slot.impactZ = 0f;
        slot.fallExtent = 1f;
        slot.startle = slot.guard = 0f;
        slot.senseIn = slot.nextFloat() * .17f;
        slot.contactsLeft = kind == Kind.ZOMBIE ? 2 : 0;
        slot.state = kind == Kind.HUMAN ? State.PAUSE : State.LURK;
        slot.timer = .32f + slot.nextFloat() * .73f;
        return slot.id;
    }

    void clearZombies() {
        for (Actor actor : actors) if (actor.kind == Kind.ZOMBIE) actor.id = -1;
    }

    Actor actorAt(int slot) {
        Actor actor = actors[slot];
        return actor.id >= 0 ? actor : null;
    }

    void reactHuman(Actor actor, float sourceX, float sourceZ, float alarm, float speed, float seconds) {
        if (actor.id < 0 || actor.kind != Kind.HUMAN) return;
        float dx = actor.x - sourceX, dz = actor.z - sourceZ;
        actor.awayHeading = dx * dx + dz * dz < .001f ? wrapAngle(actor.heading + PI) : bearing(dx, dz);
        actor.alarm = alarm;
        actor.responseSpeed = speed;
        actor.responseDuration = seconds;
        actor.state = State.STARTLED;
        actor.timer = .27f;
        actor.speed = 0f;
    }

    /** Update on the GL thread, with the hero's current foot position. */
    void step(float dt, float heroX, float heroY, float heroZ, boolean heroTargetable) {
        if (!(dt > 0f) || !finite(dt)) return;
        dt = Math.min(dt, .10f);
        heroTargetable &= finite(heroX) && finite(heroY) && finite(heroZ);
        for (Actor actor : actors) {
            if (actor.id < 0) continue;
            actor.elapsed += dt;
            if (actor.elapsed >= 10f) actor.elapsed -= 10f;
            if (actor.kind == Kind.HUMAN) tickHuman(actor, dt, heroX, heroY, heroZ);
            else tickZombie(actor, dt, heroX, heroY, heroZ, heroTargetable);
            float normalSpeed = actor.kind == Kind.HUMAN ? 1.12f : 1.58f;
            actor.swing = approach(actor.swing, Math.min(1f, actor.speed / normalSpeed), dt * 5.5f);
            float threat = actor.state == State.CHASE ? 1f : actor.state == State.ALERT ? .5f : 0f;
            actor.aggression = approach(actor.aggression, threat, dt * 2.8f);
        }
    }

    private void tickHuman(Actor a, float dt, float heroX, float heroY, float heroZ) {
        float alert = a.state == State.STARTLED || a.state == State.RETREAT ? a.alarm : 0f;
        a.guard = approach(a.guard, alert, (alert > a.guard ? 6f : 1.8f) * dt);
        a.startle = approach(a.startle, 0f, 4.9f * dt);
        switch (a.state) {
            case STARTLED:
                a.timer = Math.max(0f, a.timer - dt);
                a.startle = a.alarm * sine(PI * (1f - a.timer / .27f));
                turn(a, a.awayHeading + PI, (a.alarm > .5f ? 8f : 3f) * dt);
                if (a.timer == 0f) {
                    a.startle = 0f;
                    a.state = State.RETREAT;
                    a.timer = a.responseDuration;
                }
                break;
            case RETREAT:
                a.timer -= dt;
                if (a.timer <= 0f) {
                    pause(a, .65f);
                } else if (a.responseSpeed > 0f && turn(a, a.awayHeading, 7.7f * dt) < .66f &&
                        !advance(a, dt, a.responseSpeed, 1f, heroX, heroY, heroZ)) {
                    a.awayHeading = wrapAngle(a.awayHeading + (a.nextFloat() < .5f ? -1f : 1f) * 1.05f);
                }
                break;
            case PAUSE:
                a.timer -= dt;
                if (a.timer <= 0f) choosePatrol(a);
                break;
            case TURN:
                if (turn(a, bearing(a.goalX - a.x, a.goalZ - a.z), 1.95f * dt) <= .09f) a.state = State.WALK;
                break;
            case WALK:
                float dx = a.goalX - a.x, dz = a.goalZ - a.z;
                float distance = (float) Math.sqrt(dx * dx + dz * dz);
                if (distance <= .14f) {
                    pause(a, .75f + a.nextFloat() * 1.25f);
                    break;
                }
                turn(a, bearing(dx, dz), 1.95f * dt);
                float cruise = .98f + (a.appearance & 3) * .065f;
                float speed = Math.min(cruise, .23f + distance * 1.55f);
                if (!advance(a, dt, speed, distance, heroX, heroY, heroZ)) pause(a, .22f + a.nextFloat() * .38f);
                break;
            default:
                break;
        }
    }

    private void choosePatrol(Actor a) {
        for (int i = 0; i < 6; i++) {
            float angle = a.nextFloat() * TAU;
            float radius = 1.4f + a.nextFloat() * 2.65f;
            float x = a.homeX + sine(angle) * radius;
            float z = a.homeZ - cosine(angle) * radius;
            if (distance2(a.x, a.z, x, z) < .9f * .9f) continue;
            float y = environment.floor(x, z);
            if (!finite(y) || Math.abs(y - a.y) > .32f || !environment.canOccupy(x, z, RADIUS, y)) continue;
            if (!environment.lineClear(a.x, a.y + 1f, a.z, x, y + 1f, z)) continue;
            a.goalX = x;
            a.goalZ = z;
            a.state = State.TURN;
            return;
        }
        pause(a, .50f + a.nextFloat() * .75f);
    }

    private static void pause(Actor a, float seconds) {
        a.state = State.PAUSE;
        a.timer = seconds;
        a.speed = 0f;
    }

    private void tickZombie(Actor a, float dt, float heroX, float heroY, float heroZ, boolean heroTargetable) {
        if (a.state == State.STAGGER || a.state == State.FALL || a.state == State.DOWN) {
            react(a, dt, heroX, heroY, heroZ);
            return;
        }
        a.senseIn -= dt;
        a.unseen += dt;
        if (a.senseIn <= 0f) {
            a.senseIn = .17f + a.nextFloat() * .065f;
            boolean pursuing = a.state == State.CHASE || a.state == State.ALERT;
            float limit = pursuing ? LEASH_RADIUS : DETECT_RADIUS;
            boolean visible = heroTargetable && Math.abs(a.y - heroY) < 1.35f
                    && distance2(a.homeX, a.homeZ, heroX, heroZ) < LEASH_RADIUS * LEASH_RADIUS
                    && distance2(a.x, a.z, heroX, heroZ) < limit * limit
                    && environment.lineClear(a.x, a.y + 1.27f, a.z, heroX, heroY + 1.18f, heroZ);
            if (visible) {
                a.goalX = heroX;
                a.goalZ = heroZ;
                a.unseen = 0f;
                if (!pursuing) {
                    a.state = State.ALERT;
                    a.timer = ALERT_SECONDS;
                }
            }
        }
        if ((a.state == State.CHASE || a.state == State.ALERT) && (!heroTargetable || a.unseen > 1.15f)) {
            goHome(a);
        }

        switch (a.state) {
            case ALERT:
                a.speed = 0f;
                turn(a, bearing(a.goalX - a.x, a.goalZ - a.z), 3.8f * dt);
                a.timer -= dt;
                if (a.timer <= 0f) a.state = State.CHASE;
                break;
            case CHASE:
                follow(a, dt, 1.62f, .83f, heroX, heroY, heroZ);
                break;
            case RETURN:
                follow(a, dt, .85f, .18f, heroX, heroY, heroZ);
                if (distance2(a.x, a.z, a.homeX, a.homeZ) <= .23f * .23f) {
                    a.speed = 0f;
                    a.state = State.LURK;
                }
                break;
            default:
                break;
        }
    }

    private void follow(Actor a, float dt, float cruise, float gap, float heroX, float heroY, float heroZ) {
        float dx = a.goalX - a.x, dz = a.goalZ - a.z;
        float distance = (float) Math.sqrt(dx * dx + dz * dz);
        a.detourTime = Math.max(0f, a.detourTime - dt);
        float direction = bearing(dx, dz);
        float error = turn(a, direction + (a.detourTime > 0f ? a.detour : 0f), 3.15f * dt);
        if (distance <= gap || error > 1.1f) {
            a.speed = 0f;
            return;
        }
        float speed = Math.min(cruise, .30f + (distance - gap) * 2.4f);
        if (!advance(a, dt, speed, distance - gap, heroX, heroY, heroZ) && a.detourTime == 0f) {
            float side = a.nextFloat() < .5f ? -1f : 1f;
            a.detour = side * 1.03f;
            a.detourTime = .66f;
        }
    }

    private static void goHome(Actor a) {
        a.state = State.RETURN;
        a.goalX = a.homeX;
        a.goalZ = a.homeZ;
        a.detourTime = 0f;
    }

    private boolean advance(Actor a, float dt, float targetSpeed, float limit, float heroX, float heroY, float heroZ) {
        a.speed = approach(a.speed, targetSpeed, 3.3f * dt);
        float distance = Math.min(a.speed * dt, limit);
        boolean accepted = move(a, sine(a.heading) * distance, -cosine(a.heading) * distance, heroX, heroY, heroZ);
        if (accepted) {
            a.phase += distance / (a.kind == Kind.HUMAN ? 1.19f : 1.34f);
            if (a.phase >= 1f) a.phase -= 1f;
        } else {
            a.speed = 0f;
        }
        return accepted;
    }

    private boolean move(Actor a, float dx, float dz, float heroX, float heroY, float heroZ) {
        float x = a.x + dx, z = a.z + dz;
        if (Math.abs(a.y - heroY) < 1.45f
                && distance2(x, z, heroX, heroZ) < .61f * .61f
                && distance2(x, z, heroX, heroZ) <= distance2(a.x, a.z, heroX, heroZ)) return false;
        if (!environment.canOccupy(x, z, RADIUS, a.y)) return false;
        float y = environment.floor(x, z);
        if (!finite(y) || y - a.y > .18f || y - a.y < -.34f || occupied(a, x, y, z, RADIUS)) return false;
        a.x = x;
        a.y = y;
        a.z = z;
        return true;
    }

    private boolean occupied(Actor ignored, float x, float y, float z, float radius) {
        float gap = radius + RADIUS;
        for (Actor other : actors) {
            if (other == ignored || other.id < 0 || Math.abs(other.y - y) >= 1.45f) continue;
            if (distance2(x, z, other.x, other.z) < gap * gap) return true;
        }
        return false;
    }

    /** Finds a fictional opponent overlapping the animated ring's world-space contact radius. */
    int findRingContact(float heroX, float heroY, float heroZ, float ringX, float ringY, float ringZ, float ringRadius) {
        if (!finite(heroX) || !finite(heroY) || !finite(heroZ) || !finite(ringX) || !finite(ringY) || !finite(ringZ)
                || !finite(ringRadius) || ringRadius <= 0f) return -1;
        double radiusSquared = (double) ringRadius * ringRadius;
        double best = Double.POSITIVE_INFINITY;
        int target = -1;
        for (Actor a : actors) {
            if (!canReact(a) || Math.abs(a.y - heroY) > .9f) continue;
            double dx = (double) a.x - ringX, dz = (double) a.z - ringZ;
            double distance = dx * dx + dz * dz;
            if (distance >= best) continue;
            // Distance to the nearest point of the upright body cylinder.
            double horizontal = Math.max(0d, Math.sqrt(distance) - RADIUS);
            double vertical = Math.max(0d, Math.max(a.y + .25f - ringY, ringY - (a.y + 1.65f)));
            if (horizontal * horizontal + vertical * vertical > radiusSquared) continue;
            if (!environment.lineClear(heroX, heroY + .98f, heroZ, a.x, a.y + .98f, a.z)) continue;
            best = distance;
            target = a.id;
        }
        return target;
    }

    /** Applies the contact just selected by findRingContact. Civilian, stale and recovering IDs always fail. */
    boolean applyContact(int id, float sourceX, float sourceZ) {
        if (id < 0 || !finite(sourceX) || !finite(sourceZ)) return false;
        for (Actor a : actors) {
            if (a.id != id || !canReact(a)) continue;
            double dx = (double) a.x - sourceX, dz = (double) a.z - sourceZ;
            double distance = Math.hypot(dx, dz);
            a.impactX = distance > .001 ? (float) (dx / distance) : -sine(a.heading);
            a.impactZ = distance > .001 ? (float) (dz / distance) : cosine(a.heading);
            a.speed = a.recoil = 0f;
            if (--a.contactsLeft == 0) {
                a.state = State.FALL;
                a.timer = FALL_SECONDS;
                a.fallExtent = fallExtent(a);
            } else {
                a.state = State.STAGGER;
                a.timer = STAGGER_SECONDS;
            }
            return true;
        }
        return false;
    }

    private static boolean canReact(Actor a) {
        return a.id >= 0 && a.kind == Kind.ZOMBIE && a.contactsLeft > 0 && a.state != State.STAGGER;
    }

    private float fallExtent(Actor a) {
        // The root moves during the tilt. Sweep far enough for its travel plus the largest
        // silhouette projected onto the impact direction, including intermediate angles.
        float step = (FALL_ROOT_TRAVEL + FALL_BODY_REACH) / FALL_PROBES;
        for (int i = 1; i <= FALL_PROBES; i++) {
            float reach = step * i;
            if (environment.canOccupy(a.x + a.impactX * reach, a.z + a.impactZ * reach, .48f, a.y)) continue;
            float usable = Math.max(0f, (step * (i - 1) - FALL_ROOT_TRAVEL) / FALL_BODY_REACH);
            float angle = (float) Math.asin(usable) - FALL_BODY_ANGLE;
            return Math.max(0f, angle / FALL_ANGLE);
        }
        return 1f;
    }

    private void react(Actor a, float dt, float heroX, float heroY, float heroZ) {
        a.timer = Math.max(0f, a.timer - dt);
        if (a.state == State.DOWN) {
            if (a.timer == 0f) a.id = -1;
            return;
        }
        boolean falling = a.state == State.FALL;
        float remaining = a.timer / (falling ? FALL_SECONDS : STAGGER_SECONDS);
        float progress = 1f - remaining;
        float push = IMPACT_SPEED * remaining * remaining * dt;
        if (push > 0f) move(a, a.impactX * push, a.impactZ * push, heroX, heroY, heroZ);
        if (falling) {
            float eased = progress * progress * (3f - 2f * progress);
            a.fall = a.fallExtent * eased;
            a.kneel = (1f - a.fallExtent) * eased;
            if (a.timer == 0f) {
                a.state = State.DOWN;
                a.timer = DOWN_SECONDS;
            }
        } else {
            a.recoil = sine(PI * progress);
            if (a.timer == 0f) {
                a.recoil = 0f;
                goHome(a);
                a.senseIn = 0f;
            }
        }
    }

    private static float turn(Actor actor, float target, float amount) {
        float delta = wrapAngle(target - actor.heading);
        actor.heading = wrapAngle(actor.heading + Math.max(-amount, Math.min(amount, delta)));
        return Math.max(0f, Math.abs(delta) - amount);
    }

    private static float approach(float current, float target, float amount) {
        return current + Math.max(-amount, Math.min(amount, target - current));
    }

    private static float wrapAngle(float angle) {
        float value = angle % TAU;
        if (value < -PI) return value + TAU;
        return value > PI ? value - TAU : value;
    }

    private static float bearing(float dx, float dz) { return (float) Math.atan2(dx, -dz); }
    private static float sine(float angle) { return (float) Math.sin(angle); }
    private static float cosine(float angle) { return (float) Math.cos(angle); }
    private static boolean finite(float value) { return !Float.isNaN(value) && !Float.isInfinite(value); }

    private static float distance2(float x, float z, float otherX, float otherZ) {
        float dx = x - otherX, dz = z - otherZ;
        return dx * dx + dz * dz;
    }
}
