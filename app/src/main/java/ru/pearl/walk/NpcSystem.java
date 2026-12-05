package ru.pearl.walk;

import java.io.DataInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.util.Arrays;
import java.util.EnumSet;

/** Local pedestrian simulation. Positions and distances use the world's metre coordinates. */
final class NpcSystem {
    enum Kind { HUMAN, RIVAL, STORY, TRAFFIC }
    enum State { PAUSE, TURN, WALK, STARTLED, RETREAT, HOLD, LURK, ALERT, CHASE, SEARCH, RETURN, WINDUP, RECOVERY, STAGGER, FALL, DOWN }
    enum Cue { NONE, BUMP, STARTLE, RETREAT, FLEE, WARN, SHELTER, RECOVER }
    private enum ConversationJump { NONE, PREPARE, FLIGHT, LANDING }
    private enum SocialMotion { NONE, GIVE_SPACE, BRACE, FLEE }
    private enum DailyStage { WALKING, PERFORMING, RETURNING }

    interface Environment {
        float floor(float x, float z);
        boolean canOccupy(float x, float z, float radius, float fromY);
        boolean lineClear(float fromX, float fromY, float fromZ, float toX, float toY, float toZ);
        default float bodyFloor(float x, float z, float maxY, float radius) { return floor(x, z); }
        default boolean bodyClear(float x, float y, float z, float radius) {
            return canOccupy(x, z, radius, floor(x, z));
        }
        default boolean bodyClear(float x, float y, float z, float radius, RideSystem.Vehicle exempt) {
            return bodyClear(x, y, z, radius);
        }
    }

    @FunctionalInterface
    interface HeroDamage {
        void hit(int amount, float attackerX, float attackerZ);
    }

    static final int MAX_HUMANS = 13;
    static final int STREET_APPEARANCE = 8, STREET_MODELS = 6;
    private static final int MAX_STREET = 8;
    private static final float STREET_NEAR = 12f, STREET_FAR = 60f, STREET_REMOVE = 80f;
    private static final float STREET_DRIFT = .44f;
    private static final float[][] PLAZA_PEDESTRIANS = {
            {-54.0f, 452.6f, .3f}, {-47.5f, 438.2f, 2.2f},
            {-64.4f, 420.5f, -1.4f}, {-45.2f, 466.0f, 2.6f}
    };
    private static final NpcDialogue.Actor[] PLAZA_CAST = {
            NpcDialogue.Actor.LADA, NpcDialogue.Actor.SEVA, NpcDialogue.Actor.NIKA, NpcDialogue.Actor.RINAT
    };
    static final int MAX_COURIERS = TerritorySystem.GUARDS + CourierTerritories.PATROLLERS;
    static final int MAX_STORY = 8;
    static final int GRISHA_APPEARANCE = 6;
    static final int ARTEM_APPEARANCE = 7;
    // World anchors for the first and last frames of Artem's wake scene.
    static final float ARTEM_SLEEP_X = -91.344f, ARTEM_SLEEP_Z = -248.07f;
    static final float ARTEM_STAND_X = -90.66f, ARTEM_STAND_Z = -247.21f, ARTEM_STAND_HEADING = 1.08f;
    private static final int TRAFFIC_FIRST = MAX_HUMANS + MAX_COURIERS + MAX_STORY;
    static final int CAPACITY = TRAFFIC_FIRST + GrishaMotorcycles.TRAFFIC_COUNT;
    static final float RADIUS = .30f;
    static final float FALL_ANGLE = 1.53f;
    private static final float PI = (float) Math.PI;
    private static final float TAU = 2f * PI;
    private static final float STAGGER_SECONDS = .56f;
    private static final float FALL_SECONDS = .68f;
    private static final float DOWN_SECONDS = 2.4f;
    private static final float IMPACT_SPEED = 1.2f;
    private static final float FALL_ROOT_TRAVEL = IMPACT_SPEED * FALL_SECONDS / 3f;
    private static final float FALL_BODY_HEIGHT = 1.87f;
    private static final float FALL_BODY_DEPTH = .76f;
    private static final float FALL_BODY_REACH = (float) Math.hypot(FALL_BODY_HEIGHT, FALL_BODY_DEPTH);
    private static final float FALL_BODY_ANGLE = (float) Math.atan2(FALL_BODY_DEPTH, FALL_BODY_HEIGHT);
    private static final int FALL_PROBES = 15;
    private static final float VEHICLE_CONTACT_LEVEL = .84f;
    private static final float CAR_CONTACT_SKIN = .004f;
    private static final float MARK_CONTACT_LEVEL = .55f, MARK_HALF_LENGTH = 1.03f;
    private static final float MARK_GALLOP_SPEED = 4.6f, MARK_HARD_CLOSING = 3.7f;
    private static final float VEHICLE_SWEEP_SPACING = .17f;
    private static final float VEHICLE_MOTION_SPACING = .11f;
    private static final float VEHICLE_DROP = 11.4f;
    private static final int VEHICLE_SWEEP_LIMIT = 40;
    private static final int VEHICLE_MOTION_LIMIT = 8;
    private static final int MAX_ACTIVE_RAGDOLLS = 5;
    private static final float DETECT_RADIUS = 12f;
    private static final float LEASH_RADIUS = 17f;
    private static final int NO_TARGET = -1;
    private static final int HERO_TARGET = -2;
    private static final int SURVIVOR_HEALTH = 100;
    private static final int RIVAL_DAMAGE = 25;
    private static final float TARGET_HYSTERESIS = 1.15f;
    private static final float CHASE_GAP = .83f;
    private static final float GOAL_TOLERANCE = .025f;
    private static final float ATTACK_START = 1.00f;
    private static final float ATTACK_REACH = 1.04f;
    private static final float ATTACK_LEVEL_TOLERANCE = .45f;
    private static final float SURVIVOR_SIGHT = 7.5f;
    private static final float CLEAR_DELAY = 2.6f;
    private static final float STARTLE_SECONDS = .24f;
    private static final float CONVERSATION_RANGE = 5f, CONVERSATION_LEVEL = .65f, CONVERSATION_LINGER = .24f;
    private static final float GUIDE_DETOUR_AHEAD = 2.4f;
    private static final float[] GUIDE_DETOUR_OFFSETS = {.85f, 1.2f, 1.65f};
    private static final float SPACE_DISTANCE = 2.55f, THREAT_CLOSE = 1.15f, PURSUIT_DISTANCE = 2.70f;
    private static final float GESTURE_COOLDOWN = .75f;
    static final float DAILY_RANGE = 12f;
    private static final float DAILY_VIEW_RANGE = 14f, DAILY_ROUTE_LIMIT = 17f;
    private static final float DAILY_SITE_TOLERANCE = .055f, DAILY_LANDING = .045f;
    private static final float JUMP_PREPARATION = .16f, JUMP_RECOVERY = .22f;
    private static final float JUMP_SPEED = 3.15f, JUMP_GRAVITY = 10f;
    private static final float JUMP_HEIGHT = .5f * JUMP_SPEED * JUMP_SPEED / JUMP_GRAVITY;
    private static final float JUMP_FLIGHT = 2f * JUMP_SPEED / JUMP_GRAVITY;
    private static final float MANTLE_REACH = 1.30f, DESCENT_LIMIT = 1.25f;
    private static final float DESCENT_SPEED = 2.55f, DESCENT_LOAD = .14f, LINK_SAMPLE = 1f / 90f;
    // The stone bench west of Pearl Plaza's south entrance. The return leg goes around the sign.
    private static final float[] BENCH_WALK = {
            -69.80f, 465.925f, -66.08f, 465.925f, -64.94f, 465.925f,
            -63.74f, 465.925f, -62.45f, 465.925f, -62.45f, 469.25f,
            -69.80f, 469.25f, -69.80f, 465.925f
    };
    private static final float[] ESCAPE_ANGLES = {0f, .62f, -.62f, 1.13f, -1.13f, 1.57f, -1.57f};
    private static final float[] ESCAPE_RANGES = {4.2f, 2.4f, 1.12f};
    private static final float[] BACKSTEP_RANGES = {1.12f, .67f};
    private static final float[] DETOUR_ANGLES = {1.50f, 1.92f, 2.40f};
    private static final float[] DETOUR_RANGES = {1.40f, .68f};

    static final class Actor {
        int id = -1, appearance, dialoguePersona;
        Kind kind;
        State state;
        float x, y, z, heading, speed;
        float phase, swing, aggression, elapsed, recoil, fall, kneel;
        float impactX, impactZ;
        float startle, guard, running, lookYaw, stepClearance, attackPose;
        NpcAgent.Mood mood = NpcAgent.Mood.CALM;
        NpcAgent.Gesture gesture = NpcAgent.Gesture.NONE;
        float gesturePhase, gestureYaw, socialBrace, socialListen, speechEnergy;
        NpcDailyClip dailyClip = NpcDailyClip.NONE;
        float dailyClipTime;
        boolean onOuting, outingHeld;
        float outingDance, outingPitch, outingLift;
        NpcMobility.Trip mobilityTrip;
        RideSystem.Vehicle residentRide;
        RideSystem.Vehicle mountedMotorcycle;
        WaterSystem residentWater;
        Runner residentWaterRunner;
        float mobilityCooldown;
        float storyDance, storyCrouch, storyCheer, storyGrapple;
        int storySpectator = -1;
        boolean onBicycle, storyDog, storyDogMounted, storyOnMark, storyAsleep;
        float storyDogScale, storyDogAir, storyDogCarry;
        NpcRagdoll ragdoll;
        Cue cue = Cue.NONE;
        int cueRevision;
        float cueAge;
        private int dangerId, lastHeard, detourSide, contactsLeft, random;
        private long visibleDangers;
        private float dangerX, dangerY, dangerZ, dangerMissing, escapeX, escapeZ;
        private boolean shortStep, protectedGoal, sheltered;
        private float alarm, faceHeading, responseSpeed;
        private float homeX, homeZ, goalX, goalZ, detourX, detourZ;
        private float pace, timer, senseIn, unseen, detourTime, stalled, retrySight, scanHeading;
        private float fallExtent, detourRetry, progressX, progressZ, closest;
        private float vehicleAge, vehicleDuration, vehicleVX, vehicleVY, vehicleVZ, vehicleFloor;
        private float vehicleTilt, vehicleTwist, vehicleHeading, vehicleAnchorX, vehicleAnchorZ;
        private float recoveryX, recoveryZ;
        private boolean vehicleReturning;
        private boolean scanning, relocated, replacedByImpact;
        private int health, targetId, blockedTargetId;
        private float blockedX, blockedZ;
        private StreetRoute street;
        private int streetTarget, streetDirection;
        private NpcResidents.Profile resident;
        private boolean streamedResident;
        private Guide returnFromGuide, meetingWalk;
        private NpcAgency.Action chosenActivity = NpcAgency.Action.ROUTE;
        private float activityLeft, activityX, activityZ;
        private DailyWork dailyWork;
        private float dailyCooldown;
        private float conversationTime, conversationX, conversationZ;
        private ConversationJump conversationJump = ConversationJump.NONE;
        private float jumpAge, jumpFloor, jumpVelocity;
        private SocialMotion socialMotion = SocialMotion.NONE;
        private float socialTime, socialDelay, socialGoalX, socialGoalZ, gestureCooldown;
        private HeightMove heightMove;
        private float descentRecovery;
        private TerritorySystem.Site courierTerritory;
        private float[] courierPath;
        private int patrolStart, patrolNext, patrolDirection;

        boolean livingHuman() { return id >= 0 && kind == Kind.HUMAN && health > 0; }

        boolean residentJogger() {
            if (!livingHuman()) return false;
            NpcDialogue.Actor persona = NpcDialogue.Actor.forIndex(dialoguePersona);
            return persona == NpcDialogue.Actor.PASHA || persona == NpcDialogue.Actor.NIKA
                    || persona == NpcDialogue.Actor.TIKHON;
        }

        boolean inResidentTransport() { return residentRide != null || residentWater != null; }

        int pedestrianModel() { return (dialoguePersona + 1) % STREET_MODELS; }

        boolean readyToTalk() {
            return livingHuman() && !reactingToImpact() && dangerId < 0 && heightMove == null && descentRecovery == 0f
                    && state != State.STARTLED && state != State.RETREAT && state != State.HOLD;
        }

        /** -1 to 0 loads the jump, 0 to 1 is flight, and 1 to 2 is the landing pose. */
        float conversationPoseTime() {
            switch (conversationJump) {
                case PREPARE: return -1f + jumpAge / JUMP_PREPARATION;
                case FLIGHT: return clampUnit(jumpAge / JUMP_FLIGHT);
                case LANDING: return 1f + jumpAge / JUMP_RECOVERY;
                default: return Float.NaN;
            }
        }

        float mantlePoseTime() {
            return heightMove != null && !heightMove.drop ? heightMove.time / heightMove.duration : Float.NaN;
        }

        float descentPoseTime() {
            if (heightMove != null && heightMove.drop) {
                if (heightMove.time < heightMove.load) return -1f + heightMove.time / heightMove.load;
                float elapsed = (heightMove.time - heightMove.load) / heightMove.airDuration;
                return heightMove.poseStart + (1f - heightMove.poseStart) * elapsed;
            }
            return descentRecovery > 0f ? 2f - descentRecovery / JUMP_RECOVERY : Float.NaN;
        }

        int health() { return health; }

        boolean defeated() { return kind == Kind.RIVAL && contactsLeft == 0; }

        boolean canRide() { return kind == Kind.RIVAL && !defeated() && state != State.STAGGER && !reactingToImpact(); }

        boolean insideCourierTerritory(float x, float z) {
            return courierTerritory == null || distance2(courierTerritory.x, courierTerritory.z, x, z)
                    < TerritorySystem.ACTIVE_RANGE * TerritorySystem.ACTIVE_RANGE;
        }

        boolean reactingToImpact() { return vehicleDuration > 0f; }

        private float nextFloat() {
            random ^= random << 13;
            random ^= random >>> 17;
            random ^= random << 5;
            return (random >>> 8) * 0x1.0p-24f;
        }
    }

    /** A dry footway clipped to the space between buildings, roads and water. */
    private static final class StreetRoute {
        final float[] points;
        final int seed, heightLinks;
        final float x, z;
        int actor = -1, resident;

        StreetRoute(float[] points, int index) {
            this(points, index, 0);
        }

        StreetRoute(float[] points, int index, int heightLinks) {
            this.points = points;
            this.heightLinks = heightLinks;
            resident = index % MAX_HUMANS;
            if (heightLinks != 0) {
                seed = 0;
                x = points[0];
                z = points[1];
                return;
            }
            float longest = -1f;
            int edge = 0;
            for (int i = 0; i < points.length - 2; i += 2) {
                float gap = distance2(points[i], points[i+1], points[i+2], points[i+3]);
                if (gap > longest) {
                    longest = gap;
                    edge = i;
                }
            }
            seed = edge;
            float fraction = (index & 1) == 0 ? .42f : .58f;
            x = points[edge] + fraction * (points[edge+2] - points[edge]);
            z = points[edge+1] + fraction * (points[edge+3] - points[edge+1]);
        }

        boolean hasHeightLink(int target) { return (heightLinks & 1 << (target / 2)) != 0; }

        boolean contains(float x, float z) {
            for (int i = 0; i < points.length - 2; i += 2) {
                float ax = points[i], az = points[i+1];
                float dx = points[i+2] - ax, dz = points[i+3] - az;
                float lengthSquared = dx*dx + dz*dz;
                float t = clampUnit(((x-ax)*dx + (z-az)*dz) / lengthSquared);
                if (distance2(x,z,ax + dx*t,az + dz*t) <= STREET_DRIFT * STREET_DRIFT) return true;
            }
            return false;
        }
    }

    /** A checked link between two supports. Only the downward link is ballistic. */
    private static final class HeightMove {
        final float startX, startY, startZ, endX, endY, endZ, duration, airDuration;
        final float load, launchSpeed, poseStart;
        final boolean drop, reachesDestination;
        float time;
        boolean backingOut;

        HeightMove(Actor a, float endX, float endY, float endZ) {
            this(a, endX, endY, endZ, endY < a.y, DESCENT_LOAD, DESCENT_SPEED, 0f, true);
        }

        HeightMove(Actor a, float endX, float endY, float endZ, boolean drop,
                   float load, float launchSpeed, float poseStart, boolean reachesDestination) {
            startX = a.x;
            startY = a.y;
            startZ = a.z;
            this.endX = endX;
            this.endY = endY;
            this.endZ = endZ;
            this.drop = drop;
            this.load = load;
            this.launchSpeed = launchSpeed;
            this.poseStart = poseStart;
            this.reachesDestination = reachesDestination;
            airDuration = drop
                    ? (launchSpeed + (float) Math.sqrt(launchSpeed * launchSpeed +
                    2f * JUMP_GRAVITY * (startY - endY))) / JUMP_GRAVITY
                    : 0f;
            duration = drop ? load + airDuration : Math.max(1.20f, (endY - startY) * 1.65f);
        }

        float travel(float t) {
            float progress = clampUnit(t / duration);
            return drop ? clampUnit((t - load) / airDuration)
                    : smooth(clampUnit((progress - .39f) / .49f));
        }

        float height(float t) {
            if (t >= duration) return endY;
            if (drop) {
                float airTime = Math.max(0f, t - load);
                return startY + (launchSpeed - .5f * JUMP_GRAVITY * airTime) * airTime;
            }
            float progress = t / duration;
            float lift = smooth(clampUnit((progress - .09f) / .30f));
            float settle = smooth(clampUnit((progress - .85f) / .15f));
            return startY + (endY + .065f - startY) * lift - .065f * settle;
        }

        float x(float t) { return startX + (endX - startX) * travel(t); }
        float z(float t) { return startZ + (endZ - startZ) * travel(t); }
        float verticalSpeed() { return launchSpeed - JUMP_GRAVITY * (time - load); }
    }

    static final class GuideView {
        final NpcNavigation.Destination destination;
        final String caption;
        final float markerX, markerZ;

        GuideView(NpcNavigation.Destination destination, int resident, boolean waiting, boolean arrived, boolean blocked) {
            this(destination, NpcDialogue.Actor.forIndex(resident).displayName()
                    + (arrived ? " у цели" : blocked ? " ждёт свободного прохода" : waiting ? " ждёт тебя" : " ведёт тебя")
                    + " · " + destination.label);
        }

        GuideView(NpcNavigation.Destination destination, String caption) {
            this(destination, caption, destination.x, destination.z);
        }

        GuideView(NpcNavigation.Destination destination, String caption, float markerX, float markerZ) {
            this.destination = destination;
            this.caption = caption;
            this.markerX = markerX;
            this.markerZ = markerZ;
        }
    }

    private static final class Guide {
        final Actor actor;
        final int id;
        final NpcNavigation.Destination destination;
        float[] points;
        final float startX, startZ;
        int next;
        float blocked, recoverIn, arrivalTime, pace = 1.32f;
        boolean waiting, arrived, delivered, obstructed;

        Guide(Actor actor, NpcNavigation.Destination destination, float[] points) {
            this.actor = actor;
            this.id = actor.id;
            this.destination = destination;
            this.points = points;
            startX = actor.x;
            startZ = actor.z;
        }
    }

    private static final class Gathering {
        final NpcNavigation.Destination target;
        final int[] invitees;
        int next, seat;
        float age, untilInvitation, assembled;
        int lastArrived = -1, lastWalking = -1;

        Gathering(NpcNavigation.Destination target, int[] invitees) {
            this.target = target;
            this.invitees = invitees;
        }
    }

    private static final class DailyWork {
        final NpcAgency.Action action;
        final Actor owner, neighbor;
        final int ownerId, neighborId;
        final NpcDailySite site;
        final float startX, startY, startZ, x, y, z;
        final float[] path;
        DailyStage stage = DailyStage.WALKING;
        int next;
        float age, blocked, away;

        DailyWork(NpcAgency.Action action, Actor owner, Actor neighbor, NpcDailySite site,
                  float x, float y, float z, float[] path) {
            this.action = action;
            this.owner = owner;
            this.neighbor = neighbor;
            ownerId = owner.id;
            neighborId = neighbor == null ? -1 : neighbor.id;
            this.site = site;
            startX = owner.x;
            startY = owner.y;
            startZ = owner.z;
            this.x = x;
            this.y = y;
            this.z = z;
            this.path = path;
        }
    }

    private final Environment environment;
    private final RideSystem rides;
    private NpcMobility mobility;
    private final NpcDailySite[] dailySites;
    private final Actor[] actors = new Actor[CAPACITY];
    private final World.Footprint carFootprint = new World.Footprint(), carSweep = new World.Footprint();
    private final World.Contact carContact = new World.Contact(), walkContact = new World.Contact();
    private final float[] carShiftX = new float[CAPACITY], carShiftZ = new float[CAPACITY];
    private int nextId, nextResident;
    private int noiseRevision, previousHalf;
    private float noiseX, noiseY, noiseZ, noiseRadius, noiseTime;
    private boolean previousHero, previousGrounded;
    private StreetRoute[] streets = new StreetRoute[0];
    private StreetRoute benchRoute;
    private NpcNavigation navigation;
    private Guide activeGuide;
    private Gathering gathering;
    private boolean guidePaused;
    private volatile GuideView guideView, gatheringView;
    private float streetRefresh;
    private int[] plazaResidents;
    private int residentMinute = 12 * 60;

    NpcSystem(Environment environment) {
        this(environment, null);
    }

    NpcSystem(Environment environment, RideSystem rides) {
        this(environment, rides, NpcDailySite.ALL);
    }

    NpcSystem(Environment environment, RideSystem rides, NpcDailySite[] dailySites) {
        this.environment = environment;
        this.rides = rides;
        this.dailySites = dailySites.clone();
        for (int i = 0; i < CAPACITY; i++) actors[i] = new Actor();
    }

    private RideSystem.Vehicle activeCar() {
        RideSystem.Vehicle active = rides == null ? null : rides.active;
        return active != null && active.kind == RideSystem.Kind.CAR ? active : null;
    }

    private boolean canOccupy(float x, float z, float radius, float floor) {
        if (!environment.canOccupy(x, z, radius, floor)) return false;
        RideSystem.Vehicle car = activeCar();
        if (car == null || Math.abs(floor - car.y) > VEHICLE_CONTACT_LEVEL) return true;
        car.placeChassis(carSweep, car.x, car.z, car.heading);
        return !carSweep.circleContact(x, z, radius, walkContact);
    }

    void loadStreetRoutes(InputStream source) throws IOException {
        DataInputStream in = new DataInputStream(source);
        if (in.readInt() != 0x4e505231) throw new IOException("Invalid NPR1 pedestrian routes");
        int count = in.readUnsignedShort();
        if (count == 0 || count > 2048) throw new IOException("Invalid pedestrian route count");
        StreetRoute[] routes = new StreetRoute[count];
        for (int index = 0; index < count; index++) {
            int size = in.readUnsignedByte();
            if (size < 2 || size > 64) throw new IOException("Invalid pedestrian route point count");
            float[] points = new float[size * 2];
            for (int i = 0; i < points.length; i++) {
                points[i] = in.readFloat();
                if (!finite(points[i])) throw new IOException("Invalid pedestrian route coordinate");
            }
            for (int i = 0; i < points.length - 2; i += 2) {
                float gap = distance2(points[i], points[i+1], points[i+2], points[i+3]);
                if (gap < .00000004f || gap > 58f * 58f) throw new IOException("Invalid pedestrian route segment");
            }
            routes[index] = new StreetRoute(points, index);
        }
        if (in.read() != -1) throw new IOException("Trailing pedestrian route data");
        for (Actor a : actors) if (a.street != null) {
            if (mobility != null) mobility.remove(a);
            interruptDailyWork(a, false);
            stopConversationMotion(a);
            a.id = -1;
            a.street = null;
        }
        streets = routes;
        benchRoute = new StreetRoute(BENCH_WALK, 2, (1 << 2) | (1 << 4));
        benchRoute.resident = NpcDialogue.Actor.LEV.ordinal();
        bindResidentRoutes(routes);
        float[][] paths = new float[routes.length][];
        for (int i = 0; i < routes.length; i++) paths[i] = routes[i].points;
        navigation = new NpcNavigation(environment, paths);
        streetRefresh = 0f;
    }

