package ru.pearl.walk;

/** A mounted courier follows a circuit or uses a nearby district bicycle. */
final class CourierCyclist {
    private static final float DETECT_RANGE = 8.5f;
    private static final float PATROL_DETECT_RANGE = 12f;
    private static final float DISMOUNT_RANGE = 7.2f;
    private static final float LUNGE_SECONDS = .38f;
    private static final float FRONT_REACH = .85f;

    private final World world;
    private final RideSystem rides;
    private final NpcSystem npcs;
    private final NpcSystem.Environment ground;
    private final GrishaMotorcycles.RoadPose patrolPose = new GrishaMotorcycles.RoadPose();
    private RideSystem.Vehicle bicycle;
    private GrishaMotorcycles.Circuit patrol;
    private double patrolTime;
    private int riderId = -1;
    private float originX, originZ, patrolAngle, warning, blockedFor, impactCooldown;

    CourierCyclist(World world, RideSystem rides, NpcSystem npcs, NpcSystem.Environment ground) {
        this.world = world;
        this.rides = rides;
        this.npcs = npcs;
        this.ground = ground;
    }

    boolean mount(NpcSystem.Actor actor, float x, float z) {
        if (bicycle != null || !actor.canRide()) return false;
        bicycle = rides.reserveCourierBike(x, z, 9f);
        if (bicycle == null) return false;
        beginRide(actor);
        return true;
    }

    boolean mountPatrol(NpcSystem.Actor actor, RideSystem.Vehicle vehicle, GrishaMotorcycles.Circuit route) {
        if (bicycle != null || !actor.canRide() || vehicle.courier) return false;
        double phase = route.phaseAt(vehicle.x, vehicle.z, vehicle.heading);
        if (!Double.isFinite(phase)) return false;
        bicycle = vehicle;
        bicycle.courier = true;
        patrol = route;
        patrolTime = phase;
        beginRide(actor);
        return true;
    }

    private void beginRide(NpcSystem.Actor actor) {
        riderId = actor.id;
        actor.onBicycle = true;
        npcs.attachMotorcycleRider(actor, bicycle);
        originX = bicycle.x;
        originZ = bicycle.z;
        patrolAngle = bicycle.heading;
        warning = blockedFor = impactCooldown = 0f;
        follow(actor);
    }

    RideSystem.Vehicle bicycleFor(NpcSystem.Actor actor) {
        return actor.id == riderId && actor.onBicycle ? bicycle : null;
    }

    void release() {
        if (bicycle == null) return;
        NpcSystem.Actor actor = npcs.find(riderId);
        if (actor != null) {
            actor.onBicycle = false;
            if (actor.mountedMotorcycle == bicycle) NpcSystem.detachMotorcycleRider(actor);
        }
        rides.releaseCourierBike(bicycle);
        bicycle = null;
        patrol = null;
        riderId = -1;
    }

    void step(float dt, Runner hero, boolean targetable, NpcSystem.HeroDamage damage) {
        if (bicycle == null) return;
        NpcSystem.Actor actor = npcs.find(riderId);
        if (actor == null || !bicycle.courier) {
            release();
            return;
        }
        if (!actor.canRide()) {
            dismount(actor, hero, false, true);
            return;
        }

        impactCooldown = Math.max(0f, impactCooldown - dt);
        float distance = (float) Math.hypot(hero.x - bicycle.x, hero.z - bicycle.z);
        float range = patrol == null ? DETECT_RANGE : PATROL_DETECT_RANGE;
        boolean seesHero = targetable && actor.insideCourierTerritory(hero.x, hero.z)
                && distance < range && Math.abs(hero.y - bicycle.y) < .44f &&
                ground.lineClear(bicycle.x, bicycle.y + .92f, bicycle.z, hero.x, hero.y + .84f, hero.z);
        warning = seesHero ? Math.min(LUNGE_SECONDS, warning + dt) : 0f;
        boolean charging = seesHero && warning >= LUNGE_SECONDS;
        actor.aggression = seesHero ? Math.min(1f, warning / LUNGE_SECONDS) : 0f;
        if (patrol != null) {
            stepPatrol(dt, hero, actor, charging, damage);
            return;
        }

        float targetX = hero.x, targetZ = hero.z;
        if (!seesHero) {
            patrolAngle += dt * .42f;
            targetX = originX + (float) Math.sin(patrolAngle) * 4.2f;
            targetZ = originZ - (float) Math.cos(patrolAngle) * 4.2f;
        }
        float desired = (float) Math.atan2(targetX - bicycle.x, bicycle.z - targetZ);
        float difference = desired - bicycle.heading;
        float turn = (float) Math.atan2(Math.sin(difference), Math.cos(difference));
        float heading = bicycle.heading + Math.max(-1.9f * dt, Math.min(1.9f * dt, turn));
        float sin = (float) Math.sin(heading), cos = (float) Math.cos(heading);
        float speed = charging ? 4.7f : seesHero ? 1.5f : 2.1f;
        if (Math.abs(turn) > .72f) speed *= .37f;
        float motion = speed * dt;
        if (seesHero) motion = Math.min(motion, Math.max(0f, distance - 1.20f));

        boolean moved = rides.moveCourierBike(bicycle, bicycle.x + sin * motion, bicycle.z - cos * motion, heading, dt, hero);
        blockedFor = moved ? 0f : blockedFor + dt;
        follow(actor);
        if (!seesHero) {
            if (blockedFor > .60f) patrolAngle += dt * 1.5f;
            return;
        }
        if (charging && bicycle.speed > .45f && impactCooldown == 0f && Math.abs(turn) < .40f && reachesHero(hero)) {
            damage.hit(14, bicycle.x, bicycle.z);
            impactCooldown = .95f;
            dismount(actor, hero, true, false);
        } else if (charging && (distance < 1.35f || blockedFor > .37f && distance < 4.4f)) {
            dismount(actor, hero, true, false);
        }
    }

