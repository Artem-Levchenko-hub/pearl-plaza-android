package ru.pearl.walk;

import java.util.concurrent.atomic.AtomicReference;

/** Chooses a nearby caption after the simulation has decided what each survivor will do. */
final class NpcEncounters implements AutoCloseable {
    interface Sight {
        boolean clear(float x, float y, float z, float targetX, float targetY, float targetZ);
    }

    static final class Speech {
        final String caption;
        final NpcDialogue.Emotion emotion;

        Speech(NpcDialogue.Actor actor, NpcDialogue.Reply reply) {
            caption = actor.displayName() + "  ·  " + reply.line;
            emotion = reply.emotion;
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

    private final NpcSystem npcs;
    private final NpcDialogue dialogue;
    private final Sight sight;
    private final AtomicReference<Remote> pending = new AtomicReference<>();
    private final int[] actorIds = new int[NpcSystem.CAPACITY];
    private final int[] spokenRevisions = new int[NpcSystem.CAPACITY];
    private final float[] greetingIn = new float[NpcSystem.CAPACITY];
    private final float[] reactIn = new float[NpcSystem.CAPACITY];
    private volatile int epoch;
    private volatile Speech speech;
    private int serial, currentActorId = -1, currentCue;
    private boolean apocalypse;
    private float remaining, thinkIn;
    private NpcSystem.Actor currentActor;
    private NpcDialogue.Event currentEvent;
    private NpcDialogue.Ticket currentTicket;

    NpcEncounters(NpcSystem npcs, NpcDialogue dialogue, Sight sight) {
        this.npcs = npcs;
        this.dialogue = dialogue;
        this.sight = sight;
        for (int i = 0; i < actorIds.length; i++) actorIds[i] = -1;
    }

    Speech speech() { return speech; }

    synchronized void setRemoteEnabled(boolean enabled) {
        epoch++;
        pending.set(null);
        dialogue.setEnabled(enabled);
    }

    @Override public synchronized void close() {
        epoch++;
        pending.set(null);
        dialogue.close();
    }

    void update(float dt, Runner hero, boolean onFoot, boolean apocalypse) {
        update(dt, hero.x, hero.y, hero.z, hero.speed, onFoot, apocalypse);
    }

    void update(float dt, float heroX, float heroY, float heroZ, float heroSpeed, boolean onFoot, boolean apocalypse) {
        if (!(dt > 0f) || Float.isInfinite(dt)) return;
        if (apocalypse != this.apocalypse) {
            this.apocalypse = apocalypse;
            dismiss();
            thinkIn = 0f;
        }
        remaining = Math.max(0f, remaining - dt);
        if (currentActor != null && (remaining == 0f || !onFoot || currentActor.id != currentActorId
                || currentActor.cueRevision != currentCue || Math.abs(currentActor.y - heroY) > 1.5f
                || distance2(currentActor.x, currentActor.z, heroX, heroZ) > 9f * 9f)) {
            dismiss();
        }
        Remote remote = pending.getAndSet(null);
        if (remote != null && currentActor != null && remote.serial == serial && remote.epoch == epoch
                && currentEvent.permits(remote.reply) && inSight(currentActor, heroX, heroY, heroZ)) {
            publish(remote);
        }

        thinkIn -= dt;
        if (thinkIn > 0f) return;
        thinkIn = .18f;
        if (currentActor != null && !inSight(currentActor, heroX, heroY, heroZ)) dismiss();

        int speaker = -1;
        NpcDialogue.Event event = null;
        int bestPriority = 0;
        float bestDistance = Float.POSITIVE_INFINITY;
        for (int slot = 0; slot < NpcSystem.CAPACITY; slot++) {
            greetingIn[slot] = Math.max(0f, greetingIn[slot] - .18f);
            reactIn[slot] = Math.max(0f, reactIn[slot] - .18f);
            NpcSystem.Actor actor = npcs.actorAt(slot);
            if (actor == null || actor.kind != NpcSystem.Kind.HUMAN) continue;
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
            boolean canGreet = remaining == 0f && greetingIn[slot] <= 0f && distance < 2.6f * 2.6f;
            if (relaxed && reactIn[slot] <= 0f && distance < 2.05f * 2.05f) {
                if (distance < .82f * .82f && heroSpeed > .38f && inSight(actor, heroX, heroY, heroZ)) {
                    if (npcs.reactHuman(actor, heroX, heroZ, .88f, .86f, .62f, NpcSystem.Cue.BUMP)) reactIn[slot] = 4.4f;
                } else if (heroSpeed > 4.1f && inSight(actor, heroX, heroY, heroZ)) {
                    if (npcs.reactHuman(actor, heroX, heroZ, .74f, 1.42f, 1.0f, NpcSystem.Cue.STARTLE)) reactIn[slot] = 4.4f;
                }
            }
            NpcDialogue.Event candidate = null;
            boolean playerCue = actor.cue == NpcSystem.Cue.BUMP || actor.cue == NpcSystem.Cue.STARTLE;
            if ((apocalypse || playerCue) && actor.cueRevision != spokenRevisions[slot] && actor.cueAge < 3.4f) {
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
        if (speaker < 0) return;
        NpcSystem.Actor actor = npcs.actorAt(speaker);
        spokenRevisions[speaker] = actor.cueRevision;
        greetingIn[speaker] = 14f;
        begin(actor, event);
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
        if (remote.epoch == epoch) {
            speech = new Speech(NpcDialogue.Actor.forIndex(currentActor.appearance), remote.reply);
        }
    }

    private void dismiss() {
        if (currentTicket != null) currentTicket.cancel();
        currentTicket = null;
        currentActor = null;
        speech = null;
        remaining = 0f;
    }

    private synchronized void begin(NpcSystem.Actor actor, NpcDialogue.Event event) {
        dismiss();
        int eventSerial = ++serial, eventEpoch = epoch;
        currentActor = actor;
        currentActorId = actor.id;
        currentCue = actor.cueRevision;
        currentEvent = event;
        remaining = 3.65f;
        NpcDialogue.Actor character = NpcDialogue.Actor.forIndex(actor.appearance);
        currentTicket = new NpcDialogue.Ticket();
        NpcDialogue.Reply local = dialogue.request(event, character, currentTicket,
                reply -> pending.set(new Remote(eventSerial, eventEpoch, reply)));
        speech = new Speech(character, local);
    }

    private static float distance2(float x, float z, float otherX, float otherZ) {
        float dx = x - otherX, dz = z - otherZ;
        return dx * dx + dz * dz;
    }
}
