package ru.pearl.walk;

import java.util.Arrays;
import java.util.Locale;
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
            this(actor, reply.line, reply.emotion);
        }

        Speech(NpcDialogue.Actor actor, String line, NpcDialogue.Emotion emotion) {
            caption = actor.displayName() + "  ·  " + line;
            this.emotion = emotion;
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
    private static final float VOICE_CAPTION_SECONDS = 1.75f;

    private enum VoiceIntent {
        GREET("Привет.", "Здравствуй.", "Рад тебя видеть.", "Привет, Денис.", "Вижу тебя.", "Добрый день."),
        HELP("Что случилось?", "Слушаю. Чем помочь?", "Я рядом.", "Расскажи, что нужно.", "Давай поговорим.", "Понял. Говори."),
        WARN("Понял. Буду начеку.", "Услышал.", "Хорошо, буду внимательнее.", "Спасибо, что сказал.",
                "Я услышал предупреждение.", "Понял тебя."),
        OTHER("Я тебя слышу.", "Да, я слушаю.", "Говори, я рядом.", "Я здесь.", "Слышу тебя.", "Я на связи.");

        final String[] lines;

        VoiceIntent(String... lines) { this.lines = lines; }
    }

    private static final class VoiceReply {
        final NpcSystem.Actor actor;
        final int id;
        final VoiceIntent intent;

        VoiceReply(NpcSystem.Actor actor, VoiceIntent intent) {
            this.actor = actor;
            this.id = actor.id;
            this.intent = intent;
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
    private final VoiceReply[] voiceReplies = new VoiceReply[NpcSystem.MAX_HUMANS];
    private int voiceCount;
    private float voiceLifetime, voiceCooldown;
    private volatile int epoch;
    private volatile Speech speech;
    private volatile boolean closed;
    private int serial, currentActorId = -1, currentCue;
    private boolean territoryMode;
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

    /** Accepts one final recognition result locally on the simulation thread. */
    boolean hearPlayer(Runner hero, String finalPhrase) {
        return hero != null && hearPlayer(hero.x, hero.y, hero.z, finalPhrase);
    }

    boolean hearPlayer(float x, float y, float z, String finalPhrase) {
        if (closed || voiceCount > 0 || voiceCooldown > 0f || finalPhrase == null) return false;
        VoiceIntent intent = classify(finalPhrase);
        if (intent == null) return false;
        for (int slot = 0; slot < NpcSystem.CAPACITY; slot++) {
            NpcSystem.Actor actor = npcs.actorAt(slot);
            if (!canHear(actor, x, y, z)) continue;
            float distance = distance2(actor.x, actor.z, x, z);
            int at = voiceCount;
            while (at > 0) {
                NpcSystem.Actor prior = voiceReplies[at - 1].actor;
                if (distance >= distance2(prior.x, prior.z, x, z)) break;
                voiceReplies[at] = voiceReplies[at - 1];
                at--;
            }
            voiceReplies[at] = new VoiceReply(actor, intent);
            voiceCount++;
        }
        if (voiceCount == 0) return false;
        voiceCooldown = .85f;
        voiceLifetime = 12f;
        return true;
    }

    private static VoiceIntent classify(String phrase) {
        String words = phrase.substring(0, Math.min(phrase.length(), 240)).trim().toLowerCase(Locale.ROOT);
        if (words.isEmpty()) return null;
        if (words.contains("курьер") || words.contains("опасн") || words.contains("осторож")) return VoiceIntent.WARN;
        if (words.contains("помо") || words.contains("укры") || words.contains("выход")) return VoiceIntent.HELP;
        if (words.contains("привет") || words.contains("здравств") || words.contains("добрый")) return VoiceIntent.GREET;
        return VoiceIntent.OTHER;
    }

    private boolean canHear(NpcSystem.Actor a, float x, float y, float z) {
        return a != null && a.livingHuman() && inVoiceRange(a, x, y, z)
                && sight.clear(x, y + 1.25f, z, a.x, a.y + 1.25f, a.z);
    }

    private static boolean inVoiceRange(NpcSystem.Actor a, float x, float y, float z) {
        return Math.abs(a.y - y) <= VOICE_LEVEL && distance2(a.x, a.z, x, z) <= VOICE_RANGE * VOICE_RANGE;
    }

    synchronized void setRemoteEnabled(boolean enabled) {
        epoch++;
        pending.set(null);
        dialogue.setEnabled(enabled);
    }

    @Override public synchronized void close() {
        closed = true;
        speech = null;
        epoch++;
        pending.set(null);
        dialogue.close();
    }

    void update(float dt, Runner hero, boolean onFoot, boolean territoryMode) {
        update(dt, hero.x, hero.y, hero.z, hero.speed, onFoot, territoryMode);
    }

    void update(float dt, float heroX, float heroY, float heroZ, float heroSpeed, boolean onFoot, boolean territoryMode) {
        if (closed || !(dt > 0f) || Float.isInfinite(dt)) return;
        voiceCooldown = Math.max(0f, voiceCooldown - dt);
        if (voiceCount > 0) {
            voiceLifetime -= dt;
            if (voiceLifetime <= 0f || !onFoot) clearVoice();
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
        boolean canAnswer = remaining == 0f || (currentEvent != null && priority(currentEvent) == 1);
        if (bestPriority < 2 && onFoot && canAnswer && showVoice(heroX, heroY, heroZ)) return;
        if (speaker < 0) return;
        NpcSystem.Actor actor = npcs.actorAt(speaker);
        spokenRevisions[speaker] = actor.cueRevision;
        greetingIn[speaker] = 14f;
        begin(actor, event);
    }

    private boolean showVoice(float x, float y, float z) {
        if (voiceCount == 0) return false;
        for (int i = 0; i < voiceReplies.length; i++) {
            VoiceReply reply = voiceReplies[i];
            if (reply == null) continue;
            NpcSystem.Actor actor = reply.actor;
            if (actor.id != reply.id || !canHear(actor, x, y, z)) {
                voiceReplies[i] = null;
                voiceCount--;
            } else if (actor.readyToTalk()) {
                voiceReplies[i] = null;
                voiceCount--;
                beginVoice(actor, reply.intent.lines[i]);
                return true;
            }
        }
        return false;
    }

    private synchronized void beginVoice(NpcSystem.Actor actor, String line) {
        if (closed) return;
        dismiss();
        currentActor = actor;
        currentActorId = actor.id;
        currentCue = actor.cueRevision;
        remaining = VOICE_CAPTION_SECONDS;
        speech = new Speech(NpcDialogue.Actor.forIndex(actor.appearance), line, NpcDialogue.Emotion.CALM);
    }

    private void clearVoice() {
        Arrays.fill(voiceReplies, null);
        voiceCount = 0;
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
            speech = new Speech(NpcDialogue.Actor.forIndex(currentActor.appearance), remote.reply);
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
