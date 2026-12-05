package ru.pearl.walk;

/** Lives with the current game and changes only on the render thread after loading. */
final class HeroVitals {
    static final int MAX_HEALTH = 100;
    private static final float CONTACT_GRACE = .62f;
    private static final float SPAWN_GRACE = 1.6f;
    private volatile int health = MAX_HEALTH;
    private float grace;

    int health() {
        return health;
    }

    boolean alive() {
        return health > 0;
    }

    void advance(float dt) {
        if (dt > 0f && !Float.isInfinite(dt)) grace = Math.max(0f, grace - dt);
    }

    boolean damage(int amount) {
        if (amount <= 0 || !alive() || grace > 0f) return false;
        health = Math.max(0, health - amount);
        grace = CONTACT_GRACE;
        return true;
    }

    void restore(int amount) {
        health = Math.max(0, Math.min(MAX_HEALTH, amount));
        grace = 0f;
    }

    void respawn() {
        grace = SPAWN_GRACE;
        health = MAX_HEALTH;
    }
}