    private static void bindResidentRoutes(StreetRoute[] routes) {
        boolean[] assigned = new boolean[routes.length];
        for (int resident = 0; resident < MAX_HUMANS; resident++) {
            NpcResidents.Profile profile = NpcResidents.profile(resident);
            float best = 70f * 70f;
            int closest = -1;
            for (int i = 0; i < routes.length; i++) {
                StreetRoute route = routes[i];
                float gap = distance2(route.x, route.z, profile.homeX, profile.homeZ);
                if (!assigned[i] && gap < best) {
                    best = gap;
                    closest = i;
                }
            }
            if (closest >= 0) {
                assigned[closest] = true;
                routes[closest].resident = resident;
            }
        }
    }

    void updateResidentClock(int minute) { residentMinute = minute; }

    String currentActivity(Actor actor) {
        if (isGuiding(actor)) return "показывает Денису дорогу";
        if (actor.mobilityTrip != null) return actor.mobilityTrip.activity();
        DailyWork work = actor.dailyWork;
        if (work != null) {
            if (work.stage == DailyStage.RETURNING) return "возвращается к своему маршруту";
            switch (work.action) {
                case COFFEE: return actor.dailyClip == NpcDailyClip.COFFEE_SIP ? "пьёт кофе" : "подходит за кофе";
                case BENCH: return actor.dailyClip == NpcDailyClip.NONE ? "идёт к скамье" : "передыхает у скамьи";
                case PHONE: return "проверяет телефон";
                case STRETCH: return "остановился размяться";
                case MEET: return actor.dailyClip == NpcDailyClip.NONE ? "заметил соседа" : "здоровается с соседом";
                case READ_SIGN: return actor.dailyClip == NpcDailyClip.NONE ? "идёт к указателю" : "читает указатель";
                default: break;
            }
        }
        if (actor.activityLeft > 0f) {
            switch (actor.chosenActivity) {
                case APPROACH: return "подходит ближе к Денису";
                case HURRY: return "идёт быстрее по своим делам";
                case WAIT: return "решил остановиться и передохнуть";
                case LOOK_AROUND: return "остановился осмотреться";
                default: break;
            }
        }
        NpcResidents.Activity activity = actor.resident.at(residentMinute);
        if (actor.residentJogger() && actor.speed > 1.75f) return "бежит по району";
        return actor.speed > .25f ? activity.walking : activity.resting;
    }

    void enablePlazaCrowd() {
        if (plazaResidents != null) return;
        plazaResidents = new int[PLAZA_PEDESTRIANS.length];
        java.util.Arrays.fill(plazaResidents, -1);
    }

    /** Returns a stable ID, or -1 if the location or kind cannot be spawned. Heading zero faces -Z. */
    int spawn(Kind kind, float x, float z, float heading, int appearance) {
        return spawn(kind, x, z, heading, appearance, -1);
    }

    private int spawn(Kind kind, float x, float z, float heading, int appearance, int resident) {
        if (kind == null || kind == Kind.TRAFFIC || !finite(x) || !finite(z) || !finite(heading) || nextId < 0) return -1;
        int count = 0, occupiedPersonas = 0;
        Actor slot = null;
        for (int i = 0; i < TRAFFIC_FIRST; i++) {
            Actor actor = actors[i];
            if (actor.id < 0) {
                if (slot == null) slot = actor;
            } else if (actor.kind == kind) {
                count++;
                if (kind == Kind.HUMAN) occupiedPersonas |= 1 << actor.dialoguePersona;
            }
        }
        int limit = kind == Kind.STORY ? MAX_STORY : kind == Kind.HUMAN ? MAX_HUMANS : MAX_COURIERS;
        if (slot == null || count >= limit) return -1;
        if (resident >= 0 && (occupiedPersonas & (1 << resident)) != 0) return -1;
        float y = environment.floor(x, z);
        if (!finite(y) || !canOccupy(x, z, RADIUS, y) || occupied(null, x, y, z, RADIUS)) return -1;

        if (mobility != null) mobility.remove(slot);
        detachMotorcycleRider(slot);
        interruptDailyWork(slot, false);
        slot.id = nextId++;
        slot.kind = kind;
        if (kind == Kind.HUMAN) {
            if (resident < 0) {
                resident = nextResident;
                while ((occupiedPersonas & (1 << resident)) != 0) resident = (resident + 1) % MAX_HUMANS;
                nextResident = (resident + 1) % MAX_HUMANS;
            }
            slot.dialoguePersona = resident;
            slot.resident = NpcResidents.profile(resident);
        }
        slot.street = null;
        slot.streamedResident = false;
        slot.returnFromGuide = slot.meetingWalk = null;
        slot.chosenActivity = NpcAgency.Action.ROUTE;
        slot.activityLeft = 0f;
        slot.dailyWork = null;
        slot.dailyClip = NpcDailyClip.NONE;
        slot.dailyClipTime = slot.dailyCooldown = 0f;
        slot.onOuting = slot.outingHeld = false;
        slot.outingDance = slot.outingPitch = slot.outingLift = 0f;
        slot.mobilityCooldown = 0f;
        slot.courierTerritory = null;
        slot.courierPath = null;
        slot.appearance = appearance;
        slot.x = slot.homeX = slot.goalX = x;
        slot.z = slot.homeZ = slot.goalZ = z;
        slot.y = y;
        slot.heading = wrapAngle(heading);
        slot.random = (slot.id * 0x9e3779b9 + 0x64b41d67) ^ appearance;
        if (slot.random == 0) slot.random = 1;
        slot.phase = slot.nextFloat();
        slot.elapsed = 10f * slot.nextFloat();
        slot.speed = slot.swing = slot.aggression = slot.running = slot.lookYaw = 0f;
        slot.onBicycle = false;
        slot.unseen = 10f;
        slot.detourTime = slot.stalled = slot.retrySight = slot.detourRetry = 0f;
        slot.progressX = x;
        slot.progressZ = z;
        slot.closest = Float.POSITIVE_INFINITY;
        slot.detourSide = (slot.id & 1) == 0 ? 1 : -1;
        slot.scanning = slot.relocated = slot.replacedByImpact = false;
        slot.lastHeard = noiseRevision;
        slot.recoil = slot.fall = slot.kneel = slot.impactX = slot.impactZ = 0f;
        slot.fallExtent = 1f;
        slot.vehicleDuration = 0f;
        slot.vehicleReturning = false;
        slot.heightMove = null;
        slot.descentRecovery = 0f;
        stopConversationMotion(slot);
        slot.startle = slot.guard = slot.dangerMissing = slot.attackPose = 0f;
        slot.storyDance = slot.storyCrouch = slot.storyCheer = slot.storyGrapple = 0f;
        slot.storySpectator = -1;
        slot.storyDog = slot.storyDogMounted = slot.storyOnMark = false;
        slot.storyAsleep = false;
        slot.storyDogScale = 1f;
        slot.storyDogAir = slot.storyDogCarry = 0f;
        if (slot.ragdoll != null) slot.ragdoll.stop();
        slot.health = kind == Kind.HUMAN ? SURVIVOR_HEALTH : 0;
        slot.targetId = slot.blockedTargetId = NO_TARGET;
        slot.dangerId = -1;
        slot.visibleDangers = 0;
        slot.stepClearance = 1f;
        slot.shortStep = slot.protectedGoal = slot.sheltered = false;
        slot.cue = Cue.NONE;
        slot.cueRevision = 0;
        slot.cueAge = 0f;
        slot.senseIn = slot.nextFloat() * .17f;
        slot.pace = 1.18f + ((appearance & 3) * .22f) + slot.nextFloat() * .12f;
        slot.contactsLeft = kind == Kind.RIVAL ? 2 : 0;
        slot.state = kind == Kind.RIVAL ? State.LURK : State.PAUSE;
        slot.timer = .32f + slot.nextFloat() * .73f;
        return slot.id;
    }

    void clearRivals() {
        for (Actor actor : actors) if (actor.kind == Kind.RIVAL) actor.id = -1;
    }

    void removeRival(int id) {
        Actor actor = find(id);
        if (actor != null && actor.kind == Kind.RIVAL) actor.id = -1;
    }

    void assignCourier(int id, TerritorySystem.Site territory, float[] path, int start) {
        Actor actor = find(id);
        actor.courierTerritory = territory;
        actor.courierPath = path;
        actor.patrolStart = start;
        resetPatrol(actor);
    }

    Actor actorAt(int slot) {
        Actor actor = actors[slot];
        return actor.id >= 0 && !actor.replacedByImpact ? actor : null;
    }

    Actor find(int id) {
        if (id >= 0) for (Actor a : actors) if (a.id == id) return a;
        return null;
    }

    void removeStoryActor(int id) {
        Actor actor = find(id);
        if (actor != null && actor.kind == Kind.STORY) actor.id = -1;
    }

    boolean storyActorInReach(Actor actor, Runner runner, float range) {
        return actor != null && actor.kind == Kind.STORY && !actor.storyAsleep && !actor.reactingToImpact()
                && Math.abs(actor.y - runner.y) <= .45f &&
                distance2(actor.x, actor.z, runner.x, runner.z) <= range * range &&
                environment.lineClear(runner.x, runner.y + 1.2f, runner.z, actor.x, actor.y + 1.2f, actor.z);
    }

    void faceStoryActor(Actor actor, Runner runner) {
        actor.heading = bearing(runner.x - actor.x, runner.z - actor.z);
    }

    boolean moveStoryActor(Actor actor, float x, float z, float pace, float dt, Runner runner) {
        if (actor.reactingToImpact()) return false;
        actor.vehicleReturning = false;
        float dx = x - actor.x, dz = z - actor.z;
        float remaining = (float) Math.hypot(dx, dz);
        if (remaining <= .14f) {
            actor.speed = 0f;
            return true;
        }
        if (dt > 0f) {
            float direction = bearing(dx, dz);
            turn(actor, direction, 8f * dt);
            if (!advance(actor, dt, pace, remaining, direction, runner.x, runner.y, runner.z) && actor.storyDog) {
                for (float angle : DETOUR_ANGLES) {
                    if (advance(actor, dt, pace, remaining, direction + angle, runner.x, runner.y, runner.z)
                            || advance(actor, dt, pace, remaining, direction - angle, runner.x, runner.y, runner.z)) break;
                }
            }
        }
        return false;
    }

    void stopStoryActor(Actor actor) {
        if (!actor.vehicleReturning) actor.speed = 0f;
    }

    boolean placeStoryActor(Actor actor, float x, float z, float heading) {
        if (actor == null || actor.kind != Kind.STORY || actor.reactingToImpact()) return false;
        float y = environment.floor(x, z);
        if (!finite(y) || !canOccupy(x, z, RADIUS, y) || occupied(actor, x, y, z, RADIUS)) return false;
        actor.x = actor.homeX = actor.goalX = x;
        actor.z = actor.homeZ = actor.goalZ = z;
        actor.y = y;
        actor.heading = wrapAngle(heading);
        actor.speed = actor.swing = actor.running = 0f;
        actor.vehicleReturning = false;
        return true;
    }

    void attachMotorcycleRider(Actor actor, RideSystem.Vehicle bike) {
        if (bike.kind != RideSystem.Kind.MOTORCYCLE || actor.mountedMotorcycle == bike) return;
        detachMotorcycleRider(actor);
        actor.mountedMotorcycle = bike;
        bike.motorcycleRider = (nx, nz, vx, vz, strength) -> ejectMotorcycleRider(actor, bike, nx, nz, vx, vz, strength);
    }

    Actor createTrafficRider(int index, int appearance) {
        Actor actor = actors[TRAFFIC_FIRST + index];
        actor.id = nextId++;
        actor.kind = Kind.TRAFFIC;
        actor.state = State.PAUSE;
        actor.appearance = appearance;
        actor.onBicycle = true;
        return actor;
    }

    void mountTrafficRider(Actor actor, RideSystem.Vehicle bike) {
        actor.onBicycle = true;
        actor.x = bike.x;
        actor.y = bike.y;
        actor.z = bike.z;
        actor.heading = bike.heading;
        attachMotorcycleRider(actor, bike);
    }

    static void detachMotorcycleRider(Actor actor) {
        if (actor.mountedMotorcycle == null) return;
        actor.mountedMotorcycle.motorcycleRider = null;
        actor.mountedMotorcycle = null;
    }

    void leaveBicycle(Actor a, float x, float y, float z, float heading, boolean pursue, float heroX, float heroZ) {
        a.onBicycle = false;
        if (a.ragdoll != null && a.ragdoll.active()) {
            a.ragdoll.translate(x - a.x, y - a.y, z - a.z);
            a.recoveryX = x;
            a.recoveryZ = z;
        }
        a.x = x;
        a.y = y;
        a.z = z;
        a.heading = heading;
        a.speed = a.swing = a.running = 0f;
        if (a.reactingToImpact()) a.vehicleFloor = y;
        if (a.courierTerritory != null) {
            // An assigned rider regroups where it parked after covering its route.
            a.homeX = x;
            a.homeZ = z;
        }
        if (pursue && a.canRide()) {
            a.targetId = HERO_TARGET;
            a.goalX = heroX;
            a.goalZ = heroZ;
            a.unseen = a.senseIn = 0f;
            alert(a);
        }
    }

    /** Renew this while a local conversation is usable. The original patrol resumes when it expires. */
    void focusConversation(Actor actor, float heroX, float heroZ) {
        if (actor == null || !canConverseMotion(actor) || find(actor.id) != actor ||
                !finite(heroX) || !finite(heroZ) ||
                distance2(actor.x, actor.z, heroX, heroZ) > CONVERSATION_RANGE * CONVERSATION_RANGE) return;
        actor.conversationX = heroX;
        actor.conversationZ = heroZ;
        actor.conversationTime = CONVERSATION_LINGER;
        if (!isGuiding(actor) && actor.dailyWork == null
                && actor.socialMotion != SocialMotion.GIVE_SPACE && actor.socialMotion != SocialMotion.FLEE)
            actor.speed = 0f;
    }

    float[] routeForGuide(Actor actor, NpcNavigation.Destination destination) {
        if (actor == null || destination == null || !canConverseMotion(actor)) return null;
        float[] route = guideNavigation().route(actor.x, actor.y, actor.z, destination);
        if (route == null) return null;
        float radius = destination.approachRadius;
        if (occupied(actor, destination.x, destination.y, destination.z, RADIUS)) radius = Math.max(radius, .98f);
        if (radius <= 0f) return route;
        float[] approach = stopShortOfMarker(actor, route, destination, radius);
        return approach == null ? stopShortOfMarker(actor, route, destination, radius + .25f) : approach;
    }

    private NpcNavigation guideNavigation() {
        if (navigation == null) navigation = new NpcNavigation(environment, new float[0][]);
        return navigation;
    }

    /** Shorten the verified walk to the edge of the marker's approach area. */
    private float[] stopShortOfMarker(Actor actor, float[] route, NpcNavigation.Destination marker, float radius) {
        float reach = radius * radius;
        float fromX = actor.x, fromZ = actor.z;
        if (Math.abs(actor.y - marker.y) <= .30f && distance2(fromX, fromZ, marker.x, marker.z) <= reach
                && environment.lineClear(fromX, actor.y + 1.20f, fromZ, marker.x, marker.y + 1.20f, marker.z))
            return new float[]{fromX, fromZ};
        for (int at = 0; at + 1 < route.length; at += 2) {
            float toX = route[at], toZ = route[at + 1];
            if (distance2(toX, toZ, marker.x, marker.z) <= reach) {
                if (distance2(fromX, fromZ, marker.x, marker.z) < reach) return null;
                float low = 0f, high = 1f;
                for (int i = 0; i < 11; i++) {
                    float t = (low + high) * .5f;
                    if (distance2(fromX + (toX - fromX) * t, fromZ + (toZ - fromZ) * t, marker.x, marker.z) > reach)
                        low = t;
                    else high = t;
                }
                float x = fromX + (toX - fromX) * low, z = fromZ + (toZ - fromZ) * low;
                float y = environment.bodyFloor(x, z, marker.y + .26f, RADIUS);
                if (!finite(y) || Math.abs(y - marker.y) > .32f || !canOccupy(x, z, RADIUS, y)
                        || occupied(actor, x, y, z, RADIUS)
                        || !environment.lineClear(x, y + 1.20f, z, marker.x, marker.y + 1.20f, marker.z)) return null;
                float[] shortRoute = Arrays.copyOf(route, at + 2);
                shortRoute[at] = x;
                shortRoute[at + 1] = z;
                return shortRoute;
            }
            fromX = toX;
            fromZ = toZ;
        }
        return null;
    }

    boolean startGuide(Actor actor, NpcNavigation.Destination destination, float[] route, float heroX, float heroZ) {
        if (actor == null || destination == null || route == null || route.length < 2 || (route.length & 1) != 0
                || playerTravelling()
                || find(actor.id) != actor || actor.mood != NpcAgent.Mood.CALM || !canConverseMotion(actor)
                || distance2(actor.x, actor.z, heroX, heroZ) > CONVERSATION_RANGE * CONVERSATION_RANGE) return false;
        checkNearbyDanger(actor);
        if (!canConverseMotion(actor) || actor.conversationJump != ConversationJump.NONE
                || !finite(guideNavigation().passageFloor(actor.x, actor.y, actor.z, route[0], route[1], null))) return false;
        stopGuide();
        interruptDailyWork(actor, false);
        cancelGesture(actor);
        activeGuide = new Guide(actor, destination, route);
        actor.returnFromGuide = actor.meetingWalk = null;
        guideView = new GuideView(destination, actor.dialoguePersona, false, false, false);
        return true;
    }

    GuideView guidance() {
        GuideView drive = mobility == null ? null : mobility.guidance();
        return drive != null ? drive : guideView != null ? guideView : gatheringView;
    }

    Actor guideListener() { return activeGuide == null ? null : activeGuide.actor; }

    boolean playerTravelling() { return activeGuide != null && !activeGuide.delivered || driveListener() != null; }

    NpcNavigation.Destination travelDestination(Actor actor) {
        if (isGuiding(actor) && !activeGuide.delivered) return activeGuide.destination;
        NpcMobility.Trip trip = actor == null ? null : actor.mobilityTrip;
        return trip == null || trip.stoppedByPlayer ? null : trip.destination;
    }

    boolean startOutingWalk(Actor actor, NpcNavigation.Destination target, float[] route,
                            float heroX, float heroZ, boolean jogging) {
        if (!startGuide(actor, target, route, heroX, heroZ)) return false;
        actor.onOuting = true;
        if (jogging) activeGuide.pace = 2.45f;
        return true;
    }

    boolean outingWalking(Actor actor) { return isGuiding(actor); }

    boolean outingArrived(Actor actor) { return isGuiding(actor) && activeGuide.arrived; }

    void holdOuting(Actor actor) {
        if (isGuiding(actor)) {
            activeGuide = null;
            guideView = null;
        }
        actor.returnFromGuide = null;
        actor.outingHeld = true;
        actor.speed = 0f;
    }

    void finishOuting(Actor actor) {
        if (isGuiding(actor)) stopGuide();
        actor.onOuting = actor.outingHeld = false;
        actor.outingDance = actor.outingPitch = actor.outingLift = 0f;
        actor.dailyClip = NpcDailyClip.NONE;
        actor.dailyClipTime = 0f;
        if (actor.readyToTalk() && actor.mood == NpcAgent.Mood.CALM) pause(actor, .8f);
    }

    boolean canGatherResidents(Actor host, NpcNavigation.Destination destination) {
        if (host == null || destination == null || !canConverseMotion(host) || host.mood != NpcAgent.Mood.CALM) return false;
        for (int i = 0; i < MAX_HUMANS; i++) if (canJoinGathering(actors[i])) return true;
        return false;
    }

    boolean gatherResidents(Actor host, NpcNavigation.Destination destination) {
        if (!canGatherResidents(host, destination)) return false;
        int[] invitees = new int[MAX_HUMANS];
        int count = 0;
        for (int i = 0; i < MAX_HUMANS; i++) {
            Actor resident = actors[i];
            if (canJoinGathering(resident)) invitees[count++] = resident.id;
        }
        Gathering next = new Gathering(destination, Arrays.copyOf(invitees, count));
        while (next.next < count) {
            Actor resident = find(next.invitees[next.next++]);
            Guide walk = planMeetingSeat(next, resident);
            if (walk == null) continue;
            finishGathering();
            gathering = next;
            resident.meetingWalk = walk;
            return true;
        }
        return false;
    }

    private boolean canJoinGathering(Actor resident) {
        return resident != null && resident.livingHuman() && canConverseMotion(resident) && !isGuiding(resident)
                && resident.mood == NpcAgent.Mood.CALM && resident.dailyWork == null
                && resident.conversationJump == ConversationJump.NONE && resident.heightMove == null;
    }

    private Guide planMeetingSeat(Gathering meeting, Actor resident) {
        if (!canJoinGathering(resident)) return null;
        NpcNavigation.Destination target = meeting.target;
        int probes = 0;
        for (int slot = meeting.seat; slot < meeting.seat + 16 && probes < 2; slot++) {
            float angle = (slot % 12) * (2f * PI / 12f);
            float radius = Math.max(1.4f, Math.min(2.6f, target.approachRadius)) + .85f * (slot / 12);
            float x = target.x + cosine(angle) * radius, z = target.z + sine(angle) * radius;
            float y = environment.bodyFloor(x, z, target.y + .26f, RADIUS);
            if (!finite(y) || Math.abs(y - target.y) > .36f || !canOccupy(x, z, RADIUS, y)
                    || occupied(resident, x, y, z, RADIUS)
                    || !environment.lineClear(x, y + 1.2f, z, target.x, target.y + 1.2f, target.z)) continue;
            NpcNavigation.Destination seat = new NpcNavigation.Destination(target.label, x, y, z);
            probes++;
            float[] route = routeForGuide(resident, seat);
            if (route == null || route.length == 0) continue;
            meeting.seat = slot + 1;
            return new Guide(resident, seat, route);
        }
        return null;
    }

    private void updateGathering(float dt) {
        Gathering meeting = gathering;
        if (meeting == null) return;
        meeting.age += dt;
        if (meeting.next < meeting.invitees.length && (meeting.untilInvitation -= dt) <= 0f) {
            meeting.untilInvitation = .40f;
            Actor resident = find(meeting.invitees[meeting.next++]);
            Guide walk = planMeetingSeat(meeting, resident);
            if (walk != null) resident.meetingWalk = walk;
        }
        int arrived = 0, walking = 0;
        for (int id : meeting.invitees) {
            Actor resident = find(id);
            if (resident != null && resident.meetingWalk != null) {
                if (resident.meetingWalk.arrived) arrived++;
                else walking++;
            }
        }
        if (meeting.next == meeting.invitees.length && walking == 0) {
            meeting.assembled += dt;
            if (arrived == 0 || meeting.assembled >= 45f) {
                finishGathering();
                return;
            }
        }
        if (meeting.age >= 420f) {
            finishGathering();
            return;
        }
        if (arrived != meeting.lastArrived || walking != meeting.lastWalking) {
            meeting.lastArrived = arrived;
            meeting.lastWalking = walking;
            gatheringView = new GuideView(meeting.target, "Встреча · " + meeting.target.label + " · пришли " + arrived);
        }
    }

    private void finishGathering() {
        if (gathering == null) return;
        for (int id : gathering.invitees) {
            Actor resident = find(id);
            if (resident == null || resident.meetingWalk == null) continue;
            resident.meetingWalk = null;
            if (resident.readyToTalk()) pause(resident, .5f);
        }
        gathering = null;
        gatheringView = null;
    }

    private boolean tickMeetingWalk(Actor resident, float dt, float heroX, float heroY, float heroZ) {
        Guide walk = resident.meetingWalk;
        if (gathering == null || walk == null || !canJoinGathering(resident)) return false;
        if (walk.arrived) {
            resident.speed = 0f;
            turn(resident, bearing(gathering.target.x - resident.x, gathering.target.z - resident.z), 2.2f * dt);
            return true;
        }
        return advanceGuide(walk, dt, heroX, heroY, heroZ);
    }

    void setMobility(NpcMobility system) { mobility = system; }

