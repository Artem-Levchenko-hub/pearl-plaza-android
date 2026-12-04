package ru.pearl.walk;

import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.List;
import java.util.concurrent.ArrayBlockingQueue;
import java.util.concurrent.ThreadLocalRandom;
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
        final NpcAgent.Mood mood;
        private final NpcSystem.Actor speaker;
        private final int speakerId;
        private final Acting acting;
        private volatile float playback = -1f;
        private boolean gestured, acted;
        volatile boolean cancelled;
        volatile boolean playbackHandled;

        Speech(NpcDialogue.Actor actor, NpcDialogue.Reply reply) {
            this(actor, reply.line, reply.emotion);
        }

        Speech(NpcDialogue.Actor actor, String line, NpcDialogue.Emotion emotion) {
            this(actor, line, emotion, null);
        }

        Speech(NpcDialogue.Actor actor, String line, NpcDialogue.Emotion emotion, NpcSystem.Actor speaker) {
            this(actor, line, emotion, speaker, NpcAgent.Mood.CALM, null);
        }

        Speech(NpcDialogue.Actor actor, String line, NpcDialogue.Emotion emotion, NpcSystem.Actor speaker,
               NpcAgent.Mood mood, Acting acting) {
            caption = actor.displayName() + "  ·  " + line;
            this.line = line;
            this.actor = actor;
            this.emotion = emotion;
            this.speaker = speaker;
            speakerId = speaker == null ? -1 : speaker.id;
            spoken = speaker != null;
            this.mood = mood;
            this.acting = acting;
        }

        /** Called on the UI thread with real media position or a TTS progress estimate. */
        void reportPlayback(float fraction) {
            playback = Float.isFinite(fraction) ? Math.max(-1f, Math.min(1f, fraction)) : -1f;
        }
    }

    private static final class Acting {
        final String chapter;
        final BirthdayScenario.Stage stage;
        final NpcAgent.Gesture gesture;
        final float pointX, pointZ;
        final boolean jump;

        Acting(String chapter, BirthdayScenario.Stage stage, NpcAgent.Gesture gesture, float pointX, float pointZ,
               boolean jump) {
            this.chapter = chapter;
            this.stage = stage;
            this.gesture = gesture;
            this.pointX = pointX;
            this.pointZ = pointZ;
            this.jump = jump;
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
    private static final float SHOUT_RANGE = 8.7f;
    private static final float VOICE_LEVEL = .65f;
    private static final float DIALOGUE_IDLE_SECONDS = 36f;
    private static final int MAX_APPROACH_PROBES = 5;

    private static final class Conversation {
        final NpcSystem.Actor actor;
        final NpcDialogue.Actor resident;
        final int id;
        EasterEggCheckpoint hint;
        boolean hinted, hesitated, bonded;
        float idle = DIALOGUE_IDLE_SECONDS;
        NpcAgent.Action last = NpcAgent.Action.TALK;
        NpcAgent.Action awaitingDestination = NpcAgent.Action.TALK;
        NpcPlaceTopic lastPlace;
        String openingLine;
        float destinationTime;
        Conversation(NpcSystem.Actor actor) {
            this.actor = actor;
            resident = NpcDialogue.Actor.forIndex(actor.dialoguePersona);
            this.id = actor.id;
        }
    }

    private static final class VoiceTurn {
        final NpcAgent.Context context;
        final NpcDialogue.Ticket ticket = new NpcDialogue.Ticket();
        final int epoch;
        NpcAgent.Plan result;
        volatile boolean completed;
        float wait = NpcDialogue.REPLY_TIMEOUT_SECONDS;
        final float[] guideRoute;
        final NpcOutings.Plan outingPlan;

        VoiceTurn(NpcAgent.Context context, int epoch, float[] guideRoute, NpcOutings.Plan outingPlan) {
            this.context = context;
            this.epoch = epoch;
            this.guideRoute = guideRoute;
            this.outingPlan = outingPlan;
        }

        void complete(NpcAgent.Plan reply) {
            result = reply;
            completed = true;
        }
    }

    private final NpcSystem npcs;
    private final NpcDialogue dialogue;
    private final Sight sight;
    private final EasterEggProgress discoveries;
    private final NpcMemory memory;
    private final Supplier<NpcAgent.Story> story;
    private final Supplier<BirthdayScenario.Stage> birthdayStage;
    private final NpcPlaces places;
    private final NpcAutonomy autonomy;
    private NpcOutings outings;
    private final AtomicReference<Remote> pending = new AtomicReference<>();
    private final ArrayBlockingQueue<Speech> spokenReplies = new ArrayBlockingQueue<>(4);
    private final int[] actorIds = new int[NpcSystem.CAPACITY];
    private final int[] spokenRevisions = new int[NpcSystem.CAPACITY];
    private final float[] greetingIn = new float[NpcSystem.CAPACITY];
    private final float[] reactIn = new float[NpcSystem.CAPACITY];
    private Conversation conversation;
    private NpcSystem.Actor passengerDriver;
    private volatile VoiceTurn voiceTurn;
    private volatile String voiceStatus;
    private float voiceStatusRemaining;
    private volatile int epoch;
    private volatile Speech speech;
    private volatile Speech playingReply;
    private Speech animatedReply;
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
        this(npcs, dialogue, sight, discoveries, new NpcMemory(), () -> new NpcAgent.Story(objective.get()));
    }

    NpcEncounters(NpcSystem npcs, NpcDialogue dialogue, Sight sight, EasterEggProgress discoveries,
                  NpcMemory memory, Supplier<NpcAgent.Story> story) {
        this(npcs, dialogue, sight, discoveries, memory, story, () -> null);
    }

    NpcEncounters(NpcSystem npcs, NpcDialogue dialogue, Sight sight, EasterEggProgress discoveries,
                  NpcMemory memory, Supplier<NpcAgent.Story> story, Supplier<BirthdayScenario.Stage> birthdayStage) {
        this(npcs, dialogue, sight, discoveries, memory, story, birthdayStage, NpcPlaces.EMPTY);
    }

    NpcEncounters(NpcSystem npcs, NpcDialogue dialogue, Sight sight, EasterEggProgress discoveries,
                  NpcMemory memory, Supplier<NpcAgent.Story> story, Supplier<BirthdayScenario.Stage> birthdayStage,
                  NpcPlaces places) {
        this.npcs = npcs;
        this.dialogue = dialogue;
        this.sight = sight;
        this.discoveries = discoveries;
        this.memory = memory;
        this.story = story;
        this.birthdayStage = birthdayStage;
        this.places = places;
        autonomy = new NpcAutonomy(npcs, dialogue);
        for (int i = 0; i < actorIds.length; i++) actorIds[i] = -1;
    }

    Speech speech() { return speech; }

    void setOutings(NpcOutings outings) { this.outings = outings; }

    boolean awaitingReply() { return voiceTurn != null; }

    String voiceStatus() { return voiceStatus; }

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

    NpcSystem.Actor listener(Runner hero, int selected) {
        if (closed || hero == null) return null;
        if (selected >= 0) {
            NpcSystem.Actor listener = npcs.find(selected);
            return canHear(listener, hero.x, hero.y, hero.z) && canSpeak(listener) ? listener : null;
        }
        if (passengerDriver != null) return canSpeak(passengerDriver) ? passengerDriver : null;
        NpcSystem.Actor companion = npcs.driveListener();
        if (companion == null) companion = npcs.guideListener();
        if (canHear(companion, hero.x, hero.y, hero.z) && canSpeak(companion)) return companion;
        return conversation != null && sameConversation(hero.x, hero.y, hero.z)
                && canSpeak(conversation.actor) ? conversation.actor : nearestListener(hero.x, hero.y, hero.z);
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
        return hearPlayer(hero, finalPhrase, -1);
    }

    boolean hearPlayer(Runner hero, String finalPhrase, int selected) {
        return hero != null && hearPlayer(hero.x, hero.y, hero.z, finalPhrase, selected);
    }

    /** A microphone partial or submitted text takes the conversational floor. */
    void playerStartedSpeaking() {
        if (closed) return;
        cancelTurn();
        autonomy.cancelPending();
        pending.set(null);
        Speech playing = playingReply;
        if (playing != null) playing.cancelled = true;
        for (Speech reply : spokenReplies) reply.cancelled = true;
        spokenReplies.clear();
        dismiss();
    }

    void setPassengerDriver(NpcSystem.Actor driver) { passengerDriver = driver; }

    boolean hearPlayer(float x, float y, float z, String finalPhrase) {
        return hearPlayer(x, y, z, finalPhrase, -1);
    }

    private boolean hearPlayer(float x, float y, float z, String finalPhrase, int selected) {
        if (closed) return false;
        NpcSystem.Actor recipient = selected < 0 ? null : npcs.find(selected);
        if (selected >= 0 && (!canHear(recipient, x, y, z) || !canSpeak(recipient))) return false;
        String phrase = NpcAgent.clean(finalPhrase);
        if (phrase.isEmpty()) return false;
        if (outings != null && NpcOuting.asksToStop(phrase)) {
            NpcSystem.Actor companion = outings.companion();
            if (canHear(companion, x, y, z) && outings.stopByPlayer(companion)) {
                cancelRepliesFrom(companion);
                endConversation();
                return true;
            }
        }
        NpcAgent.PlayerTone tone = NpcAgent.playerTone(phrase);
        boolean stopDrive = NpcAgent.asksToEndDrive(phrase);
        boolean stopPendingDrive = stopDrive && (voiceTurn != null && !voiceTurn.context.driveRequest.isEmpty()
                || conversation != null && (conversation.last == NpcAgent.Action.DRIVE_TO
                    || conversation.awaitingDestination == NpcAgent.Action.DRIVE_TO));
        boolean stopEscort = NpcNavigation.asksToEndGuide(phrase);
        boolean interruption = tone == NpcAgent.PlayerTone.THREAT || tone == NpcAgent.PlayerTone.SPACE
                || stopEscort || stopDrive;
        if (!interruption && (voiceTurn != null || spokenReplies.remainingCapacity() < 2)) return false;
        if (conversation != null && (!sameConversation(x, y, z)
                || recipient != null && conversation.actor != recipient)) endConversation();
        NpcAgent.NamedAddress address = NpcAgent.namedListener(phrase);
        NpcDialogue.Actor addressed = address != null && passengerDriver == null ? address.resident : null;
        if (recipient == null && addressed != null && conversation != null && conversation.resident != addressed) {
            cancelRepliesFrom(conversation.actor);
            endConversation();
        }
        if (conversation == null) {
            NpcSystem.Actor actor = recipient == null ? nearestListener(x, y, z, addressed) : recipient;
            if (actor == null) return false;
            conversation = new Conversation(actor);
            NpcPlaces.Place known = places.byId(memory.recall(conversation.resident).placeId);
            if (known != null) {
                conversation.lastPlace = chooseApproach(Collections.singletonList(known), false, false, actor, x, y, z).topic;
            }
        }
        NpcSystem.Actor actor = conversation.actor;
        if (!canSpeak(actor)) return false;
        if ((stopDrive && npcs.stopDriveFor(actor)) || (stopEscort && npcs.stopGuideFor(actor))) {
            cancelRepliesFrom(actor);
            endConversation();
            return true;
        }
        autonomy.cancelPending();
        if (interruption) {
            cancelTurn();
            cancelRepliesFrom(actor);
            if (stopPendingDrive) conversation.last = NpcAgent.Action.TALK;
            conversation.awaitingDestination = NpcAgent.Action.TALK;
        }
        String activity = npcs.currentActivity(actor);
        NpcNavigation.Destination travelDestination = npcs.travelDestination(actor);
        boolean committed = travelDestination != null;
        boolean mayStartTravel = !npcs.playerTravelling() && !interruption;
        if (outings != null && outings.companion() == actor) activity += ". Вы вместе выбрали " + outings.kind().request;
        if (conversation.openingLine != null) activity += ". Ты только что спросил Дениса: " + conversation.openingLine;
        NpcAgent.Mood mood = committed || actor == passengerDriver
                ? tone == NpcAgent.PlayerTone.THREAT ? NpcAgent.Mood.DEFENSIVE : actor.mood
                : npcs.respondToPlayerTone(actor, x, y, z, tone);
        if (!committed && interruption && outings != null) outings.stopByPlayer(actor);
        if (tone == NpcAgent.PlayerTone.THREAT) memory.adjustFamiliarity(conversation.resident, -1);
        npcs.focusConversation(actor, x, z);
        if (!onlineConversation) {
            showVoiceStatus("Подключите DeepSeek в настройках.");
            return false;
        }
        if (!canSpeak(actor)) return false;
        int discovered = discoveries.mask();
        if (!conversation.hinted) {
            conversation.hint = NpcResidents.pickHint(conversation.resident.ordinal(), conversation.hint, discovered,
                    ThreadLocalRandom.current());
        }
        String message = address == null ? phrase : address.message;
        NpcOuting outing = outings == null || !mayStartTravel ? null : NpcOuting.invitation(message);
        NpcOutings.Plan outingPlan = outing == null ? null : outings.prepare(outing, actor);
        String meetingTarget = outing == null ? NpcPlaceTopic.gatheringTarget(message) : null;
        boolean gathering = mayStartTravel && meetingTarget != null;
        boolean drive = mayStartTravel && outing == null && !gathering && NpcAgent.asksForDrive(message);
        boolean escort = mayStartTravel && outing == null && !gathering && !drive && NpcNavigation.asksForGuide(message);
        boolean confirmsPlace = NpcPlaceTopic.confirms(message) && conversation.lastPlace != null;
        String placeQuestion = outing != null || gathering || drive || escort ? null : NpcPlaceTopic.questionTarget(message);
        BirthdayScenario.Stage stage = birthdayStage.get();
        LocationPlan location = outing == null ? null : new LocationPlan(null, null, false);
        NpcAgent.Action followUp = conversation.awaitingDestination;
        if (mayStartTravel && outing == null && !gathering && !drive && !escort
                && placeQuestion == null && conversation.destinationTime > 0f) {
            boolean finishDrive = followUp == NpcAgent.Action.DRIVE_TO;
            boolean finishEscort = followUp == NpcAgent.Action.GUIDE;
            boolean finishGathering = followUp == NpcAgent.Action.GATHER;
            if (finishDrive || finishEscort || finishGathering) {
                String target = confirmsPlace ? "туда" : NpcAgent.spokenDestination(message);
                LocationPlan candidate = locate(target, phrase, finishEscort, finishDrive, stage, actor, mood, x, y, z);
                if (candidate.namedPlace()) {
                    drive = finishDrive;
                    escort = finishEscort;
                    gathering = finishGathering;
                    location = candidate;
                }
            }
        }
        if (location == null) {
            String query = gathering ? meetingTarget : drive ? NpcAgent.driveTarget(message)
                    : escort ? NpcNavigation.guideTargetWords(message) : confirmsPlace ? "туда" : placeQuestion;
            location = locate(query, phrase, escort, drive, stage, actor, mood, x, y, z);
            if (query == null && !gathering && !drive && !escort && !interruption) {
                NpcPlaces.Lookup named = places.findNamed(message, x, y, z);
                if (!named.candidates.isEmpty()) {
                    location = chooseApproach(named.candidates, false, false, actor, x, y, z);
                }
            }
        }
        if (gathering && location.topic == null) location = new LocationPlan(new NpcPlaceTopic(null, null), null, false);
        NpcNavigation.Destination destination = location.topic == null ? null : location.topic.destination;
        String place = destination != null ? destination.label : location.topic != null && location.topic.place != null
                ? location.topic.place.name : "место не определено";
        if (location.namedPlace()) {
            conversation.lastPlace = location.topic;
            memory.rememberPlace(conversation.resident, location.topic.place);
        }
        conversation.awaitingDestination = location.namedPlace() ? NpcAgent.Action.TALK
                : drive ? NpcAgent.Action.DRIVE_TO : escort ? NpcAgent.Action.GUIDE
                : gathering ? NpcAgent.Action.GATHER : NpcAgent.Action.TALK;
        conversation.destinationTime = conversation.awaitingDestination == NpcAgent.Action.TALK ? 0f : 25f;
        boolean jumpPossible = !committed && NpcAgent.permitsJump(phrase, conversation.last) && npcs.canJumpForConversation(actor);
        if (!canSpeak(actor)) return false;
        NpcMemory.Snapshot remembered = memory.recall(conversation.resident);
        NpcAgent.Context context = new NpcAgent.Context(phrase, story.get(), discovered, conversation.hinted,
                conversation.hesitated, conversation.last, remembered, conversation.hint, mood,
                activity, remembered.familiarity, jumpPossible, escort ? place : "", location.route != null,
                drive ? place : "", location.driveReady, location.topic, gathering ? place : "",
                gathering && npcs.canGatherResidents(actor, destination), outing, outingPlan != null, false,
                committed ? travelDestination.label : "");
        VoiceTurn turn = new VoiceTurn(context, epoch, location.route, outingPlan);
        if (!dialogue.requestPlan(context, conversation.resident, turn.ticket, turn::complete)) {
            showVoiceStatus(turn.ticket.failure == null ? "Реплика пока не отправлена. Попробуйте чуть позже." : turn.ticket.failure);
            return false;
        }
        conversation.idle = DIALOGUE_IDLE_SECONDS;
        voiceTurn = turn;
        if (currentEvent == null || currentEvent == NpcDialogue.Event.APPROACH) dismiss();
        voiceStatus = null;
        return true;
    }

    private static final class LocationPlan {
        final NpcPlaceTopic topic;
        final float[] route;
        final boolean driveReady;

        LocationPlan(NpcPlaceTopic topic, float[] route, boolean driveReady) {
            this.topic = topic;
            this.route = route;
            this.driveReady = driveReady;
        }

        boolean canTravel() { return route != null || driveReady; }
        boolean namedPlace() { return topic != null && (topic.place != null || topic.destination != null); }
    }

    private LocationPlan locate(String query, String phrase, boolean escort, boolean drive, BirthdayScenario.Stage stage,
                                NpcSystem.Actor actor, NpcAgent.Mood mood, float x, float y, float z) {
        boolean travel = escort || drive;
        if (query == null) return new LocationPlan(travel ? new NpcPlaceTopic(null, null) : null, null, false);
        boolean canTravel = travel && mood == NpcAgent.Mood.CALM && passengerDriver == null;
        if (NpcPlaceTopic.previous(query)) {
            NpcPlaceTopic last = conversation.lastPlace;
            if (last != null) {
                if (last.place == null) return approach(last, escort && canTravel, drive && canTravel, actor, x, y, z);
                return chooseApproach(Collections.singletonList(last.place), escort && canTravel, drive && canTravel, actor, x, y, z);
            }
        }
        NpcPlaces.Lookup lookup = places.find(query, x, y, z);
        if (!lookup.candidates.isEmpty()) return chooseApproach(lookup.candidates, escort && canTravel, drive && canTravel, actor, x, y, z);
        if (!lookup.handled) {
            NpcNavigation.Destination landmark = NpcNavigation.destination("проводи " + query, stage);
            if (landmark != null) {
                return approach(new NpcPlaceTopic(null, landmark), escort && canTravel, drive && canTravel, actor, x, y, z);
            }
        }
        NpcPlaceTopic unlisted = travel || lookup.handled || NpcPlaceTopic.directionsQuestion(phrase)
                ? new NpcPlaceTopic(null, null) : null;
        return new LocationPlan(unlisted, null, false);
    }

    private LocationPlan chooseApproach(List<NpcPlaces.Place> candidates, boolean walk, boolean drive,
                                         NpcSystem.Actor actor, float x, float y, float z) {
        LocationPlan best = null;
        int attempts = 0;
        for (NpcPlaces.Place entry : candidates) {
            if (entry.approaches.isEmpty()) {
                if (best == null) best = new LocationPlan(new NpcPlaceTopic(entry, null), null, false);
                if (!walk && !drive) return best;
                continue;
            }
            List<NpcNavigation.Destination> entrances = new ArrayList<>(entry.approaches);
            entrances.sort(Comparator.comparingDouble(point -> distance2(point.x, point.z, actor.x, actor.z)
                    + (point.y - actor.y) * (point.y - actor.y)));
            for (NpcNavigation.Destination entrance : entrances) {
                if (attempts++ >= MAX_APPROACH_PROBES) return best;
                LocationPlan plan = approach(new NpcPlaceTopic(entry, entrance), walk, drive, actor, x, y, z);
                if ((!walk && !drive) || plan.canTravel()) return plan;
                if (best == null) best = plan;
            }
        }
        return best;
    }

    private LocationPlan approach(NpcPlaceTopic topic, boolean walk, boolean drive,
                                   NpcSystem.Actor actor, float x, float y, float z) {
        NpcNavigation.Destination target = topic.destination;
        if (target == null) return new LocationPlan(topic, null, false);
        float[] route = walk ? npcs.routeForGuide(actor, target) : null;
        return new LocationPlan(topic, route, drive && npcs.canDriveTo(actor, target, x, y, z));
    }

    private NpcSystem.Actor nearestListener(float x, float y, float z) {
        return nearestListener(x, y, z, null);
    }

    private NpcSystem.Actor nearestListener(float x, float y, float z, NpcDialogue.Actor addressed) {
        if (passengerDriver != null)
            return canSpeak(passengerDriver) ? passengerDriver : null;
        if (addressed == null) {
            NpcSystem.Actor companion = outings == null ? null : outings.companion();
            if (canHear(companion, x, y, z) && companion.readyToTalk()) return companion;
            NpcSystem.Actor driver = npcs.driveListener();
            if (driver != null && driver.readyToTalk() && canHear(driver, x, y, z)) return driver;
            NpcSystem.Actor guide = npcs.guideListener();
            if (guide != null && guide.readyToTalk() && canHear(guide, x, y, z)) return guide;
        }
        NpcSystem.Actor nearest = null;
        float distance = Float.POSITIVE_INFINITY;
        for (int slot = 0; slot < NpcSystem.CAPACITY; slot++) {
            NpcSystem.Actor actor = npcs.actorAt(slot);
            if (!canHear(actor, x, y, z) || !actor.readyToTalk()) continue;
            if (addressed != null && NpcDialogue.Actor.forIndex(actor.dialoguePersona) != addressed) continue;
            float gap = distance2(actor.x, actor.z, x, z);
            if (gap < distance) {
                nearest = actor;
                distance = gap;
            }
        }
        return nearest;
    }

    private boolean sameConversation(float x, float y, float z) {
        return sameConversation(x, y, z, VOICE_RANGE);
    }

    private boolean sameConversation(float x, float y, float z, float range) {
        return conversation != null && conversation.actor.id == conversation.id
                && canHear(conversation.actor, x, y, z, range);
    }

    private boolean canHear(NpcSystem.Actor a, float x, float y, float z) {
        return canHear(a, x, y, z, VOICE_RANGE);
    }

    private boolean canHear(NpcSystem.Actor a, float x, float y, float z, float range) {
        if (passengerDriver != null)
            return a == passengerDriver && a.livingHuman();
        return a != null && a.livingHuman() && inVoiceRange(a, x, y, z, range)
                && sight.clear(x, y + 1.25f, z, a.x, a.y + 1.25f, a.z);
    }

    private boolean canSpeak(NpcSystem.Actor actor) {
        return actor != null && (actor == passengerDriver ? actor.livingHuman() : actor.readyToTalk());
    }

    private static boolean inVoiceRange(NpcSystem.Actor a, float x, float y, float z, float range) {
        return Math.abs(a.y - y) <= VOICE_LEVEL && distance2(a.x, a.z, x, z) <= range * range;
    }

    private static float replyRange(NpcAgent.Mood mood) {
        return mood == NpcAgent.Mood.SCARED ? SHOUT_RANGE : VOICE_RANGE;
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
        voiceStatus = null;
        epoch++;
        pending.set(null);
        spokenReplies.clear();
        if (playingReply != null) playingReply.cancelled = true;
        dialogue.close();
    }

    void update(float dt, Runner hero, boolean onFoot, boolean territoryMode) {
        update(dt, hero.x, hero.y, hero.z, hero.speed, onFoot, territoryMode);
    }

    void updateAutonomy(float dt, Runner hero, boolean inPlay, int minute) {
        Speech playing = playingReply;
        boolean available = inPlay && !closed && onlineConversation && conversation == null && voiceTurn == null
                && !npcs.playerTravelling()
                && (outings == null || !outings.suppressOtherGreeters())
                && (playing == null || playing.cancelled || playing.playbackHandled) && spokenReplies.isEmpty();
        autonomy.update(dt, hero.x, hero.y, hero.z, available, minute, birthdayStage.get(), (actor, line) -> {
            BirthdayScenario.Stage stage = birthdayStage.get();
            Acting acting = new Acting(stage == null ? story.get().chapter : "", stage,
                    NpcAgent.Gesture.WAVE, Float.NaN, Float.NaN, false);
            beginVoice(actor, NpcDialogue.Actor.forIndex(actor.dialoguePersona), line, "", actor.mood, acting, null);
        });
    }

    void updateOutingConversation(Runner hero, boolean canInitiate) {
        if (!canInitiate || closed || !onlineConversation || outings == null || !outings.wantsToTalk()
                || voiceTurn != null || !spokenReplies.isEmpty()) return;
        Speech playing = playingReply;
        if (playing != null && !playing.cancelled && !playing.playbackHandled) return;
        NpcSystem.Actor speaker = outings.companion();
        if (!canHear(speaker, hero.x, hero.y, hero.z) || !speaker.readyToTalk()) return;
        if (conversation != null && conversation.actor != speaker) return;
        if (conversation == null) conversation = new Conversation(speaker);
        NpcMemory.Snapshot remembered = memory.recall(conversation.resident);
        NpcOuting activity = outings.kind();
        String scene = activity.conversationScene();
        NpcAgent.Context context = new NpcAgent.Context("", story.get(), discoveries.mask(), true, false,
                conversation.last, remembered, null, speaker.mood, scene, remembered.familiarity,
                false, "", false, "", false, null, "", false, activity, false, true);
        VoiceTurn turn = new VoiceTurn(context, epoch, null, null);
        if (!dialogue.requestPlan(context, conversation.resident, turn.ticket, turn::complete)) {
            if (turn.ticket.failure != null) outings.openingSent();
            return;
        }
        autonomy.cancelPending();
        conversation.idle = DIALOGUE_IDLE_SECONDS;
        voiceTurn = turn;
        outings.openingSent();
    }

    void update(float dt, float heroX, float heroY, float heroZ, float heroSpeed, boolean onFoot, boolean territoryMode) {
        if (closed || !(dt > 0f) || Float.isInfinite(dt)) return;
        boolean canTalk = onFoot || passengerDriver != null;
        updateSpokenReplies(heroX, heroY, heroZ, canTalk);
        if (voiceTurn != null) {
            if (voiceTurn.epoch != epoch) cancelTurn();
            else voiceTurn.wait -= dt;
        } else if (voiceStatus != null) {
            voiceStatusRemaining -= dt;
            if (voiceStatusRemaining <= 0f || !canTalk) voiceStatus = null;
        }
        if (conversation != null) {
            conversation.destinationTime -= dt;
            Speech playing = playingReply;
            boolean speaking = playing != null && playing.speaker == conversation.actor && !playing.cancelled;
            if (voiceTurn == null && !speaking && spokenReplies.isEmpty()) conversation.idle -= dt;
            float range = voiceTurn == null ? VOICE_RANGE : replyRange(voiceTurn.context.mood);
            if (!canTalk || conversation.idle <= 0f || !sameConversation(heroX, heroY, heroZ, range)) endConversation();
            else npcs.focusConversation(conversation.actor, heroX, heroZ);
        }
        performSpeechMotion(dt, heroX, heroY, heroZ);
        if (territoryMode != this.territoryMode) {
            this.territoryMode = territoryMode;
            dismiss();
            thinkIn = 0f;
        }
        remaining = Math.max(0f, remaining - dt);
        if (currentActor != null && (remaining == 0f || !canTalk || currentActor.id != currentActorId
                || !currentActor.livingHuman() || currentActor.cueRevision != currentCue
                || Math.abs(currentActor.y - heroY) > 1.5f
                || distance2(currentActor.x, currentActor.z, heroX, heroZ) > 9f * 9f
                || (currentEvent == null && (!canSpeak(currentActor) ||
                    !canHear(currentActor, heroX, heroY, heroZ, captionRange()))))) {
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
            boolean reachable = currentEvent == null ? canHear(currentActor, heroX, heroY, heroZ, captionRange())
                    : inSight(currentActor, heroX, heroY, heroZ);
            if (!reachable) dismiss();
        }
        if (canTalk && npcs.playerTravelling()) {
            showVoice(heroX, heroY, heroZ);
            return;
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
            boolean canGreet = conversation == null && remaining == 0f && greetingIn[slot] <= 0f
                    && distance < 2.6f * 2.6f && (outings == null || !outings.suppressOtherGreeters());
            if (relaxed && !actor.onOuting && reactIn[slot] <= 0f && distance < 2.05f * 2.05f) {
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
        if (bestPriority < 2 && canTalk && canAnswer && showVoice(heroX, heroY, heroZ)) return;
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

    private void cancelRepliesFrom(NpcSystem.Actor actor) {
        Speech playing = playingReply;
        if (playing != null && playing.speaker == actor) playing.cancelled = true;
        for (Speech reply : spokenReplies) {
            if (reply.speaker != actor) continue;
            reply.cancelled = true;
            spokenReplies.remove(reply);
        }
    }

    private boolean canListenTo(Speech reply, float x, float y, float z, boolean onFoot) {
        if (!onFoot || !onlineConversation || reply.speaker.id != reply.speakerId || !canSpeak(reply.speaker)
                || !canHear(reply.speaker, x, y, z, replyRange(reply.mood))) return false;
        Acting acting = reply.acting;
        return acting == null || (acting.stage != null ? acting.stage == birthdayStage.get()
                : acting.chapter == null || acting.chapter.equals(story.get().chapter));
    }

    private float captionRange() {
        Speech visible = speech;
        return visible == null ? VOICE_RANGE : replyRange(visible.mood);
    }

    private void performSpeechMotion(float dt, float heroX, float heroY, float heroZ) {
        Speech playing = playingReply;
        if (playing != null && playing.cancelled) playing = null;
        if (animatedReply != playing && animatedReply != null && animatedReply.speaker.id == animatedReply.speakerId) {
            animatedReply.speaker.speechEnergy = 0f;
            if (animatedReply.cancelled) npcs.stopSpeechGesture(animatedReply.speaker);
        }
        animatedReply = playing;
        if (playing == null) return;

        NpcSystem.Actor actor = playing.speaker;
        float position = playing.playback;
        float energy = speechEnergy(playing.line, position);
        actor.speechEnergy += (energy - actor.speechEnergy) * Math.min(1f, dt * 24f);
        if (playing.mood == NpcAgent.Mood.DEFENSIVE && position >= 0f && position < 1f
                && distance2(actor.x, actor.z, heroX, heroZ) < 3.8f * 3.8f)
            actor.socialBrace = Math.max(actor.socialBrace, .64f);
        Acting acting = playing.acting;
        if (acting != null) {
            if (!playing.gestured && position >= .24f) {
                playing.gestured = true;
                npcs.focusConversation(actor, heroX, heroZ);
                npcs.startConversationGesture(actor, acting.gesture, acting.pointX, acting.pointZ);
            }
            if (acting.jump && !playing.acted && position >= .63f) {
                playing.acted = true;
                if (!npcs.jumpForConversation(actor))
                    showVoiceStatus("Прыжок прерван.");
            }
        }
        if (position >= 1f) {
            actor.speechEnergy = 0f;
            playing.playbackHandled = true;
        }
    }

    private static float speechEnergy(String line, float position) {
        if (position < 0f || position >= 1f || line.isEmpty()) return 0f;
        float offset = position * line.length();
        char sound = line.charAt(Math.min(line.length() - 1, (int) offset));
        if (!Character.isLetterOrDigit(sound)) return 0f;
        float beat = (float) Math.sin(offset * 1.91f);
        return .22f + .59f * beat * beat;
    }

    private boolean showVoice(float x, float y, float z) {
        VoiceTurn turn = voiceTurn;
        if (turn == null) return false;
        if (!sameConversation(x, y, z, replyRange(turn.context.mood))) {
            endConversation();
            return false;
        }
        NpcSystem.Actor actor = conversation.actor;
        if (!canSpeak(actor)) {
            cancelTurn();
            return false;
        }
        if (!turn.completed && turn.wait > 0f) return false;
        NpcAgent.Plan plan = turn.completed && turn.epoch == epoch ? turn.result : null;
        cancelTurn();
        if (plan == null) {
            if (turn.context.opening) return false;
            showVoiceStatus(turn.ticket.failure == null ? "DeepSeek не ответил. Попробуйте ещё раз." : turn.ticket.failure);
            return true;
        }
        boolean storyReply = turn.context.storyQuestion();
        if (storyReply && !turn.context.story.chapter.equals(story.get().chapter)) {
            showVoiceStatus("Задание изменилось. Спросите ещё раз.");
            return true;
        }
        NpcPlaceTopic topic = turn.context.mapPlace;
        if (plan.action == NpcAgent.Action.JOIN_OUTING
                && (outings == null || !outings.begin(turn.outingPlan, actor, x, y, z))) {
            showVoiceStatus("Сейчас не получается начать это занятие.");
            return true;
        }
        if (turn.context.opening && (outings == null || outings.companion() != actor)) return false;
        if (plan.action == NpcAgent.Action.DRIVE_TO
                && !npcs.startDriveTo(actor, topic == null ? null : topic.destination, x, y, z)) {
            showVoiceStatus("Поездка сейчас недоступна.");
            return true;
        }
        if (plan.action == NpcAgent.Action.GUIDE) {
            NpcNavigation.Destination destination = topic == null ? null : topic.destination;
            if (!npcs.startGuide(actor, destination, turn.guideRoute, x, z)
                    && !npcs.startGuide(actor, destination, npcs.routeForGuide(actor, destination), x, z)) {
                showVoiceStatus("Сейчас не получается пройти к этому месту.");
                return true;
            }
        }
        if (plan.action == NpcAgent.Action.GATHER
                && !npcs.gatherResidents(actor, topic == null ? null : topic.destination)) {
            showVoiceStatus("Сейчас не получается собрать людей у этой точки.");
            return true;
        }
        boolean jump = plan.action == NpcAgent.Action.JUMP && conversation.hesitated;
        boolean hesitate = plan.action == NpcAgent.Action.JUMP && !conversation.hesitated;
        if (hesitate) conversation.hesitated = true;
        int discovered = discoveries.mask();
        String hint = turn.context.clueFor(plan, discovered);
        if (!hint.isEmpty()) conversation.hinted = true;
        NpcAgent.Gesture gesture = hesitate ? NpcAgent.Gesture.SHAKE_HEAD : turn.context.gestureFor(plan, discovered);
        conversation.idle = DIALOGUE_IDLE_SECONDS;
        NpcDialogue.Actor resident = conversation.resident;
        boolean goodMeeting = !conversation.bonded && turn.context.mood == NpcAgent.Mood.CALM;
        memory.remember(resident, turn.context.phrase, plan, goodMeeting ? 1 : 0);
        conversation.openingLine = turn.context.opening ? plan.line : null;
        conversation.bonded |= goodMeeting;
        conversation.last = plan.action;
        if (topic != null && (topic.place != null || topic.destination != null)) conversation.lastPlace = topic;
        if (plan.action == NpcAgent.Action.GOODBYE) endConversation();
        float pointX = turn.context.story.targetX, pointZ = turn.context.story.targetZ;
        if (topic != null && topic.destination != null) {
            pointX = topic.destination.x;
            pointZ = topic.destination.z;
        }
        BirthdayScenario.Stage stage = storyReply ? birthdayStage.get() : null;
        String chapter = storyReply ? turn.context.story.chapter : null;
        Acting acting = new Acting(chapter, stage,
                gesture == NpcAgent.Gesture.POINT && !hint.isEmpty() ? NpcAgent.Gesture.NONE : gesture,
                pointX, pointZ, jump);
        Acting aside = gesture == NpcAgent.Gesture.POINT && !hint.isEmpty()
                ? new Acting(chapter, stage, gesture, plan.egg.x, plan.egg.z, false)
                : new Acting(chapter, stage, NpcAgent.Gesture.NONE, Float.NaN, Float.NaN, false);
        beginVoice(actor, resident, plan.line, hint, turn.context.mood, acting, aside);
        return true;
    }

    private void showVoiceStatus(String message) {
        voiceStatus = message;
        voiceStatusRemaining = 4f;
    }

    private synchronized void beginVoice(NpcSystem.Actor actor, NpcDialogue.Actor resident, String line, String hint,
                                         NpcAgent.Mood mood, Acting acting, Acting aside) {
        if (closed) return;
        dismiss();
        currentActor = actor;
        currentActorId = actor.id;
        currentCue = actor.cueRevision;
        remaining = Math.min(12f, 1.7f + line.length() * .064f);
        NpcDialogue.Emotion emotion = mood == NpcAgent.Mood.SCARED ? NpcDialogue.Emotion.FEAR : NpcDialogue.Emotion.CALM;
        Speech next = new Speech(resident, line, emotion, actor, mood, acting);
        speech = next;
        spokenReplies.add(next);
        if (!hint.isEmpty()) spokenReplies.add(new Speech(resident, hint, emotion, actor, mood, aside));
    }

    private void cancelTurn() {
        if (voiceTurn == null) return;
        voiceTurn.ticket.cancel();
        voiceTurn = null;
        voiceStatus = null;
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
