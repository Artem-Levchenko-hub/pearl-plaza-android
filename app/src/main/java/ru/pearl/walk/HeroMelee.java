package ru.pearl.walk;

/** Unarmed third-person strikes and the guard shared by both combat stances. */
final class HeroMelee {
    private static final Move[] COMBO = {
            new Move(false, .13f, .33f, 1.11f, 9),
            new Move(true, .15f, .36f, 1.17f, 11),
            new Move(false, .23f, .56f, 1.27f, 16)
    };

    interface Contact { boolean hit(Runner hero, float reach, int damage); }

    private static final class Move {
        final boolean left;
        final float contact, duration, reach;
        final int damage;

        Move(boolean left, float contact, float duration, float reach, int damage) {
            this.left = left;
            this.contact = contact;
            this.duration = duration;
            this.reach = reach;
            this.damage = damage;
        }
    }

    private Move active;
    private int next;
    private float age, comboWindow;
    private boolean queued, guarding;

    boolean attacking() { return active != null; }
    boolean guarding() { return guarding; }

    void guard(boolean held) {
        guarding = held;
        if (held) clearCombo();
    }

    void cancel() {
        clearCombo();
        guarding = false;
    }

    private void clearCombo() {
        active = null;
        age = comboWindow = 0f;
        queued = false;
        next = 0;
    }

    void attack() {
        if (guarding) return;
        if (active == null) startMove();
        else if (age >= .06f) queued = true;
    }

    private void startMove() {
        active = COMBO[next];
        next = (next + 1) % COMBO.length;
        age = 0f;
        queued = false;
    }

    boolean advance(float dt, boolean eligible, Runner runner, Contact contact) {
        if (!eligible) {
            clearCombo();
            return false;
        }
        if (!(dt > 0f) || !Float.isFinite(dt)) return false;
        if (active == null) {
            comboWindow -= dt;
            if (comboWindow <= 0f) next = 0;
            return false;
        }
        float previous = age;
        age += dt;
        boolean hit = previous < active.contact && age >= active.contact
                && contact.hit(runner, active.reach, active.damage);
        if (age >= active.duration) {
            if (queued) startMove();
            else {
                active = null;
                comboWindow = .32f;
            }
        }
        return hit;
    }

    float movementScale() {
        if (guarding) return .53f;
        return active == null ? 1f : .58f + .42f * ease((age - active.contact) / (active.duration - active.contact));
    }

    boolean blocks(Runner runner, float x, float z) {
        return guarding && runner.grounded && !runner.fallen && ahead(runner, x - runner.x, z - runner.z, .50f);
    }

    private static boolean ahead(Runner runner, float dx, float dz, float cone) {
        return Math.sin(runner.heading) * dx - Math.cos(runner.heading) * dz >= cone * Math.hypot(dx, dz);
    }

    void applyPose(float[] rig) {
        if (guarding) {
            arm(rig, 16, .75f, 1.77f, .28f, 1f);
            arm(rig, 20, .75f, 1.77f, -.28f, 1f);
            rig[12] += .11f;
            return;
        }
        if (active == null) return;
        boolean heavy = active == COMBO[2];
        float extension = ease(age / active.contact);
        float weight = ease(age / .065f) * (1f - ease((age - active.contact) / (active.duration - active.contact)));
        float side = active.left ? -1f : 1f;
        int lead = active.left ? 20 : 16;
        float turn = (heavy ? .83f : .34f) * side * extension * weight;
        rig[12] += (heavy ? .25f : .13f) * extension * weight;
        rig[13] += turn;
        rig[19] -= .54f * turn;
        arm(rig, lead, .40f + 1.07f * extension, 1.89f - (heavy ? 1.40f : 1.73f) * extension,
                side * (heavy ? .47f - .51f * extension : .13f), weight);
        arm(rig, active.left ? 16 : 20, .58f, 1.62f, -side * .22f, .86f * weight);
    }

    private static void arm(float[] rig, int offset, float shoulder, float elbow, float flare, float weight) {
        rig[offset] += (shoulder - rig[offset]) * weight;
        rig[offset + 1] += (elbow - rig[offset + 1]) * weight;
        rig[offset + 2] += (flare - rig[offset + 2]) * weight;
    }

    private static float ease(float value) {
        float t = Math.max(0f, Math.min(1f, value));
        return t * t * (3f - 2f * t);
    }
}
