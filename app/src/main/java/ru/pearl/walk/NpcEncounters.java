package ru.pearl.walk;

import java.util.concurrent.atomic.AtomicReference;

/** Keeps a nearby civilian's visible reaction and spoken line on the same event. */
final class NpcEncounters implements AutoCloseable {
    interface Sight {
        boolean clear(float x, float y, float z, float targetX, float targetY, float targetZ);
    }

    static final class Speech {
        final String caption;
        Speech(NpcDialogue.Actor actor, NpcDialogue.Reply reply) {
            caption = actor.displayName() + "  ·  " + reply.line;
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
    private final float[] cooldown = new float[NpcSystem.CAPACITY];
    private final boolean[] afraid = new boolean[NpcSystem.CAPACITY];
    private volatile int epoch;
    private volatile Speech speech;
    private int serial, currentActorId = -1;
    private float remaining, thinkIn, sourceX, sourceZ;
    private NpcSystem.Actor currentActor;
    private NpcDialogue.Reply currentReply;

    NpcEncounters(NpcSystem npcs, NpcDialogue dialogue, Sight sight) {
        this.npcs = npcs;
        this.dialogue = dialogue;
        this.sight = sight;
    }

    Speech speech() { return speech; }

    void setRemoteEnabled(boolean enabled) {
        epoch++;
        dialogue.setEnabled(enabled);
        pending.set(null);
    }

    @Override public void close() { dialogue.close(); }

    void update(float dt, Runner hero, boolean onFoot, boolean apocalypse) {
        if (dt <= 0f) return;
        remaining = Math.max(0f, remaining - dt);
        if (remaining == 0f || !onFoot || currentActor != null &&
                (currentActor.id != currentActorId || Math.abs(currentActor.y - hero.y) > 1.7f ||
                 distance2(currentActor.x, currentActor.z, hero.x, hero.z) > 11f * 11f)) {
            remaining = 0f;
            speech = null;
            currentActor = null;
        }
        Remote remote = pending.getAndSet(null);
        if (remote != null && currentActor != null && remote.serial == serial && remote.epoch == epoch &&
                (currentReply.emotion == NpcDialogue.Emotion.CALM) == (remote.reply.emotion == NpcDialogue.Emotion.CALM) &&
                (currentReply.intent == NpcDialogue.Intent.IDLE || remote.reply.intent != NpcDialogue.Intent.IDLE)) {
            if (remote.reply.intent != currentReply.intent || remote.reply.emotion != currentReply.emotion) {
                apply(currentActor, remote.reply);
            }
            speech = new Speech(NpcDialogue.Actor.forIndex(currentActor.appearance), remote.reply);
            currentReply = remote.reply;
            remaining = Math.max(remaining, 2.1f);
        }
        thinkIn -= dt;
        if (thinkIn > 0f) return;
        thinkIn = .18f;
        for (int slot = 0; slot < NpcSystem.CAPACITY; slot++) {
            cooldown[slot] = Math.max(0f, cooldown[slot] - .18f);
            NpcSystem.Actor actor = npcs.actorAt(slot);
            if (actor == null || actor.kind != NpcSystem.Kind.HUMAN || cooldown[slot] > 0f || !onFoot ||
                    Math.abs(actor.y - hero.y) > 1.15f) continue;
            float distance = distance2(actor.x, actor.z, hero.x, hero.z);
            if (distance > 8.5f * 8.5f || !sight.clear(hero.x, hero.y + 1.25f, hero.z,
                                                       actor.x, actor.y + 1.32f, actor.z)) continue;
            NpcSystem.Actor danger = apocalypse ? nearbyDanger(actor) : null;
            NpcDialogue.Event event;
            if (danger != null) event = NpcDialogue.Event.DANGER;
            else if (distance < .74f * .74f && hero.speed > .38f) event = NpcDialogue.Event.BUMP;
            else if (distance < 2.05f * 2.05f && hero.speed > 4.1f) event = NpcDialogue.Event.STARTLE;
            else if (remaining > 0f || distance > 2.6f * 2.6f) continue;
            else if (afraid[slot]) event = NpcDialogue.Event.RECOVER;
            else event = apocalypse ? NpcDialogue.Event.SHELTER : NpcDialogue.Event.APPROACH;
            boolean alarm = NpcDialogue.fallback(event).emotion != NpcDialogue.Emotion.CALM;
            if (remaining > 2.2f && alarm && actor != currentActor) continue;
            afraid[slot] = alarm;
            cooldown[slot] = alarm ? 5.8f : 14f;
            begin(actor, event, danger == null ? hero.x : danger.x, danger == null ? hero.z : danger.z);
            break;
        }
    }

    private NpcSystem.Actor nearbyDanger(NpcSystem.Actor actor) {
        for (int slot = 0; slot < NpcSystem.CAPACITY; slot++) {
            NpcSystem.Actor other = npcs.actorAt(slot);
            if (other != null && other.kind == NpcSystem.Kind.ZOMBIE && other.fall == 0f &&
                    Math.abs(other.y - actor.y) < 1.15f && distance2(other.x, other.z, actor.x, actor.z) < 6.3f * 6.3f &&
                    sight.clear(actor.x, actor.y + 1.22f, actor.z, other.x, other.y + 1.2f, other.z)) return other;
        }
        return null;
    }

    private void begin(NpcSystem.Actor actor, NpcDialogue.Event event, float x, float z) {
        int eventSerial = ++serial, eventEpoch = epoch;
        currentActor = actor;
        currentActorId = actor.id;
        sourceX = x;
        sourceZ = z;
        remaining = 4.4f;
        NpcDialogue.Actor character = NpcDialogue.Actor.forIndex(actor.appearance);
        currentReply = dialogue.request(event, character, reply -> pending.set(new Remote(eventSerial, eventEpoch, reply)));
        apply(actor, currentReply);
        speech = new Speech(character, currentReply);
    }

    private void apply(NpcSystem.Actor actor, NpcDialogue.Reply reply) {
        float alarm = reply.emotion == NpcDialogue.Emotion.SHOCK ? 1f :
                reply.emotion == NpcDialogue.Emotion.FEAR ? .75f : .12f;
        switch (reply.intent) {
            case FLEE: npcs.reactHuman(actor, sourceX, sourceZ, alarm, 2.55f, 2.25f); break;
            case RETREAT: npcs.reactHuman(actor, sourceX, sourceZ, alarm, 1.38f, 1.25f); break;
            case STARTLE: npcs.reactHuman(actor, sourceX, sourceZ, alarm, .85f, .48f); break;
            case WARN: npcs.reactHuman(actor, sourceX, sourceZ, alarm, 0f, .9f); break;
            case IDLE: npcs.reactHuman(actor, sourceX, sourceZ, alarm, 0f, .95f); break;
        }
    }

    private static float distance2(float x, float z, float otherX, float otherZ) {
        float dx = x - otherX, dz = z - otherZ;
        return dx * dx + dz * dz;
    }
}
