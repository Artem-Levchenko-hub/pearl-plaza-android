package ru.pearl.walk;

final class NpcConversationMotionCheck {
    private static final float DT = 1f / 120f;
    private static final float PLAYER_X = 1.55f, PLAYER_Z = .25f;

    private static final class Space implements NpcSystem.Environment {
        float floor = 4.25f, ceiling = Float.POSITIVE_INFINITY, wall = Float.POSITIVE_INFINITY;
        float ledge = Float.NEGATIVE_INFINITY;
        boolean confined, blockedSight;

        public float floor(float x, float z) { return x < ledge ? floor - 2f : floor; }
        public boolean canOccupy(float x, float z, float radius, float fromY) {
            return x + radius <= wall && (!confined || Math.hypot(x, z) < .16f);
        }
        public boolean lineClear(float x, float y, float z, float tx, float ty, float tz) {
            return !blockedSight && Math.max(y, ty) <= ceiling;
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
        void step(float dt, float heroX, float heroZ) { npcs.step(dt, heroX, space.floor, heroZ, true); }
        NpcAgent.Mood tone(NpcAgent.PlayerTone tone) { return tone(tone, PLAYER_X, space.floor, PLAYER_Z); }
        NpcAgent.Mood tone(NpcAgent.PlayerTone tone, float heroX, float heroY, float heroZ) {
            return npcs.respondToPlayerTone(person, heroX, heroY, heroZ, tone);
        }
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
        require(f.person.socialListen > .95f, "selected resident shows attention");
        float wanted = (float) Math.atan2(PLAYER_X, -PLAYER_Z);
        require(Math.abs(f.person.heading - wanted) < .035f, "speaker should face the player");
        for (int i = 0; i < 390; i++) f.step(DT);
        require(Math.hypot(f.person.x, f.person.z) > .12, "normal patrol should resume without a renewal");
        require(f.person.socialListen == 0f, "attention fades after the conversation");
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

    private static void reactionsAreLocalAndAudible() {
        Fixture f = new Fixture();
        NpcSystem.Actor bystander = f.place(NpcSystem.Kind.HUMAN, 0f, -3f);
        f.space.blockedSight = true;
        require(f.tone(NpcAgent.PlayerTone.THREAT) == NpcAgent.Mood.CALM, "a wall blocks the words");
        f.space.blockedSight = false;
        require(f.tone(NpcAgent.PlayerTone.THREAT, 1f, f.space.floor + .66f, 0f) == NpcAgent.Mood.CALM,
                "the resident on another floor does not hear the words");
        require(f.tone(NpcAgent.PlayerTone.THREAT, 5.01f, f.space.floor, 0f) == NpcAgent.Mood.CALM,
                "sounds beyond five metres do not reach the resident");
        f.tone(NpcAgent.PlayerTone.THREAT);
        require(f.person.mood == NpcAgent.Mood.SCARED && bystander.mood == NpcAgent.Mood.CALM,
                "only the selected audible resident reacts");
    }

    private static void aThreatStartsAReactionBeforeMovement() {
        Fixture f = new Fixture();
        f.tone(NpcAgent.PlayerTone.THREAT);
        require(f.person.mood == NpcAgent.Mood.SCARED && f.person.startle > 0f,
                "an audible threat should startle a quick-to-flee resident");
        require(f.person.x == 0f && f.person.z == 0f, "the first response is a pose");
        float heading = f.person.heading;
        for (int i = 0; i < 20; i++) f.step(DT);
        require(f.person.x == 0f && f.person.z == 0f && Math.abs(f.person.heading - heading) > .35f
                && f.person.socialBrace > .5f, "the resident first turns and braces");
        float run = 0f;
        for (int i = 0; i < 200; i++) {
            f.hold();
            f.step(DT);
            run = Math.max(run, f.person.running);
        }
        require(f.person.x < -1.5f && run > .55f && f.person.y == f.space.floor,
                "the resident runs to the checked exit even while conversation focus is renewed");
    }

    private static void flightChangesCourseWhenCutOff() {
        Fixture f = new Fixture();
        f.tone(NpcAgent.PlayerTone.THREAT);
        for (int i = 0; i < 120; i++) f.step(DT);
        float startX = f.person.x, startZ = f.person.z;
        require(startX < -.25f && f.person.mood == NpcAgent.Mood.SCARED, "resident started running");
        float heroX = startX - 1.15f, heroZ = startZ;
        for (int i = 0; i < 200; i++) {
            f.step(DT, heroX, heroZ);
            require(Math.hypot(f.person.x - heroX, f.person.z - heroZ) >= .61f,
                    "resident avoids the player who steps ahead of the escape");
        }
        require(f.person.x > startX + .9f, "pursuit changes the escape direction");
    }

    private static void blockedSteadyAndCloseResidentsBrace() {
        Fixture steady = new Fixture();
        steady.person.dialoguePersona = NpcDialogue.Actor.BORIS.ordinal();
        require(steady.tone(NpcAgent.PlayerTone.THREAT) == NpcAgent.Mood.DEFENSIVE, "steady resident keeps their ground");

        Fixture close = new Fixture();
        require(close.tone(NpcAgent.PlayerTone.THREAT, .75f, close.space.floor, 0f) == NpcAgent.Mood.DEFENSIVE,
                "a nearby threat is a reason to brace first");
        for (int i = 0; i < 90; i++) close.step(DT, .75f, 0f);
        require(close.person.x == 0f && close.person.z == 0f && close.person.readyToTalk()
                && close.person.socialBrace > .65f, "a guarded resident stays put and can reply");
        require(!close.npcs.startConversationGesture(close.person, NpcAgent.Gesture.WAVE, 0f, 0f)
                && !close.npcs.canJumpForConversation(close.person), "defensive reply permits neither a wave nor a jump");
        require(close.tone(NpcAgent.PlayerTone.APOLOGY, .75f, close.space.floor, 0f) == NpcAgent.Mood.WARY,
                "an apology quickly de-escalates the guard");
        for (int i = 0; i < 110; i++) close.step(DT, .75f, 0f);
        require(close.person.mood == NpcAgent.Mood.CALM && close.person.socialBrace < .05f, "the guard fades after an apology");

        Fixture blocked = new Fixture();
        blocked.space.confined = true;
        require(blocked.tone(NpcAgent.PlayerTone.THREAT) == NpcAgent.Mood.DEFENSIVE, "blocked escape becomes a defensive pose");
        for (int i = 0; i < 650; i++) blocked.step(DT);
        require(blocked.person.mood == NpcAgent.Mood.CALM && Math.hypot(blocked.person.x, blocked.person.z) < .16f,
                "staying guarded is temporary even when no exit opens");
    }

    private static void aSpaceRequestMakesACheckedStep() {
        Fixture f = new Fixture();
        f.space.ledge = -.34f;
        require(f.tone(NpcAgent.PlayerTone.SPACE) == NpcAgent.Mood.WARY, "a polite request makes the resident attentive");
        for (int i = 0; i < 240; i++) {
            f.hold();
            f.step(DT);
            require(f.person.y == f.space.floor && f.person.running == 0f, "giving space stays on its support and at walking speed");
        }
        require(Math.hypot(f.person.x, f.person.z) > .30f && f.person.x >= f.space.ledge,
                "resident gives space along the safe side of a ledge");
    }

    private static void gesturesRespectGeometryAndDanger() {
        Fixture f = new Fixture();
        require(!f.npcs.startConversationGesture(f.person, NpcAgent.Gesture.WAVE, 0f, 0f), "a gesture needs a listener");
        for (int i = 0; i < 120; i++) { f.hold(); f.step(DT); }
        f.space.blockedSight = true;
        require(!f.npcs.startConversationGesture(f.person, NpcAgent.Gesture.POINT, 1.4f, 0f), "pointing through a wall is rejected");
        f.space.blockedSight = false;
        require(!f.npcs.startConversationGesture(f.person, NpcAgent.Gesture.POINT, -1.4f, 0f), "resident cannot point behind their back");
        f.space.wall = .78f;
        require(!f.npcs.startConversationGesture(f.person, NpcAgent.Gesture.POINT, 1.4f, 0f), "the extended arm needs room");
        f.space.wall = Float.POSITIVE_INFINITY;
        require(f.npcs.startConversationGesture(f.person, NpcAgent.Gesture.POINT, 1.4f, 0f), "clear local point is accepted");
        require(Math.abs(f.person.gestureYaw - Math.PI / 2) < .025, "point carries a verified world bearing");
        for (int i = 0; i < 26; i++) { f.hold(); f.step(DT); }
        require(f.person.gesture == NpcAgent.Gesture.POINT && f.person.gesturePhase > .20f && f.person.gesturePhase < 1f,
                "gesture reaches a normalized, renderer-readable phase");
        for (int i = 0; i < 105; i++) { f.hold(); f.step(DT); }
        require(f.person.gesture == NpcAgent.Gesture.NONE && f.person.gesturePhase == 0f
                && !f.npcs.startConversationGesture(f.person, NpcAgent.Gesture.NOD, 0f, 0f), "completed gesture has a short cooldown");
        for (int i = 0; i < 100; i++) { f.hold(); f.step(DT); }
        require(f.npcs.startConversationGesture(f.person, NpcAgent.Gesture.WAVE, 0f, 0f), "gestures are usable again after cooldown");
        f.person.speechEnergy = .75f;
        f.place(NpcSystem.Kind.RIVAL, 3f, 1f);
        for (int i = 0; i < 28; i++) f.step(DT);
        require(f.person.gesture == NpcAgent.Gesture.NONE && f.person.speechEnergy == 0f && f.person.socialListen == 0f,
                "an actual rival takes priority over gestures, speech and attention");
    }

    private static void jumpAvailabilityUsesExecutionChecks() {
        Fixture f = new Fixture();
        require(!f.npcs.canJumpForConversation(f.person), "jump preparation requires a conversation");
        f.hold();
        require(f.npcs.canJumpForConversation(f.person), "open floor and headroom allow a jump offer");
        f.space.ceiling = f.space.floor + 2.20f;
        require(!f.npcs.canJumpForConversation(f.person) && !f.npcs.jumpForConversation(f.person),
                "a ceiling that closes after the offer is checked again before committing");
        f.space.ceiling = Float.POSITIVE_INFINITY;
        require(f.npcs.jumpForConversation(f.person), "opening gets a new unobstructed jump");
        f.space.ceiling = f.space.floor + 2.20f;
        for (int i = 0; i < 65; i++) {
            f.hold();
            f.step(DT);
            require(f.person.y == f.space.floor, "change during the load prevents takeoff");
        }
    }

    private static void impactClearsSocialMotion() {
        Fixture f = new Fixture();
        f.hold();
        require(f.npcs.startConversationGesture(f.person, NpcAgent.Gesture.NOD, 0f, 0f), "standing resident starts to nod");
        f.person.speechEnergy = .83f;
        f.step(DT);
        f.npcs.vehicleSweep(0f, f.space.floor, 3f, 0f, 0f, f.space.floor, -3f, 0f, .92f, 1.65f, .12f);
        require(f.person.reactingToImpact() && f.person.gesture == NpcAgent.Gesture.NONE && f.person.speechEnergy == 0f
                && f.person.socialListen == 0f, "actual impact immediately clears conversational pose channels");
    }

    public static void main(String[] args) {
        focusFacesWithoutDrift();
        oneStandingLeap(DT);
        oneStandingLeap(.05f);
        rejectUnsafeRequests();
        dangerAndImpactInterrupt();
        ceilingChangesWhileAirborne();
        reactionsAreLocalAndAudible();
        aThreatStartsAReactionBeforeMovement();
        flightChangesCourseWhenCutOff();
        blockedSteadyAndCloseResidentsBrace();
        aSpaceRequestMakesACheckedStep();
        gesturesRespectGeometryAndDanger();
        jumpAvailabilityUsesExecutionChecks();
        impactClearsSocialMotion();
        System.out.println("NPC conversation motion, threat reactions, gestures, jumps and impact priority OK");
    }
}
