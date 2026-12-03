package ru.pearl.walk;

final class NpcConversationMotionCheck {
    private static final float DT = 1f / 120f;
    private static final float PLAYER_X = 1.55f, PLAYER_Z = .25f;

    private static final class Space implements NpcSystem.Environment {
        float floor = 4.25f, ceiling = Float.POSITIVE_INFINITY, wall = Float.POSITIVE_INFINITY;

        public float floor(float x, float z) { return floor; }
        public boolean canOccupy(float x, float z, float radius, float fromY) { return x + radius <= wall; }
        public boolean lineClear(float x, float y, float z, float tx, float ty, float tz) {
            return Math.max(y, ty) <= ceiling;
        }
        public boolean bodyClear(float x, float y, float z, float radius) {
            return x + radius <= wall && y + radius <= ceiling;
        }
    }

    private static final class Fixture {
        final Space space = new Space();
        final NpcSystem npcs = new NpcSystem(space);
        final NpcSystem.Actor person = place(NpcSystem.Kind.HUMAN, 0f, 0f);

        NpcSystem.Actor place(NpcSystem.Kind kind, float x, float z) {
            NpcSystem.Actor actor = npcs.find(npcs.spawn(kind, x, z, -1.25f, 2));
            require(actor != null, "fixture could not place " + kind);
            return actor;
        }

        void hold() { npcs.focusConversation(person, PLAYER_X, PLAYER_Z); }
        void step(float dt) { npcs.step(dt, PLAYER_X, space.floor, PLAYER_Z, true); }
    }

    private static void require(boolean ok, String message) {
        if (!ok) throw new AssertionError(message);
    }

    private static void focusFacesWithoutDrift() {
        Fixture f = new Fixture();
        for (int i = 0; i < 156; i++) {
            f.hold();
            f.step(DT);
        }
        require(f.person.x == 0f && f.person.z == 0f && f.person.speed == 0f, "speaker should be stationary");
        float wanted = (float) Math.atan2(PLAYER_X, -PLAYER_Z);
        require(Math.abs(f.person.heading - wanted) < .035f, "speaker should face the player");
        for (int i = 0; i < 390; i++) f.step(DT);
        require(Math.hypot(f.person.x, f.person.z) > .12, "normal patrol should resume without a renewal");
    }

    private static void oneStandingLeap(float dt) {
        Fixture f = new Fixture();
        require(!f.npcs.jumpForConversation(f.person), "no jump without a selected speaker");
        f.hold();
        require(f.npcs.jumpForConversation(f.person), "grounded participant can jump");
        require(!f.npcs.jumpForConversation(f.person), "repeated request cannot stack an active jump");
        float maximum = 0f, firstLift = -1f, landed = -1f;
        for (int i = 1; i <= (int) (1.35f / dt); i++) {
            f.hold();
            f.step(dt);
            float lift = f.person.y - f.space.floor;
            require(lift >= -.0001f && f.person.x == 0f && f.person.z == 0f, "standing jump stays over planted point");
            maximum = Math.max(maximum, lift);
            if (lift > .001f && firstLift < 0f) firstLift = i * dt;
            if (lift == 0f && firstLift >= 0f && landed < 0f) landed = i * dt;
        }
        require(maximum >= .45f && maximum <= .55f, "actual root ascent " + maximum);
        require(firstLift >= .07f && firstLift <= .27f, "visible wind-up before flight " + firstLift);
        require(landed - firstLift >= .48f && landed - firstLift <= .75f, "air time " + (landed - firstLift));
        require(f.person.y == f.space.floor && f.npcs.jumpForConversation(f.person), "landing recovers and allows another jump");
        System.out.printf(java.util.Locale.ROOT, "dt %.4fs, height %.4fm, flight %.4fs%n", dt, maximum, landed - firstLift);
    }

    private static void rejectUnsafeRequests() {
        Fixture f = new Fixture();
        f.hold();
        f.space.ceiling = f.space.floor + 2.20f;
        require(!f.npcs.jumpForConversation(f.person), "a low ceiling forbids takeoff");
        f.space.ceiling = Float.POSITIVE_INFINITY;
        f.space.wall = .36f;
        require(!f.npcs.jumpForConversation(f.person), "nearby protrusion is checked with the upper body radius");
        f.space.wall = Float.POSITIVE_INFINITY;
        f.person.y += .20f;
        require(!f.npcs.jumpForConversation(f.person), "unsupported Actor.y cannot jump twice");
        f.person.y = f.space.floor;
        NpcSystem.Actor story = f.place(NpcSystem.Kind.STORY, 2f, 0f);
        f.npcs.focusConversation(story, PLAYER_X, PLAYER_Z);
        require(!f.npcs.jumpForConversation(story), "story actors keep their own poses");
        Fixture danger = new Fixture();
        danger.hold();
        danger.place(NpcSystem.Kind.RIVAL, 3f, 1f);
        require(!danger.npcs.jumpForConversation(danger.person) && !danger.person.readyToTalk(),
                "fresh danger cancels the instruction before the next sense tick");
    }

    private static void dangerAndImpactInterrupt() {
        Fixture caution = new Fixture();
        caution.hold();
        require(caution.npcs.jumpForConversation(caution.person), "initial request accepted");
        caution.place(NpcSystem.Kind.RIVAL, 3f, 1f);
        for (int i = 0; i < 33; i++) {
            caution.hold();
            caution.step(DT);
            require(caution.person.y == caution.space.floor, "danger aborts an unlaunched jump");
        }
        require(!caution.person.readyToTalk(), "danger interrupts focused conversation");

        Fixture moving = new Fixture();
        moving.hold();
        require(moving.npcs.jumpForConversation(moving.person), "safe jump");
        for (int i = 0; i < 43; i++) moving.step(DT);
        require(moving.person.y > moving.space.floor + .20f, "actor should already be airborne");
        moving.npcs.vehicleSweep(0f, moving.space.floor, 3f, 0f,
                                 0f, moving.space.floor, -3f, 0f, .92f, 1.65f, .12f);
        require(moving.person.reactingToImpact() && !moving.npcs.jumpForConversation(moving.person),
                "real vehicle reaction takes priority over the voluntary jump");
        for (int i = 0; i < 300; i++) moving.step(DT);
        require(Math.abs(moving.person.y - moving.space.floor) < .02f, "impact uses the ground instead of the old airborne height");
    }

    private static void ceilingChangesWhileAirborne() {
        Fixture f = new Fixture();
        f.hold();
        require(f.npcs.jumpForConversation(f.person), "clear at the time of the request");
        for (int i = 0; i < 30; i++) f.step(DT);
        float liftAtChange = f.person.y - f.space.floor;
        require(liftAtChange > .07f && liftAtChange < .4f, "ceiling closes during the ascent");
        f.space.ceiling = f.person.y + 1.95f;
        for (int i = 0; i < 100; i++) {
            f.step(DT);
            require(f.person.y <= f.space.floor + liftAtChange + .08f, "actual ascent is clipped by the new ceiling");
        }
        require(f.person.y == f.space.floor, "no suspended actor after shortened flight");
    }

    public static void main(String[] args) {
        focusFacesWithoutDrift();
        oneStandingLeap(DT);
        oneStandingLeap(.05f);
        rejectUnsafeRequests();
        dangerAndImpactInterrupt();
        ceilingChangesWhileAirborne();
        System.out.println("NPC conversation motion, re-armed landing, ceiling, danger and vehicle interruption OK");
    }
}