    Actor driveListener() { return mobility == null ? null : mobility.driver(); }

    boolean canDriveTo(Actor actor, NpcNavigation.Destination dest, float x, float y, float z) {
        return mobility != null && !playerTravelling() && dest != null && mobility.canOfferRide(actor, dest, x, y, z);
    }

    boolean startDriveTo(Actor actor, NpcNavigation.Destination dest, float x, float y, float z) {
        return mobility != null && !playerTravelling() && dest != null && mobility.startRideWithPlayer(actor, dest, x, y, z);
    }

    boolean stopDriveFor(Actor actor) { return mobility != null && mobility.requestStop(actor); }

    EnumSet<NpcAgency.Action> mobilityOptions(Actor actor) {
        if (mobility == null || !readyForMobility(actor)) return EnumSet.noneOf(NpcAgency.Action.class);
        return mobility.options(actor);
    }

    boolean readyForMobility(Actor actor) {
        return readyForPassengerPickup(actor) && actor.dailyWork == null && actor.returnFromGuide == null
                && !actor.onOuting && !isGuiding(actor) && actor.mobilityCooldown <= 0f;
    }

    boolean readyForPassengerPickup(Actor actor) {
        return actor != null && find(actor.id) == actor && canConverseMotion(actor) && actor.mood == NpcAgent.Mood.CALM
                && actor.conversationJump == ConversationJump.NONE && actor.socialMotion == SocialMotion.NONE;
    }

    boolean canContinueMobileWalk(Actor actor) {
        return actor.mood == NpcAgent.Mood.CALM && actor.readyToTalk() && !actor.onBicycle
                && !actor.storyOnMark && !actor.vehicleReturning && actor.kneel == 0f && actor.fall == 0f;
    }

    float[] mobilityPath(Actor actor, float x, float y, float z) {
        if (dailyLinkClear(actor, actor.x, actor.y, actor.z, x, y, z)) return new float[]{x, z};
        if (navigation == null) return null;
        return navigation.route(actor.x, actor.y, actor.z, new NpcNavigation.Destination("", x, y, z),
                (px, py, pz) -> dailyWalkVolumeClear(px, py, pz) && !occupied(actor, px, py, pz, RADIUS));
    }

    void beginMobility(Actor actor, NpcMobility.Trip trip) {
        if (trip.withPlayer()) {
            interruptDailyWork(actor, true);
            stopGuideFor(actor);
            actor.returnFromGuide = null;
        }
        stopConversationMotion(actor);
        actor.chosenActivity = NpcAgency.Action.ROUTE;
        actor.activityLeft = actor.speed = 0f;
        actor.mobilityTrip = trip;
    }

    boolean mobilityWalkStep(Actor a, float x, float z, float dt, Runner hero) {
        float dx = x - a.x, dz = z - a.z;
        float distance = (float)Math.hypot(dx, dz), heading = bearing(dx, dz);
        if (turn(a, heading, 5.8f * dt) > .26f) {
            a.speed = 0f;
            return true;
        }
        return advance(a, dt, Math.min(1.42f, .32f + distance * 2.6f),
                distance, heading, hero.x, hero.y, hero.z);
    }

    boolean mobilityStandingClear(Actor actor, float x, float y, float z) {
        return finite(y) && canOccupy(x, z, RADIUS, y) && !occupied(actor, x, y, z, RADIUS)
                && dailyWalkVolumeClear(x, y, z);
    }

    void endMobility(Actor actor, boolean resume, boolean newPatrol) {
        if (actor.residentRide == actor.mountedMotorcycle) detachMotorcycleRider(actor);
        actor.mobilityTrip = null;
        actor.residentRide = null;
        actor.residentWater = null;
        actor.residentWaterRunner = null;
        actor.mobilityCooldown = 44f;
        if (!resume || !actor.livingHuman()) return;
        if (newPatrol && actor.street != null && !actor.street.contains(actor.x, actor.z)) {
            actor.street.actor = -1;
            actor.street = null;
        }
        if (actor.street == null) {
            actor.homeX = actor.x;
            actor.homeZ = actor.z;
        }
        pause(actor, .44f);
    }

    boolean canActAroundPlayer(Actor actor, float x, float y, float z) {
        return canConverseMotion(actor) && actor.mood == NpcAgent.Mood.CALM && !actor.onOuting && !isGuiding(actor)
                && actor.meetingWalk == null && actor.returnFromGuide == null && actor.dailyWork == null && actor.conversationJump == ConversationJump.NONE
                && Math.abs(y - actor.y) <= CONVERSATION_LEVEL
                && environment.lineClear(actor.x, actor.y + 1.24f, actor.z, x, y + 1.24f, z);
    }

    boolean canApproachForAgency(Actor actor, float heroX, float heroZ) {
        float dx = heroX - actor.x, dz = heroZ - actor.z;
        float distance = (float) Math.hypot(dx, dz);
        if (distance < 2.1f || distance > 6f) return false;
        float move = 1f - 1.72f / distance;
        return walkablePath(actor, actor.x + dx * move, actor.z + dz * move);
    }

    void applyAgencyDecision(Actor actor, NpcAgency.Action action, float heroX, float heroZ) {
        if (actor == null || action == null || actor.dailyWork != null || actor.mobilityTrip != null) return;
        if (NpcMobility.supports(action)) {
            if (mobility != null && readyForMobility(actor)) mobility.startAutonomous(actor, action, heroX, heroZ);
            return;
        }
        if (action.daily) {
            startDailyWork(actor, action, heroX, heroZ);
            return;
        }
        if (action == NpcAgency.Action.APPROACH) {
            if (!canApproachForAgency(actor, heroX, heroZ)) return;
            float dx = heroX - actor.x, dz = heroZ - actor.z;
            float move = 1f - 1.72f / (float) Math.hypot(dx, dz);
            actor.activityX = actor.x + dx * move;
            actor.activityZ = actor.z + dz * move;
        }
        actor.chosenActivity = action;
        switch (action) {
            case HURRY: actor.activityLeft = 28f; break;
            case WAIT: actor.activityLeft = 6.5f; break;
            case LOOK_AROUND: actor.activityLeft = 4.6f; break;
            case APPROACH: actor.activityLeft = 5f; break;
            default: actor.activityLeft = 0f;
        }
    }

    EnumSet<NpcAgency.Action> dailyOptions(Actor actor) {
        EnumSet<NpcAgency.Action> options = EnumSet.noneOf(NpcAgency.Action.class);
        if (!canStartDailyWork(actor)) return options;
        for (NpcAgency.Action action : NpcAgency.Action.values()) {
            if (action.daily && planDailyWork(actor, action) != null) options.add(action);
        }
        return options;
    }

    private boolean canStartDailyWork(Actor actor) {
        return actor != null && find(actor.id) == actor && canContinueDailyWork(actor)
                && actor.dailyWork == null && actor.dailyCooldown == 0f && actor.returnFromGuide == null
                && actor.conversationTime <= 0f && actor.gesture == NpcAgent.Gesture.NONE && finite(standingFloor(actor));
    }

    private boolean canContinueDailyWork(Actor actor) {
        return canConverseMotion(actor) && !isGuiding(actor) && actor.meetingWalk == null && actor.mood == NpcAgent.Mood.CALM
                && actor.conversationJump == ConversationJump.NONE && actor.socialMotion == SocialMotion.NONE;
    }

    private void startDailyWork(Actor actor, NpcAgency.Action action, float heroX, float heroZ) {
        if (!canStartDailyWork(actor) || !finite(heroX) || !finite(heroZ)
                || distance2(actor.x, actor.z, heroX, heroZ) > DAILY_RANGE * DAILY_RANGE) return;
        checkNearbyDanger(actor);
        if (!canStartDailyWork(actor)) return;
        DailyWork work = planDailyWork(actor, action);
        if (work == null) return;
        if (work.neighbor != null) {
            checkNearbyDanger(work.neighbor);
            if (!canStartDailyWork(work.neighbor)) return;
            reserveDailyWork(work.neighbor, work);
        }
        reserveDailyWork(actor, work);
    }

    private static void reserveDailyWork(Actor actor, DailyWork work) {
        actor.dailyWork = work;
        actor.activityLeft = 0f;
        actor.speed = 0f;
    }

    private boolean dailyWindow(NpcAgency.Action action) {
        int minute = Math.floorMod(residentMinute, 24 * 60);
        if (action == NpcAgency.Action.PHONE) return true;
        if (action == NpcAgency.Action.COFFEE) return minute >= 7 * 60 && minute < 20 * 60;
        return minute >= 6 * 60 && minute < 22 * 60;
    }

    private DailyWork planDailyWork(Actor actor, NpcAgency.Action action) {
        if (!dailyWindow(action)) return null;
        switch (action) {
            case PHONE: case STRETCH:
                return dailyPoseClear(actor, actor.x, actor.y, actor.z, action)
                        ? new DailyWork(action, actor, null, null, actor.x, actor.y, actor.z, new float[0]) : null;
            case MEET: return planNeighborMeeting(actor);
            case COFFEE: return planSiteVisit(actor, action, NpcDailySite.Kind.COFFEE);
            case BENCH: return planSiteVisit(actor, action, NpcDailySite.Kind.BENCH);
            case READ_SIGN: return planSiteVisit(actor, action, NpcDailySite.Kind.SIGN);
            default: return null;
        }
    }

    private DailyWork planSiteVisit(Actor actor, NpcAgency.Action action, NpcDailySite.Kind kind) {
        DailyWork nearest = null;
        float best = DAILY_RANGE * DAILY_RANGE;
        for (NpcDailySite site : dailySites) {
            float distance = distance2(actor.x, actor.z, site.x, site.z);
            if (site.kind != kind || distance >= best || Math.abs(site.y - actor.y) > CONVERSATION_LEVEL
                    || siteReserved(site) || !dailyPoseClear(actor, site.x, site.y, site.z, action)) continue;
            float[] path = site.kind == NpcDailySite.Kind.BENCH ? dailyBenchPath(actor, site)
                    : dailyPath(actor, site.label, site.x, site.y, site.z);
            if (path == null) continue;
            nearest = new DailyWork(action, actor, null, site, site.x, site.y, site.z, path);
            best = distance;
        }
        return nearest;
    }

    private boolean siteReserved(NpcDailySite site) {
        for (Actor other : actors) {
            DailyWork work = other.dailyWork;
            if (work != null && work.owner == other && work.ownerId == other.id && work.site == site
                    && work.stage != DailyStage.RETURNING) return true;
        }
        return false;
    }

    private DailyWork planNeighborMeeting(Actor actor) {
        DailyWork nearest = null;
        float best = 6.5f * 6.5f;
        for (Actor other : actors) {
            float gap = distance2(actor.x, actor.z, other.x, other.z);
            if (other == actor || other.dialoguePersona == actor.dialoguePersona || gap >= best || gap < .001f
                    || Math.abs(actor.y - other.y) > CONVERSATION_LEVEL || other.activityLeft > 0f || !canStartDailyWork(other)
                    || !dailyPoseClear(other, other.x, other.y, other.z, NpcAgency.Action.MEET)
                    || !environment.lineClear(actor.x, actor.y + 1.24f, actor.z, other.x, other.y + 1.24f, other.z)) continue;
            float ratio = 1f - 1.12f / (float) Math.sqrt(gap);
            float x = actor.x + (other.x - actor.x) * ratio;
            float z = actor.z + (other.z - actor.z) * ratio;
            float y = environment.bodyFloor(x, z, actor.y + .18f, RADIUS);
            if (!dailyPoseClear(actor, x, y, z, NpcAgency.Action.MEET)) continue;
            float[] path = dailyPath(actor, "сосед", x, y, z);
            if (path == null) continue;
            nearest = new DailyWork(NpcAgency.Action.MEET, actor, other, null, x, y, z, path);
            best = gap;
        }
        return nearest;
    }

    private boolean dailyPoseClear(Actor actor, float x, float y, float z, NpcAgency.Action action) {
        if (!finite(y) || !closeLevel(environment.bodyFloor(x, z, y + .055f, RADIUS), y)
                || !canOccupy(x, z, RADIUS, y) || occupied(actor, x, y, z, RADIUS)) return false;
        if (action == NpcAgency.Action.BENCH) {
            return dailyWalkVolumeClear(x, y, z) && environment.bodyClear(x, y + .33f, z, .28f);
        }
        if (!bodyVolumeClear(x, y, z)) return false;
        if (action == NpcAgency.Action.STRETCH) {
            return environment.bodyClear(x, y + 1.48f, z, .69f)
                    && environment.bodyClear(x, y + 1.92f, z, .44f);
        }
        return action != NpcAgency.Action.MEET || environment.bodyClear(x, y + 1.26f, z, .56f);
    }

    private float[] dailyBenchPath(Actor actor, NpcDailySite site) {
        if (dailyLinkClear(actor, actor.x, actor.y, actor.z, site.x, site.y, site.z)) return new float[]{site.x, site.z};
        // The seat often hides its standing anchor from an approach on the sidewalk behind it.
        float frontX = site.x + 1.25f * sine(site.heading), frontZ = site.z - 1.25f * cosine(site.heading);
        float frontY = environment.bodyFloor(frontX, frontZ, site.y + .18f, RADIUS);
        if (!finite(frontY) || !dailyLinkClear(actor, frontX, frontY, frontZ, site.x, site.y, site.z)) return null;
        float[] approach = dailyPath(actor, site.label, frontX, frontY, frontZ);
        if (approach == null) {
            float sideX = cosine(site.heading), sideZ = sine(site.heading);
            float near = Math.copySign(1.45f, (actor.x - site.x) * sideX + (actor.z - site.z) * sideZ);
            approach = dailyBenchSide(actor, site.label, frontX, frontY, frontZ, sideX * near, sideZ * near);
            if (approach == null) approach = dailyBenchSide(actor, site.label, frontX, frontY, frontZ, -sideX * near, -sideZ * near);
        }
        return approach == null ? null : appendWaypoint(approach, site.x, site.z);
    }

    private float[] dailyBenchSide(Actor actor, String label, float frontX, float frontY, float frontZ, float dx, float dz) {
        float x = frontX + dx, z = frontZ + dz;
        float y = environment.bodyFloor(x, z, frontY + .18f, RADIUS);
        if (!finite(y) || !dailyLinkClear(actor, x, y, z, frontX, frontY, frontZ)) return null;
        float[] path = dailyPath(actor, label, x, y, z);
        return path == null ? null : appendWaypoint(path, frontX, frontZ);
    }

    private static float[] appendWaypoint(float[] path, float x, float z) {
        float[] extended = java.util.Arrays.copyOf(path, path.length + 2);
        extended[path.length] = x;
        extended[path.length + 1] = z;
        return extended;
    }

    private float[] dailyPath(Actor actor, String label, float x, float y, float z) {
        if (dailyLinkClear(actor, actor.x, actor.y, actor.z, x, y, z)) return new float[]{x, z};
        if (navigation == null) return null;
        float[] path = navigation.route(actor.x, actor.y, actor.z, new NpcNavigation.Destination(label, x, y, z));
        if (path == null || path.length > 24) return null;
        float px = actor.x, py = actor.y, pz = actor.z, travel = 0f;
        for (int i = 0; i < path.length; i += 2) {
            float tx = path[i], tz = path[i + 1];
            travel += (float) Math.hypot(tx - px, tz - pz);
            if (travel > DAILY_ROUTE_LIMIT) return null;
            py = dailyLegFloor(actor, px, py, pz, tx, tz);
            if (!finite(py)) return null;
            px = tx;
            pz = tz;
        }
        return Math.abs(py - y) <= DAILY_SITE_TOLERANCE ? path : null;
    }

    private boolean dailyLinkClear(Actor actor, float x, float y, float z, float tx, float ty, float tz) {
        return environment.lineClear(x, y + 1f, z, tx, ty + 1f, tz)
                && Math.abs(dailyLegFloor(actor, x, y, z, tx, tz) - ty) <= DAILY_SITE_TOLERANCE;
    }

    private float dailyLegFloor(Actor actor, float x, float y, float z, float tx, float tz) {
        int samples = Math.max(1, (int) Math.ceil(Math.hypot(tx - x, tz - z) / .18f));
        for (int i = 1; i <= samples; i++) {
            float t = (float) i / samples;
            float px = x + (tx - x) * t, pz = z + (tz - z) * t;
            float floor = environment.bodyFloor(px, pz, y + .18f, RADIUS);
            if (!validStep(px, pz, y, floor) || occupied(actor, px, floor, pz, RADIUS)
                    || !dailyWalkVolumeClear(px, floor, pz)) return Float.NaN;
            y = floor;
        }
        return y;
    }

    private boolean dailyWalkVolumeClear(float x, float y, float z) {
        return environment.bodyClear(x, y + 1.02f, z, RADIUS) && environment.bodyClear(x, y + 1.65f, z, .23f);
    }

    private boolean tickDailyWork(Actor actor, float dt, float heroX, float heroY, float heroZ) {
        DailyWork work = actor.dailyWork;
        if (work == null) return false;
        if (!canContinueDailyWork(actor)) {
            interruptDailyWork(actor, true);
            return false;
        }
        actor.conversationTime = Math.max(0f, actor.conversationTime - dt);
        actor.socialListen = approach(actor.socialListen, 0f, dt * 5f);
        if (actor == work.neighbor) {
            if (work.owner.id != work.ownerId || work.owner.dailyWork != work) {
                clearDailyWork(actor);
                return false;
            }
            actor.speed = 0f;
            return true;
        }
        work.age += dt;
        if (work.stage == DailyStage.RETURNING) return tickDailyReturn(actor, work, dt, heroX, heroY, heroZ);
        boolean far = Math.abs(heroY - actor.y) > 1.25f
                || distance2(actor.x, actor.z, heroX, heroZ) > DAILY_VIEW_RANGE * DAILY_VIEW_RANGE;
        work.away = far ? work.away + dt : 0f;
        if (work.age > 25f || work.away > 1.2f || !dailyWindow(work.action) || !dailyNeighborReady(work)) {
            interruptDailyWork(actor, true);
            return true;
        }
        if (work.stage == DailyStage.PERFORMING) {
            actor.speed = 0f;
            if (!dailyPoseClear(actor, actor.x, actor.y, actor.z, work.action)
                    || Math.abs(actor.y - work.y) > DAILY_SITE_TOLERANCE
                    || distance2(actor.x, actor.z, work.x, work.z) > .07f * .07f) interruptDailyWork(actor, true);
            else tickDailyClip(work, dt);
            return true;
        }
        if (work.next < work.path.length) {
            float x = work.path[work.next], z = work.path[work.next + 1];
            float tolerance = work.next + 2 == work.path.length ? DAILY_LANDING : .13f;
            if (distance2(actor.x, actor.z, x, z) > tolerance * tolerance) {
                if (!walkDailyLeg(actor, work, dt, x, z, heroX, heroY, heroZ)) interruptDailyWork(actor, true);
                return true;
            }
            work.next += 2;
            work.blocked = 0f;
        }
        if (work.next == work.path.length) beginDailyClip(work, dt);
        return true;
    }

    private boolean dailyNeighborReady(DailyWork work) {
        Actor neighbor = work.neighbor;
        return neighbor == null || (neighbor.id == work.neighborId && neighbor.dailyWork == work
                && canContinueDailyWork(neighbor) && Math.abs(neighbor.y - work.y) <= CONVERSATION_LEVEL
                && distance2(neighbor.x, neighbor.z, work.x, work.z) <= 1.55f * 1.55f
                && (work.stage != DailyStage.PERFORMING || environment.lineClear(work.owner.x, work.owner.y + 1.24f,
                        work.owner.z, neighbor.x, neighbor.y + 1.24f, neighbor.z))
                && dailyPoseClear(neighbor, neighbor.x, neighbor.y, neighbor.z, work.action));
    }

    private void beginDailyClip(DailyWork work, float dt) {
        Actor a = work.owner, neighbor = work.neighbor;
        a.speed = 0f;
        if (Math.abs(a.y - work.y) > DAILY_SITE_TOLERANCE
                || distance2(a.x, a.z, work.x, work.z) > DAILY_LANDING * DAILY_LANDING
                || !dailyPoseClear(a, a.x, a.y, a.z, work.action)) {
            if ((work.blocked += dt) > 1.4f) interruptDailyWork(a, true);
            return;
        }
        if (neighbor != null) {
            if (!environment.lineClear(a.x, a.y + 1.24f, a.z, neighbor.x, neighbor.y + 1.24f, neighbor.z)) {
                interruptDailyWork(a, true);
                return;
            }
            float direction = bearing(neighbor.x - a.x, neighbor.z - a.z);
            float first = turn(a, direction, 5.2f * dt);
            float second = turn(neighbor, direction + PI, 5.2f * dt);
            if (first > .08f || second > .08f) return;
        } else if (work.site != null && turn(a, work.site.heading, 5.2f * dt) > .06f) return;

        NpcDailyClip clip;
        switch (work.action) {
            case COFFEE: clip = NpcDailyClip.COFFEE_PICKUP; break;
            case BENCH: clip = NpcDailyClip.BENCH_SIT; break;
            case PHONE: clip = NpcDailyClip.PHONE; break;
            case STRETCH: clip = NpcDailyClip.STRETCH; break;
            case MEET: clip = NpcDailyClip.NEIGHBOR_WAVE; break;
            default: clip = NpcDailyClip.READ_SIGN; break;
        }
        work.stage = DailyStage.PERFORMING;
        showDailyClip(work, clip, 0f);
    }

    private static void tickDailyClip(DailyWork work, float dt) {
        Actor actor = work.owner;
        NpcDailyClip current = actor.dailyClip;
        float elapsed = actor.dailyClipTime + dt;
        if (elapsed < current.duration) {
            showDailyClip(work, current, elapsed);
            return;
        }
        NpcDailyClip next;
        switch (current) {
            case COFFEE_PICKUP: next = NpcDailyClip.COFFEE_SIP; break;
            case BENCH_SIT: next = NpcDailyClip.BENCH_REST; break;
            case BENCH_REST: next = NpcDailyClip.BENCH_RISE; break;
            default: interruptDailyWork(actor, true); return;
        }
        showDailyClip(work, next, elapsed - current.duration);
    }

    private static void showDailyClip(DailyWork work, NpcDailyClip clip, float elapsed) {
        work.owner.dailyClip = clip;
        work.owner.dailyClipTime = elapsed;
        if (work.neighbor != null) {
            work.neighbor.dailyClip = clip;
            work.neighbor.dailyClipTime = elapsed;
        }
    }

    private boolean tickDailyReturn(Actor actor, DailyWork work, float dt, float heroX, float heroY, float heroZ) {
        float x = work.next < 0 ? work.startX : work.path[work.next];
        float z = work.next < 0 ? work.startZ : work.path[work.next + 1];
        if (distance2(actor.x, actor.z, x, z) <= DAILY_LANDING * DAILY_LANDING) {
            if (work.next < 0) finishDailyReturn(actor);
            else {
                work.next -= 2;
                work.blocked = 0f;
            }
            return true;
        }
        if (work.age > 23f) finishDailyReturn(actor);
        else if (!walkDailyLeg(actor, work, dt, x, z, heroX, heroY, heroZ)) {
            if (actor.street != null && actor.street.contains(actor.x, actor.z)) finishDailyReturn(actor);
            else if (work.next >= 0 && Math.abs(dailyLegFloor(actor, actor.x, actor.y, actor.z,
                    work.startX, work.startZ) - work.startY) <= DAILY_SITE_TOLERANCE) {
                work.next = -2;
                work.blocked = 0f;
            } else if (work.blocked > 3f) finishDailyReturn(actor);
        }
        return true;
    }

    private boolean walkDailyLeg(Actor actor, DailyWork work, float dt, float x, float z,
                                 float heroX, float heroY, float heroZ) {
        float dx = x - actor.x, dz = z - actor.z;
        float direction = bearing(dx, dz), distance = (float) Math.hypot(dx, dz);
        if (turn(actor, direction, 5.5f * dt) > .24f) {
            actor.speed = 0f;
            return true;
        }
        float pace = Math.min(1.20f, .28f + distance * 3.1f);
        if (advance(actor, dt, pace, distance, direction, heroX, heroY, heroZ)) work.blocked = 0f;
        else work.blocked += dt;
        return work.blocked <= 1.55f;
    }