    private void stepPatrol(float dt, Runner hero, NpcSystem.Actor actor, boolean charging, NpcSystem.HeroDamage damage) {
        double next = patrolTime + dt;
        patrol.place(next, patrolPose);
        float previousSpeed = bicycle.speed;
        boolean moved = rides.moveCourierBike(bicycle, patrolPose.x, patrolPose.z, patrolPose.heading, dt, hero);
        if (moved) patrolTime = next >= patrol.duration ? next - patrol.duration : next;
        blockedFor = moved ? 0f : blockedFor + dt;
        bicycle.lean = moved ? patrolPose.lean : bicycle.lean * Math.max(0f, 1f - dt * 5f);
        follow(actor);
        if (!charging) return;
        if (Math.max(previousSpeed, bicycle.speed) > .45f && reachesHero(hero)) {
            damage.hit(14, bicycle.x, bicycle.z);
            dismount(actor, hero, true, true);
            return;
        }

        // A patrol that catches sight of Denis beside the road can park and pursue on foot.
        float dx = hero.x - bicycle.x, dz = hero.z - bicycle.z;
        float s = (float) Math.sin(bicycle.heading), c = (float) Math.cos(bicycle.heading);
        boolean inLaneAhead = s * dx - c * dz > 0f && Math.abs(c * dx + s * dz) < bicycle.model.width * .5f + .73f;
        if (dx * dx + dz * dz <= DISMOUNT_RANGE * DISMOUNT_RANGE && (!inLaneAhead || blockedFor > .28f))
            dismount(actor, hero, true, false);
    }

    private boolean reachesHero(Runner hero) {
        float reach = patrol == null ? FRONT_REACH : bicycle.model.length * .5f;
        float x = bicycle.x + (float) Math.sin(bicycle.heading) * reach;
        float z = bicycle.z - (float) Math.cos(bicycle.heading) * reach;
        return Math.hypot(hero.x - x, hero.z - z) < .62f &&
                ground.lineClear(x, bicycle.y + .55f, z, hero.x, hero.y + .63f, hero.z);
    }

    private void follow(NpcSystem.Actor actor) {
        actor.x = bicycle.x;
        actor.y = bicycle.y;
        actor.z = bicycle.z;
        actor.heading = bicycle.heading;
    }

    private void dismount(NpcSystem.Actor actor, Runner hero, boolean pursue, boolean forced) {
        float sin = (float) Math.sin(bicycle.heading), cos = (float) Math.cos(bicycle.heading);
        float toHeroX = hero.x - bicycle.x, toHeroZ = hero.z - bicycle.z;
        float toward = toHeroX * cos + toHeroZ * sin < 0f ? -1f : 1f;
        float side = pursue && toHeroX * toHeroX + toHeroZ * toHeroZ > 2.35f * 2.35f ? toward : -toward;
        float alongHero = (hero.x - bicycle.x) * -sin + (hero.z - bicycle.z) * cos < 0f ? -.72f : .72f;
        for (int i = 0; i < 6; i++) {
            float clearance = bicycle.model.width * .5f + .46f;
            float offset = side * (i % 2 == 0 ? clearance : -clearance);
            float along = i < 2 ? (pursue ? alongHero : 0f) : i < 4 ? (pursue ? 0f : alongHero) : -alongHero;
            float x = bicycle.x + cos * offset - sin * along;
            float z = bicycle.z + sin * offset + cos * along;
            float y = world.floorNear(x, z, bicycle.y);
            if (!actor.insideCourierTerritory(x, z) || Math.hypot(x - hero.x, z - hero.z) < Runner.RADIUS + NpcSystem.RADIUS
                    || Math.abs(y - bicycle.y) > .17f || !world.walkable(x, z, y) ||
                    world.solidAt(x, z, NpcSystem.RADIUS, y + .35f) ||
                    rides.overlapsParked(x, z, NpcSystem.RADIUS)) continue;
            if (!ground.lineClear(bicycle.x, bicycle.y + .65f, bicycle.z, x, y + .65f, z)) continue;
            float heading = pursue ? (float) Math.atan2(hero.x - x, z - hero.z) : bicycle.heading;
            npcs.leaveBicycle(actor, x, y, z, heading, pursue, hero.x, hero.z);
            release();
            return;
        }
        if (forced) release();
    }
}
