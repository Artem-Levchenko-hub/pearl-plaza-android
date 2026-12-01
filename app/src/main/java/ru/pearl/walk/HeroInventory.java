package ru.pearl.walk;

/** One persistent item slot and the corresponding pickup in world metres. */
final class HeroInventory {
    private static final int OWNED = 1;
    private static final int EQUIPPED = 2;
    private static final float PICKUP_RADIUS = 1.45f;
    private static final float PICKUP_HEIGHT = .68f;

    final float pickupX, pickupY, pickupZ;
    // Simulation owns writes. The activity can read the packed state for saving.
    private volatile int state;

    HeroInventory(float pickupX, float pickupY, float pickupZ) {
        this.pickupX = pickupX;
        this.pickupY = pickupY;
        this.pickupZ = pickupZ;
    }

    boolean hasItem() {
        return (state & OWNED) != 0;
    }

    boolean isEquipped() {
        return (state & EQUIPPED) != 0;
    }

    boolean canPickUp(float x, float y, float z) {
        float dx = x - pickupX, dz = z - pickupZ;
        return !hasItem() && Math.abs(y - pickupY) <= PICKUP_HEIGHT &&
                dx * dx + dz * dz <= PICKUP_RADIUS * PICKUP_RADIUS;
    }

    boolean tryPickup(float x, float y, float z) {
        return canPickUp(x, y, z) && receiveBlades();
    }

    /** Shares the pickup state with the story encounter, preserving a deliberate unequip. */
    boolean receiveBlades() {
        if (hasItem()) return false;
        state = OWNED | EQUIPPED;
        return true;
    }

    /** Returns whether the equipped state changed. */
    boolean setEquipped(boolean equipped) {
        int current = state;
        if ((current & OWNED) == 0) return false;
        int next = equipped ? OWNED | EQUIPPED : OWNED;
        if (current == next) return false;
        state = next;
        return true;
    }

    int saveState() {
        return state;
    }

    void restoreState(int saved) {
        state = saved == OWNED || saved == (OWNED | EQUIPPED) ? saved : 0;
    }
}