    private static void interruptDailyWork(Actor actor, boolean returnToRoute) {
        DailyWork work = actor.dailyWork;
        if (work == null) return;
        Actor lead = work.owner;
        Actor neighbor = work.neighbor;
        if (neighbor != null && neighbor.id == work.neighborId && neighbor.dailyWork == work) clearDailyWork(neighbor);
        if (lead.id != work.ownerId || lead.dailyWork != work) return;
        if ((!returnToRoute && actor == lead)
                || distance2(lead.x, lead.z, work.startX, work.startZ) <= DAILY_LANDING * DAILY_LANDING) {
            clearDailyWork(lead);
        } else if (work.stage != DailyStage.RETURNING) {
            lead.dailyClip = NpcDailyClip.NONE;
            lead.dailyClipTime = lead.speed = 0f;
            work.stage = DailyStage.RETURNING;
            work.next = Math.min(work.next, work.path.length - 2) - 2;
            work.age = work.blocked = 0f;
        }
    }

    private static void clearDailyWork(Actor actor) {
        actor.dailyWork = null;
        actor.dailyClip = NpcDailyClip.NONE;
        actor.dailyClipTime = actor.speed = 0f;
        actor.dailyCooldown = 6f;
    }

    private static void finishDailyReturn(Actor actor) {
        if (actor.street != null && !actor.street.contains(actor.x, actor.z)) {
            actor.street.actor = -1;
            actor.street = null;
            actor.homeX = actor.x;
            actor.homeZ = actor.z;
        }
        clearDailyWork(actor);
        pause(actor, .38f);
    }

    private boolean tickAgencyActivity(Actor actor, float dt, float heroX, float heroY, float heroZ) {
        if (actor.activityLeft <= 0f) return false;
        actor.activityLeft = Math.max(0f, actor.activityLeft - dt);
        if (!canConverseMotion(actor) || actor.mood != NpcAgent.Mood.CALM) {
            actor.activityLeft = 0f;
            return false;
        }
        switch (actor.chosenActivity) {
            case WAIT:
                actor.speed = 0f;
                return true;
            case LOOK_AROUND:
                actor.speed = 0f;
                actor.lookYaw = approach(actor.lookYaw, .64f * sine(actor.activityLeft * 2.45f), dt * 3.7f);
                return true;
            case APPROACH:
                float dx = actor.activityX - actor.x, dz = actor.activityZ - actor.z;
                float distance = (float) Math.hypot(dx, dz);
                if (distance < .14f || distance2(actor.x, actor.z, heroX, heroZ) > 7.2f * 7.2f) {
                    actor.activityLeft = 0f;
                    pause(actor, .8f);
                    return true;
                }
                float angle = bearing(dx, dz);
                if (turn(actor, angle, dt * 4.5f) < .25f
                        && !advance(actor, dt, .98f, distance, angle, heroX, heroY, heroZ)) actor.activityLeft = 0f;
                return true;
            default:
                return false;
        }
    }

    boolean stopGuideFor(Actor actor) {
        if (!isGuiding(actor)) return false;
        stopGuide();
        return true;
    }

    void stopSpeechGesture(Actor actor) { cancelGesture(actor); }

    void stopGuide() {
        Guide old = activeGuide;
        if (old == null) return;
        activeGuide = null;
        guideView = null;
        Actor actor = old.actor;
        if (actor.id != old.id || !actor.livingHuman()) return;
        actor.speed = 0f;
        if (distance2(actor.x, actor.z, old.startX, old.startZ) > .22f * .22f) {
            old.next -= 2;
            old.blocked = 0f;
            actor.returnFromGuide = old;
        }
        if (actor.readyToTalk()) pause(actor, .30f);
    }

    private boolean isGuiding(Actor actor) {
        return activeGuide != null && activeGuide.actor == actor && activeGuide.id == actor.id;
    }

    private boolean tickGuide(Actor a, float dt, float heroX, float heroY, float heroZ) {
        Guide guide = activeGuide;
        if (!canConverseMotion(a) || a.mood != NpcAgent.Mood.CALM) {
            showGuideProgress(guide, true, false);
            return false;
        }
        float gap = distance2(a.x, a.z, heroX, heroZ);
        float level = Math.abs(a.y - heroY);
        boolean closeToEnd = level < .80f && gap <= 2.20f * 2.20f;
        if (guide.arrived) {
            a.speed = 0f;
            turn(a, bearing(heroX - a.x, heroZ - a.z), dt * 2.7f);
            completeGuide(guide, closeToEnd && !guidePaused, dt);
            return true;
        }
        boolean wait = guidePaused || level > 1.25f || gap > (guide.waiting ? 3.65f * 3.65f : 4.65f * 4.65f);
        if (wait) {
            showGuideProgress(guide, true, false);
            a.speed = 0f;
            turn(a, bearing(heroX - a.x, heroZ - a.z), dt * 2.7f);
            a.socialListen = approach(a.socialListen, .65f, dt * 4f);
            return true;
        }
        if (guide.waiting) showGuideProgress(guide, false, false);
        a.socialListen = approach(a.socialListen, 0f, dt * 3f);
        boolean walking = advanceGuide(guide, dt, heroX, heroY, heroZ);
        if (guide.arrived) completeGuide(guide, closeToEnd, dt);
        return walking;
    }

    private void completeGuide(Guide guide, boolean close, float dt) {
        if (!guide.delivered && !close) {
            showGuideProgress(guide, true, false);
            return;
        }
        if (!guide.delivered) {
            guide.delivered = true;
            guideView = new GuideView(guide.destination, guide.actor.dialoguePersona, false, true, false);
        }
        guide.arrivalTime += dt;
        if (guide.arrivalTime > 2.5f && !guide.actor.onOuting) stopGuide();
    }

    private boolean advanceGuide(Guide guide, float dt, float heroX, float heroY, float heroZ) {
        Actor a = guide.actor;
        float level = Math.abs(a.y - heroY), gap = distance2(a.x, a.z, heroX, heroZ);
        float x = guide.points[guide.next], z = guide.points[guide.next + 1];
        float distance = (float) Math.hypot(x - a.x, z - a.z);
        boolean last = guide.next + 2 == guide.points.length;
        boolean goalLevel = Math.abs(a.y - guide.destination.y) <= .45f;
        boolean destinationOccupied = last && goalLevel && level < 1.25f
                && distance2(x, z, heroX, heroZ) <= .45f * .45f;
        if (destinationOccupied && (distance <= .80f || distance <= 1.15f && gap <= .69f * .69f)) {
            arrive(guide);
            return true;
        }
        if (last && goalLevel && distance <= .80f && occupied(a, x, a.y, z, RADIUS)
                && environment.lineClear(a.x, a.y + 1.20f, a.z, x, a.y + 1.20f, z)) {
            arrive(guide);
            return true;
        }
        if (distance <= .17f) {
            if (last && !goalLevel) {
                a.speed = 0f;
                showGuideProgress(guide, false, true);
                if ((guide.recoverIn -= dt) <= 0f) {
                    guide.recoverIn = 2.5f;
                    float[] replacement = routeForGuide(a, guide.destination);
                    if (replacement != null) spliceGuideRoute(guide, replacement, guide.points.length);
                }
                return true;
            }
            if (last) arrive(guide);
            else guide.next += 2;
            guide.blocked = guide.recoverIn = 0f;
            return true;
        }
        if (!destinationOccupied && level < 1.25f && playerBlocksGuide(a, x, z, heroX, heroZ)) {
            recoverGuidePassage(guide, dt, x, z, distance, heroX, heroY, heroZ);
            return true;
        }
        float direction = bearing(x - a.x, z - a.z);
        if (turn(a, direction, dt * 5f) > .30f) {
            a.speed = 0f;
            return true;
        }
        if (advance(a, dt, guide.pace, distance, direction, heroX, heroY, heroZ)) {
            guide.blocked = guide.recoverIn = 0f;
            showGuideProgress(guide, false, false);
        } else recoverGuidePassage(guide, dt, x, z, distance, heroX, heroY, heroZ);
        return true;
    }

    private void showGuideProgress(Guide guide, boolean waiting, boolean blocked) {
        if (guide.waiting == waiting && guide.obstructed == blocked) return;
        guide.waiting = waiting;
        guide.obstructed = blocked;
        if (guide == activeGuide) guideView = new GuideView(guide.destination, guide.actor.dialoguePersona, waiting, false, blocked);
    }

    private void arrive(Guide guide) {
        guide.arrived = true;
        guide.actor.speed = 0f;
    }

    private static boolean playerBlocksGuide(Actor actor, float x, float z, float heroX, float heroZ) {
        float dx = x - actor.x, dz = z - actor.z;
        float length2 = dx * dx + dz * dz;
        if (length2 <= .0001f) return false;
        float length = (float) Math.sqrt(length2);
        float projection = ((heroX - actor.x) * dx + (heroZ - actor.z) * dz) / length2;
        if (projection * length <= .04f) return false;
        float lookAhead = Math.min(1f, 1.3f / length);
        float nearest = Math.min(lookAhead, projection);
        return distance2(actor.x + dx * nearest, actor.z + dz * nearest, heroX, heroZ) < .71f * .71f;
    }

    private void recoverGuidePassage(Guide guide, float dt, float x, float z, float distance,
                                     float heroX, float heroY, float heroZ) {
        Actor actor = guide.actor;
        actor.speed = 0f;
        showGuideProgress(guide, false, true);
        guide.blocked += dt;
        if ((guide.recoverIn -= dt) > 0f) return;
        guide.recoverIn = .8f;
        float dx = (x - actor.x) / distance, dz = (z - actor.z) / distance;
        if (detourGuide(guide, dx, dz, distance, heroX, heroY, heroZ)) return;

        // A stationary obstacle in the world can invalidate a baked leg. Retry the graph less
        // often than a nearby pedestrian check, and keep waiting if no verified path is open.
        if (guide.blocked < 1.4f) return;
        guide.recoverIn = 2.5f;
        float probe = Math.min(distance, 1.1f);
        float blockedX = actor.x + dx * probe, blockedZ = actor.z + dz * probe;
        float avoid = Math.min(.48f, probe * .55f);
        float[] replacement = guideNavigation().route(actor.x, actor.y, actor.z, guide.destination,
                (px, py, pz) -> Math.abs(py - actor.y) > .45f || distance2(px, pz, blockedX, blockedZ) > avoid * avoid);
        if (replacement != null) spliceGuideRoute(guide, replacement, guide.points.length);
    }

    private boolean detourGuide(Guide guide, float dx, float dz, float distance, float heroX, float heroY, float heroZ) {
        Actor actor = guide.actor;
        float forward = Math.min(distance, GUIDE_DETOUR_AHEAD);
        float joinX = actor.x + forward * dx, joinZ = actor.z + forward * dz;
        int resume = guide.next;
        if (distance <= GUIDE_DETOUR_AHEAD) {
            resume += 2;
            if (resume < guide.points.length) {
                float nextX = guide.points[resume] - joinX, nextZ = guide.points[resume + 1] - joinZ;
                float nextDistance = (float) Math.hypot(nextX, nextZ);
                float fraction = Math.min(1f, 1.5f / Math.max(nextDistance, .001f));
                joinX += nextX * fraction;
                joinZ += nextZ * fraction;
                if (fraction == 1f) resume += 2;
            }
        }

        float playerDistance = distance2(actor.x, actor.z, heroX, heroZ);
        float playerClearance = Math.min(.71f * .71f, playerDistance);
        NpcNavigation.Clearance clear = (x, y, z) -> !occupied(actor, x, y, z, RADIUS)
                && (Math.abs(y - heroY) >= 1.45f || distance2(x, z, heroX, heroZ) >= playerClearance);
        NpcNavigation nav = guideNavigation();
        for (float offset : GUIDE_DETOUR_OFFSETS) {
            for (int side = 1; side >= -1; side -= 2) {
                float sideX = -dz * offset * side, sideZ = dx * offset * side;
                if (Math.abs(actor.y - heroY) < 1.45f && playerDistance < .61f * .61f
                        && (heroX - actor.x) * sideX + (heroZ - actor.z) * sideZ > 0f) continue;
                float firstX = actor.x + sideX, firstZ = actor.z + sideZ;
                float firstY = nav.passageFloor(actor.x, actor.y, actor.z, firstX, firstZ, clear);
                if (!finite(firstY)) continue;
                float secondX = joinX + sideX, secondZ = joinZ + sideZ;
                float secondY = nav.passageFloor(firstX, firstY, firstZ, secondX, secondZ, clear);
                if (!finite(secondY) || !finite(nav.passageFloor(secondX, secondY, secondZ, joinX, joinZ, clear))) continue;
                spliceGuideRoute(guide, new float[]{firstX, firstZ, secondX, secondZ, joinX, joinZ}, resume);
                return true;
            }
        }
        return false;
    }

    private void spliceGuideRoute(Guide guide, float[] detour, int resume) {
        // Retain the portion already walked, including the detour origin, for the resident's way back.
        int prefix = guide.next + 2;
        float[] points = Arrays.copyOf(guide.points, prefix + detour.length + guide.points.length - resume);
        points[guide.next] = guide.actor.x;
        points[guide.next + 1] = guide.actor.z;
        System.arraycopy(detour, 0, points, prefix, detour.length);
        System.arraycopy(guide.points, resume, points, prefix + detour.length, guide.points.length - resume);
        guide.points = points;
        guide.next = prefix;
        guide.blocked = 0f;
        showGuideProgress(guide, false, false);
    }

    private boolean returnFromGuide(Actor a, float dt, float heroX, float heroY, float heroZ) {
        Guide guide = a.returnFromGuide;
        if (guide == null || !canConverseMotion(a) || a.mood != NpcAgent.Mood.CALM) return false;
        float x = guide.next < 0 ? guide.startX : guide.points[guide.next];
        float z = guide.next < 0 ? guide.startZ : guide.points[guide.next + 1];
        float distance = (float) Math.hypot(x - a.x, z - a.z);
        if (distance <= .15f) {
            if (guide.next < 0) {
                a.returnFromGuide = null;
                pause(a, .34f);
            } else guide.next -= 2;
            return true;
        }
        float direction = bearing(x - a.x, z - a.z);
        if (turn(a, direction, dt * 4f) > .25f) {
            a.speed = 0f;
            return true;
        }
        if (advance(a, dt, 1.12f, distance, direction, heroX, heroY, heroZ)) guide.blocked = 0f;
        else if ((guide.blocked += dt) > 3f) {
            if (a.street != null && !a.street.contains(a.x, a.z)) {
                a.street.actor = -1;
                a.street = null;
                a.homeX = a.x;
                a.homeZ = a.z;
            }
            a.returnFromGuide = null;
            pause(a, .70f);
        }
        return true;
    }

    NpcAgent.Mood respondToPlayerTone(Actor actor, float heroX, float heroY, float heroZ, NpcAgent.PlayerTone tone) {
        if (actor == null) return NpcAgent.Mood.CALM;
        if (tone == null || find(actor.id) != actor || !canConverseMotion(actor)
                || !canHearPlayer(actor, heroX, heroY, heroZ)) return actor.mood;
        checkNearbyDanger(actor);
        if (!canConverseMotion(actor) || actor.conversationJump == ConversationJump.FLIGHT
                || actor.conversationJump == ConversationJump.LANDING) return actor.mood;

        focusConversation(actor, heroX, heroZ);
        if (tone == NpcAgent.PlayerTone.THREAT || tone == NpcAgent.PlayerTone.SPACE) interruptDailyWork(actor, true);
        float distance = (float) Math.hypot(heroX - actor.x, heroZ - actor.z);
        switch (tone) {
            case SPACE:
                if (actor.mood == NpcAgent.Mood.DEFENSIVE || actor.mood == NpcAgent.Mood.SCARED) break;
                settleSocialMotion(actor, 1.2f);
                if (distance < SPACE_DISTANCE && chooseEscape(actor, .94f, heroX, heroZ, true)) {
                    startSocialMotion(actor, SocialMotion.GIVE_SPACE, .14f, 2.1f);
                }
                break;
            case THREAT:
                float alarm = 1.16f - .075f * distance;
                if (actor.mood == NpcAgent.Mood.DEFENSIVE || actor.mood == NpcAgent.Mood.SCARED) alarm += .21f;
                if (distance >= THREAT_CLOSE && alarm >= flightThreshold(actor)
                        && chooseEscape(actor, 4.2f, heroX, heroZ, true)) {
                    actor.mood = NpcAgent.Mood.SCARED;
                    startSocialMotion(actor, SocialMotion.FLEE, .24f, 4.6f);
                } else {
                    actor.mood = NpcAgent.Mood.DEFENSIVE;
                    startSocialMotion(actor, SocialMotion.BRACE, 0f, 2.25f);
                }
                actor.startle = .57f;
                actor.socialBrace = Math.max(actor.socialBrace, .40f);
                break;
            case APOLOGY:
                if (actor.mood != NpcAgent.Mood.CALM) settleSocialMotion(actor, .72f);
                break;
            case NORMAL:
                break;
        }
        return actor.mood;
    }

    private static float flightThreshold(Actor actor) {
        switch (NpcDialogue.Actor.forIndex(actor.dialoguePersona)) {
            case MIRA: case NIKA: case PASHA: case ZOYA: return .86f;
            case LADA: case TAMARA: case RINAT: case TIKHON: return 1.08f;
            default: return 1.35f;
        }
    }

    private static void startSocialMotion(Actor actor, SocialMotion motion, float delay, float duration) {
        actor.socialMotion = motion;
        actor.socialDelay = delay;
        actor.socialTime = duration;
        actor.speed = 0f;
        actor.conversationJump = ConversationJump.NONE;
        actor.jumpAge = actor.jumpVelocity = 0f;
        cancelGesture(actor);
    }

    private static void settleSocialMotion(Actor actor, float duration) {
        if (actor.socialMotion != SocialMotion.NONE) actor.speed = 0f;
        actor.socialMotion = SocialMotion.NONE;
        actor.socialDelay = 0f;
        actor.socialTime = duration;
        actor.mood = NpcAgent.Mood.WARY;
    }

    private boolean canHearPlayer(Actor a, float x, float y, float z) {
        return Math.abs(a.y - y) <= CONVERSATION_LEVEL && distance2(a.x, a.z, x, z) <= CONVERSATION_RANGE * CONVERSATION_RANGE
                && environment.lineClear(x, y + 1.25f, z, a.x, a.y + 1.25f, a.z);
    }

    boolean startConversationGesture(Actor actor, NpcAgent.Gesture gesture, float targetX, float targetZ) {
        if (gesture == null || gesture == NpcAgent.Gesture.NONE || !canStartConversationAction(actor)
                || actor.gestureCooldown > 0f) return false;
        checkNearbyDanger(actor);
        if (!canConverseMotion(actor) || !finite(standingFloor(actor))) return false;
        if ((gesture == NpcAgent.Gesture.POINT || gesture == NpcAgent.Gesture.WAVE)
                && !environment.bodyClear(actor.x, actor.y + 1.28f, actor.z, .57f)) return false;
        if (gesture == NpcAgent.Gesture.POINT) {
            if (!finite(targetX) || !finite(targetZ) || distance2(actor.x, actor.z, targetX, targetZ) < .45f * .45f) return false;
            float targetY = environment.floor(targetX, targetZ);
            if (Math.abs(targetY - actor.y) > CONVERSATION_LEVEL || !finite(targetY)
                    || !environment.lineClear(actor.x, actor.y + 1.25f, actor.z, targetX, targetY + 1.25f, targetZ)) return false;
            float direction = bearing(targetX - actor.x, targetZ - actor.z);
            if (Math.abs(wrapAngle(direction - actor.heading)) > 2.2f
                    || !environment.bodyClear(actor.x + .50f * sine(direction), actor.y + 1.38f,
                            actor.z - .50f * cosine(direction), .34f)) return false;
            actor.gestureYaw = direction;
        }
        actor.gesture = gesture;
        actor.gesturePhase = 0f;
        return true;
    }

    boolean canJumpForConversation(Actor actor) {
        return finite(conversationJumpFloor(actor));
    }

    /** Start one stationary jump after the dialogue accepts the request on the simulation thread. */
    boolean jumpForConversation(Actor actor) {
        float floor = conversationJumpFloor(actor);
        if (!finite(floor)) return false;
        actor.jumpFloor = floor;
        actor.jumpAge = 0f;
        actor.conversationJump = ConversationJump.PREPARE;
        return true;
    }

    private boolean canStartConversationAction(Actor actor) {
        return actor != null && find(actor.id) == actor && canConverseMotion(actor) && actor.conversationTime > 0f
                && !isGuiding(actor) && actor.dailyWork == null
                && actor.socialMotion == SocialMotion.NONE && actor.gesture == NpcAgent.Gesture.NONE
                && actor.conversationJump == ConversationJump.NONE && actor.speed <= .22f;
    }

    private float conversationJumpFloor(Actor actor) {
        return canStartConversationAction(actor) ? openJumpFloor(actor) : Float.NaN;
    }

    private static boolean canConverseMotion(Actor actor) {
        return actor.readyToTalk() && actor.mobilityTrip == null && !actor.onBicycle && !actor.storyOnMark && !actor.storyAsleep &&
                !actor.vehicleReturning && actor.fall == 0f && actor.kneel == 0f &&
                (actor.ragdoll == null || !actor.ragdoll.active());
    }

    private float openJumpFloor(Actor actor) {
        // The usual periodic scan would otherwise leave a short window for a newly arrived threat.
        checkNearbyDanger(actor);
        if (!canConverseMotion(actor)) return Float.NaN;
        float floor = standingFloor(actor);
        if (!finite(floor)) return Float.NaN;
        for (int sample = 0; sample <= 4; sample++) {
            if (!jumpVolumeClear(actor, floor + JUMP_HEIGHT * sample / 4f)) return Float.NaN;
        }
        return floor;
    }

    private void checkNearbyDanger(Actor actor) {
        actor.senseIn = 0f;
        senseDanger(actor, 0f);
    }

    private float standingFloor(Actor actor) {
        float x = actor.x, z = actor.z;
        float floor = environment.bodyFloor(x, z, actor.y + .04f, RADIUS);
        return finite(floor) && Math.abs(actor.y - floor) <= .025f && canOccupy(x, z, RADIUS, floor)
                && !occupied(actor, x, floor, z, RADIUS) ? floor : Float.NaN;
    }

    private boolean jumpVolumeClear(Actor actor, float sole) {
        return bodyVolumeClear(actor.x, sole, actor.z);
    }

    private boolean bodyVolumeClear(float x, float sole, float z) {
        return environment.bodyClear(x, sole + .33f, z, .29f) &&
                environment.bodyClear(x, sole + 1.04f, z, .43f) &&
                environment.bodyClear(x, sole + 1.69f, z, .22f);
    }

    private static void stopConversationMotion(Actor actor) {
        actor.conversationTime = 0f;
        actor.conversationJump = ConversationJump.NONE;
        actor.jumpAge = actor.jumpVelocity = 0f;
        clearSocialState(actor);
    }

    private static void cancelGesture(Actor actor) {
        if (actor.gesture != NpcAgent.Gesture.NONE) actor.gestureCooldown = GESTURE_COOLDOWN;
        actor.gesture = NpcAgent.Gesture.NONE;
        actor.gesturePhase = actor.gestureYaw = 0f;
    }

    private static void clearSocialState(Actor actor) {
        actor.mood = NpcAgent.Mood.CALM;
        actor.socialMotion = SocialMotion.NONE;
        actor.socialTime = actor.socialDelay = 0f;
        cancelGesture(actor);
        actor.gestureCooldown = actor.socialBrace = actor.socialListen = actor.speechEnergy = 0f;
    }

    /** A close encounter with the player is secondary to a survivor's own danger response. */
    boolean reactHuman(Actor a, float sourceX, float sourceZ, float alarm, float speed, float seconds, Cue cue) {
        if (!a.livingHuman() || isGuiding(a) || a.reactingToImpact() || a.dangerId >= 0 ||
                a.state == State.STARTLED || a.state == State.RETREAT || a.state == State.HOLD) return false;
        a.dangerX = sourceX;
        a.dangerY = a.y;
        a.dangerZ = sourceZ;
        a.responseSpeed = speed;
        if (!chooseEscape(a, Math.max(.38f, speed * seconds))) a.responseSpeed = 0f;
        startle(a, alarm);
        a.cue = Cue.NONE;
        emit(a, cue);
        return true;
    }

