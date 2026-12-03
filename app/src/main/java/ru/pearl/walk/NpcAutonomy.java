package ru.pearl.walk;

import java.util.ArrayList;
import java.util.EnumSet;
import java.util.List;
import java.util.function.Supplier;

/** Batches decisions for residents who can currently act near Denis. */
final class NpcAutonomy {
    @FunctionalInterface
    interface Greeting { void speak(NpcSystem.Actor actor, String line); }

    private static final int BATCH_SIZE = 4;
    private static final int BATCHES_PER_WINDOW = 7;
    private static final float WINDOW_SECONDS = 300f;
    private static final float INTERVAL_SECONDS = 24f;
    private static final float MAX_DISTANCE = 19f;

    private static final class Request {
        final NpcDialogue.Ticket ticket = new NpcDialogue.Ticket();
        final BirthdayScenario.Stage stage;
        float left = NpcDialogue.REPLY_TIMEOUT_SECONDS;
        volatile List<NpcAgency.Decision> result;

        Request(BirthdayScenario.Stage stage) { this.stage = stage; }
    }

    private final NpcSystem npcs;
    private final NpcDialogue dialogue;
    private final float[] residentCooldown = new float[NpcSystem.MAX_HUMANS];
    private final NpcAgency.Action[] previousDailyChoices = new NpcAgency.Action[NpcSystem.MAX_HUMANS];
    private int cursor, attempts;
    private float interval = 2f, window, greetingIn;
    private Request pending;

    NpcAutonomy(NpcSystem npcs, NpcDialogue dialogue) {
        this.npcs = npcs;
        this.dialogue = dialogue;
    }

    void cancelPending() {
        if (pending != null) pending.ticket.cancel();
        pending = null;
    }

    void update(float dt, float heroX, float heroY, float heroZ, boolean available, int minute,
                BirthdayScenario.Stage stage, Supplier<NpcAgent.Story> story, Greeting greeting) {
        if (!(dt > 0f) || !Float.isFinite(dt)) return;
        interval -= dt;
        greetingIn -= dt;
        window += dt;
        if (window >= WINDOW_SECONDS) {
            window = 0f;
            attempts = 0;
        }
        for (int i = 0; i < residentCooldown.length; i++) residentCooldown[i] -= dt;
        if (!available) {
            cancelPending();
            return;
        }
        if (pending != null) {
            Request request = pending;
            List<NpcAgency.Decision> results = request.result;
            if (request.stage != stage || (request.left -= dt) <= 0f) cancelPending();
            else if (results != null) {
                pending = null;
                apply(results, heroX, heroY, heroZ, greeting);
            }
            return;
        }
        if (interval > 0f || attempts >= BATCHES_PER_WINDOW) return;

        List<NpcAgency.Resident> residents = new ArrayList<>(BATCH_SIZE);
        for (int checked = 0; checked < NpcSystem.CAPACITY && residents.size() < BATCH_SIZE; checked++) {
            NpcSystem.Actor actor = npcs.actorAt(cursor);
            cursor = (cursor + 1) % NpcSystem.CAPACITY;
            if (actor == null || !actor.livingHuman() || residentCooldown[actor.dialoguePersona] > 0f) continue;
            float distance = (float) Math.hypot(actor.x - heroX, actor.z - heroZ);
            if (distance > MAX_DISTANCE || !npcs.canActAroundPlayer(actor, heroX, heroY, heroZ)) continue;
            EnumSet<NpcAgency.Action> choices = EnumSet.of(NpcAgency.Action.ROUTE, NpcAgency.Action.HURRY,
                    NpcAgency.Action.WAIT, NpcAgency.Action.LOOK_AROUND);
            if (distance > 2.4f && npcs.canApproachForAgency(actor, heroX, heroZ)) choices.add(NpcAgency.Action.APPROACH);
            if (distance <= 3.1f && greetingIn <= 0f) choices.add(NpcAgency.Action.GREET);
            if (distance <= NpcSystem.DAILY_RANGE) choices.addAll(npcs.dailyOptions(actor));
            choices.addAll(npcs.mobilityOptions(actor));
            residents.add(new NpcAgency.Resident(actor.id, NpcDialogue.Actor.forIndex(actor.dialoguePersona),
                    npcs.currentActivity(actor), actor.mood, distance, choices, previousDailyChoices[actor.dialoguePersona]));
            residentCooldown[actor.dialoguePersona] = 30f;
        }
        if (residents.isEmpty()) {
            interval = 2f;
            return;
        }

        Request request = new Request(stage);
        if (dialogue.requestActivities(residents, minute, story.get(), request.ticket, result -> request.result = result)) {
            pending = request;
            attempts++;
            interval = INTERVAL_SECONDS;
        } else interval = 5f;
    }

    private void apply(List<NpcAgency.Decision> decisions, float x, float y, float z, Greeting greeting) {
        for (NpcAgency.Decision decision : decisions) {
            NpcSystem.Actor actor = npcs.find(decision.id);
            if (actor == null) continue;
            double distance = Math.hypot(actor.x - x, actor.z - z);
            if (distance > MAX_DISTANCE || !npcs.canActAroundPlayer(actor, x, y, z)) continue;
            if (decision.action.daily && (distance > NpcSystem.DAILY_RANGE
                    || !npcs.dailyOptions(actor).contains(decision.action))) continue;
            if (decision.action.mobility && !npcs.mobilityOptions(actor).contains(decision.action)) continue;
            if (decision.action == NpcAgency.Action.GREET) {
                if (greetingIn > 0f || distance > 3.1f || decision.line.isEmpty()) continue;
                greeting.speak(actor, decision.line);
                greetingIn = 65f;
            } else {
                npcs.applyAgencyDecision(actor, decision.action, x, z);
                if (decision.action.daily) previousDailyChoices[actor.dialoguePersona] = decision.action;
            }
        }
    }
}
