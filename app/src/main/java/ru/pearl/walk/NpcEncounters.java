package ru.pearl.walk;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.concurrent.ArrayBlockingQueue;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.Supplier;

/** Chooses a nearby caption after the simulation has decided what each survivor will do. */
final class NpcEncounters implements AutoCloseable {
    interface Sight {
        boolean clear(float x, float y, float z, float targetX, float targetY, float targetZ);
    }

    static final class Speech {
        final String caption;
        final String line;
        final NpcDialogue.Actor actor;
        final NpcDialogue.Emotion emotion;
        final boolean spoken;
        private final NpcSystem.Actor speaker;
        private final int speakerId;
        volatile boolean cancelled;

        Speech(NpcDialogue.Actor actor, NpcDialogue.Reply reply) {
            this(actor, reply.line, reply.emotion);
        }

        Speech(NpcDialogue.Actor actor, String line, NpcDialogue.Emotion emotion) {
            this(actor, line, emotion, null);
        }

        Speech(NpcDialogue.Actor actor, String line, NpcDialogue.Emotion emotion, NpcSystem.Actor speaker) {
            caption = actor.displayName() + "  ·  " + line;
            this.line = line;
            this.actor = actor;
            this.emotion = emotion;
            this.speaker = speaker;
            speakerId = speaker == null ? -1 : speaker.id;
            spoken = speaker != null;
        }
    }

    private static final class Remote {
        final int serial, epoch;
        final NpcDialogue.Reply reply;

        Remote(int serial, int epoch, NpcDialogue.Reply reply) {
            this.serial = serial;
            this.epoch = epoch;
            this.reply = reply;
        }
    }

    private static final float VOICE_RANGE = 5f;
    private static final float VOICE_LEVEL = .65f;
    private static final float DIALOGUE_IDLE_SECONDS = 25f;
    private static final float PLAN_WAIT_SECONDS = 6.5f;
    private static final int REMEMBERED_TURNS = 3;

    private static final class Conversation {
        final NpcSystem.Actor actor;
        final int id;
        boolean hinted, hesitated;
        float idle = DIALOGUE_IDLE_SECONDS;
        NpcAgent.Action last = NpcAgent.Action.TALK;
        final ArrayDeque<NpcAgent.Exchange> recent = new ArrayDeque<>(REMEMBERED_TURNS);

        Conversation(NpcSystem.Actor actor) {
            this.actor = actor;
            this.id = actor.id;
        }
    }

    private static final class VoiceTurn {
        final NpcAgent.Context context;
        final NpcAgent.Plan local;
        final NpcDialogue.Ticket ticket = new NpcDialogue.Ticket();
        final int epoch;
        volatile NpcAgent.Plan result;
        float wait;

        VoiceTurn(NpcAgent.Context context, int epoch) {
            this.context = context;
            this.epoch = epoch;
            local = NpcAgent.local(context);
        }
    }

    private final NpcSystem npcs;
    private final NpcDialogue dialogue;
    private final Sight sight;
    private final EasterEggProgress discoveries;
    private final Supplier<String> objective;
    private final AtomicReference<Remote> pending = new AtomicReference<>();
    private final ArrayBlockingQueue<Speech> spokenReplies = new ArrayBlockingQueue<>(4);
    private final int[] actorIds = new int[NpcSystem.CAPACITY];
    private final int[] spokenRevisions = new int[NpcSystem.CAPACITY];
    private final float[] greetingIn = new float[NpcSystem.CAPACITY];
    private final float[] reactIn = new float[NpcSystem.CAPACITY];
    private Conversation conversation;
    private VoiceTurn voiceTurn;
    private float voiceCooldown;
    private volatile int epoch;
    private volatile Speech speech;
    private volatile Speech playingReply;
    private volatile boolean closed, onlineConversation;
    private int serial, currentActorId = -1, currentCue;
    private boolean territoryMode;
    private float remaining, thinkIn;
    private NpcSystem.Actor currentActor;
    private NpcDialogue.Event currentEvent;
    private NpcDialogue.Ticket currentTicket;

    NpcEncounters(NpcSystem npcs, NpcDialogue dialogue, Sight sight) {
        this(npcs, dialogue, sight, new EasterEggProgress(), () -> "");
    }