    /** Consumes the committed movement of one vehicle body. Heading zero faces -Z. */
    void vehicleSweep(float fromX, float fromY, float fromZ, float fromHeading,
                      float toX, float toY, float toZ, float toHeading,
                      float halfWidth, float halfLength, float dt) {
        bodySweep(fromX, fromY, fromZ, fromHeading, toX, toY, toZ, toHeading,
                halfWidth, halfLength, VEHICLE_CONTACT_LEVEL, dt, null);
    }

    /** Resolves a proposed dry step before the car and its occupants are drawn. */
    boolean drivenCarSweep(RideSystem.Vehicle car, float fromX, float fromY, float fromZ, float fromHeading, float dt) {
        float dx = car.x - fromX, dz = car.z - fromZ, dy = car.y - fromY;
        float turn = wrapAngle(car.heading - fromHeading);
        float carReach = .5f * (float) Math.hypot(car.model.width, car.model.length);
        float travel = (float) Math.hypot(dx, dz) + carReach * Math.abs(turn);
        if (!(dt > 0f && dt <= .25f && travel <= 12f && Math.abs(dy) <= 1.4f)) return true;
        float margin = carReach + travel + FALL_BODY_REACH;
        car.placeChassis(carFootprint, car.x, car.z, car.heading);
        // Plan every correction before changing any actor so a blocked pose can be rolled back.
        for (int i = 0; i < actors.length; i++) {
            carShiftX[i] = carShiftZ[i] = 0f;
            Actor a = actors[i];
            if (nearDrivenCar(a, car, margin) && !planCarSeparation(a, car, i)) return false;
        }
        int steps = Math.max(1,Math.min(VEHICLE_SWEEP_LIMIT, (int) Math.ceil(travel / VEHICLE_SWEEP_SPACING)));
        for (int i = 0; i < actors.length; i++) {
            Actor a = actors[i];
            if (!nearDrivenCar(a, car, margin)) continue;
            if (travel > .001f && !a.reactingToImpact() && a.state != State.STAGGER
                    && a.state != State.FALL && a.state != State.DOWN) {
                startDrivenImpact(a, car, fromX, fromY, fromZ, fromHeading, dx, dy, dz, turn, dt, steps);
            }
            float sx = carShiftX[i], sz = carShiftZ[i];
            if (sx == 0f && sz == 0f) continue;
            a.x += sx;
            a.z += sz;
            if (a.ragdoll != null && a.ragdoll.active()) {
                a.ragdoll.translate(sx, 0f, sz);
                a.recoveryX += sx;
                a.recoveryZ += sz;
            }
        }
        return true;
    }

    private static boolean nearDrivenCar(Actor a, RideSystem.Vehicle car, float margin) {
        return a.id >= 0 && !a.replacedByImpact && !a.storyDogMounted && !a.storyOnMark && !a.storyAsleep
                && !a.inResidentTransport() && a.mountedMotorcycle == null
                && Math.abs(a.x - car.x) < margin && Math.abs(a.z - car.z) < margin;
    }

    private boolean planCarSeparation(Actor a, RideSystem.Vehicle car, int slot) {
        NpcRagdoll body = a.ragdoll != null && a.ragdoll.active() ? a.ragdoll : null;
        float floor = a.reactingToImpact() ? a.vehicleFloor : a.y;
        boolean sameLevel = Math.abs(floor - car.y) <= VEHICLE_CONTACT_LEVEL;
        float sx = 0f, sz = 0f;
        for (int pass = 0; pass < 5; pass++) {
            carContact.depth = 0f;
            if (sameLevel) carFootprint.circleContact(a.x + sx, a.z + sz, RADIUS, carContact);
            if (body != null) body.deepenCarContact(car, carFootprint, sx, sz, carContact);
            if (carContact.depth == 0f) {
                if (sx == 0f && sz == 0f) return true;
                if (!environment.canOccupy(a.x + sx, a.z + sz, RADIUS, floor)
                        || !environment.lineClear(a.x, floor + .58f, a.z, a.x + sx, floor + .58f, a.z + sz)
                        || body != null && !body.canTranslate(environment, sx, sz)) return false;
                carShiftX[slot] = sx;
                carShiftZ[slot] = sz;
                return true;
            }
            sx += (carContact.depth + CAR_CONTACT_SKIN) * carContact.nx;
            sz += (carContact.depth + CAR_CONTACT_SKIN) * carContact.nz;
        }
        return false;
    }

    private void startDrivenImpact(Actor a, RideSystem.Vehicle car, float fromX, float fromY, float fromZ,
                                   float heading, float dx, float dy, float dz, float turn, float dt, int steps) {
        for (int sample = 0; sample <= steps; sample++) {
            float end = (float) sample / steps;
            if (!carTouches(a, car, fromX + dx * end, fromY + dy * end, fromZ + dz * end, heading + turn * end)) continue;
            if (sample > 0) {
                float start = (float) (sample - 1) / steps;
                for (int refine = 0; refine < 5; refine++) {
                    float mid = (start + end) * .5f;
                    if (carTouches(a, car, fromX + dx * mid, fromY + dy * mid, fromZ + dz * mid, heading + turn * mid)) end = mid;
                    else start = mid;
                }
            }
            float x = fromX + dx * end, y = fromY + dy * end, z = fromZ + dz * end;
            if (!carTouches(a, car, x, y, z, heading + turn * end)) return;
            float nx = carContact.nx, nz = carContact.nz;
            float gap = RADIUS - carContact.depth;
            float edgeX = a.x - x - nx * gap, edgeZ = a.z - z - nz * gap;
            float vx = (dx - turn * edgeZ) / dt - a.speed * sine(a.heading);
            float vz = (dz + turn * edgeX) / dt + a.speed * cosine(a.heading);
            float closing = vx * nx + vz * nz;
            if (closing >= .75f && environment.lineClear(a.x - nx * gap + nx * .085f, y + .58f,
                    a.z - nz * gap + nz * .085f, a.x, a.y + .58f, a.z)) {
                beginImpact(a, nx, nz, vz * nx - vx * nz, clampUnit((closing - .75f) / 9.25f), false);
            }
            return;
        }
    }

    private boolean carTouches(Actor a, RideSystem.Vehicle car, float x, float y, float z, float heading) {
        if (Math.abs(a.y - y) > VEHICLE_CONTACT_LEVEL) return false;
        car.placeChassis(carSweep, x, z, heading);
        return carSweep.circleContact(a.x, a.z, RADIUS, carContact);
    }

    /** Consumes Mark's committed movement using the mounted footprint. */
    void markSweep(float fromX, float fromY, float fromZ, float fromHeading,
                   float toX, float toY, float toZ, float toHeading, float dt, ImpactEffects effects) {
        if (effects == null) return;
        bodySweep(fromX, fromY, fromZ, fromHeading, toX, toY, toZ, toHeading,
                Runner.MOUNT_RADIUS, MARK_HALF_LENGTH, MARK_CONTACT_LEVEL, dt, effects);
    }

    private void bodySweep(float fromX, float fromY, float fromZ, float fromHeading,
                           float toX, float toY, float toZ, float toHeading,
                           float halfWidth, float halfLength, float level, float dt, ImpactEffects markEffects) {
        if (!(dt > 0f && dt <= .25f) || !(halfWidth > 0f && halfWidth <= 3f)
                || !(halfLength > 0f && halfLength <= 5f)
                || !finite(fromHeading) || !finite(toHeading)) return;
        float dx = toX - fromX, dy = toY - fromY, dz = toZ - fromZ;
        float angle = wrapAngle(fromHeading);
        float turn = wrapAngle(wrapAngle(toHeading) - angle);
        float reach = (float) Math.hypot(halfWidth, halfLength);
        float sweep = (float) Math.hypot(dx, dz) + reach * Math.abs(turn);
        if (!(sweep > .001f && sweep <= 12f) || !(Math.abs(dy) <= 1.4f)) return;
        int steps = Math.min(VEHICLE_SWEEP_LIMIT, (int) Math.ceil(sweep / VEHICLE_SWEEP_SPACING));
        float margin = reach + RADIUS;
        float minX = Math.min(fromX, toX) - margin, maxX = Math.max(fromX, toX) + margin;
        float minZ = Math.min(fromZ, toZ) - margin, maxZ = Math.max(fromZ, toZ) + margin;
        float minY = Math.min(fromY, toY) - level, maxY = Math.max(fromY, toY) + level;
        for (Actor a : actors) {
            if (a.id < 0 || a.inResidentTransport() && (markEffects == null || a.mountedMotorcycle == null)
                    || a.storyDogMounted || a.storyOnMark || a.storyAsleep || a.reactingToImpact() || a.state == State.STAGGER
                    || a.state == State.FALL || a.state == State.DOWN
                    || markEffects == null && a.mountedMotorcycle != null
                    || a.kind == Kind.TRAFFIC && a.mountedMotorcycle == null
                    || markEffects != null && a.kind == Kind.STORY
                    || a.x < minX || a.x > maxX || a.z < minZ || a.z > maxZ
                    || a.y < minY || a.y > maxY) continue;
            // If the body was already around this actor, its continued motion is
            // part of the old contact. Only a later entrance can apply another impulse.
            if (bodyContains(a, fromX, fromY, fromZ, angle, halfWidth, halfLength, level)) continue;
            for (int sample = 1; sample <= steps; sample++) {
                float end = (float) sample / steps;
                if (!bodyContains(a, fromX + dx * end, fromY + dy * end, fromZ + dz * end,
                        angle + turn * end, halfWidth, halfLength, level)) continue;
                float start = (float) (sample - 1) / steps;
                for (int refine = 0; refine < 5; refine++) {
                    float mid = (start + end) * .5f;
                    if (bodyContains(a, fromX + dx * mid, fromY + dy * mid, fromZ + dz * mid,
                            angle + turn * mid, halfWidth, halfLength, level)) end = mid;
                    else start = mid;
                }
                bodyContact(a, fromX + dx * end, fromY + dy * end, fromZ + dz * end,
                        angle + turn * end, halfWidth, halfLength, dx, dz, turn, dt, markEffects);
                break;
            }
        }
    }

    private static boolean bodyContains(Actor a, float x, float y, float z, float heading,
                                        float halfWidth, float halfLength, float level) {
        if (Math.abs(a.y - y) > level) return false;
        float dx = a.x - x, dz = a.z - z;
        float c = cosine(heading), s = sine(heading);
        float across = Math.max(0f, Math.abs(c * dx + s * dz) - halfWidth);
        float along = Math.max(0f, Math.abs(c * dz - s * dx) - halfLength);
        return across * across + along * along <= RADIUS * RADIUS;
    }

    /** A continuous circle sweep of the player's committed movement on foot. */
    float playerSweep(float fromX, float fromY, float fromZ, float toX, float toY, float toZ, float dt) {
        float dx = toX - fromX, dz = toZ - fromZ;
        float travel2 = dx * dx + dz * dz;
        if (!(dt > 0f && dt <= .25f) || !(travel2 > 1.25f * 1.25f * dt * dt && travel2 <= 2.25f)) return 0f;
        float vx = dx / dt, vz = dz / dt;
        float radius = Runner.RADIUS + RADIUS, response = 0f;
        for (Actor actor : actors) {
            if (actor.id < 0 || actor.inResidentTransport() || actor.mountedMotorcycle != null || actor.kind == Kind.TRAFFIC
                    || actor.storyDog || actor.storyOnMark || actor.storyAsleep || actor.reactingToImpact() || actor.state == State.FALL
                    || actor.state == State.DOWN || actor.state == State.STAGGER
                    || Math.abs(actor.y - toY) > .44f) continue;
            float ax = fromX - actor.x, az = fromZ - actor.z;
            float separation = ax * ax + az * az - radius * radius;
            float along = ax * dx + az * dz;
            if (along >= 0f || separation < -.09f) continue;
            float discriminant = along * along - travel2 * separation;
            if (discriminant < 0f) continue;
            float time = Math.max(0f, (-along - (float) Math.sqrt(discriminant)) / travel2);
            if (time > 1f) continue;
            float x = fromX + dx * time, z = fromZ + dz * time;
            float nx = actor.x - x, nz = actor.z - z;
            float length = (float) Math.hypot(nx, nz);
            if (length < .08f) continue;
            nx /= length; nz /= length;
            float otherX = actor.speed * sine(actor.heading), otherZ = -actor.speed * cosine(actor.heading);
            float closing = (vx - otherX) * nx + (vz - otherZ) * nz;
            if (closing <= 1.25f || !environment.lineClear(x, fromY + (toY-fromY)*time + .91f, z,
                    actor.x, actor.y + .91f, actor.z)) continue;
            float strength = clampUnit((closing - 1.25f) / 3.85f);
            float tangent = (vz - otherZ) * nx - (vx - otherX) * nz;
            beginImpact(actor, nx, nz, tangent, strength, true);
            response = Math.max(response, .16f + .84f * strength);
        }
        return response;
    }

    void blockCourierWalker(Runner hero, float fromX, float fromZ) {
        float dx = hero.x - fromX, dz = hero.z - fromZ;
        float travel2 = dx * dx + dz * dz;
        if (travel2 < .000001f) return;
        float radius = Runner.RADIUS + RADIUS;
        float first = 1f;
        Actor blocker = null;
        for (Actor actor : actors) {
            if (actor.courierTerritory == null || actor.onBicycle || !uprightRival(actor)
                    || actor.state == State.STAGGER || Math.abs(hero.y - actor.y) > .44f) continue;
            float x = fromX - actor.x, z = fromZ - actor.z;
            float along = x * dx + z * dz;
            if (along >= 0) continue;
            float separation = x * x + z * z - radius * radius;
            float discriminant = along * along - travel2 * separation;
            if (discriminant < 0f) continue;
            float contact = Math.max(0f, (-along - (float) Math.sqrt(discriminant)) / travel2);
            if (contact >= first) continue;
            first = contact;
            blocker = actor;
        }
        if (blocker == null) return;
        hero.x = fromX + first * dx;
        hero.z = fromZ + first * dz;
        float nx = hero.x - blocker.x, nz = hero.z - blocker.z;
        float length = (float) Math.hypot(nx, nz);
        if (length < .001f) {
            hero.vx = hero.vz = 0f;
        } else {
            nx /= length;
            nz /= length;
            float inward = Math.min(0f, hero.vx * nx + hero.vz * nz);
            hero.vx -= inward * nx;
            hero.vz -= inward * nz;
        }
        hero.speed = (float) Math.hypot(hero.vx, hero.vz);
        float floor = environment.bodyFloor(hero.x, hero.z, hero.y + .18f, 0f);
        if (finite(floor)) hero.y = floor;
    }

    private void bodyContact(Actor a, float x, float y, float z, float heading, float halfWidth,
                             float halfLength, float dx, float dz, float turn, float dt, ImpactEffects markEffects) {
        float c = cosine(heading), s = sine(heading);
        float wx = a.x - x, wz = a.z - z;
        float across = Math.max(-halfWidth, Math.min(halfWidth, c * wx + s * wz));
        float along = Math.max(-halfLength, Math.min(halfLength, c * wz - s * wx));
        float edgeX = c * across - s * along, edgeZ = s * across + c * along;
        float nx = wx - edgeX, nz = wz - edgeZ;
        float separation = (float) Math.hypot(nx, nz);
        if (separation <= .001f) return;
        nx /= separation;
        nz /= separation;
        float vx = (dx - turn * edgeZ) / dt, vz = (dz + turn * edgeX) / dt;
        float closing = vx * nx + vz * nz;
        boolean mounted = markEffects != null;
        if (!mounted) {
            // The footprint scales the animation for larger and smaller in-game rides.
            closing *= .52f + .48f * clampUnit((halfWidth * halfLength - .13f) / 1.33f);
        }
        if (closing < .75f || !finite(closing)) return;
        float sightX = mounted ? x : x + edgeX + .085f * nx;
        float sightZ = mounted ? z : z + edgeZ + .085f * nz;
        if (a.mountedMotorcycle != null) {
            if (closing >= MARK_HARD_CLOSING && environment.lineClear(sightX, y + 1.34f, sightZ, a.x, a.y + 1.34f, a.z))
                a.mountedMotorcycle.strikeMotorcycleRider(sightX, sightZ, clampUnit(.68f + (closing - MARK_HARD_CLOSING) * .11f));
            return;
        }
        if (!environment.lineClear(sightX, y + .58f, sightZ, a.x, a.y + .58f, a.z)) return;
        float gallopTravel = MARK_GALLOP_SPEED * dt;
        if (mounted && closing >= MARK_HARD_CLOSING && dx * dx + dz * dz >= gallopTravel * gallopTravel) {
            markEffects.pedestrianImpact(a.x, a.y, a.z, nx, nz, clampUnit((closing - MARK_HARD_CLOSING) / 3.4f));
            replaceAfterMarkImpact(a);
            return;
        }
        beginImpact(a, nx, nz, vz * nx - vx * nz, clampUnit((closing - .75f) / 9.25f), false);
    }

    private static void replaceAfterMarkImpact(Actor a) {
        interruptDailyWork(a, false);
        stopConversationMotion(a);
        if (a.kind == Kind.RIVAL) {
            // Territory progress still needs this ID. A cyclist observes defeat and releases its bike.
            a.contactsLeft = 0;
            a.state = State.DOWN;
            a.replacedByImpact = true;
            return;
        }
        if (a.street != null) {
            a.street.actor = -1;
            a.street = null;
        }
        a.id = -1;
    }

    private void beginImpact(Actor a, float nx, float nz, float tangent, float strength, boolean player) {
        boolean jumping = a.conversationJump == ConversationJump.FLIGHT;
        HeightMove link = a.heightMove;
        float support = jumping ? a.jumpFloor : a.y;
        float rise = jumping ? a.jumpVelocity : 0f;
        if (link != null) {
            support = environment.bodyFloor(a.x, a.z, a.y + .04f, 0f);
            if (!finite(support) || support > a.y + .04f) support = Math.min(link.startY, link.endY);
            if (link.drop && link.time > link.load) rise = link.verticalSpeed();
            a.heightMove = null;
        }
        a.descentRecovery = 0f;
        if (mobility != null) mobility.remove(a);
        interruptDailyWork(a, true);
        stopConversationMotion(a);
        float side = Math.max(-8f, Math.min(8f, tangent)) * (.11f + .12f * strength);
        float push = player ? .32f + 3.52f * strength : .62f + 3.55f * strength;
        float scale = a.storyDog ? .72f : 1f;
        a.vehicleVX = (nx * push - nz * side) * scale;
        a.vehicleVZ = (nz * push + nx * side) * scale;
        a.vehicleVY = rise + (player ? 2.62f : 3.65f) * clampUnit((strength - .37f) / .63f) * scale;
        a.vehicleAge = 0f;
        a.vehicleDuration = .49f + .86f * strength;
        a.vehicleFloor = support;
        if (!a.vehicleReturning) {
            a.vehicleAnchorX = a.x;
            a.vehicleAnchorZ = a.z;
        }
        a.vehicleHeading = a.heading;
        a.vehicleReturning = false;
        a.vehicleTilt = .14f + .86f * strength;
        a.vehicleTwist = Math.max(-1f, Math.min(1f, tangent * .12f)) * (.26f + .92f * strength);
        float travel = (float) Math.hypot(a.vehicleVX, a.vehicleVZ);
        a.impactX = travel > .001f ? a.vehicleVX / travel : nx;
        a.impactZ = travel > .001f ? a.vehicleVZ / travel : nz;
        if (!a.storyDog && strength >= .54f && ragdollBudgetAvailable()) {
            if (a.ragdoll == null) a.ragdoll = new NpcRagdoll();
            a.ragdoll.launch(a.x, a.y, a.z, a.heading, a.phase, a.swing, a.vehicleVX, a.vehicleVY, a.vehicleVZ,
                    a.impactX, a.impactZ, strength, a.vehicleTwist * 2.7f, a.kind == Kind.STORY || a.street != null);
            a.recoveryX = a.x;
            a.recoveryZ = a.z;
        }
        a.speed = a.swing = a.running = a.attackPose = 0f;
        if (a.state == State.WINDUP || a.state == State.RECOVERY) {
            a.state = State.CHASE;
            a.senseIn = 0f;
        }
    }

    private boolean ejectMotorcycleRider(Actor a, RideSystem.Vehicle bike, float nx, float nz,
                                         float vx, float vz, float strength) {
        if (a.id < 0 || a.mountedMotorcycle != bike || a.reactingToImpact()) return false;
        float rightX = cosine(bike.heading), rightZ = sine(bike.heading);
        float across = nx * rightX + nz * rightZ;
        float side = Math.copySign(1f, Math.abs(across) > .15f ? across : bike.lean);
        float dx = nx * .62f + rightX * side * .77f;
        float dz = nz * .62f + rightZ * side * .77f;
        float direction = (float)Math.hypot(dx, dz);
        dx /= direction;
        dz /= direction;
        float push = 2.1f + 2.6f * strength;
        float carry = Math.min(.58f, 5f / (float)Math.hypot(vx, vz));
        float bodyVX = carry * vx + dx * push, bodyVZ = carry * vz + dz * push;
        if (a.ragdoll == null) a.ragdoll = new NpcRagdoll();
        a.ragdoll.launchRider(bike, bodyVX, 1.35f + 1.7f * strength, bodyVZ, dx, dz, strength, side * 2.1f);
        // Keep the collision pose when the trip/courier later releases its controls.
        a.x = a.recoveryX = bike.x;
        a.z = a.recoveryZ = bike.z;
        a.y = a.vehicleFloor = bike.y;
        a.heading = a.vehicleHeading = bike.heading;
        a.vehicleAnchorX = a.homeX;
        a.vehicleAnchorZ = a.homeZ;
        a.impactX = dx;
        a.impactZ = dz;
        a.vehicleDuration = 1f;
        a.vehicleReturning = false;
        a.onBicycle = false;
        detachMotorcycleRider(a);
        if (mobility != null) mobility.remove(a);
        interruptDailyWork(a, true);
        stopConversationMotion(a);
        a.speed = a.swing = a.running = a.attackPose = 0f;
        return true;
    }

    private boolean ragdollBudgetAvailable() {
        int used = 0;
        for (Actor actor : actors) {
            if (actor.id >= 0 && actor.ragdoll != null && actor.ragdoll.active() && ++used >= MAX_ACTIVE_RAGDOLLS)
                return false;
        }
        return true;
    }

    private void tickVehicleContact(Actor a, float dt) {
        if (a.ragdoll != null && a.ragdoll.active()) {
            tickRagdoll(a, dt);
            return;
        }
        boolean air = a.vehicleVY > 0f || a.y > a.vehicleFloor + .01f;
        float distance = dt * Math.max(Math.abs(a.vehicleVY), (float) Math.hypot(a.vehicleVX, a.vehicleVZ));
        int steps = Math.max(1, Math.min(VEHICLE_MOTION_LIMIT, (int) Math.ceil(distance / VEHICLE_MOTION_SPACING)));
        float slice = dt / steps;
        for (int i = 0; i < steps; i++) {
            float x = a.vehicleVX * slice, z = a.vehicleVZ * slice;
            if ((x != 0f || z != 0f) && !moveDuringVehicleContact(a, x, z)) {
                if (x != 0f && moveDuringVehicleContact(a, x, 0f)) a.vehicleVZ = 0f;
                else if (z != 0f && moveDuringVehicleContact(a, 0f, z)) a.vehicleVX = 0f;
                else if (canOccupy(a.x, a.z, RADIUS, a.vehicleFloor))
                    a.vehicleVX = a.vehicleVZ = 0f;
                // A sliding vehicle can momentarily cover the starting point.
                // Keep the decaying impulse until there is an open step.
            }
            float nextY = a.y + a.vehicleVY * slice - .5f * VEHICLE_DROP * slice * slice;
            float top = a.storyDog ? .95f : 1.57f;
            if (nextY > a.y && !environment.lineClear(a.x, a.y + top, a.z, a.x, nextY + top, a.z)) {
                a.y = Math.max(a.y, a.vehicleFloor);
                a.vehicleVY = 0f;
            } else {
                a.y = Math.max(a.vehicleFloor, nextY);
                a.vehicleVY = nextY > a.vehicleFloor ? a.vehicleVY - VEHICLE_DROP * slice : 0f;
            }
        }
        float drag = Math.max(0f, 1f - (air ? 1.7f : 5.9f) * dt);
        a.vehicleVX *= drag;
        a.vehicleVZ *= drag;
        a.vehicleAge += dt;
        if (a.vehicleAge >= a.vehicleDuration) {
            finishImpact(a);
            return;
        }
        float phase = a.vehicleAge / a.vehicleDuration;
        float balance = smooth(phase / .38f) * (1f - smooth((phase - .58f) / .42f));
        float tilt = a.vehicleTilt * balance;
        a.fall = tilt <= .01f ? tilt : Math.min(tilt, fallExtent(a, 0f, a.vehicleFloor));
        a.kneel = tilt - a.fall;
        a.recoil = (.27f + .73f * a.vehicleTilt) * Math.max(0f, sine(PI * clampUnit(phase / .83f)));
        a.heading = wrapAngle(a.vehicleHeading + a.vehicleTwist * balance);
    }

