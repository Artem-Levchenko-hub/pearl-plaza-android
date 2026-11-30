package ru.pearl.walk;

/** Exercises opening timing and the live cast against the district the APK ships. */
public final class LiveCutsceneCheck {
    private static final float DT = 1f / 60f;

    private static void require(boolean condition, String message) {
        if (!condition) throw new AssertionError(message);
    }

    private static void checkTimeline() {
        require(LiveCutscene.Shot.forClip("arrival") == LiveCutscene.Shot.OPENING, "opening uses the district renderer");
        require(LiveCutscene.Shot.forClip("vlad_dance") == LiveCutscene.Shot.VLAD_FIRST, "first Vlad encounter is live");
        require(LiveCutscene.Shot.forClip("vlad_again") == LiveCutscene.Shot.VLAD_RETURN, "return to Vlad is live");
        require(LiveCutscene.Shot.forClip("park_mark") == LiveCutscene.Shot.MARK_MEET
                        && LiveCutscene.Shot.forClip("mark_bond") == LiveCutscene.Shot.MARK_BOND,
                "both Mark scenes use the district renderer");
        LiveCutscene.Shot found = LiveCutscene.Shot.forClip("seryoga_ashtray");
        require(found != null && found.duration >= 26f, "Seryoga needs time for a live conversation");
        String text = "";
        int lines = 0;
        for (int ms = 0; ms < found.duration * 1000; ms += 100) {
            String line = new LiveCutscene(found, ms).caption();
            if (line != null && !text.contains(line)) { text += line + "\n"; lines++; }
        }
        require(lines >= 9 && text.contains("энергетик") && text.contains("медкомисси")
                && text.contains("зелье") && text.contains("карман"), "Seryoga explains the event and what to do next");
        require(BirthdayScenario.Stage.SERYOGA.x > 3f && BirthdayScenario.Stage.SERYOGA.z > 197f,
                "The marker belongs outside the south entrance on Tribut͡sa 7");
        require(LiveCutscene.Shot.forClip("denis_party") == null, "unconverted clips still play through the film player");
        LiveCutscene tame = new LiveCutscene(LiveCutscene.Shot.MARK_BOND, 3000);
        require(tame.atMark() && !tame.atVlad() && tame.walk() == 0f && tame.markTrust() > 0f && tame.markTrust() < 1f,
                "the current Mark cutscene directs the existing dog without walking for the player");
        float[] tameView = new float[6];
        tame.composeMark(0f, 0f, 0f, 1.3f, 0f, tameView);
        require(tameView[3] > .45f && tameView[3] < .85f && Math.abs(tameView[2]) > 3.2f,
                "the tame scene frames both actors across their line of sight");
        LiveCutscene opening = new LiveCutscene(LiveCutscene.Shot.OPENING, 0);
        require(opening.cameraWeight() == 0f && opening.walk() == 0f, "opening takes over without a snap");
        for (int i = 0; i < 170; i++) opening.advance(DT);
        require(opening.cameraWeight() > .8f && opening.walk() > .25f && opening.caption() != null,
                "prologue presents its own camera, walk, and introduction");
        opening.requestSkip();
        for (int i = 0; i < 40; i++) opening.advance(DT);
        require(opening.cameraWeight() == 0f && !opening.finished(), "skip returns to the gameplay camera before finishing");
        opening.frameRendered();
        require(opening.finished(), "completion waits for the last gameplay frame");

        LiveCutscene returned = new LiveCutscene(LiveCutscene.Shot.VLAD_RETURN, 3900);
        require(returned.speaker() == LiveCutscene.Speaker.GIRL && returned.caption().contains("Помогу"),
                "a resumed encounter shows the correct part of the conversation");
        for (int i = 0; i < 500; i++) returned.advance(DT);
        require(returned.cameraWeight() == 0f && returned.walk() == 0f, "the conversation hands back the native view");
        returned.frameRendered();
        require(returned.finished(), "the encounter finishes naturally");

        float[] opposite = {0f, 2f, -6f, 0f, 1f, 0f};
        opening.blendView(opposite, .5f, 0f, 2f, 4f, 0f, 1f, 0f);
        require(Math.hypot(opposite[0] - opposite[3], opposite[2] - opposite[5]) > 4.8f,
                "opposite viewpoints must travel around the actors");

        LiveCutscene firstMeeting = new LiveCutscene(LiveCutscene.Shot.VLAD_FIRST, 0);
        require(firstMeeting.allowsCrowd(), "the opening shot can carry over the audience");
        firstMeeting.requestSkip();
        require(!firstMeeting.allowsCrowd(), "an early skip cannot start another ambient line");
        require(firstMeeting.finishedForSave() && !firstMeeting.finished(),
                "a save during the camera return records the player's skip immediately");

        float[] justBeforeHalfTurn = {.02f, 2f, -6f, 0f, 1f, 0f};
        float[] justAfterHalfTurn = {-.02f, 2f, -6f, 0f, 1f, 0f};
        firstMeeting.blendView(justBeforeHalfTurn, .5f, 0f, 2f, 4f, 0f, 1f, 0f);
        firstMeeting.blendView(justAfterHalfTurn, .5f, 0f, 2f, 4f, 0f, 1f, 0f);
        require(Math.abs(justBeforeHalfTurn[0] - justAfterHalfTurn[0]) < .10f,
                "a drifting view crossing the half-turn keeps its established orbit");
    }