    NpcEncounters(NpcSystem npcs, NpcDialogue dialogue, Sight sight, EasterEggProgress discoveries, Supplier<String> objective) {
        this.npcs = npcs;
        this.dialogue = dialogue;
        this.sight = sight;
        this.discoveries = discoveries;
        this.objective = objective;
        for (int i = 0; i < actorIds.length; i++) actorIds[i] = -1;
    }

    Speech speech() { return speech; }

    boolean hasSpokenReply() { return !spokenReplies.isEmpty(); }

    /** The activity takes each completed turn once, independently of caption timing. */
    Speech pollSpokenReply() {
        Speech next;
        do {
            next = spokenReplies.poll();
        } while (next != null && next.cancelled);
        playingReply = next;
        return next;
    }

    /** Uses the same simulation thread as update; the UI can retain a snapshot of the result. */
    boolean hasVoiceListener(Runner hero) {
        return hero != null && hasVoiceListener(hero.x, hero.y, hero.z);
    }

    boolean hasVoiceListener(float x, float y, float z) {
        if (closed) return false;
        for (int slot = 0; slot < NpcSystem.CAPACITY; slot++) {
            if (canHear(npcs.actorAt(slot), x, y, z)) return true;
        }
        return false;
    }

    /** Accepts one final recognition result and keeps subsequent turns with its addressee. */
    boolean hearPlayer(Runner hero, String finalPhrase) {
        return hero != null && hearPlayer(hero.x, hero.y, hero.z, finalPhrase);
    }

    boolean hearPlayer(float x, float y, float z, String finalPhrase) {
        if (closed || voiceTurn != null || voiceCooldown > 0f || spokenReplies.remainingCapacity() == 0) return false;
        String phrase = NpcAgent.clean(finalPhrase);
        if (phrase.isEmpty()) return false;
        if (conversation != null && !sameConversation(x, y, z)) endConversation();
        if (conversation == null) {
            NpcSystem.Actor actor = nearestListener(x, y, z);
            if (actor == null) return false;
            conversation = new Conversation(actor);
        }
        NpcSystem.Actor actor = conversation.actor;
        if (!actor.readyToTalk()) return false;
        conversation.idle = DIALOGUE_IDLE_SECONDS;
        voiceCooldown = .75f;
        npcs.focusConversation(actor, x, z);
        NpcAgent.Context context = new NpcAgent.Context(phrase, NpcAgent.clean(objective.get()), discoveries.mask(),
                conversation.hinted, conversation.hesitated, conversation.last, new ArrayList<>(conversation.recent));
        VoiceTurn turn = new VoiceTurn(context, epoch);
        voiceTurn = turn;
        if (onlineConversation && NpcAgent.needsInterpretation(turn.local) && dialogue.requestPlan(context,
                NpcDialogue.Actor.forIndex(actor.dialoguePersona), turn.ticket, plan -> turn.result = plan == null ? turn.local : plan)) {
            turn.wait = PLAN_WAIT_SECONDS;
            if (remaining == 0f || currentEvent == null || priority(currentEvent) == 1) beginVoice(actor, "Дай сообразить.", false);
        } else turn.result = turn.local;
        return true;
    }

    private NpcSystem.Actor nearestListener(float x, float y, float z) {
        NpcSystem.Actor nearest = null;
        float distance = Float.POSITIVE_INFINITY;
        for (int slot = 0; slot < NpcSystem.CAPACITY; slot++) {
            NpcSystem.Actor actor = npcs.actorAt(slot);
            if (!canHear(actor, x, y, z) || !actor.readyToTalk()) continue;
            float gap = distance2(actor.x, actor.z, x, z);
            if (gap < distance) {
                nearest = actor;
                distance = gap;
            }
        }
        return nearest;
    }

    private boolean sameConversation(float x, float y, float z) {
        return conversation.actor.id == conversation.id && canHear(conversation.actor, x, y, z);
    }

    private boolean canHear(NpcSystem.Actor a, float x, float y, float z) {
        return a != null && a.livingHuman() && inVoiceRange(a, x, y, z)
                && sight.clear(x, y + 1.25f, z, a.x, a.y + 1.25f, a.z);
    }

