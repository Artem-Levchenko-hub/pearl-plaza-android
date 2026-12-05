package ru.pearl.walk;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.EnumSet;

/** Exercises scene timing, authored 3D playback and the cast against the shipped district. */
public final class LiveCutsceneCheck {
    private static final float DT = 1f / 60f;
    private static final int VLAD_CAST_SLOT = 13; // CAST_SLOT in export_live_cutscenes.py
    private static final int LIZA_CAST_SLOT = 6;

    private static void require(boolean condition, String message) {
        if (!condition) throw new AssertionError(message);
    }

    private static void checkTimeline() {
        require(LiveCutscene.Shot.forClip("arrival") == LiveCutscene.Shot.OPENING, "opening uses the district renderer");
        require(LiveCutscene.Shot.forClip("vlad_dance") == LiveCutscene.Shot.VLAD_FIRST, "first Vlad encounter is live");
        require(LiveCutscene.Shot.forClip("vlad_again") == LiveCutscene.Shot.VLAD_RETURN, "return to Vlad is live");
        LiveCutscene phone = new LiveCutscene(LiveCutscene.Shot.GRISHA_CALL, 2_200);
        LiveCutscene advice = new LiveCutscene(LiveCutscene.Shot.GRISHA_HALL, 1_900);
        require(phone.inGameplay() && phone.caption().contains("от поликлиники")
                        && advice.inGameplay() && advice.caption().contains("до паники"),
                "The moving phone call and hallway advice are timed dialogue during play");
        phone.advance(2.40f);
        require(phone.speaker() == LiveCutscene.Speaker.GRISHA && phone.caption().contains("Погоди"),
                "Grisha's first recording replies directly to Denis");
        phone.advance(2.20f);
        require(phone.inGameplay() && phone.speaker() == LiveCutscene.Speaker.GRISHA
                        && phone.caption().contains("Пятнадцать минут"),
                "Grisha's second recording plays while Denis can walk");
        require(LiveCutscene.resumePosition(LiveCutscene.Shot.GRISHA_CALL, 2_200, 12) == 2_200
                        && LiveCutscene.resumePosition(LiveCutscene.Shot.GRISHA_CALL, 7_900, 12) == 4_130
                        && LiveCutscene.resumePosition(LiveCutscene.Shot.GRISHA_CALL, 7_900, 13) == 7_900,
                "an old save resumes before the replacement reply");
        require(LiveCutscene.Shot.forClip("park_mark") == LiveCutscene.Shot.MARK_MEET
                        && LiveCutscene.Shot.forClip("mark_bond") == LiveCutscene.Shot.MARK_BOND,
                "both Mark scenes use the district renderer");
        LiveCutscene.Shot found = LiveCutscene.Shot.forClip("seryoga_ashtray");
        require(found != null && found.duration >= 26f && found.duration < 37f,
                "Seryoga keeps the story and uses a shorter introduction");
        String text = "";
        int lines = 0;
        for (int ms = 0; ms < found.duration * 1000; ms += 100) {
            String line = new LiveCutscene(found, ms).caption();
            if (line != null && !text.contains(line)) { text += line + "\n"; lines++; }
        }
        require(lines >= 11 && text.contains("Да я джинна нахуй послал.") && text.contains("за удачу")
                && text.contains("навайбкодит") && text.contains("медкомисси") && text.contains("Карман только")
                && text.contains("Я тут, блять, сижу"),
                "Seryoga tells the genie joke, toasts, and explains where to go next");
        require(new LiveCutscene(found, 15_110).seryogaToast() > .9f
                        && new LiveCutscene(found, 27_000).seryogaToast() == 0f,
                "The toast follows the joke and finishes before the pocket transfer");
        require(LiveCutscene.resumePosition(found, 12_400, 1) == 0
                        && LiveCutscene.resumePosition(LiveCutscene.Shot.GRISHA_BALCONY, 6_200, 1) == 0
                        && LiveCutscene.resumePosition(LiveCutscene.Shot.EPILOGUE, 6_200, 0) == 0
                        && LiveCutscene.resumePosition(LiveCutscene.Shot.OPENING, 4_350, 2) == 0
                        && LiveCutscene.resumePosition(LiveCutscene.Shot.VLAD_RETURN, 7_500, 2) == 0
                        && LiveCutscene.resumePosition(LiveCutscene.Shot.POCKET_ROUTE, 5_900, 3) == 0
                        && LiveCutscene.resumePosition(LiveCutscene.Shot.POCKET_ROUTE, 5_900, 4) == 5_900
                        && LiveCutscene.resumePosition(LiveCutscene.Shot.ARTEM_WAKES, 10_500, 4) == 0
                        && LiveCutscene.resumePosition(LiveCutscene.Shot.ARTEM_WAKES, 10_500, 9) == 0
                        && LiveCutscene.resumePosition(LiveCutscene.Shot.ARTEM_WAKES, 10_500, 10) == 10_500
                        && LiveCutscene.resumePosition(LiveCutscene.Shot.OPENING, 4_350, 10) == 0
                        && LiveCutscene.resumePosition(LiveCutscene.Shot.GRISHA_BALCONY, 10_000, 10) == 0
                        && LiveCutscene.resumePosition(LiveCutscene.Shot.ENDING_FIRED, 4_000, 10) == 0
                        && LiveCutscene.resumePosition(LiveCutscene.Shot.GRISHA_BALCONY, 10_000, LiveCutscene.TIMELINE_REVISION) == 10_000
                        && LiveCutscene.resumePosition(LiveCutscene.Shot.VLAD_FIRST, 4_350, 2) == 4_350
                        && LiveCutscene.resumePosition(LiveCutscene.Shot.EPILOGUE, 6_200, 1) == 6_200,
                "Only changed scene timelines restart when coming from a previous release");
        LiveCutscene pocket = new LiveCutscene(LiveCutscene.Shot.POCKET_ROUTE, 7_850);
        require(pocket.caption().contains("Стой-стой-стой-стой") && pocket.shot.duration > 8.65f,
                "The repeated warning has time to play at its recorded pace");
        LiveCutscene mountedPocket = new LiveCutscene(LiveCutscene.Shot.POCKET_ROUTE, 7_850, true);
        require(!pocket.inGameplay() && mountedPocket.inGameplay() && mountedPocket.cameraWeight() == 0f
                        && mountedPocket.fade() == 0f && pocket.caption().equals(mountedPocket.caption())
                        && mountedPocket.speaker() == LiveCutscene.Speaker.SERYOGA,
                "Mounted directions should use the same dialogue over the player's riding camera");
        mountedPocket.advance(2f);
        mountedPocket.frameRendered();
        require(mountedPocket.finished(), "Mounted route audio must naturally complete like the cinematic");
        LiveCutscene pour = new LiveCutscene(LiveCutscene.Shot.CANAL_SNAKE, 4_700);
        require(pour.inGameplay() && pour.cameraWeight() == 0f && pour.fade() == 0f,
                "Bucket action must render at the normal gameplay camera without a fade");
        LiveCutscene openingPour = new LiveCutscene(LiveCutscene.Shot.CANAL_SNAKE, 0);
        openingPour.followAudio();
        openingPour.advance(1.29f);
        require(openingPour.position() == 0 && !openingPour.readyToStartAudio(),
                "Loading the pour must leave the opening recording at its first frame");
        openingPour.frameRendered();
        require(openingPour.readyToStartAudio(), "Audio can start after the first render");
        openingPour.setAudioPosition(450);
        openingPour.advance(1.29f);
        require(openingPour.position() == 450 && "Серёга: Ведро наготове?".equals(openingPour.caption()),
                "A late render uses the audio clock and keeps the opening cue");
        for (int i = 0; i < 12; i++) openingPour.advance(.25f);
        openingPour.advance(.10f);
        require(!openingPour.followsAudio() && openingPour.position() > 450,
                "A stalled audio decoder still lets the player finish pouring");
        require(LiveCutscene.Shot.CANAL_BUCKET.duration >= 10f && !new LiveCutscene(LiveCutscene.Shot.CANAL_BUCKET, 0).inGameplay(),
                "The bucket pickup film includes the walk to the gameplay handoff");
        LiveCutscene bakery = new LiveCutscene(LiveCutscene.Shot.BAKERY_LIZA, 1_500);
        require(bakery.caption().equals("Лиза: Артём снова ебало топит?"), "Liza recognises the errand");
        bakery.advance(2f);
        require(bakery.caption().equals("Денис: Да он уже в сиськи сопли напускал."), "Denis answers at the counter");
        LiveCutscene wakes = new LiveCutscene(LiveCutscene.Shot.ARTEM_WAKES, 11_500);
        require(wakes.speaker() == LiveCutscene.Speaker.ARTEM && wakes.caption().contains("излечу"),
                "Artem promises the cure at the clinic");
        LiveCutscene waiting = new LiveCutscene(LiveCutscene.Shot.GRISHA_WAIT, 2_500);
        require(waiting.speaker() == LiveCutscene.Speaker.SERYOGA && waiting.caption().contains("опаздывает"),
                "Seryoga comments on the delay while Denis is waiting for Grisha");
        LiveCutscene.Cue[] waitingCues = waiting.shot.cues;
        require(waitingCues.length == 3 && waitingCues[2].speaker == LiveCutscene.Speaker.SERYOGA
                        && waitingCues[2].caption.contains("Пятый подъезд"),
                "The pocket directions follow without a line from the neighbour");
        LiveCutscene afterCredits = new LiveCutscene(LiveCutscene.Shot.POST_CREDITS, 2_500);
        require(afterCredits.speaker() == LiveCutscene.Speaker.SERYOGA
                        && afterCredits.caption().equals("Серёга: Джинна встретите? Пошлите его нахуй!"),
                "The recorded genie warning is heard after the credits");
        afterCredits.advance(2.3f);
        require(afterCredits.caption().equals("Серёга: Ну что, до встречи во второй части!")
                        && afterCredits.shot.duration >= 7f,
                "The second recording follows at its recorded pace");
        require(new LiveCutscene(LiveCutscene.Shot.CREDITS, 2_000).caption() != null
                        && new LiveCutscene(LiveCutscene.Shot.CREDITS, 7_000).caption() == null,
                "Credits present the title without the cast list");
        LiveCutscene.Shot epilogue = LiveCutscene.Shot.EPILOGUE;
        require(new LiveCutscene(epilogue, 10_700).caption() == null
                        && new LiveCutscene(epilogue, 13_668).caption()
                        .equals("Серёга: Да мне и в кармане заебись было."),
                "The recorded drink plays before the retimed reaction");
        require(new LiveCutscene(epilogue, 14_950).speaker() == LiveCutscene.Speaker.SERYOGA
                        && new LiveCutscene(epilogue, 15_010).caption().equals("Гриша: Да ты бы к Денису в очко залез.")
                        && new LiveCutscene(epilogue, 17_340).caption() == null,
                "Grisha's recorded answer follows Seryoga before the scene ends");
        require(LiveCutscene.resumePosition(epilogue, 8_000, 8) == 8_000
                        && LiveCutscene.resumePosition(epilogue, 8_400, 8) == 9_584
                        && LiveCutscene.resumePosition(epilogue, 11_300, 8) == 13_668
                        && LiveCutscene.resumePosition(epilogue, 10_500, 9) == 10_500,
                "Old epilogue saves retain their position before, through and after the longer drink");
        require(new LiveCutscene(LiveCutscene.Shot.CANAL_LIFT, 4_200).speaker() == LiveCutscene.Speaker.SERYOGA
                        && new LiveCutscene(LiveCutscene.Shot.CANAL_LIFT, 5_300).speaker() == LiveCutscene.Speaker.DENIS,
                "The longer spoken introduction ends before Denis attempts the lift");
        require(LiveCutscene.resumePosition(LiveCutscene.Shot.POST_CREDITS, 3_100, 7) == 0
                        && LiveCutscene.resumePosition(LiveCutscene.Shot.POST_CREDITS, 3_100, 8) == 3_100
                        && LiveCutscene.resumePosition(LiveCutscene.Shot.CANAL_LIFT, 6_400, 7) == 0,
                "Older saves restart the retimed shots");
        require(LiveCutscene.resumePosition(LiveCutscene.Shot.CANAL_LIFT, 8_960, 11) == 8_960
                        && LiveCutscene.resumePosition(LiveCutscene.Shot.CANAL_LIFT, 9_300, 8) == 11_476
                        && LiveCutscene.resumePosition(LiveCutscene.Shot.CANAL_LIFT, 9_300, 11) == 11_476
                        && LiveCutscene.resumePosition(LiveCutscene.Shot.CANAL_LIFT, 9_300, 12) == 9_300,
                "The canal insert preserves old save positions on each side of the new line");
        require(LiveCutscene.resumePosition(LiveCutscene.Shot.GRISHA_WAIT, 3_100, 5) == 0
                        && LiveCutscene.resumePosition(LiveCutscene.Shot.DENIS_DOOR, 1_500, 5) == 0,
                "Updated dialogue plays from the beginning when loading an older timeline");
        for (LiveCutscene.Shot scene : new LiveCutscene.Shot[]{LiveCutscene.Shot.GRISHA_CALL, LiveCutscene.Shot.GRISHA_WAIT,
                LiveCutscene.Shot.GRISHA_HALL, LiveCutscene.Shot.GRISHA_BALCONY}) {
            for (LiveCutscene.Cue cue : scene.cues) require(cue.speaker != LiveCutscene.Speaker.MARK, "Mark waits silently");
        }
        require(BirthdayScenario.Stage.SERYOGA.x > 3f && BirthdayScenario.Stage.SERYOGA.z > 197f,
                "The marker belongs outside the south entrance on Tribut͡sa 7");
        String[] authored = {"pocket_route", "clinic_bench", "bakery_liza", "artem_wakes", "grisha_call",
                "grisha_wait", "grisha_hall", "grisha_balcony", "canal_lift", "canal_bucket", "canal_snake",
                "denis_door", "denis_party", "ending_director", "ending_fired", "epilogue", "credits", "post_credits"};
        for (String id : authored) {
            require(LiveCutscene.Shot.forClip(id) != null, "missing 3D scene " + id);
        }
        LiveCutscene tame = new LiveCutscene(LiveCutscene.Shot.MARK_BOND, 3000);
        require(tame.atMark() && !tame.atVlad() && tame.walk() == 0f && tame.markTrust() > 0f && tame.markTrust() < 1f,
                "the current Mark cutscene directs the existing dog without walking for the player");
        float[] tameView = new float[6];
        tame.composeMark(0f, 0f, 0f, 1.3f, 0f, tameView);
        require(tameView[3] > .45f && tameView[3] < .85f && Math.abs(tameView[2]) > 3.2f,
                "the tame scene frames both actors across their line of sight");
        LiveCutscene note = new LiveCutscene(LiveCutscene.Shot.MARK_BOND, 8_450);
        require("Марк: Серёга просил передать тебе записку. Держи.".equals(note.caption())
                        && note.speaker() == LiveCutscene.Speaker.MARK && note.cameraWeight() == 1f,
                "Mark speaks and hands over the note in the close-up before returning to play");
        require(new LiveCutscene(LiveCutscene.Shot.SERYOGA, 0).cameraWeight() == 1f,
                "the ashtray is visible on the opening frame");
        require("Прохожий: Ебать, пепельница разговаривает."
                        .equals(new LiveCutscene(LiveCutscene.Shot.SERYOGA, 5_850).caption()),
                "the passerby reacts when the cigarette touches the ashtray");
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

        LiveCutscene returned = new LiveCutscene(LiveCutscene.Shot.VLAD_RETURN, 2600);
        require(returned.speaker() == LiveCutscene.Speaker.DENIS && returned.caption().contains("одолжи"),
                "Denis makes the request before the guest says anything");
        returned.advance(3.3f);
        require(returned.speaker() == LiveCutscene.Speaker.VLAD
                        && "Влад: Садись с Денисом, помоги ему.".equals(returned.caption()),
                "Vlad asks only the guest to ride with Denis after the request");
        returned.advance(2.6f);
        require(returned.speaker() == LiveCutscene.Speaker.GIRL && returned.caption().contains("сяду за тобой"),
                "the guest agrees to sit behind Denis");
        returned.advance(LiveCutscene.Shot.VLAD_RETURN.duration);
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

    private static void checkAuthoredScenes() throws Exception {
        Path assets = Path.of("app/src/main/assets/story");
        EnumSet<LiveCutscene.Shot> partySequence = EnumSet.of(LiveCutscene.Shot.DENIS_DOOR,
                LiveCutscene.Shot.DENIS_PARTY, LiveCutscene.Shot.ENDING_DIRECTOR, LiveCutscene.Shot.ENDING_FIRED,
                LiveCutscene.Shot.EPILOGUE, LiveCutscene.Shot.CREDITS, LiveCutscene.Shot.POST_CREDITS);
        int frameCount = 0, shots = 0;
        for (LiveCutscene.Shot shot : LiveCutscene.Shot.values()) {
            if (!shot.authored) continue;
            BirthdayStageData data = BirthdayStageData.read(Files.newInputStream(assets.resolve(shot.id + ".bin")));
            require(Math.abs(shot.duration - data.duration()) <= 1f / data.hz + .001f,
                    "Duration mismatch in " + shot.id);
            require(shot.cues.length > 0, "Dialogue missing in " + shot.id);
            boolean partyScene = partySequence.contains(shot);
            if (partyScene) {
                for (LiveCutscene.Cue cue : shot.cues)
                    require(cue.speaker != LiveCutscene.Speaker.VLAD && !cue.caption.contains("Влад")
                                    && cue.speaker != LiveCutscene.Speaker.LIZA && !cue.caption.contains("Лиза")
                                    && !cue.caption.contains("опаздывает"),
                            "A removed party subtitle returned in " + shot.id);
            }
            for (int frame = 0; frame < data.frameCount; frame++) {
                BirthdayStageData.Frame view = data.sample((frame + .25f) / data.hz);
                require(view.npcCount + view.dogCount > 0 || view.hero.present, "No cast in " + shot.id);
                if (partyScene) {
                    for (int i = 0; i < view.npcCount; i++) {
                        int castSlot = view.npcs[i].id >>> 4;
                        require(castSlot != VLAD_CAST_SLOT && castSlot != LIZA_CAST_SLOT,
                                "A removed character appears in " + shot.id);
                    }
                }
            }
            frameCount += data.frameCount;
            shots++;
            if (shot == LiveCutscene.Shot.GRISHA_WAIT) {
                BirthdayStageData.Frame listening = data.sample(2.8f);
                require(listening.hero.present && scale(listening, 3) < .23f
                                && Math.abs(actorDepth(listening, 3)) < .31f
                                && actor(listening, 3).pose[1] - listening.hero.base[1] > .95f,
                        "Seryoga is visibly speaking from Denis's pocket at Grisha's courtyard");
            }
            if (shot == LiveCutscene.Shot.GRISHA_BALCONY) {
                require((data.sample(4.8f).flags & BirthdayStageData.CUTOUT) != 0,
                        "The sixth-floor set needs its open balcony");
                BirthdayStageData.Frame windup = data.sample(1.74f);
                require(windup.dogCount == 1 && windup.hero.present && windup.hero.hands[3] > .95f
                        && windup.hero.hands[7] > .95f, "Both hands and Mark appear before release");
                float doorwayX = -560.91f;
                int guest = BirthdayStageData.VLAD_GUEST_MODEL;
                require(actor(data.sample(6.52f), guest).pose[0] > doorwayX
                                && actor(data.sample(6.73f), guest).pose[0] < doorwayX,
                        "The guest passes through the open door");
                require(actor(data.sample(7.08f), guest).pose[0] < doorwayX - 1.5f
                                && data.sample(7.39f).npcCount == 0,
                        "The guest reaches the rear room and disappears before Grisha enters the shot");
                require(actor(data.sample(7.65f), 1).pose[0] < doorwayX
                                && actor(data.sample(7.79f), 1).pose[0] > doorwayX
                                && actor(data.sample(8.43f), 1).pose[1] > 16.1f,
                        "Grisha runs out about a second later and jumps straight from the balcony");
                LiveCutscene balconyAudio = new LiveCutscene(shot, 0);
                balconyAudio.followAudio();
                balconyAudio.frameRendered();
                balconyAudio.setAudioPosition(7_600);
                balconyAudio.advance(.05f);
                require(balconyAudio.speaker() != LiveCutscene.Speaker.GRISHA,
                        "Grisha stays silent while still behind the door");
                balconyAudio.setAudioPosition(7_790);
                balconyAudio.advance(.05f);
                require(balconyAudio.caption().equals("Гриша: Да ну нахуй!"),
                        "The first recording starts at Grisha's exit");
                balconyAudio.setAudioPosition(12_190);
                balconyAudio.advance(.05f);
                require(balconyAudio.speaker() != LiveCutscene.Speaker.GRISHA,
                        "The second recording must not start while Grisha is still landing");
                balconyAudio.setAudioPosition(12_400);
                balconyAudio.advance(.05f);
                require(balconyAudio.caption().equals("Гриша: Денис, ну ты что, совсем ебанутый, что ли?"),
                        "The second recording follows the landing with the spoken words");
                require(Math.abs(actor(data.sample(9.36f), 1).extra[4] - actor(data.sample(9.55f), 1).extra[4]) > .4f,
                        "The same ears flap through the flight");
                require(Math.abs(data.sample(13.82f).camera[3] - BirthdayScenario.Stage.GRISHA_BALCONY.x) < .02f,
                        "The last frame returns to Denis's courtyard camera");
                require(data.sample(13.82f).dogCount == 1 && Math.abs(actor(data.sample(13.82f), 1).extra[4]) < .01f,
                        "Mark is beside the landing and Grisha's ears settle");
            }
            if (shot == LiveCutscene.Shot.CANAL_LIFT) {
                require(new LiveCutscene(shot, 1_000).caption().contains("Ёрмунганд из God of War"), "Seryoga starts the encounter");
                for (float t = 4.65f; t <= 11.72f; t += .10f) {
                    BirthdayStageData.Frame shove = data.sample(t);
                    float lift = actor(shove, 3).pose[1] - shove.hero.base[1];
                    require(scale(shove, 3) < .23f && Math.abs(actorDepth(shove, 3)) < .31f && lift > .68f && lift < 1.21f,
                            "The pocket must hold Seryoga during the lift and push at " + t);
                }
                require(new LiveCutscene(shot, 7_020).caption().contains("35 тонн"),
                        "Seryoga tells Denis the weight after the push");
                BirthdayStageData.Frame prompt = data.sample(10.10f);
                require(new LiveCutscene(shot, 10_100).caption().equals("Гриша: Марк, ну-ка подойди, понюхай.")
                                && prompt.dogCount == 1 && Math.abs(prompt.dogs[0].pose[7]) < .01f
                                && Math.abs(prompt.camera[3] - actor(prompt, 1).pose[0]) < .01f,
                        "Grisha is framed while Mark waits to sniff");
                require(data.sample(11.57f).dogs[0].pose[7] < -.25f,
                        "Mark visibly dips his muzzle after the prompt");
                require(data.sample(12.696f).dogCount == 1
                        && new LiveCutscene(shot, 12_696).speaker() == LiveCutscene.Speaker.MARK,
                        "Mark speaks after sniffing the serpent");
                BirthdayStageData.Frame hint = data.sample(15.976f);
                require(Math.abs(actorDepth(hint, 3) + .17f) < .05f
                        && actor(hint, 3).pose[1] - hint.hero.base[1] > .85f
                        && new LiveCutscene(shot, 15_976).caption().contains("Стопроцентная тактика"),
                        "Seryoga gives the water hint from the pocket");
            }
            if (shot == LiveCutscene.Shot.CANAL_BUCKET || shot == LiveCutscene.Shot.CANAL_SNAKE) {
                float first = shot == LiveCutscene.Shot.CANAL_BUCKET ? 10.20f : 0f;
                for (float t = first; t < shot.duration; t += .11f) {
                    BirthdayStageData.Frame pose = data.sample(t);
                    float[] root = pose.hero.base;
                    require(pose.hero.present && Math.abs(root[0] - BirthdayScenario.CANAL_POUR_X) < .025f
                                    && Math.abs(root[2] - BirthdayScenario.CANAL_POUR_Z) < .025f
                                    && Math.abs(root[3] - BirthdayScenario.CANAL_POUR_YAW) < .025f
                                    && pose.hero.hands[3] > .95f && pose.hero.hands[7] > .95f,
                            "The carry and the gameplay pour meet at the same stance with both palms on the bail");
                    require(scale(pose, 3) < .23f && Math.abs(actorDepth(pose, 3) + .17f) < .067f
                                    && actor(pose, 3).pose[1] - root[1] > .95f,
                            "Seryoga must follow the pocket from the carry through the water action");
                }
            }
            if (shot == LiveCutscene.Shot.EPILOGUE) {
                BirthdayStageData.Frame before = data.sample(1.2f);
                int startProps = before.propCount;
                require(scale(before, 3) < .25f, "Seryoga is small before drinking");
                BirthdayStageData.Frame pour = data.sample(3.65f);
                require(pour.propCount > startProps && scale(pour, 2) == 1f, "Artem fills the vial on screen");
                require(scale(data.sample(10.65f), 3) < .25f, "Seryoga stays small through the longer drink");
                require(scale(data.sample(15.37f), 3) > .95f, "Seryoga regains full height");
            }
        }
        require(shots == 17 && LiveCutscene.Shot.values().length == 27, "The story and optional encounters stay in the game engine");
        System.out.println("All " + shots + " authored 3D scenes and " + frameCount + " keyframes read by the game.");
    }

    private static BirthdayStageData.Npc actor(BirthdayStageData.Frame view, int model) {
        for (int i = 0; i < view.npcCount; i++) if (view.npcs[i].model == model) return view.npcs[i];
        throw new AssertionError("Missing cast model " + model);
    }

    private static float scale(BirthdayStageData.Frame view, int model) { return actor(view, model).extra[3]; }

    private static float actorDepth(BirthdayStageData.Frame view, int model) {
        float[] pose = actor(view, model).pose;
        float[] hero = view.hero.base;
        return (float)(Math.cos(hero[3]) * (pose[2] - hero[2]) - Math.sin(hero[3]) * (pose[0] - hero[0]));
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
        crowd.update(DT, player, vlad, true, false);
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
            crowd.update(DT, player, vlad, true, false);
            int caller = crowd.takeCall();
            if (caller < 0) continue;
            require(caller == heard % 5 && crowd.caption() != null,
                    "each speaker and subtitle follows the same repeating turn order");
            heard++;
        }
        require(heard >= 6, "the calls must repeat even while the player never starts the scene");
        player.z -= 80f;
        crowd.update(DT, player, vlad, true, false);
        for (int i = 0; i < 5; i++) require(crowd.girl(i) == null, "a distant audience frees its actor slots");
        require(crowd.takeCall() == -1 && crowd.caption() == null, "the distant audience stays silent");
        System.out.println("Five mapped spectators, " + heard + " recurring individual calls, and range cleanup verified.");
    }

    public static void main(String[] args) throws Exception {
        checkTimeline();
        checkAuthoredScenes();
        checkCrowd(new World(new android.content.Context()));
        System.out.println("Live prologue, both Vlad encounters, resume and matched-camera skip verified.");
    }
}
