package ru.pearl.walk;

import java.util.Arrays;

/** Keeps only the nearby territory's guards active in the simulation. */
final class CourierTerritories {
    private static final float[] GUARD_X = { -3.1f, 2.8f, 4.4f };
    private static final float[] GUARD_Z = { -2.7f, -4.3f, 3.3f };
    private static final float[] SEARCH = { 0f, 1.6f, 3.2f, 5.5f, 8.1f };

    final TerritorySystem progress = new TerritorySystem();
    private final World world;
    private final NpcSystem npcs;
    private final RideSystem rides;
    private final NpcSystem.Environment ground;
    private final CourierCyclist rider;
    private final int[] guards = new int[TerritorySystem.GUARDS];
    private int active = -1;
    private boolean mounted;
    private float spawnDelay;

    CourierTerritories(World world, NpcSystem npcs, RideSystem rides, NpcSystem.Environment ground) {
        this.world = world;
        this.npcs = npcs;
        this.rides = rides;
        this.ground = ground;
        rider = new CourierCyclist(world, rides, npcs, ground);
    }

    void update(float dt, Runner hero, boolean enabled, boolean targetable, NpcSystem.HeroDamage damage) {
        // Collect defeats before clearing a territory that the player just left.
        if (active >= 0) for (int i = 0; i < guards.length; i++) {
            NpcSystem.Actor guard = npcs.find(guards[i]);
            if (guard != null && guard.defeated()) progress.defeat(active, i);
        }
        int next = enabled ? TerritorySystem.nearest(hero.x, hero.z, TerritorySystem.ACTIVE_RANGE) : -1;
        if (next != active) {
            rider.release();
            npcs.clearRivals();
            Arrays.fill(guards, -1);
            active = next;
            spawnDelay = 0f;
            mounted = false;
        }
        if (active < 0) return;
        spawnDelay -= dt;
        if (spawnDelay <= 0f && progress.stage(active) == TerritorySystem.Stage.GUARDED) {
            spawnDelay = .45f;
            TerritorySystem.Site site = TerritorySystem.site(active);
            for (int i = 0; i < guards.length; i++) {
                if (guards[i] < 0 && !progress.isDefeated(active, i)) guards[i] = spawn(i, site, hero);
            }
            NpcSystem.Actor first = npcs.find(guards[0]);
            if (!mounted && first != null) {
                // The guard boards on arrival. Returning to the same point keeps a moved bike where it was left.
                rider.mount(first, site.x, site.z);
                mounted = true;
            }
        }
        rider.step(dt, hero, targetable, damage);
    }

    private int spawn(int guard, TerritorySystem.Site site, Runner hero) {
        for (float radius : SEARCH) {
            int headings = radius == 0f ? 1 : 8;
            for (int i = 0; i < headings; i++) {
                double angle = i * (Math.PI / 4) + guard;
                float x = site.x + GUARD_X[guard] + radius * (float) Math.cos(angle);
                float z = site.z + GUARD_Z[guard] + radius * (float) Math.sin(angle);
                if (Math.hypot(hero.x - x, hero.z - z) < 1.7f || world.interiorAt(x, z) ||
                        rides.overlapsParked(x, z, NpcSystem.RADIUS)) continue;
                float towardSign = (float) Math.atan2(site.x - x, z - site.z);
                int id = npcs.spawn(NpcSystem.Kind.RIVAL, x, z, towardSign, active * guards.length + guard);
                if (id >= 0) return id;
            }
        }
        return -1;
    }

    RideSystem.Vehicle bicycleFor(NpcSystem.Actor actor) { return rider.bicycleFor(actor); }

    String status(boolean equipped) {
        if (active < 0) return null;
        TerritorySystem.Stage stage = progress.stage(active);
        switch (stage) {
            case GUARDED:
                return equipped ? TerritorySystem.site(active).guardCounts[progress.remaining(active)]
                        : "Экипируйте клинки из галереи Плазы";
            case PAINT_HIDDEN: return "Найдите баллончик рядом с точкой";
            case PAINT_READY: return "У вывески удерживайте «Красить»";
            case CAPTURED: return "Яндекс Лавка  ·  Точка захвачена";
            default: return null;
        }
    }

    int paintingAt(Runner hero) {
        if (active < 0 || progress.stage(active) != TerritorySystem.Stage.PAINT_READY) return -1;
        TerritorySystem.Site site = TerritorySystem.site(active);
        return near(hero, site.x, site.z) ? active : -1;
    }

    boolean canPickUp(Runner hero) {
        if (active < 0 || progress.stage(active) != TerritorySystem.Stage.PAINT_HIDDEN) return false;
        TerritorySystem.Site site = TerritorySystem.site(active);
        return near(hero, site.paintX, site.paintZ);
    }

    boolean pickUp(Runner hero) { return canPickUp(hero) && progress.pickUpPaint(active); }

    private boolean near(Runner hero, float x, float z) {
        if (!hero.grounded || hero.fallen || Math.hypot(hero.x - x, hero.z - z) >= TerritorySystem.INTERACT_RANGE) return false;
        float y = world.floorNear(x, z, 0f);
        return Math.abs(y - hero.y) <= .32f && ground.lineClear(hero.x, hero.y + 1.12f, hero.z, x, y + .80f, z);
    }
}