    private static boolean inVoiceRange(NpcSystem.Actor a, float x, float y, float z) {
        return Math.abs(a.y - y) <= VOICE_LEVEL && distance2(a.x, a.z, x, z) <= VOICE_RANGE * VOICE_RANGE;
    }

    void setRemoteEnabled(boolean enabled) {
        setRemoteEnabled(enabled, false);
    }

    synchronized void setRemoteEnabled(boolean enabled, boolean allowConversation) {
        onlineConversation = enabled && allowConversation;
        epoch++;
        pending.set(null);
        dialogue.setEnabled(enabled);
    }

    @Override public synchronized void close() {
        closed = true;
        speech = null;
        epoch++;
        pending.set(null);
        spokenReplies.clear();
        if (playingReply != null) playingReply.cancelled = true;
        dialogue.close();
    }

    void update(float dt, Runner hero, boolean onFoot, boolean territoryMode) {
        update(dt, hero.x, hero.y, hero.z, hero.speed, onFoot, territoryMode);
    }

    void update(float dt, float heroX, float heroY, float heroZ, float heroSpeed, boolean onFoot, boolean territoryMode) {
        if (closed || !(dt > 0f) || Float.isInfinite(dt)) return;
        updateSpokenReplies(heroX, heroY, heroZ, onFoot);
        voiceCooldown = Math.max(0f, voiceCooldown - dt);
        if (voiceTurn != null) voiceTurn.wait -= dt;
        if (conversation != null) {
            conversation.idle -= dt;
            if (!onFoot || conversation.idle <= 0f || !sameConversation(heroX, heroY, heroZ)) endConversation();
            else npcs.focusConversation(conversation.actor, heroX, heroZ);
        }
        if (territoryMode != this.territoryMode) {
            this.territoryMode = territoryMode;
            dismiss();
            thinkIn = 0f;
        }
        remaining = Math.max(0f, remaining - dt);
        if (currentActor != null && (remaining == 0f || !onFoot || currentActor.id != currentActorId
                || !currentActor.livingHuman() || currentActor.cueRevision != currentCue
                || Math.abs(currentActor.y - heroY) > 1.5f
                || distance2(currentActor.x, currentActor.z, heroX, heroZ) > 9f * 9f
                || (currentEvent == null && (!currentActor.readyToTalk() ||
                    !inVoiceRange(currentActor, heroX, heroY, heroZ))))) {
            dismiss();
        }
        Remote remote = pending.getAndSet(null);
        if (remote != null && currentActor != null && currentEvent != null
                && remote.serial == serial && remote.epoch == epoch && currentEvent.permits(remote.reply) && inSight(currentActor, heroX, heroY, heroZ)) {
            publish(remote);
        }

        thinkIn -= dt;
        if (thinkIn > 0f) return;
        thinkIn = .18f;
        if (currentActor != null) {
            boolean reachable = currentEvent == null ? canHear(currentActor, heroX, heroY, heroZ)
                    : inSight(currentActor, heroX, heroY, heroZ);
            if (!reachable) dismiss();
        }

        int speaker = -1;
        NpcDialogue.Event event = null;
        int bestPriority = 0;
        float bestDistance = Float.POSITIVE_INFINITY;
        for (int slot = 0; slot < NpcSystem.CAPACITY; slot++) {
            greetingIn[slot] = Math.max(0f, greetingIn[slot] - .18f);
            reactIn[slot] = Math.max(0f, reactIn[slot] - .18f);
            NpcSystem.Actor actor = npcs.actorAt(slot);
            if (actor == null || !actor.livingHuman()) continue;
            if (actorIds[slot] != actor.id) {
                actorIds[slot] = actor.id;
                greetingIn[slot] = reactIn[slot] = 0f;
                spokenRevisions[slot] = 0;
            }
            if (!onFoot || Math.abs(actor.y - heroY) > 1.15f) continue;
            float distance = distance2(actor.x, actor.z, heroX, heroZ);
            if (distance > 8.5f * 8.5f) continue;

            boolean relaxed = actor.state == NpcSystem.State.WALK || actor.state == NpcSystem.State.PAUSE ||
                    actor.state == NpcSystem.State.TURN;
            boolean canGreet = conversation == null && remaining == 0f && greetingIn[slot] <= 0f && distance < 2.6f * 2.6f;
            if (relaxed && reactIn[slot] <= 0f && distance < 2.05f * 2.05f) {
                if (distance < .82f * .82f && heroSpeed > .38f && inSight(actor, heroX, heroY, heroZ)) {
                    if (npcs.reactHuman(actor, heroX, heroZ, .88f, .86f, .62f, NpcSystem.Cue.BUMP)) reactIn[slot] = 4.4f;
                } else if (heroSpeed > 4.1f && inSight(actor, heroX, heroY, heroZ)) {
                    if (npcs.reactHuman(actor, heroX, heroZ, .74f, 1.42f, 1.0f, NpcSystem.Cue.STARTLE)) reactIn[slot] = 4.4f;
                }
            }
            NpcDialogue.Event candidate = null;
            boolean playerCue = actor.cue == NpcSystem.Cue.BUMP || actor.cue == NpcSystem.Cue.STARTLE;
            if ((territoryMode || playerCue) && actor.cueRevision != spokenRevisions[slot] && actor.cueAge < 3.4f) {
                candidate = eventFor(actor.cue);
            }
            if (candidate == null && relaxed && canGreet && reactIn[slot] == 0f) candidate = NpcDialogue.Event.APPROACH;
            if (candidate == null) continue;
            int priority = priority(candidate);
            if (remaining > 0f && priority <= priority(currentEvent) && (priority < 2 || remaining > 2.1f)) continue;
            if (priority < bestPriority || (priority == bestPriority && distance >= bestDistance)
                    || !inSight(actor, heroX, heroY, heroZ)) continue;
            speaker = slot;
            event = candidate;
            bestPriority = priority;
            bestDistance = distance;
        }
        boolean canAnswer = remaining == 0f || currentEvent == null || priority(currentEvent) == 1;
        if (bestPriority < 2 && onFoot && canAnswer && showVoice(heroX, heroY, heroZ)) return;
        if (speaker < 0) return;
        NpcSystem.Actor actor = npcs.actorAt(speaker);
        spokenRevisions[speaker] = actor.cueRevision;
        greetingIn[speaker] = 14f;
        begin(actor, event);
    }

