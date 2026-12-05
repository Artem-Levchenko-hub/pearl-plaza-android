package ru.pearl.walk;

/** Drive both specials using Runner's actual jump and landing on the collision floor. */
public final class HallMovesCheck {
    private static final float DT = 1f / 120f;

    private static void require(boolean condition, String message) {
        if (!condition) throw new AssertionError(message);
    }

    public static void main(String[] args) throws Exception {
        World world = new World(new android.content.Context(), "grisha-hall.json");
        Runner runner = new Runner(world);
        HallMoves moves = new HallMoves();
        int[] contacts = {0};
        HeroMelee.Contact hit = (hero, radius, damage) -> {
            require(hero == runner && hero.grounded, "An area attack hit before reaching the floor");
            if (++contacts[0] == 1) require(radius == 1.35f && damage == 20, "Incorrect landing strike");
            else require(radius == 2.20f && damage == 28, "Incorrect resonance strike");
            return true;
        };

        require(!moves.start(runner, false), "The normal ground attack should keep its existing input");
        runner.jump();
        require(!runner.grounded && !moves.start(runner, true) && moves.start(runner, false),
                "Jump plus attack must arm a landing strike");
        for (int frame = 0; frame < 154 && contacts[0] == 0; frame++) {
            runner.step(0f, 0f, DT);
            moves.advance(DT, true, runner, hit);
        }
        require(contacts[0] == 1 && moves.waveRadius() > 0f && !moves.resonanceWave(),
                "Touching down must create one hit and one landing ring");
        require(moves.impactX == runner.x && moves.impactZ == runner.z && !moves.start(runner, false),
                "The landing recovery is tied to the place where the player hit the floor");
        advance(moves, runner, hit, 60);
        require(!moves.active() && contacts[0] == 1 && moves.waveAlpha() == 0f, "Landing attack repeated on recovery");

        require(moves.start(runner, true), "A grounded player holding guard should have a resonance attack");
        advance(moves, runner, hit, 23);
        require(contacts[0] == 1, "Resonance must show a windup before dealing damage");
        advance(moves, runner, hit, 15);
        require(contacts[0] == 2 && moves.resonanceWave(), "Resonance did not emit its own pulse");
        advance(moves, runner, hit, 63);
        require(!moves.start(runner, true) && contacts[0] == 2, "Recovering again bypassed the timed recharge");
        advance(moves, runner, hit, 540);
        require(moves.resonanceReady() && moves.start(runner, true), "Resonance never recharged");
        moves.advance(DT, false, runner, hit);
        advance(moves, runner, hit, 60);
        require(contacts[0] == 2 && !moves.active(), "An interrupted windup played after losing control");
        System.out.println("Hall landing strike, resonance windup, recovery, cancellation and recharge passed.");
    }

    private static void advance(HallMoves moves, Runner runner, HeroMelee.Contact hit, int frames) {
        for (int i = 0; i < frames; i++) moves.advance(DT, true, runner, hit);
    }
}