    private void tickRagdoll(Actor a, float dt) {
        NpcRagdoll body = a.ragdoll;
        body.advance(dt, environment, activeCar());
        float floor = environment.bodyFloor(body.x(), body.z(), body.y() + .20f, RADIUS);
        if (finite(floor) && canOccupy(body.x(), body.z(), RADIUS, floor)) {
            a.recoveryX = body.x();
            a.recoveryZ = body.z();
            a.vehicleFloor = floor;
        } else if (body.fromMotorcycle() && !canOccupy(a.recoveryX, a.recoveryZ, RADIUS, a.vehicleFloor)) {
            findRiderFooting(a, body.x(), body.z());
        }
        a.x = a.recoveryX;
        a.z = a.recoveryZ;
        float weight = body.weight();
        a.y = a.vehicleFloor + Math.max(0f, body.y() - a.vehicleFloor - .875f) * weight;
        a.fall = Math.min(body.tilt(), fallExtent(a, 0f, a.vehicleFloor)) * weight;
        a.kneel = .8f * (1f - weight) * weight;
        a.recoil = weight * .38f;
        if (!body.active()) finishImpact(a);
    }

    private void findRiderFooting(Actor actor, float fromX, float fromZ) {
        float fromY = actor.vehicleFloor;
        float direction = bearing(actor.impactX, actor.impactZ);
        for (int ring = 1; ring <= 5; ring++) {
            float distance = .38f * ring;
            for (int step = 0; step < 8; step++) {
                float angle = direction + step * PI / 4f;
                float x = fromX + distance * sine(angle), z = fromZ - distance * cosine(angle);
                float floor = environment.bodyFloor(x, z, fromY + .18f, RADIUS);
                if (!(Math.abs(floor - fromY) <= .18f) || !canOccupy(x, z, RADIUS, floor)
                        || occupied(actor, x, floor, z, RADIUS)
                        || !environment.lineClear(fromX, fromY + 1.36f, fromZ, x, floor + 1.36f, z)) continue;
                actor.recoveryX = x;
                actor.recoveryZ = z;
                actor.vehicleFloor = floor;
                return;
            }
        }
    }

    private static void finishImpact(Actor actor) {
        actor.vehicleDuration = actor.fall = actor.kneel = actor.recoil = 0f;
        actor.y = actor.vehicleFloor;
        actor.heading = actor.vehicleHeading;
        actor.vehicleReturning = actor.street != null ? !actor.street.contains(actor.x, actor.z)
                : actor.kind == Kind.STORY && distance2(actor.x, actor.z, actor.vehicleAnchorX, actor.vehicleAnchorZ) > .16f * .16f;
        if (actor.kind == Kind.RIVAL && actor.contactsLeft == 0 && actor.state != State.DOWN) {
            actor.state = State.FALL;
            actor.timer = FALL_SECONDS;
        }
    }

    private boolean moveDuringVehicleContact(Actor a, float dx, float dz) {
        float x = a.x + dx, z = a.z + dz;
        float floor = environment.floor(x, z);
        float maxDrop = a.street != null || a.kind == Kind.STORY ? .18f : .74f;
        if (!finite(floor) || floor > a.y + .18f || floor < a.vehicleFloor - maxDrop
                || !canOccupy(x, z, RADIUS, floor)
                || occupied(a, x, Math.max(a.y, floor), z, RADIUS)) return false;
        a.x = x;
        a.z = z;
        a.vehicleFloor = floor;
        return true;
    }

    private boolean returnAfterVehicle(Actor a, float dt, float heroX, float heroY, float heroZ) {
        float dx = a.vehicleAnchorX - a.x, dz = a.vehicleAnchorZ - a.z;
        float distance = (float) Math.hypot(dx, dz);
        if (distance <= .15f || a.street != null && a.street.contains(a.x, a.z)) {
            a.vehicleReturning = false;
            a.speed = 0f;
            return false;
        }
        float heading = bearing(dx, dz);
        turn(a, heading, 6f * dt);
        float pace = 1.34f + Math.min(.86f, Math.max(0f, distance - 1.5f) * .34f);
        if (advance(a, dt, pace, distance, heading, heroX, heroY, heroZ)) return true;
        for (float angle : DETOUR_ANGLES) {
            if (advance(a, dt, 1.04f, distance, heading + angle, heroX, heroY, heroZ)
                    || advance(a, dt, 1.04f, distance, heading - angle, heroX, heroY, heroZ)) break;
        }
        return true;
    }

    /** Update on the GL thread, with the hero's current foot position. */
    void step(float dt, float heroX, float heroY, float heroZ, boolean heroTargetable) {
        step(dt, heroX, heroY, heroZ, heroTargetable, 0f, Float.NaN, false);
    }

    /** The phase is in radians, with a foot contact at each multiple of pi. */
    void step(float dt, float heroX, float heroY, float heroZ, boolean heroTargetable,
              float heroSpeed, float heroPhase, boolean heroGrounded) {
        step(dt, heroX, heroY, heroZ, heroTargetable, heroSpeed, heroPhase, heroGrounded, null);
    }

    /** A non-null damage sink enables survival combat. Called only from the simulation thread. */
    void step(float dt, float heroX, float heroY, float heroZ, boolean heroTargetable,
              float heroSpeed, float heroPhase, boolean heroGrounded, HeroDamage heroDamage) {
        if (!(dt > 0f) || !finite(dt)) return;
        dt = Math.min(dt, .10f);
        heroTargetable &= finite(heroX) && finite(heroY) && finite(heroZ);
        guidePaused = !heroTargetable;
        if (activeGuide != null && (!isGuiding(activeGuide.actor) || !activeGuide.actor.livingHuman())) stopGuide();
        updateGathering(dt);
        recordFootfall(dt, heroX, heroY, heroZ, heroTargetable, heroSpeed, heroPhase, heroGrounded);
        if (streets.length != 0 && finite(heroX) && finite(heroZ)) refreshStreets(dt, heroX, heroZ);
        for (Actor a : actors) {
            if (a.dailyWork != null && (!heroTargetable || a.onBicycle || a.storyOnMark || a.storyAsleep)) {
                interruptDailyWork(a, true);
            }
            if (a.id < 0 || a.replacedByImpact || a.storyAsleep) continue;
            a.elapsed += dt;
            if (a.elapsed >= 10f) a.elapsed -= 10f;
            a.dailyCooldown = Math.max(0f, a.dailyCooldown - dt);
            a.mobilityCooldown = Math.max(0f, a.mobilityCooldown - dt);
            a.cueAge += dt;
            if (a.onBicycle || a.storyOnMark) continue;
            if (a.reactingToImpact()) {
                tickVehicleContact(a, dt);
            } else if (!a.vehicleReturning || !returnAfterVehicle(a, dt, heroX, heroY, heroZ)) {
                if (a.kind == Kind.RIVAL) tickRival(a, dt, heroX, heroY, heroZ, heroTargetable, heroDamage);
                else if (a.mobilityTrip != null) {
                    if (!a.inResidentTransport()) senseDanger(a, dt);
                } else if (a.livingHuman()) tickHuman(a, dt, heroX, heroY, heroZ);
                else if (a.kind == Kind.HUMAN) react(a, dt, heroX, heroY, heroZ);
            }
            float normalSpeed = a.kind == Kind.RIVAL ? 1.52f : 1.12f;
            a.swing = approach(a.swing, Math.min(1f, a.speed / normalSpeed), dt * (a.speed > 0f ? 5.5f : 10f));
            float run = clampUnit((a.speed - 1.18f) / 1.28f);
            a.running = approach(a.running, run, dt * 5f);
            float threat = a.state == State.CHASE || a.state == State.WINDUP || a.state == State.RECOVERY
                    ? 1f : a.state == State.ALERT ? .58f
                    : a.state == State.SEARCH ? .36f : 0f;
            a.aggression = approach(a.aggression, threat, dt * 2.8f);
        }
    }

    private void refreshStreets(float dt, float heroX, float heroZ) {
        streetRefresh -= dt;
        if (streetRefresh > 0f) return;
        int count = 0;
        for (Actor a : actors) {
            if (a.id < 0 || !a.streamedResident) continue;
            if (!a.reactingToImpact() && distance2(heroX, heroZ, a.x, a.z) > STREET_REMOVE * STREET_REMOVE) {
                if (a.onOuting || isGuiding(a) || a.meetingWalk != null || a.mobilityTrip != null && a.mobilityTrip.withPlayer()) { count++; continue; }
                if (mobility != null) mobility.remove(a);
                interruptDailyWork(a, false);
                stopConversationMotion(a);
                if (a.street != null) a.street.actor = -1;
                a.id = -1;
                a.street = null;
            } else if (a.street != benchRoute) count++;
        }
        streetRefresh = count >= MAX_STREET ? .55f : .17f;
        refreshPlazaCrowd(heroX, heroZ);
        if (benchRoute.actor < 0) {
            float distance = distance2(heroX, heroZ, benchRoute.x, benchRoute.z);
            if (distance >= 8f * 8f && distance <= 42f * 42f) spawnStreet(benchRoute, 2, 1);
        }
        if (count >= MAX_STREET) return;
        int occupiedResidents = 0;
        for (Actor actor : actors) {
            if (actor.livingHuman()) occupiedResidents |= 1 << actor.dialoguePersona;
        }
        StreetRoute choice = null;
        float best = Float.POSITIVE_INFINITY;
        for (StreetRoute route : streets) {
            if (route.actor >= 0 || (occupiedResidents & (1 << route.resident)) != 0) continue;
            float distance = distance2(heroX,heroZ,route.x,route.z);
            if (distance < STREET_NEAR * STREET_NEAR || distance > STREET_FAR * STREET_FAR) continue;
            float score = Math.abs(distance - 22f * 22f);
            if (score >= best) continue;
            float y = environment.floor(route.x, route.z);
            if (!finite(y) || occupied(null,route.x,y,route.z,2.1f)
                    || !canOccupy(route.x,route.z,RADIUS,y)) continue;
            choice = route;
            best = score;
        }
        if (choice == null) return;
        int direction = (nextId & 1) == 0 ? 1 : -1;
        int target = choice.seed + (direction > 0 ? 2 : 0);
        spawnStreet(choice, target, direction);
    }

    private void refreshPlazaCrowd(float heroX, float heroZ) {
        if (plazaResidents == null) return;
        for (int i = 0; i < plazaResidents.length; i++) {
            Actor resident = find(plazaResidents[i]);
            if (resident != null) {
                if (!resident.reactingToImpact() && distance2(heroX, heroZ, resident.x, resident.z) > STREET_REMOVE * STREET_REMOVE) {
                    if (resident.onOuting || isGuiding(resident) || resident.meetingWalk != null
                            || resident.mobilityTrip != null && resident.mobilityTrip.withPlayer()) continue;
                    if (mobility != null) mobility.remove(resident);
                    interruptDailyWork(resident, false);
                    stopConversationMotion(resident);
                    resident.id = plazaResidents[i] = -1;
                }
                continue;
            }
            float[] point = PLAZA_PEDESTRIANS[i];
            if (distance2(heroX, heroZ, point[0], point[1]) <= STREET_FAR * STREET_FAR) {
                int residentId = PLAZA_CAST[i].ordinal();
                plazaResidents[i] = spawn(Kind.HUMAN, point[0], point[1], point[2], residentAppearance(residentId), residentId);
            }
        }
    }

    private void spawnStreet(StreetRoute choice, int target, int direction) {
        float heading = bearing(choice.points[target] - choice.x, choice.points[target+1] - choice.z);
        int actorId = spawn(Kind.HUMAN, choice.x, choice.z, heading, residentAppearance(choice.resident), choice.resident);
        if (actorId < 0) return;
        Actor a = find(actorId);
        choice.actor = actorId;
        a.street = choice;
        a.streamedResident = true;
        a.streetTarget = target;
        a.streetDirection = direction;
    }

    private static int residentAppearance(int resident) { return STREET_APPEARANCE + resident % STREET_MODELS; }

    private void recordFootfall(float dt, float x, float y, float z, boolean targetable,
                                float speed, float phase, boolean grounded) {
        if (!targetable || !finite(speed) || !finite(phase)) {
            previousHero = false;
            noiseTime = 0f;
            return;
        }
        noiseTime = Math.max(0f, noiseTime - dt);
        int half = (int) Math.floor(phase / PI);
        boolean landing = previousHero && grounded && !previousGrounded;
        boolean stride = previousHero && grounded && speed > .27f && half != previousHalf;
        previousHero = true;
        previousGrounded = grounded;
        previousHalf = half;
        if (!landing && !stride) return;
        noiseX = x;
        noiseY = y;
        noiseZ = z;
        noiseRadius = landing ? 7.4f : 2.5f + 6.4f * clampUnit((speed - .35f) / 4.5f);
        noiseTime = .34f;
        noiseRevision++;
    }

    private void tickHuman(Actor a, float dt, float heroX, float heroY, float heroZ) {
        senseDanger(a, dt);
        a.descentRecovery = Math.max(0f, a.descentRecovery - dt);
        float alert = a.state == State.STARTLED || a.state == State.RETREAT || a.state == State.HOLD ? a.alarm : 0f;
        a.guard = approach(a.guard, a.sheltered ? alert * .56f : alert, (alert > a.guard ? 6f : 1.8f) * dt);
        a.startle = approach(a.startle, 0f, 4.9f * dt);
        NpcResidents.Activity activity = a.resident.at(residentMinute);
        float glance = a.state == State.PAUSE && a.readyToTalk()
                ? activity.glance * sine(a.elapsed * 1.05f) : 0f;
        if ((a.state == State.RETREAT || a.state == State.HOLD) && a.dangerId >= 0) {
            float offset = wrapAngle(bearing(a.dangerX - a.x, a.dangerZ - a.z) - a.heading);
            float scan = .25f + .75f * (.5f + .5f * sine(a.elapsed * 4.7f));
            glance = scan * Math.max(-1.15f, Math.min(1.15f, offset));
        }
        a.lookYaw = approach(a.lookYaw, glance, 3.8f * dt);
        if (a.heightMove != null) {
            interruptDailyWork(a, true);
            clearSocialState(a);
            tickHeightMove(a, dt, heroX, heroY, heroZ);
            return;
        }
        if (isGuiding(a) && tickGuide(a, dt, heroX, heroY, heroZ)) return;
        if (a.outingHeld && a.mood == NpcAgent.Mood.CALM) return;
        if (tickMeetingWalk(a, dt, heroX, heroY, heroZ)) return;
        if (tickDailyWork(a, dt, heroX, heroY, heroZ)) return;
        if (tickConversationMotion(a, dt, heroX, heroY, heroZ)) return;
        if (returnFromGuide(a, dt, heroX, heroY, heroZ)) return;
        if (tickAgencyActivity(a, dt, heroX, heroY, heroZ)) return;
        if (a.street != null && a.street.heightLinks != 0 && a.readyToTalk() && a.state != State.RETURN) {
            followHeightRoute(a, dt, heroX, heroY, heroZ);
            return;
        }

        switch (a.state) {
            case STARTLED:
                a.timer = Math.max(0f, a.timer - dt);
                a.startle = a.alarm * sine(PI * (1f - a.timer / STARTLE_SECONDS));
                turn(a, a.faceHeading, 5.8f * dt);
                if (a.timer == 0f) {
                    a.startle = 0f;
                    if (a.responseSpeed > 0f) {
                        a.state = State.RETREAT;
                        a.timer = a.shortStep ? 1.7f : 3.5f;
                    } else hold(a, Cue.NONE);
                }
                break;
            case RETREAT:
                retreat(a, dt, heroX, heroY, heroZ);
                break;
            case HOLD:
                watch(a, dt);
                break;
            case RETURN:
                follow(a, dt, .98f, .14f, heroX, heroY, heroZ);
                if (distance2(a.x, a.z, a.goalX, a.goalZ) <= .19f * .19f || a.stalled > 2.6f) pause(a, .45f);
                break;
            case PAUSE:
                a.timer -= dt;
                if (a.timer <= 0f) choosePatrol(a);
                break;
            case TURN:
                if (turn(a, bearing(a.goalX - a.x, a.goalZ - a.z), 1.95f * dt) <= .09f) a.state = State.WALK;
                break;
            case WALK:
                float dx = a.goalX - a.x, dz = a.goalZ - a.z;
                float distance = (float) Math.sqrt(dx * dx + dz * dz);
                if (distance <= .14f) {
                    pause(a, (.75f + a.nextFloat() * 1.25f) * activity.pause);
                    break;
                }
                float heading = bearing(dx, dz);
                turn(a, heading, 1.95f * dt);
                float cruise = (.98f + (a.appearance & 3) * .065f) * activity.pace;
                if (a.residentJogger() && a.street != null && a.street.heightLinks == 0) cruise = 2.62f;
                if (a.activityLeft > 0f && a.chosenActivity == NpcAgency.Action.HURRY) cruise += .28f;
                float speed = Math.min(cruise, .23f + distance * 1.55f);
                if (!advance(a, dt, speed, distance, a.street == null ? a.heading : heading, heroX, heroY, heroZ)) {
                    if (a.street != null) reverseStreet(a);
                    pause(a, .22f + a.nextFloat() * .38f);
                }
                break;
            default:
                break;
        }
    }

    private void followHeightRoute(Actor a, float dt, float heroX, float heroY, float heroZ) {
        if (a.state == State.PAUSE && (a.timer -= dt) > 0f) return;
        int target = a.streetTarget;
        boolean link = a.street.hasHeightLink(target);
        int walkTo = link ? target - 2 : target;
        float[] points = a.street.points;
        float dx = points[walkTo] - a.x, dz = points[walkTo + 1] - a.z;
        float distance = (float) Math.hypot(dx, dz);
        if (distance <= GOAL_TOLERANCE) {
            if (!link) {
                advanceHeightRoute(a);
                pause(a, .10f);
            } else if (turn(a, bearing(points[target] - a.x, points[target + 1] - a.z), 2.8f * dt) <= .04f) {
                a.heightMove = planHeightMove(a, points[target], points[target + 1], heroX, heroY, heroZ);
                pause(a, a.heightMove == null ? .65f : 0f);
            }
            return;
        }
        float direction = bearing(dx, dz);
        a.state = State.TURN;
        if (turn(a, direction, 2.8f * dt) > .12f) {
            a.speed = 0f;
            return;
        }
        a.state = State.WALK;
        if (!advance(a, dt, Math.min(1.25f, .25f + 1.6f * distance), distance, direction, heroX, heroY, heroZ))
            pause(a, .40f);
    }

    private static void advanceHeightRoute(Actor a) {
        a.streetTarget = a.streetTarget == a.street.points.length - 2 ? 2 : a.streetTarget + 2;
    }

    private HeightMove planHeightMove(Actor a, float x, float z, float heroX, float heroY, float heroZ) {
        float y = environment.bodyFloor(x, z, a.y + MANTLE_REACH + .025f, 0f);
        float rise = y - a.y;
        if (!finite(y) || rise > MANTLE_REACH || rise < -DESCENT_LIMIT || Math.abs(rise) < .34f ||
                !stableSupport(a.x, a.y, a.z) || !stableSupport(x, y, z)) return null;
        HeightMove motion = new HeightMove(a, x, y, z);
        return clearHeightMove(a, motion, heroX, heroY, heroZ) ? motion : null;
    }

    private boolean clearHeightMove(Actor a, HeightMove motion, float heroX, float heroY, float heroZ) {
        if (!finite(motion.duration) || motion.duration <= 0f) return false;
        float x = motion.endX, z = motion.endZ;
        float distance = (float) Math.hypot(x - a.x, z - a.z);
        if (distance > (motion.drop ? motion.airDuration * 2.8f : 1.35f)) return false;
        int probes = (int) Math.ceil(motion.duration / LINK_SAMPLE);
        for (int i = 0; i <= probes; i++) {
            if (!heightMoveClear(a, motion, motion.duration * i / probes, heroX, heroY, heroZ)) return false;
        }
        return true;
    }

    /** Brake over a nearby clear support while keeping the existing vertical velocity. */
    private HeightMove brakeDescent(Actor a, HeightMove motion, float heroX, float heroY, float heroZ) {
        float forwardX = sine(a.heading), forwardZ = -cosine(a.heading);
        float speed = motion.verticalSpeed(), pose = a.descentPoseTime();
        for (int i = 0; i < 5; i++) {
            float distance = i == 0 ? 0f : i < 3 ? .38f : .24f;
            float sign = (i & 1) == 0 ? -1f : 1f;
            float x = a.x + distance * sign * (i < 3 ? forwardZ : forwardX);
            float z = a.z + distance * sign * (i < 3 ? -forwardX : forwardZ);
            float y = environment.bodyFloor(x, z, a.y + .025f, 0f);
            if (!finite(y) || y > a.y || a.y - y > DESCENT_LIMIT + .35f || !stableSupport(x, y, z)) continue;
            boolean landedBelow = closeLevel(y, motion.endY) && motion.reachesDestination;
            HeightMove landing = new HeightMove(a, x, y, z, true, 0f, speed, pose, landedBelow);
            if (clearHeightMove(a, landing, heroX, heroY, heroZ)) return landing;
        }
        return null;
    }

    private boolean stableSupport(float x, float y, float z) {
        float inset = .16f, ceiling = y + .025f;
        return canOccupy(x, z, RADIUS, y) && closeLevel(environment.bodyFloor(x, z, ceiling, 0f), y)
                && closeLevel(environment.bodyFloor(x - inset, z, ceiling, 0f), y)
                && closeLevel(environment.bodyFloor(x + inset, z, ceiling, 0f), y)
                && closeLevel(environment.bodyFloor(x, z - inset, ceiling, 0f), y)
                && closeLevel(environment.bodyFloor(x, z + inset, ceiling, 0f), y);
    }

    private static boolean closeLevel(float actual, float desired) { return Math.abs(actual - desired) <= .035f; }

    private boolean heightMoveClear(Actor a, HeightMove motion, float t, float heroX, float heroY, float heroZ) {
        float x = motion.x(t), y = motion.height(t), z = motion.z(t);
        return bodyVolumeClear(x, y, z) && !occupied(a, x, y, z, RADIUS)
                && !(Math.abs(y - heroY) < 1.45f && distance2(x, z, heroX, heroZ) < .61f * .61f);
    }

    private void tickHeightMove(Actor a, float dt, float heroX, float heroY, float heroZ) {
        HeightMove motion = a.heightMove;
        int count = (int) Math.ceil(dt / LINK_SAMPLE);
        float slice = dt / count;
        for (int i = 0; i < count; i++) {
            float next = motion.backingOut ? Math.max(0f, motion.time - slice)
                    : Math.min(motion.duration, motion.time + slice);
            if (!heightMoveClear(a, motion, next, heroX, heroY, heroZ)) {
                if (motion.drop && (motion.time > motion.load || motion.load == 0f)) {
                    HeightMove landing = brakeDescent(a, motion, heroX, heroY, heroZ);
                    if (landing != null) a.heightMove = landing;
                    return;
                }
                motion.backingOut = true;
                return;
            }
            a.x = motion.x(next);
            a.y = motion.height(next);
            a.z = motion.z(next);
            motion.time = next;
            if (next == 0f || next == motion.duration) {
                a.heightMove = null;
                if (next > 0f && motion.reachesDestination) advanceHeightRoute(a);
                if (a.readyToTalk()) pause(a, next > 0f ? .42f : .65f);
                if (next > 0f && motion.drop) a.descentRecovery = JUMP_RECOVERY;
                return;
            }
        }
    }