    private void updateSpokenReplies(float x, float y, float z, boolean onFoot) {
        Speech playing = playingReply;
        if (playing != null && !playing.cancelled && !canListenTo(playing, x, y, z, onFoot))
            playing.cancelled = true;
        for (Speech reply : spokenReplies) {
            if (canListenTo(reply, x, y, z, onFoot)) continue;
            reply.cancelled = true;
            spokenReplies.remove(reply);
        }
    }

    private boolean canListenTo(Speech reply, float x, float y, float z, boolean onFoot) {
        return onFoot && reply.speaker.id == reply.speakerId && reply.speaker.readyToTalk()
                && canHear(reply.speaker, x, y, z);
    }

    private boolean showVoice(float x, float y, float z) {
        VoiceTurn turn = voiceTurn;
        if (turn == null) return false;
        if (!sameConversation(x, y, z)) {
            endConversation();
            return false;
        }
        NpcSystem.Actor actor = conversation.actor;
        if (!actor.readyToTalk()) {
            cancelTurn();
            return false;
        }
        NpcAgent.Plan plan = turn.epoch == epoch ? turn.result : turn.local;
        if (plan == null && turn.wait > 0f) return false;
        if (plan == null || (plan.action == NpcAgent.Action.JUMP
                && !NpcAgent.permitsJump(turn.context.phrase, conversation.last))) plan = turn.local;
        cancelTurn();
        String line;
        switch (plan.action) {
            case HINT:
                line = hint(plan.egg, x, y, z);
                break;
            case JUMP:
                if (!conversation.hesitated) {
                    conversation.hesitated = true;
                    line = "Прыгнуть? Зачем? Ну, уговори меня.";
                } else {
                    line = npcs.jumpForConversation(actor) ? "Ладно, смотри!" : "Сейчас здесь не получится прыгнуть.";
                }
                break;
            default:
                line = NpcAgent.reply(plan, NpcDialogue.Actor.forIndex(actor.dialoguePersona), turn.context.objective);
                break;
        }
        if (conversation.recent.size() == REMEMBERED_TURNS) conversation.recent.removeFirst();
        String memory = plan.action == NpcAgent.Action.HINT ? "Обсудили подсказку о районе." : line;
        conversation.recent.addLast(new NpcAgent.Exchange(turn.context.phrase, memory));
        conversation.last = plan.action;
        if (plan.action == NpcAgent.Action.GOODBYE) endConversation();
        beginVoice(actor, line, true);
        return true;
    }

