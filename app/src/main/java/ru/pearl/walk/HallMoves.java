package ru.pearl.walk;

/** The two contextual attacks in Grisha's hallway use the ordinary jump and guard controls. */
final class HallMoves {
    enum Move {
        LANDING(1.35f, 20, .38f), RESONANCE(2.20f, 28, .44f);

        final float radius, recovery;
        final int damage;

        Move(float radius, int damage, float recovery) {
            this.radius = radius;
            this.damage = damage;
            this.recovery = recovery;
        }
    }

    private static final float RESONANCE_CONTACT = .29f, RESONANCE_RECHARGE = 5f;
    private static final float MAX_AIR_TIME = 1.2f, WAVE_TIME = .36f;
    private Move active, wave;
    private boolean contact;
    private float age, recharge, waveAge;
    float impactX, impactY, impactZ;

    boolean active() { return active != null; }
    boolean resonanceReady() { return active == null && recharge <= 0f; }

    boolean start(Runner hero, boolean guard) {
        if (active != null || hero.fallen || hero.climb.active()) return false;
        if (hero.grounded) {
            if (!guard || !resonanceReady()) return false;
            active = Move.RESONANCE;
            recharge = RESONANCE_RECHARGE;
        } else {
            if (guard) return false;
            active = Move.LANDING;
        }
        age = 0f;
        contact = false;
        return true;
    }

    Move advance(float dt, boolean eligible, Runner hero, HeroMelee.Contact targets) {
        if (!eligible || hero.fallen) cancel();
        if (!(dt > 0f) || !Float.isFinite(dt)) return null;
        recharge = Math.max(0f, recharge - dt);
        if (wave != null && (waveAge += dt) >= WAVE_TIME) wave = null;
        if (active == null) return null;

        age += dt;
        if (contact) {
            if (age >= active.recovery) cancel();
            return null;
        }
        if ((active == Move.RESONANCE && !hero.grounded) || (active == Move.LANDING && age > MAX_AIR_TIME)) {
            cancel();
            return null;
        }
        if (active == Move.LANDING ? !hero.grounded : age < RESONANCE_CONTACT) return null;

        contact = true;
        age = 0f;
        waveAge = 0f;
        wave = active;
        impactX = hero.x;
        impactY = hero.y + .026f;
        impactZ = hero.z;
        targets.hit(hero, active.radius, active.damage);
        return active;
    }

    void cancel() { active = null; }

    void reset() {
        cancel();
        wave = null;
        recharge = 0f;
    }

    float movementScale() {
        if (active == null) return 1f;
        if (contact) return .46f + .54f * ease(age / active.recovery);
        return active == Move.LANDING ? 1f : .43f;
    }

    float waveRadius() { return wave == null ? 0f : wave.radius * (.16f + .84f * ease(waveAge / WAVE_TIME)); }
    float waveAlpha() {
        if (wave == null) return 0f;
        float remaining = 1f - waveAge / WAVE_TIME;
        return remaining * remaining;
    }
    boolean resonanceWave() { return wave == Move.RESONANCE; }

    void applyPose(float[] rig) {
        if (active == null) return;
        float weight = contact ? 1f - ease(age / active.recovery) : ease(age / .12f);
        if (active == Move.LANDING) {
            float reach = contact ? 1.27f : 1.96f;
            arms(rig, reach, contact ? .32f : 1.39f, .16f, weight);
            rig[9] -= weight * (contact ? .13f : .038f);
            rig[12] += weight * (contact ? .38f : -.13f);
            return;
        }
        arms(rig, contact ? 1.53f : .84f, contact ? .29f : 1.95f, contact ? .68f : -.16f, weight);
        rig[9] -= .085f * weight;
        rig[12] += (contact ? .21f : -.10f) * weight;
    }

    private static void arms(float[] rig, float shoulder, float elbow, float spread, float weight) {
        rig[16] += (shoulder - rig[16]) * weight;
        rig[17] += (elbow - rig[17]) * weight;
        rig[18] += (spread - rig[18]) * weight;
        rig[20] += (shoulder - rig[20]) * weight;
        rig[21] += (elbow - rig[21]) * weight;
        rig[22] += (-spread - rig[22]) * weight;
    }

    private static float ease(float value) {
        float t = Math.max(0f, Math.min(1f, value));
        return t * t * (3f - 2f * t);
    }
}
