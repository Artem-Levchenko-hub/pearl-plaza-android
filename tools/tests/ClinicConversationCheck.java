package ru.pearl.walk;

/** Exercises the optional exchange on the collision map shipped with the game. */
public final class ClinicConversationCheck {
    private static void require(boolean condition, String message) {
        if (!condition) throw new AssertionError(message);
    }

    private static NpcSystem.Actor actorAt(NpcSystem cast, float x, float z) {
        for (int slot = 0; slot < NpcSystem.CAPACITY; slot++) {
            NpcSystem.Actor actor = cast.actorAt(slot);
            if (actor != null && actor.kind == NpcSystem.Kind.STORY
                    && Math.hypot(actor.x - x, actor.z - z) < .01f) return actor;
        }
        throw new AssertionError("Missing standing NPC at " + x + ", " + z);
    }

    public static void main(String[] args) throws Exception {
        World world = new World(new android.content.Context());
        boolean[] wall = {false};
        NpcSystem cast = new NpcSystem(new NpcSystem.Environment() {
            @Override public float floor(float x, float z) { return world.floorNear(x, z, 0f); }
            @Override public boolean canOccupy(float x, float z, float radius, float y) {
                return world.walkable(x, z, y) && !world.solidAt(x, z, radius, y + .4f);
            }
            @Override public boolean lineClear(float x, float y, float z, float tx, float ty, float tz) {
                if (wall[0]) return false;
                int probes = Math.max(1, (int) Math.ceil(Math.hypot(tx - x, tz - z) / .15));
                for (int i = 1; i <= probes; i++) {
                    float t = (float) i / probes;
                    if (world.solidAt(x + (tx - x) * t, z + (tz - z) * t, .08f, y + (ty - y) * t)) return false;
                }
                return true;
            }
        });
        ClinicConversation clinic = new ClinicConversation(cast);
        Runner runner = new Runner(world);
        BirthdayScenario story = new BirthdayScenario(cast);
        BirthdayScenario.Stage bench = BirthdayScenario.Stage.CLINIC_BENCH;
        story.restoreState(bench.saveCode);
        runner.x = -89.90f;
        runner.y = 0f;
        runner.z = -246.50f;
        require(world.walkable(runner.x, runner.z, runner.y), "Expected a public clinic approach");
        story.update(.016f, runner, true);
        NpcSystem.Actor artem = actorAt(cast, NpcSystem.ARTEM_SLEEP_X, NpcSystem.ARTEM_SLEEP_Z);
        require(artem.storyAsleep, "Artem starts asleep");

        runner.y = 3f;
        clinic.update(.016f, runner, true);
        require(clinic.caption() == null, "Dialogue must not cross floors");
        runner.y = 0f;
        wall[0] = true;
        clinic.update(.016f, runner, true);
        require(clinic.caption() == null, "Dialogue must not pass through a wall");
        wall[0] = false;
        clinic.update(.016f, runner, false);
        require(clinic.caption() == null, "Dialogue must defer to ordinary story lines");
        clinic.update(.016f, runner, true);
        NpcSystem.Actor man = actorAt(cast, ClinicConversation.MAN_X, ClinicConversation.MAN_Z);
        NpcSystem.Actor nurse = actorAt(cast, ClinicConversation.NURSE_X, ClinicConversation.NURSE_Z);
        double distance = Math.hypot(man.x - nurse.x, man.z - nurse.z);
        double facing = Math.sin(man.heading) * (nurse.x - man.x) - Math.cos(man.heading) * (nurse.z - man.z);
        require(facing > distance - .001 && Math.cos(man.heading - nurse.heading) < -.999,
                "Both standing characters should face each other");
        clinic.update(.45f, runner, true);
        String request = "Мужчина: Мне нужна роженица на восьмой-девятый месяц. Любые деньги плачу вообще.";
        require(request.equals(clinic.caption()) && clinic.speaking(man.id)
                        && !clinic.speaking(nurse.id) && clinic.jaw() > 0f && man.storyCheer > 0f && nurse.storyCheer == 0f,
                "Only the requesting man should animate first");
        clinic.update(6.15f, runner, true);
        require(request.equals(clinic.caption()), "The request must stay up for the full 6.66-second take");
        clinic.update(.11f, runner, true);
        require(clinic.caption() == null && !clinic.pollCompleted(), "Expected a pause before the answer");
        String[] replies = {
                "Медсестра: Да не, не-не. Вы чё? Нельзя.",
                "Мужчина: Блядь, даже самые большие деньги готов отдать.",
                "Медсестра: Чё, прям любые?",
                "Мужчина: Прямо вообще любые деньги заплачу.",
                "Медсестра: Ладно. Я найду вам вариант."
        };
        float[] replyDurations = {2.60f, 4.18f, 1.20f, 3.54f, 2.53f};
        int seen = 0, framesInTurn = 0, quietFrames = 0;
        String previous = null;
        boolean speakingAnimated = false, finished = false;
        for (int frame = 0; frame < 500 && !finished; frame++) {
            clinic.update(.05f, runner, true);
            String caption = clinic.caption();
            if (caption != null) {
                if (!caption.equals(previous)) {
                    require(previous == null && seen < replies.length && replies[seen].equals(caption),
                            "Unexpected turn " + (seen + 1) + ": " + caption);
                    require(quietFrames >= 5, "A pause should separate each recording");
                    seen++;
                    speakingAnimated = false;
                    framesInTurn = 0;
                    quietFrames = 0;
                }
                framesInTurn++;
                NpcSystem.Actor speaker = seen % 2 == 1 ? nurse : man;
                NpcSystem.Actor listener = speaker == nurse ? man : nurse;
                require(clinic.speaking(speaker.id) && !clinic.speaking(listener.id) && listener.storyCheer == 0f,
                        "Only the current speaker should gesture");
                speakingAnimated |= clinic.jaw() > 0f && speaker.storyCheer > 0f;
            } else {
                require(!clinic.speaking(man.id) && !clinic.speaking(nurse.id) && clinic.jaw() == 0f,
                        "Both mouths should close between turns");
                quietFrames++;
                if (previous != null) {
                    require(speakingAnimated, "Speaking motion missing for " + previous);
                    require(Math.abs(framesInTurn * .05f - replyDurations[seen - 1]) < .051f,
                            "Caption does not match the recording duration for " + previous);
                }
            }
            previous = caption;
            finished = clinic.pollCompleted();
            require(!finished || caption == null && seen == replies.length,
                    "Clinic should count only after the last reply finishes");
        }
        require(finished && !clinic.pollCompleted(), "The full dialogue should complete exactly once");
        clinic.update(1f, runner, true);
        require(clinic.caption() == null, "The exchange should not replay while the player stands by");

        runner.x += 16f;
        clinic.update(.016f, runner, true);
        runner.x -= 16f;
        clinic.update(.016f, runner, true);
        require(ClinicConversation.REQUEST.equals(clinic.caption()), "Returning should allow another listen");
        int manId = man.id, nurseId = nurse.id;
        clinic.hide();
        require(clinic.caption() == null && cast.find(manId) == null && cast.find(nurseId) == null
                        && !clinic.pollCompleted() && cast.find(artem.id) == artem && artem.storyAsleep,
                "A scene change removes the pair and leaves Artem without crediting an incomplete listen");
        runner.x = bench.x;
        runner.z = bench.z;
        require(bench.action.equals(story.action(runner, true)), "The bench should remain reachable");
        System.out.println("Clinic conversation passed: standing cast, wall/floor checks, timing, completion and bench.");
    }
}