    private static void checkCrowd(World world) throws Exception {
        RideSystem rides = new RideSystem(world);
        WaterSystem water = new WaterSystem(world, world.waterData, rides::overlapsVehicles);
        NpcSystem cast = new NpcSystem(new NpcSystem.Environment() {
            @Override public float floor(float x, float z) { return world.floorNear(x, z, 0); }
            @Override public boolean canOccupy(float x, float z, float radius, float y) {
                return world.walkable(x, z, y) && !world.solidAt(x, z, radius, y + .4f)
                        && !rides.overlapsParked(x, z, radius) && !water.blocksFenceClimb(x, z, radius);
            }
            @Override public boolean lineClear(float x, float y, float z, float tx, float ty, float tz) {
                return true;
            }
        });
        BirthdayScenario.Stage place = BirthdayScenario.Stage.VLAD;
        Runner player = new Runner(world);
        player.x = place.x;
        player.z = place.z - 1.5f;
        player.y = world.floorNear(player.x, player.z, 0f);
        NpcSystem.Actor vlad = cast.find(cast.spawn(NpcSystem.Kind.STORY, place.x, place.z, 0, 0));
        require(vlad != null, "Vlad's actual position must be reachable");
        VladCrowd crowd = new VladCrowd(cast);
        crowd.update(DT, player, vlad, true);
        for (int i = 0; i < 5; i++) {
            NpcSystem.Actor girl = crowd.girl(i);
            require(girl != null && girl.kind == NpcSystem.Kind.STORY,
                    "five spectators exist before interacting with Vlad");
            require(world.walkable(girl.x, girl.z, girl.y) && Math.abs(girl.y - vlad.y) < .25f,
                    "each spectator stands on the same mapped pavement");
            for (int j = 0; j < i; j++) {
                NpcSystem.Actor neighbor = crowd.girl(j);
                require(Math.hypot(girl.x - neighbor.x, girl.z - neighbor.z) >= .65,
                        "the five spectators have separate standing spots");
            }
        }
        int heard = 0;
        for (int i = 0; i < 1500; i++) {
            crowd.update(DT, player, vlad, true);
            int caller = crowd.takeCall();
            if (caller < 0) continue;
            require(caller == heard % 5 && crowd.caption() != null,
                    "each speaker and subtitle follows the same repeating turn order");
            heard++;
        }
        require(heard >= 6, "the calls must repeat even while the player never starts the scene");
        player.z -= 80f;
        crowd.update(DT, player, vlad, true);
        for (int i = 0; i < 5; i++) require(crowd.girl(i) == null, "a distant audience frees its actor slots");
        require(crowd.takeCall() == -1 && crowd.caption() == null, "the distant audience stays silent");
        System.out.println("Five mapped spectators, " + heard + " recurring individual calls, and range cleanup verified.");
    }

    public static void main(String[] args) throws Exception {
        checkTimeline();
        checkCrowd(new World(new android.content.Context()));
        System.out.println("Live prologue, both Vlad encounters, resume and matched-camera skip verified.");
    }
}