    private boolean tickConversationMotion(Actor a, float dt, float heroX, float heroY, float heroZ) {
        boolean available = canConverseMotion(a);
        a.conversationTime = available ? Math.max(0f, a.conversationTime - dt) : 0f;
        boolean listening = a.conversationTime > 0f;
        // Once in the air, preserve momentum even when a threat takes over the dialogue.
        if (!available && a.conversationJump != ConversationJump.FLIGHT) {
            stopConversationMotion(a);
            return false;
        }
        ageSocialState(a, dt);
        a.gestureCooldown = Math.max(0f, a.gestureCooldown - dt);
        float attention = 0f;
        if (listening && a.conversationJump == ConversationJump.NONE) {
            if (a.socialMotion == SocialMotion.NONE) attention = 1f;
            if (a.socialMotion == SocialMotion.BRACE) attention = .45f;
        }
        a.socialListen = approach(a.socialListen, attention, dt * 5.2f);
        if (tickSocialMotion(a, dt, heroX, heroY, heroZ)) return true;
        if (listening && a.gesture != NpcAgent.Gesture.POINT) faceConversation(a, dt, 5.1f);
        if (a.gesture != NpcAgent.Gesture.NONE) {
            float duration = a.gesture == NpcAgent.Gesture.WAVE ? .98f
                    : a.gesture == NpcAgent.Gesture.POINT ? .92f : .66f;
            a.gesturePhase = clampUnit(a.gesturePhase + dt / duration);
            if (a.gesturePhase == 1f) cancelGesture(a);
            a.speed = 0f;
            return true;
        }
        if (a.conversationJump == ConversationJump.PREPARE) {
            a.jumpAge += dt;
            a.speed = 0f;
            if (a.jumpAge < JUMP_PREPARATION) return true;
            float floor = openJumpFloor(a);
            if (!finite(floor)) {
                a.conversationJump = ConversationJump.NONE;
                return canConverseMotion(a) && listening;
            }
            dt = a.jumpAge - JUMP_PREPARATION;
            a.jumpAge = 0f;
            a.y = a.jumpFloor = floor;
            a.jumpVelocity = JUMP_SPEED;
            a.conversationJump = ConversationJump.FLIGHT;
            if (dt <= 0f) return true;
        }
        if (a.conversationJump == ConversationJump.FLIGHT) {
            a.speed = 0f;
            advanceConversationFlight(a, dt);
            return true;
        }
        if (a.conversationJump == ConversationJump.LANDING) {
            a.jumpAge += dt;
            a.speed = 0f;
            if (a.jumpAge < JUMP_RECOVERY) return true;
            a.conversationJump = ConversationJump.NONE;
        }
        if (listening) a.speed = 0f;
        return listening;
    }

    private static void ageSocialState(Actor a, float dt) {
        a.socialTime = Math.max(0f, a.socialTime - dt);
        if (a.socialTime == 0f) {
            if (a.socialMotion == SocialMotion.NONE) a.mood = NpcAgent.Mood.CALM;
            else settleSocialMotion(a, 1.4f);
        }
        float brace;
        switch (a.mood) {
            case DEFENSIVE: brace = .90f; break;
            case SCARED: brace = a.socialDelay > 0f ? .78f : .33f; break;
            case WARY: brace = .12f; break;
            default: brace = 0f; break;
        }
        a.socialBrace = approach(a.socialBrace, brace, dt * (brace > a.socialBrace ? 5.7f : 2.3f));
    }

    private boolean tickSocialMotion(Actor a, float dt, float heroX, float heroY, float heroZ) {
        if (a.socialMotion == SocialMotion.NONE) return false;
        if (a.socialDelay > 0f || a.socialMotion == SocialMotion.BRACE) {
            a.socialDelay = Math.max(0f, a.socialDelay - dt);
            faceConversation(a, dt, 7.2f);
            a.speed = 0f;
            return true;
        }
        float dx = a.socialGoalX - a.x, dz = a.socialGoalZ - a.z;
        float distance = (float) Math.hypot(dx, dz);
        boolean running = a.socialMotion == SocialMotion.FLEE;
        boolean cutOff = running && Math.abs(a.y - heroY) <= CONVERSATION_LEVEL
                && distance2(a.x, a.z, heroX, heroZ) < PURSUIT_DISTANCE * PURSUIT_DISTANCE
                && dx * (heroX - a.x) + dz * (heroZ - a.z) > .30f;
        if (distance <= .13f || cutOff) {
            finishEscapeStep(a, running, heroX, heroY, heroZ);
            return true;
        }
        float direction = bearing(dx, dz);
        if (turn(a, direction, 8.2f * dt) >= .24f) {
            a.speed = 0f;
            return true;
        }
        float pace = Math.min(running ? 2.64f : .90f, .28f + distance * 3f);
        if (!advance(a, dt, pace, distance, direction, heroX, heroY, heroZ)) {
            finishEscapeStep(a, running, heroX, heroY, heroZ);
        }
        return true;
    }

    private void finishEscapeStep(Actor a, boolean running, float heroX, float heroY, float heroZ) {
        if (running && distance2(a.x, a.z, heroX, heroZ) < PURSUIT_DISTANCE * PURSUIT_DISTANCE
                && canHearPlayer(a, heroX, heroY, heroZ)) {
            if (chooseEscape(a, 4.2f, heroX, heroZ, true)) return;
            a.mood = NpcAgent.Mood.DEFENSIVE;
            startSocialMotion(a, SocialMotion.BRACE, 0f, Math.min(2.25f, a.socialTime));
        } else settleSocialMotion(a, 1.4f);
    }

    private static void faceConversation(Actor a, float dt, float turnSpeed) {
        if (distance2(a.x, a.z, a.conversationX, a.conversationZ) > .035f * .035f) {
            turn(a, bearing(a.conversationX - a.x, a.conversationZ - a.z), turnSpeed * dt);
        }
    }

    private void advanceConversationFlight(Actor a, float dt) {
        a.jumpAge += dt;
        float next = a.y + (a.jumpVelocity - .5f * JUMP_GRAVITY * dt) * dt;
        if (next > a.y && !jumpVolumeClear(a, next)) {
            a.jumpVelocity = 0f;
            return;
        }
        a.jumpVelocity -= JUMP_GRAVITY * dt;
        if (next <= a.jumpFloor) {
            a.y = a.jumpFloor;
            a.jumpAge = a.jumpVelocity = 0f;
            a.conversationJump = ConversationJump.LANDING;
        } else a.y = next;
    }

    private void senseDanger(Actor a, float dt) {
        a.dangerMissing += dt;
        a.senseIn -= dt;
        if (a.senseIn > 0f) return;
        a.senseIn = .15f + a.nextFloat() * .06f;
        Actor danger = null;
        float nearest = SURVIVOR_SIGHT * SURVIVOR_SIGHT;
        a.visibleDangers = 0;
        for (int slot = 0; slot < CAPACITY; slot++) {
            Actor other = actors[slot];
            if (!uprightRival(other) || Math.abs(other.y - a.y) > 1.1f) continue;
            float d = distance2(a.x, a.z, other.x, other.z);
            if (d >= SURVIVOR_SIGHT * SURVIVOR_SIGHT ||
                    !environment.lineClear(a.x, a.y + 1.22f, a.z, other.x, other.y + 1.2f, other.z)) continue;
            a.visibleDangers |= 1L << slot;
            if (d < nearest) {
                danger = other;
                nearest = d;
            }
        }
        if (danger == null) return;
        boolean first = a.dangerId < 0;
        a.dangerId = danger.id;
        a.dangerX = danger.x;
        a.dangerY = danger.y;
        a.dangerZ = danger.z;
        a.dangerMissing = 0f;
        if (first) {
            a.escapeX = a.x;
            a.escapeZ = a.z;
            int temperament = a.appearance & 3;
            a.shortStep = temperament == 1 || (temperament == 2 && nearest < 2.4f * 2.4f);
            boolean pauseToWarn = temperament == 3 && nearest > 2f * 2f;
            if (pauseToWarn) warn(a);
            else planEscape(a);
            startle(a, a.shortStep ? .96f : .78f);
        } else if (a.state == State.RETREAT && !keepsDistance(a, a.goalX, a.goalZ)) {
            hold(a, Cue.WARN);
        }
        if (a.sheltered) {
            a.sheltered = false;
            emit(a, Cue.WARN);
        }
    }

    private void startle(Actor a, float alarm) {
        interruptDailyWork(a, true);
        clearSocialState(a);
        a.faceHeading = bearing(a.dangerX - a.x, a.dangerZ - a.z);
        a.alarm = alarm;
        a.state = State.STARTLED;
        a.timer = STARTLE_SECONDS;
        a.startle = .14f * alarm;
        a.speed = 0f;
    }

    private void retreat(Actor a, float dt, float heroX, float heroY, float heroZ) {
        float dx = a.goalX - a.x, dz = a.goalZ - a.z;
        float distance = (float) Math.hypot(dx, dz);
        a.timer -= dt;
        if (distance <= .13f || a.timer <= 0f) {
            if (a.shortStep && a.dangerId >= 0 && a.dangerMissing < 1f) {
                a.shortStep = false;
                if (planEscape(a)) {
                    a.timer = 3.5f;
                    return;
                }
            }
            boolean covered = a.dangerId >= 0 && a.protectedGoal && distance <= .19f && occluded(a, a.x, a.y, a.z);
            hold(a, covered ? Cue.SHELTER : a.dangerId >= 0 ? Cue.WARN : Cue.NONE);
            return;
        }
        float direction = bearing(dx, dz);
        if (turn(a, direction, 8.2f * dt) >= .24f) {
            a.speed = 0f;
            return;
        }
        float speed = Math.min(a.responseSpeed, .28f + distance * 3f);
        if (!advance(a, dt, speed, distance, direction, heroX, heroY, heroZ) && a.dangerId >= 0) {
            // Replan on the hold's next tick. The current step never crosses an obstacle.
            hold(a, Cue.WARN);
        }
    }

    private void watch(Actor a, float dt) {
        a.timer -= dt;
        if (a.dangerId < 0) {
            if (a.timer <= 0f) pause(a, .38f);
        } else if (a.dangerMissing >= CLEAR_DELAY && a.timer <= 0f) {
            if (a.sheltered && returnExposed(a)) {
                a.timer = .80f;
                return;
            }
            a.dangerId = -1;
            a.sheltered = false;
            emit(a, Cue.RECOVER);
            setDestination(a, a.escapeX, a.escapeZ, State.RETURN);
        } else if (!a.sheltered && a.dangerMissing < .45f && a.timer <= 0f) {
            a.shortStep = false;
            if (planEscape(a)) {
                a.state = State.RETREAT;
                a.timer = 3.5f;
            } else {
                a.timer = .68f;
            }
        }
    }

    private static void hold(Actor a, Cue cue) {
        a.state = State.HOLD;
        a.sheltered = cue == Cue.SHELTER;
        a.speed = 0f;
        a.timer = a.dangerId >= 0 ? .68f : .48f;
        if (cue != Cue.NONE) emit(a, cue);
    }

    private boolean planEscape(Actor a) {
        if (!chooseEscape(a, a.shortStep ? 1.15f : 4.2f)) {
            warn(a);
            return false;
        }
        a.responseSpeed = a.shortStep ? 1.92f : 2.55f + (a.appearance & 1) * .16f;
        emit(a, a.shortStep ? Cue.RETREAT : Cue.FLEE);
        return true;
    }

    private static void warn(Actor a) {
        a.responseSpeed = 0f;
        emit(a, Cue.WARN);
    }

    private static void emit(Actor a, Cue cue) {
        if (a.cue == cue) return;
        a.cue = cue;
        a.cueRevision++;
        a.cueAge = 0f;
    }

    private boolean chooseEscape(Actor a, float range) {
        return chooseEscape(a, range, a.dangerX, a.dangerZ, false);
    }

    private boolean chooseEscape(Actor a, float range, float sourceX, float sourceZ, boolean social) {
        float dx = a.x - sourceX, dz = a.z - sourceZ;
        float initial = (float) Math.hypot(dx, dz);
        float away = dx * dx + dz * dz < .001f ? a.heading + PI : bearing(dx, dz);
        float best = Float.NEGATIVE_INFINITY;
        if (!social) a.protectedGoal = false;
        float[] ranges = range <= 1.15f ? BACKSTEP_RANGES : ESCAPE_RANGES;
        for (float reach : ranges) {
            float length = Math.min(reach, range);
            for (float angle : ESCAPE_ANGLES) {
                float direction = away + ((a.appearance & 1) == 0 ? angle : -angle);
                float x = a.x + sine(direction) * length, z = a.z - cosine(direction) * length;
                float y = environment.floor(x, z);
                if (!finite(y) || !canOccupy(x, z, RADIUS, a.y) || occupied(a, x, y, z, RADIUS)) continue;
                float gain = (float) Math.sqrt(distance2(x, z, sourceX, sourceZ)) - initial;
                if (gain < .08f || !keepsDistance(a, x, z)) continue;
                boolean protectedSpot = !social && a.dangerId >= 0 && occluded(a, x, y, z);
                float score = (protectedSpot ? 5f : 0f) + gain - .16f * length;
                if (score <= best || !walkablePath(a, x, z)) continue;
                best = score;
                if (social) {
                    a.socialGoalX = x;
                    a.socialGoalZ = z;
                } else {
                    a.goalX = x;
                    a.goalZ = z;
                    a.protectedGoal = protectedSpot;
                }
            }
        }
        return best > Float.NEGATIVE_INFINITY;
    }

    private boolean keepsDistance(Actor a, float x, float z) {
        float dx = x - a.x, dz = z - a.z;
        float squared = dx * dx + dz * dz;
        if (squared < .0001f) return true;
        for (int slot = 0; slot < CAPACITY; slot++) {
            if ((a.visibleDangers & (1L << slot)) == 0) continue;
            Actor danger = actors[slot];
            if (!uprightRival(danger)) continue;
            float t = clampUnit(((danger.x - a.x) * dx + (danger.z - a.z) * dz) / squared);
            float nearest = distance2(a.x + t * dx, a.z + t * dz, danger.x, danger.z);
            float initial = distance2(a.x, a.z, danger.x, danger.z);
            if (nearest < Math.min(initial, 1.52f * 1.52f) - .015f) return false;
        }
        return true;
    }

    private boolean occluded(Actor a, float x, float y, float z) {
        if (environment.lineClear(a.dangerX, a.dangerY + 1.2f, a.dangerZ, x, y + 1.18f, z)) return false;
        for (int slot = 0; slot < CAPACITY; slot++) {
            if ((a.visibleDangers & (1L << slot)) == 0) continue;
            Actor danger = actors[slot];
            if (danger.id != a.dangerId && uprightRival(danger) &&
                    environment.lineClear(danger.x, danger.y + 1.20f, danger.z, x, y + 1.18f, z)) return false;
        }
        return true;
    }

    private boolean returnExposed(Actor a) {
        // A covered survivor may wait out the threat that would still see the way back.
        float y = environment.floor(a.escapeX, a.escapeZ);
        if (!finite(y)) return false;
        for (Actor danger : actors) {
            if (!uprightRival(danger) || Math.abs(danger.y - y) > 1.1f) continue;
            if (distance2(danger.x, danger.z, a.escapeX, a.escapeZ) < SURVIVOR_SIGHT * SURVIVOR_SIGHT &&
                    environment.lineClear(danger.x, danger.y + 1.2f, danger.z, a.escapeX, y + 1.22f, a.escapeZ)) return true;
        }
        return false;
    }

    private static boolean uprightRival(Actor a) {
        return a.id >= 0 && a.kind == Kind.RIVAL && !a.reactingToImpact()
                && a.state != State.FALL && a.state != State.DOWN;
    }

    private boolean walkablePath(Actor a, float x, float z) {
        return walkablePath(a, x, z, isGuiding(a) || a.returnFromGuide != null || onDailyRoute(a));
    }

    private static boolean onDailyRoute(Actor actor) {
        return actor.dailyWork != null && actor.dailyWork.owner == actor;
    }

    private boolean walkablePath(Actor a, float x, float z, boolean outsideStreet) {
        float dx = x - a.x, dz = z - a.z;
        float length = (float) Math.hypot(dx, dz);
        if (length <= .004f) return true;
        int count = (int) Math.ceil(length / .25f);
        float y = a.y;
        // Probe the start as well as the segment. A coarse sample can skip a corner at the actor's feet.
        for (int i = 0; i <= count; i++) {
            float fraction = i == 0 ? .004f / length : (float) i / count;
            float px = a.x + dx * fraction, pz = a.z + dz * fraction;
            if (a.street != null && !outsideStreet && !a.street.contains(px, pz)) return false;
            float nextY = outsideStreet ? environment.bodyFloor(px, pz, y + .18f, RADIUS) : environment.floor(px, pz);
            if (!validStep(px, pz, y, nextY) || occupied(a, px, nextY, pz, RADIUS)) return false;
            y = nextY;
        }
        return true;
    }

    private void choosePatrol(Actor a) {
        if (a.street != null) {
            followStreet(a);
            return;
        }
        for (int i = 0; i < 6; i++) {
            float angle = a.nextFloat() * TAU;
            float radius = 1.4f + a.nextFloat() * 2.65f;
            float x = a.homeX + sine(angle) * radius;
            float z = a.homeZ - cosine(angle) * radius;
            if (distance2(a.x, a.z, x, z) < .9f * .9f) continue;
            float y = environment.floor(x, z);
            if (!finite(y) || Math.abs(y - a.y) > .32f || !canOccupy(x, z, RADIUS, y)) continue;
            if (!environment.lineClear(a.x, a.y + 1f, a.z, x, y + 1f, z)) continue;
            a.goalX = x;
            a.goalZ = z;
            a.state = State.TURN;
            return;
        }
        pause(a, .50f + a.nextFloat() * .75f);
    }

    private static void followStreet(Actor a) {
        float[] path = a.street.points;
        int target = a.streetTarget;
        if (distance2(a.x, a.z, path[target], path[target+1]) <= .23f * .23f) {
            int next = target + 2 * a.streetDirection;
            if (next < 0 || next >= path.length) reverseStreet(a);
            else a.streetTarget = next;
        }
        a.goalX = path[a.streetTarget];
        a.goalZ = path[a.streetTarget+1];
        a.state = State.TURN;
    }

    private static void reverseStreet(Actor a) {
        a.streetDirection = -a.streetDirection;
        a.streetTarget = Math.max(0, Math.min(a.street.points.length - 2, a.streetTarget + 2 * a.streetDirection));
    }

    private static void pause(Actor a, float seconds) {
        a.state = State.PAUSE;
        a.timer = seconds;
        a.speed = 0f;
    }

    private void tickRival(Actor a, float dt, float heroX, float heroY, float heroZ, boolean heroTargetable,
                            HeroDamage heroDamage) {
        if (a.state == State.STAGGER || a.state == State.FALL || a.state == State.DOWN) {
            react(a, dt, heroX, heroY, heroZ);
            return;
        }
        boolean survival = heroDamage != null;
        if (a.state == State.WINDUP || a.state == State.RECOVERY) {
            if (survival) {
                tickAttack(a, dt, heroX, heroY, heroZ, heroTargetable, heroDamage);
                return;
            }
            a.attackPose = 0f;
            goHome(a);
        }

        a.unseen += dt;
        a.senseIn -= dt;
        a.retrySight = Math.max(0f, a.retrySight - dt);
        if ((!survival && !heroTargetable || a.targetId == HERO_TARGET && !heroTargetable) && engaged(a)) {
            goHome(a);
            if (survival) a.senseIn = 0f;
        }
        if (a.targetId >= 0 && (!survival || livingHuman(a.targetId) == null)) {
            a.targetId = NO_TARGET;
            a.senseIn = 0f;
            if (a.state == State.CHASE || a.state == State.ALERT) searchAtLastContact(a);
        }
        if ((heroTargetable || survival) && a.senseIn <= 0f) {
            a.senseIn = .17f + a.nextFloat() * .06f;
            senseTarget(a, heroX, heroY, heroZ, heroTargetable, survival);
        }
        if (a.state == State.CHASE && a.unseen > .67f) searchAtLastContact(a);
        float glance = 0f;

        switch (a.state) {
            case LURK:
                if (a.courierPath != null) walkCourierPatrol(a, dt, heroX, heroY, heroZ);
                break;
            case ALERT:
                a.speed = 0f;
                turn(a, bearing(a.goalX - a.x, a.goalZ - a.z), 5.2f * dt);
                a.timer -= dt;
                if (a.timer <= 0f) {
                    if (a.unseen < .45f) a.state = State.CHASE;
                    else searchAtLastContact(a);
                }
                break;
            case CHASE:
                boolean contactFresh = survival && a.unseen < .30f;
                if (contactFresh && startAttack(a, heroX, heroY, heroZ, heroTargetable)) break;
                // Use the collision/detour path if a visible barrier blocks a strike inside the stopping radius.
                float stop = CHASE_GAP + GOAL_TOLERANCE;
                float gap = contactFresh && distance2(a.x, a.z, a.goalX, a.goalZ) <= stop * stop ? .22f : CHASE_GAP;
                float pace = a.pace + (survival ? 1.25f : 0f);
                follow(a, dt, pace, gap, heroX, heroY, heroZ);
                if (a.stalled > 3.1f && (a.detourTime == 0f || a.stalled > 4.5f)) {
                    a.retrySight = 2.8f;
                    a.blockedTargetId = a.targetId;
                    a.blockedX = a.goalX;
                    a.blockedZ = a.goalZ;
                    searchAtLastContact(a);
                }
                break;
            case SEARCH:
                a.timer -= dt;
                if (a.scanning) {
                    float offset = sine((1f - a.timer / 1.55f) * TAU) * .9f;
                    turn(a, a.scanHeading + offset, 2.8f * dt);
                    glance = offset * .42f;
                    if (a.timer <= 0f) goHome(a);
                } else {
                    follow(a, dt, .75f * a.pace, .25f, heroX, heroY, heroZ);
                    if (a.timer <= 0f || a.stalled > 2.7f || distance2(a.x, a.z, a.goalX, a.goalZ) <= .29f * .29f) {
                        a.scanning = true;
                        a.scanHeading = a.heading;
                        a.speed = 0f;
                        a.timer = 1.55f;
                    }
                }
                break;
            case RETURN:
                follow(a, dt, .66f * a.pace, .16f, heroX, heroY, heroZ);
                if (distance2(a.x, a.z, a.homeX, a.homeZ) <= .22f * .22f || a.stalled > 3.7f) {
                    a.state = State.LURK;
                    a.speed = 0f;
                }
                break;
            default:
                break;
        }
        a.lookYaw = approach(a.lookYaw, glance, dt * 2.9f);
    }

    private void walkCourierPatrol(Actor a, float dt, float heroX, float heroY, float heroZ) {
        float[] path = a.courierPath;
        int next = a.patrolNext;
        if (distance2(a.x, a.z, path[next], path[next + 1]) < .46f * .46f) {
            if (next == 0 || next == path.length - 2) a.patrolDirection = -a.patrolDirection;
            next += a.patrolDirection;
            a.patrolNext = next;
        }
        a.goalX = path[next];
        a.goalZ = path[next + 1];
        follow(a, dt, .86f * a.pace, .20f, heroX, heroY, heroZ);
        if (a.stalled > 2.5f) goHome(a);
    }

    private static void resetPatrol(Actor a) {
        if (a.courierPath == null) return;
        a.patrolDirection = a.patrolStart == 0 ? 2 : -2;
        a.patrolNext = a.patrolStart + a.patrolDirection;
    }