    private String hint(EasterEggCheckpoint named, float x, float y, float z) {
        if (conversation.hinted) return "Я уже дал одну подсказку. Давай о чём-нибудь другом.";
        EasterEggCheckpoint egg = named != null ? named : NpcAgent.closestUndiscovered(discoveries.mask(), x, y, z);
        if (egg == null) return "Похоже, ты уже нашёл все пасхалки района.";
        conversation.hinted = true;
        return egg.hint;
    }

    private synchronized void beginVoice(NpcSystem.Actor actor, String line, boolean spoken) {
        if (closed) return;
        dismiss();
        currentActor = actor;
        currentActorId = actor.id;
        currentCue = actor.cueRevision;
        remaining = Math.min(12f, 1.7f + line.length() * .064f);
        Speech next = new Speech(NpcDialogue.Actor.forIndex(actor.dialoguePersona), line, NpcDialogue.Emotion.CALM,
                spoken ? actor : null);
        speech = next;
        if (next.spoken) spokenReplies.add(next);
    }

    private void cancelTurn() {
        if (voiceTurn != null) voiceTurn.ticket.cancel();
        voiceTurn = null;
    }

    private void endConversation() {
        cancelTurn();
        conversation = null;
        if (currentEvent == null) dismiss();
    }

    private boolean inSight(NpcSystem.Actor actor, float x, float y, float z) {
        return sight.clear(x, y + 1.25f, z, actor.x, actor.y + 1.30f, actor.z);
    }

    private static int priority(NpcDialogue.Event event) {
        return event == NpcDialogue.Event.DANGER || event == NpcDialogue.Event.DANGER_RETREAT ||
                event == NpcDialogue.Event.DANGER_WARN ? 3
                : event == NpcDialogue.Event.BUMP || event == NpcDialogue.Event.STARTLE ? 2 : 1;
    }

    private static NpcDialogue.Event eventFor(NpcSystem.Cue cue) {
        switch (cue) {
            case BUMP: return NpcDialogue.Event.BUMP;
            case STARTLE: return NpcDialogue.Event.STARTLE;
            case RETREAT: return NpcDialogue.Event.DANGER_RETREAT;
            case FLEE: return NpcDialogue.Event.DANGER;
            case WARN: return NpcDialogue.Event.DANGER_WARN;
            case SHELTER: return NpcDialogue.Event.SHELTER;
            case RECOVER: return NpcDialogue.Event.RECOVER;
            default: return null;
        }
    }

    private synchronized void publish(Remote remote) {
        if (!closed && remote.epoch == epoch) {
            speech = new Speech(NpcDialogue.Actor.forIndex(currentActor.dialoguePersona), remote.reply);
        }
    }

    private void dismiss() {
        if (currentTicket != null) currentTicket.cancel();
        currentTicket = null;
        currentActor = null;
        currentEvent = null;
        speech = null;
        remaining = 0f;
    }

    private synchronized void begin(NpcSystem.Actor actor, NpcDialogue.Event event) {
        if (closed) return;
        dismiss();
        int eventSerial = ++serial, eventEpoch = epoch;
        currentActor = actor;
        currentActorId = actor.id;
        currentCue = actor.cueRevision;
        currentEvent = event;
        remaining = 3.65f;
        NpcDialogue.Actor character = NpcDialogue.Actor.forIndex(actor.dialoguePersona);
        currentTicket = new NpcDialogue.Ticket();
        NpcDialogue.Reply local = onlineConversation ? NpcDialogue.fallback(event)
                : dialogue.request(event, character, currentTicket,
                reply -> pending.set(new Remote(eventSerial, eventEpoch, reply)));
        speech = new Speech(character, local);
    }

    private static float distance2(float x, float z, float otherX, float otherZ) {
        float dx = x - otherX, dz = z - otherZ;
        return dx * dx + dz * dz;
    }
}