    private static boolean engaged(Actor a) {
        return a.state == State.CHASE || a.state == State.ALERT || a.state == State.SEARCH;
    }

    private void senseTarget(Actor a, float hx, float hy, float hz, boolean heroTargetable, boolean survival) {
        boolean engaging = engaged(a);
        float limit = engaging ? LEASH_RADIUS : DETECT_RADIUS;
        float x = hx, z = hz;
        int target = NO_TARGET;
        float best = Float.POSITIVE_INFINITY;
        if (heroTargetable && (!survival || sameAttackLevel(a, hy))
                && sees(a, hx, hy, hz, limit, engaging, HERO_TARGET, survival)) {
            target = HERO_TARGET;
            best = targetScore(a, target, hx, hz);
        }
        if (survival && a.courierTerritory == null) {
            for (Actor candidate : actors) {
                if (!candidate.livingHuman() || candidate.reactingToImpact() || !sameAttackLevel(a, candidate.y)) continue;
                float damagePenalty = .80f * (SURVIVOR_HEALTH - candidate.health) / SURVIVOR_HEALTH;
                float score = targetScore(a, candidate.id, candidate.x, candidate.z) + damagePenalty;
                if (score >= best || !sees(a, candidate.x, candidate.y, candidate.z, limit, engaging,
                        candidate.id, true)) continue;
                best = score;
                target = candidate.id;
                x = candidate.x;
                z = candidate.z;
            }
        }
        if (target != NO_TARGET) {
            boolean moved = distance2(x, z, a.goalX, a.goalZ) > .82f * .82f;
            boolean switched = a.targetId != target;
            a.targetId = target;
            a.unseen = 0f;
            a.goalX = x;
            a.goalZ = z;
            if (!engaging) {
                alert(a);
            } else if (a.state == State.SEARCH) {
                a.state = State.CHASE;
                if (moved || survival && switched) resetNavigation(a);
            } else if (survival && switched) {
                resetNavigation(a);
            }
            return;
        }
        senseNoise(a, engaging, survival);
    }

    private boolean sees(Actor a, float x, float y, float z, float limit, boolean engaging, int target, boolean survival) {
        float dx = x - a.x, dz = z - a.z;
        float distance = dx * dx + dz * dz;
        return ((survival && target != a.blockedTargetId) || !retryBlocked(a, x, z, survival))
                && Math.abs(a.y - y) < 1.35f && distance < limit * limit && withinLeash(a, x, z)
                && (distance < 1.05f * 1.05f || sine(a.heading) * dx - cosine(a.heading) * dz >
                    (engaging ? -.10f : .38f) * (float) Math.sqrt(distance))
                && environment.lineClear(a.x, a.y + 1.27f, a.z, x, y + 1.18f, z);
    }

    private static float targetScore(Actor a, int target, float x, float z) {
        return (float) Math.sqrt(distance2(a.x, a.z, x, z)) - (target == a.targetId ? TARGET_HYSTERESIS : 0f);
    }

    private static boolean retryBlocked(Actor a, float x, float z, boolean survival) {
        float retryX = survival ? a.blockedX : a.goalX;
        float retryZ = survival ? a.blockedZ : a.goalZ;
        return a.retrySight > 0f && distance2(x, z, retryX, retryZ) <= 1.25f * 1.25f;
    }

    private void senseNoise(Actor a, boolean engaged, boolean survival) {
        if (noiseTime <= 0f || a.lastHeard == noiseRevision || a.unseen < .45f ||
                retryBlocked(a, noiseX, noiseZ, survival)) return;
        a.lastHeard = noiseRevision;
        if (Math.abs(a.y - noiseY) > 1.35f || !withinLeash(a, noiseX, noiseZ)) return;
        float soundDistance = distance2(a.x, a.z, noiseX, noiseZ);
        if (soundDistance > noiseRadius * noiseRadius) return;
        boolean clear = environment.lineClear(a.x, a.y + 1.24f, a.z, noiseX, noiseY + .80f, noiseZ);
        float effective = clear ? noiseRadius : .43f * noiseRadius;
        if (soundDistance > effective * effective) return;
        boolean newPoint = distance2(a.goalX, a.goalZ, noiseX, noiseZ) >= .75f * .75f;
        boolean resume = a.state == State.SEARCH && a.scanning;
        if (a.state == State.SEARCH && (!newPoint || (resume && a.relocated))) return;
        a.goalX = noiseX;
        a.goalZ = noiseZ;
        a.retrySight = 0f;
        if (!engaged) {
            alert(a);
        } else if (resume) {
            a.scanning = false;
            a.relocated = true;
            a.timer = searchDuration(a);
            resetNavigation(a);
        }
    }

    private Actor livingHuman(int id) {
        if (id < 0) return null;
        for (Actor a : actors) if (a.id == id && a.livingHuman() && !a.reactingToImpact()) return a;
        return null;
    }

    private boolean startAttack(Actor a, float hx, float hy, float hz, boolean heroTargetable) {
        boolean ready;
        if (a.targetId == HERO_TARGET) {
            ready = heroTargetable && strikable(a, hx, hy, hz, ATTACK_START, .76f);
        } else {
            Actor target = livingHuman(a.targetId);
            ready = target != null && strikable(a, target.x, target.y, target.z, ATTACK_START, .76f);
        }
        if (!ready) return false;
        a.state = State.WINDUP;
        a.timer = windupSeconds(a);
        a.attackPose = -.08f;
        a.speed = 0f;
        return true;
    }

    private void tickAttack(Actor a, float dt, float hx, float hy, float hz, boolean heroTargetable,
                            HeroDamage heroDamage) {
        a.speed = 0f;
        a.timer = Math.max(0f, a.timer - dt);
        if (a.state == State.RECOVERY) {
            a.attackPose = smooth(a.timer / recoverySeconds(a));
            if (a.timer == 0f) {
                a.state = State.CHASE;
                a.senseIn = 0f;
            }
            return;
        }

        if (a.timer > 0f) {
            float progress = 1f - a.timer / windupSeconds(a);
            a.attackPose = progress <= .72f ? -.08f - .92f * smooth(progress / .72f)
                    : -1f + 2f * smooth((progress - .72f) / .28f);
            return;
        }
        // Commit recovery before delivering the single contact. The target never changes during this windup.
        a.state = State.RECOVERY;
        a.timer = recoverySeconds(a);
        a.attackPose = 1f;
        if (a.targetId == HERO_TARGET) {
            if (heroTargetable && strikable(a, hx, hy, hz, ATTACK_REACH, .62f)) heroDamage.hit(RIVAL_DAMAGE, a.x, a.z);
        } else {
            Actor target = livingHuman(a.targetId);
            if (target != null && strikable(a, target.x, target.y, target.z, ATTACK_REACH, .62f)) hurtHuman(target, a);
        }
    }

    private boolean strikable(Actor a, float x, float y, float z, float reach, float forward) {
        float dx = x - a.x, dz = z - a.z;
        float d2 = dx * dx + dz * dz;
        return sameAttackLevel(a, y) && d2 <= reach * reach
                && sine(a.heading) * dx - cosine(a.heading) * dz >= forward * (float) Math.sqrt(d2)
                && environment.lineClear(a.x, a.y + .99f, a.z, x, y + .99f, z);
    }

    private static boolean sameAttackLevel(Actor a, float y) {
        return Math.abs(a.y - y) <= ATTACK_LEVEL_TOLERANCE;
    }

    private void hurtHuman(Actor a, Actor attacker) {
        a.health = Math.max(0, a.health - RIVAL_DAMAGE);
        if (a.health == 0) {
            interruptDailyWork(a, false);
            if (a.conversationJump == ConversationJump.FLIGHT) a.y = a.jumpFloor;
            if (a.heightMove != null) {
                float support = environment.bodyFloor(a.x, a.z, a.y + .04f, 0f);
                if (finite(support) && support <= a.y + .04f) a.y = support;
                a.heightMove = null;
            }
            stopConversationMotion(a);
            a.descentRecovery = 0f;
            setImpact(a, attacker.x, attacker.z);
            beginFall(a);
            return;
        }
        if (a.dangerId < 0) {
            a.escapeX = a.x;
            a.escapeZ = a.z;
        }
        a.dangerId = attacker.id;
        a.dangerX = attacker.x;
        a.dangerY = attacker.y;
        a.dangerZ = attacker.z;
        a.dangerMissing = 0f;
        for (int slot = 0; slot < CAPACITY; slot++) {
            if (actors[slot] == attacker) {
                a.visibleDangers |= 1L << slot;
                break;
            }
        }
        a.shortStep = true;
        a.sheltered = false;
        planEscape(a);
        startle(a, 1f);
    }

    private static float windupSeconds(Actor a) { return .50f + (a.appearance & 3) * .045f; }

    private static float recoverySeconds(Actor a) { return .72f + (a.appearance & 3) * .055f; }

    private static float smooth(float value) { return value * value * (3f - 2f * value); }

    private static void alert(Actor a) {
        a.state = State.ALERT;
        resetNavigation(a);
        a.timer = .31f + (a.appearance & 3) * .065f;
    }

    private static void searchAtLastContact(Actor a) {
        a.state = State.SEARCH;
        a.scanning = a.relocated = false;
        a.stalled = 0f;
        a.timer = searchDuration(a);
    }

    private static float searchDuration(Actor a) {
        float distance = (float) Math.hypot(a.goalX - a.x, a.goalZ - a.z);
        return Math.max(3.1f, Math.min(10f, distance / (.75f * a.pace) + .85f));
    }

    private void follow(Actor a, float dt, float cruise, float gap, float heroX, float heroY, float heroZ) {
        float goalDistance = (float) Math.hypot(a.goalX - a.x, a.goalZ - a.z);
        a.detourRetry = Math.max(0f, a.detourRetry - dt);
        if (distance2(a.goalX, a.goalZ, a.progressX, a.progressZ) > .55f * .55f) {
            a.progressX = a.goalX;
            a.progressZ = a.goalZ;
            a.closest = goalDistance;
        }
        if (goalDistance <= gap + GOAL_TOLERANCE) {
            if (a.state == State.CHASE && goalDistance > .12f) {
                turn(a, bearing(a.goalX - a.x, a.goalZ - a.z), 4.4f * dt);
            }
            a.speed = a.stalled = a.detourTime = 0f;
            return;
        }
        a.detourTime = Math.max(0f, a.detourTime - dt);
        if (distance2(a.x, a.z, a.detourX, a.detourZ) < .16f * .16f) a.detourTime = 0f;
        boolean detour = a.detourTime > 0f;
        float dx = (detour ? a.detourX : a.goalX) - a.x;
        float dz = (detour ? a.detourZ : a.goalZ) - a.z;
        float bearing = bearing(dx, dz);
        if (turn(a, bearing, (a.kind == Kind.RIVAL ? 4.4f : 3.3f) * dt) > (detour ? .12f : .61f)) {
            a.speed = 0f;
            a.stalled += dt;
            return;
        }
        float limit = detour ? (float) Math.hypot(dx, dz) : goalDistance - gap;
        float speed = Math.min(cruise, .31f + limit * 2.4f);
        if (!advance(a, dt, speed, limit, detour ? bearing : a.heading, heroX, heroY, heroZ)) {
            a.detourTime = 0f;
            if (!detour && a.detourRetry == 0f) {
                a.detourRetry = .24f;
                startDetour(a, bearing);
            }
        }
        float after = (float) Math.hypot(a.progressX - a.x, a.progressZ - a.z);
        a.stalled += dt;
        if (after < a.closest - .045f) {
            a.closest = after;
            a.stalled = 0f;
        }
    }

    private void startDetour(Actor a, float bearing) {
        for (int i = 0, side = a.detourSide; i < 2; i++, side = -side) {
            for (float length : DETOUR_RANGES) {
                for (float turn : DETOUR_ANGLES) {
                    float heading = bearing + side * turn;
                    float x = a.x + sine(heading) * length, z = a.z - cosine(heading) * length;
                    if (a.kind == Kind.RIVAL && !withinLeash(a, x, z)) continue;
                    if (!walkablePath(a, x, z)) continue;
                    a.detourX = x;
                    a.detourZ = z;
                    a.detourSide = side;
                    a.detourTime = 2.7f;
                    return;
                }
            }
        }
    }

    private static boolean withinLeash(Actor a, float x, float z) {
        float radius = a.courierPath == null ? LEASH_RADIUS : 46f;
        return a.insideCourierTerritory(x, z) && distance2(a.homeX, a.homeZ, x, z) < radius * radius;
    }

    private static void goHome(Actor a) {
        a.targetId = NO_TARGET;
        resetPatrol(a);
        setDestination(a, a.homeX, a.homeZ, State.RETURN);
    }

    private static void setDestination(Actor a, float x, float z, State state) {
        a.state = state;
        a.goalX = x;
        a.goalZ = z;
        resetNavigation(a);
    }

    private static void resetNavigation(Actor a) {
        a.progressX = a.goalX;
        a.progressZ = a.goalZ;
        a.closest = Float.POSITIVE_INFINITY;
        a.stalled = a.detourTime = a.detourRetry = 0f;
    }

    private boolean advance(Actor a, float dt, float targetSpeed, float limit, float direction, float heroX, float heroY, float heroZ) {
        float distance = Math.min(approach(a.speed, targetSpeed, 3.3f * dt) * dt, limit);
        float x = a.x, z = a.z;
        float forwardX = sine(direction), forwardZ = -cosine(direction);
        if (!move(a, forwardX * distance, forwardZ * distance, heroX, heroY, heroZ)) {
            a.speed = a.stepClearance = 0f;
            return false;
        }
        float traveled = (float) Math.hypot(a.x - x, a.z - z);
        a.speed = traveled / dt;
        float probe = a.kind == Kind.RIVAL ? .16f : .255f;
        boolean clear = canOccupy(a.x + forwardX * probe, a.z + forwardZ * probe, RADIUS, a.y);
        a.stepClearance = clear ? approach(a.stepClearance, 1f, 7f * dt) : 0f;
        float stride = a.kind == Kind.RIVAL
                ? 1.18f + .15f * (a.appearance & 3) + .32f * clampUnit((a.speed - 1.72f) / 1.25f)
                : 1.19f + .45f * clampUnit((a.speed - 1.18f) / 1.28f);
        a.phase += traveled / stride;
        if (a.phase >= 1f) a.phase -= 1f;
        return traveled > .00001f;
    }

    private boolean move(Actor a, float dx, float dz, float heroX, float heroY, float heroZ) {
        float x = a.x + dx, z = a.z + dz;
        if (Math.abs(a.y - heroY) < 1.45f
                && distance2(x, z, heroX, heroZ) < .61f * .61f
                && distance2(x, z, heroX, heroZ) <= distance2(a.x, a.z, heroX, heroZ)) return false;
        if (a.kind == Kind.RIVAL && !withinLeash(a, x, z) &&
                distance2(x, z, a.homeX, a.homeZ) >= distance2(a.x, a.z, a.homeX, a.homeZ)) return false;
        boolean dailyRoute = onDailyRoute(a) || a.mobilityTrip != null;
        boolean offStreet = isGuiding(a) || a.returnFromGuide != null || dailyRoute || a.outingHeld;
        if (a.street != null && !a.vehicleReturning && !offStreet && !a.street.contains(x, z)) return false;
        float y = offStreet ? environment.bodyFloor(x, z, a.y + .18f, RADIUS) : environment.floor(x, z);
        if (!validStep(x, z, a.y, y) || occupied(a, x, y, z, RADIUS)
                || dailyRoute && !dailyWalkVolumeClear(x, y, z)) return false;
        a.x = x;
        a.y = y;
        a.z = z;
        return true;
    }

    private boolean validStep(float x, float z, float fromY, float toY) {
        return finite(toY) && toY - fromY <= .18f && toY - fromY >= -.34f
                && canOccupy(x, z, RADIUS, fromY);
    }

    private boolean occupied(Actor ignored, float x, float y, float z, float radius) {
        float gap = radius + RADIUS;
        for (Actor other : actors) {
            if (other == ignored || other.id < 0 || other.replacedByImpact || other.storyOnMark || other.inResidentTransport()
                    || other.kind == Kind.TRAFFIC && other.onBicycle
                    || (other.kind != Kind.RIVAL && other.state == State.DOWN)
                    || Math.abs(other.y - y) >= 1.45f) continue;
            if (distance2(x, z, other.x, other.z) < gap * gap) return true;
        }
        return false;
    }

    /** Finds a fictional opponent overlapping the animated ring's world-space contact radius. */
    int findRingContact(float heroX, float heroY, float heroZ, float ringX, float ringY, float ringZ, float ringRadius) {
        if (!finite(heroX) || !finite(heroY) || !finite(heroZ) || !finite(ringX) || !finite(ringY) || !finite(ringZ)
                || !finite(ringRadius) || ringRadius <= 0f) return -1;
        double best = Double.POSITIVE_INFINITY;
        int target = -1;
        for (Actor a : actors) {
            if (!canReact(a) || Math.abs(a.y - heroY) > .9f) continue;
            double dx = (double) a.x - ringX, dz = (double) a.z - ringZ;
            double distance = dx * dx + dz * dz;
            if (distance >= best || !bladeOverlaps(a, distance, ringY, ringRadius)) continue;
            float torso = a.mountedMotorcycle == null ? .98f : 1.36f;
            if (!environment.lineClear(heroX, heroY + torso, heroZ, a.x, a.y + torso, a.z)) continue;
            best = distance;
            target = a.id;
        }
        return target;
    }

    /** Distance from the weapon sample to the nearest point on an upright actor. */
    static boolean bladeOverlaps(Actor actor, double horizontalSquared, float bladeY, float radius) {
        double horizontal = Math.max(0d, Math.sqrt(horizontalSquared) - RADIUS);
        float bottom = actor.mountedMotorcycle == null ? .25f : .58f;
        double vertical = Math.max(0d, Math.max(actor.y + bottom - bladeY, bladeY - (actor.y + 1.65f)));
        return horizontal * horizontal + vertical * vertical <= (double) radius * radius;
    }

    static boolean inMeleeReach(Runner hero, Actor target, float reach) {
        float dx = target.x - hero.x, dz = target.z - hero.z;
        float distance = dx * dx + dz * dz;
        return distance <= reach * reach && Math.abs(target.y - hero.y) <= .62f
                && sine(hero.heading) * dx - cosine(hero.heading) * dz >= .49f * (float) Math.sqrt(distance);
    }

    boolean punchRival(Runner hero, float reach, int damage) {
        float best = Float.POSITIVE_INFINITY;
        Actor target = null;
        for (Actor actor : actors) {
            if (!canReact(actor) || !inMeleeReach(hero, actor, reach)) continue;
            float distance = distance2(hero.x, hero.z, actor.x, actor.z);
            float torso = actor.mountedMotorcycle == null ? 1f : 1.36f;
            if (distance >= best || !environment.lineClear(hero.x, hero.y + torso, hero.z, actor.x, actor.y + torso, actor.z)) continue;
            best = distance;
            target = actor;
        }
        if (target == null) return false;
        boolean heavy = damage >= 15;
        return applyContact(target, hero.x, hero.z, heavy ? 2 : 1, heavy ? .35f : .21f);
    }

    /** Applies the contact just selected by findRingContact. */
    boolean applyContact(int id, float sourceX, float sourceZ) {
        if (id < 0 || !finite(sourceX) || !finite(sourceZ)) return false;
        for (Actor a : actors) {
            if (a.id != id || !canReact(a)) continue;
            return applyContact(a, sourceX, sourceZ, 1, STAGGER_SECONDS);
        }
        return false;
    }

    private boolean applyContact(Actor actor, float sourceX, float sourceZ, int force, float stagger) {
        RideSystem.Vehicle bike = actor.mountedMotorcycle;
        if (bike != null) {
            if (!bike.strikeMotorcycleRider(sourceX, sourceZ, force > 1 ? .87f : .70f)) return false;
            actor.contactsLeft = Math.max(0, actor.contactsLeft - force);
            return true;
        }
        setImpact(actor, sourceX, sourceZ);
        actor.contactsLeft = Math.max(0, actor.contactsLeft - force);
        if (actor.contactsLeft == 0) {
            beginFall(actor);
        } else {
            actor.state = State.STAGGER;
            actor.timer = stagger;
        }
        return true;
    }

    private static void setImpact(Actor a, float sourceX, float sourceZ) {
        double dx = (double) a.x - sourceX, dz = (double) a.z - sourceZ;
        double distance = Math.hypot(dx, dz);
        a.impactX = distance > .001 ? (float) (dx / distance) : -sine(a.heading);
        a.impactZ = distance > .001 ? (float) (dz / distance) : cosine(a.heading);
        a.speed = a.recoil = a.attackPose = 0f;
    }

    private void beginFall(Actor a) {
        a.state = State.FALL;
        a.timer = FALL_SECONDS;
        a.fallExtent = fallExtent(a);
        a.lookYaw = a.startle = a.guard = 0f;
        emit(a, Cue.NONE);
    }

    private static boolean canReact(Actor a) {
        return a.id >= 0 && (a.mountedMotorcycle != null || a.kind == Kind.RIVAL && a.contactsLeft > 0)
                && a.state != State.STAGGER && !a.reactingToImpact();
    }

    private float fallExtent(Actor a) {
        return fallExtent(a, FALL_ROOT_TRAVEL, a.y);
    }

    private float fallExtent(Actor a, float rootTravel, float floor) {
        // The root moves during the tilt. Sweep far enough for its travel plus the largest
        // silhouette projected onto the impact direction, including intermediate angles.
        float step = (rootTravel + FALL_BODY_REACH) / FALL_PROBES;
        for (int i = 1; i <= FALL_PROBES; i++) {
            float reach = step * i;
            if (canOccupy(a.x + a.impactX * reach, a.z + a.impactZ * reach, .48f, floor)) continue;
            float usable = clampUnit((step * (i - 1) - rootTravel) / FALL_BODY_REACH);
            float angle = (float) Math.asin(usable) - FALL_BODY_ANGLE;
            return Math.max(0f, angle / FALL_ANGLE);
        }
        return 1f;
    }

    private void react(Actor a, float dt, float heroX, float heroY, float heroZ) {
        a.timer = Math.max(0f, a.timer - dt);
        if (a.state == State.DOWN) {
            if (a.timer == 0f) a.id = -1;
            return;
        }
        boolean falling = a.state == State.FALL;
        float remaining = a.timer / (falling ? FALL_SECONDS : STAGGER_SECONDS);
        float progress = 1f - remaining;
        float push = IMPACT_SPEED * remaining * remaining * dt;
        if (push > 0f) move(a, a.impactX * push, a.impactZ * push, heroX, heroY, heroZ);
        if (falling) {
            float eased = progress * progress * (3f - 2f * progress);
            a.fall = a.fallExtent * eased;
            a.kneel = (1f - a.fallExtent) * eased;
            if (a.timer == 0f) {
                a.state = State.DOWN;
                a.timer = DOWN_SECONDS;
            }
        } else {
            a.recoil = sine(PI * progress);
            if (a.timer == 0f) {
                a.recoil = 0f;
                goHome(a);
                a.senseIn = 0f;
            }
        }
    }

    private static float turn(Actor actor, float target, float amount) {
        float delta = wrapAngle(target - actor.heading);
        actor.heading = wrapAngle(actor.heading + Math.max(-amount, Math.min(amount, delta)));
        return Math.max(0f, Math.abs(delta) - amount);
    }

    private static float approach(float current, float target, float amount) {
        return current + Math.max(-amount, Math.min(amount, target - current));
    }

    private static float wrapAngle(float angle) {
        float value = angle % TAU;
        if (value < -PI) return value + TAU;
        return value > PI ? value - TAU : value;
    }

    private static float clampUnit(float value) { return Math.max(0f, Math.min(1f, value)); }

    private static float bearing(float dx, float dz) { return (float) Math.atan2(dx, -dz); }
    private static float sine(float angle) { return (float) Math.sin(angle); }
    private static float cosine(float angle) { return (float) Math.cos(angle); }
    private static boolean finite(float value) { return !Float.isNaN(value) && !Float.isInfinite(value); }

    private static float distance2(float x, float z, float otherX, float otherZ) {
        float dx = x - otherX, dz = z - otherZ;
        return dx * dx + dz * dz;
    }
}
