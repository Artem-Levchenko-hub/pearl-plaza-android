package ru.pearl.walk;

/** Runs a shared activity on the simulation thread after the resident accepts the invitation. */
final class NpcOutings {
    enum Phase { WALKING, READY, ROOF, LEAP, ACTIVITY, SWIM, FINISHED }

    private static final float ROOF_LANE = .78f, REACH = 2.25f;
    private static final float CANAL_X = -47.9933f, CANAL_Z = 367.6419f;

    static final class Plan {
        final NpcOuting kind;
        final NpcNavigation.Destination destination;
        final float[] route;
        final WaterSystem.ShoreTransition shore;

        Plan(NpcOuting kind, NpcNavigation.Destination destination, float[] route, WaterSystem.ShoreTransition shore) {
            this.kind = kind;
            this.destination = destination;
            this.route = route;
            this.shore = shore;
        }
    }

    private final World world;
    private final NpcSystem npcs;
    private final NpcMobility mobility;
    private final WaterSystem water;
    private final SchoolElephant elephant;
    private final PoliceWindow window;
    private final RoofHaySite companionLeap;
    private NpcSystem.Actor companion;
    private int companionId;
    private Runner rooftopRunner;
    private Plan plan;
    private Phase phase;
    private float age, away, swimmingTogether, openingWait;
    private boolean heardWindow, openingPending, openingStarted;
    private volatile NpcSystem.GuideView view;

    NpcOutings(World world, NpcSystem npcs, NpcMobility mobility, WaterSystem water,
               SchoolElephant elephant, PoliceWindow window) {
        this.world = world;
        this.npcs = npcs;
        this.mobility = mobility;
        this.water = water;
        this.elephant = elephant;
        this.window = window;
        companionLeap = new RoofHaySite(world, ROOF_LANE);
    }

    Plan prepare(NpcOuting kind, NpcSystem.Actor resident) {
        if (phase == Phase.FINISHED) reset();
        if (companion != null || !npcs.readyForPassengerPickup(resident) || water.ownsRunner()) return null;
        if (kind == NpcOuting.HAY_LEAP && !companionLeap.ready()
                || kind == NpcOuting.ELEPHANT && !elephant.present) return null;
        if (kind == NpcOuting.SWIM) return findSwimmingApproach(resident);
        return planTo(kind, resident, destination(kind, resident), null);
    }

    private NpcNavigation.Destination destination(NpcOuting kind, NpcSystem.Actor resident) {
        switch (kind) {
            case HAY_LEAP: return point("Подъезд у стога · Коновалова", RoofHaySite.ENTRY_X, RoofHaySite.DOOR_Z - .65f);
            case COFFEE: return point(NpcDailySite.PLAZA_CAFE.label, NpcDailySite.PLAZA_CAFE.x, NpcDailySite.PLAZA_CAFE.z);
            case BENCH: return point(NpcDailySite.BENCH.label, NpcDailySite.BENCH.x, NpcDailySite.BENCH.z + 1.06f);
            case STRETCH: return point("Площадка для разминки", -51.8f, 473.8f);
            case JOG:
                return distance(resident.x, resident.z, -102f, 479f) > 18f
                        ? point("Южный променад", -102f, 479f) : point("Площадь перед Плазой", -48.18f, 465.26f);
            case WALK: return distance(resident.x, resident.z, CANAL_X, CANAL_Z) > 13f
                    ? point("Набережная Матисова канала", CANAL_X, CANAL_Z)
                    : point("Прогулка вдоль канала", -69f, 367.65f);
            case DANCE: return point("Площадь перед Плазой", -49.7f, 467.5f);
            case ELEPHANT:
                return point("Слон во дворе школы №547", EasterEggCheckpoint.ELEPHANT.x, EasterEggCheckpoint.ELEPHANT.z);
            case WINDOW: return point("Светящееся окно отдела полиции", PoliceWindow.X + 6.15f, PoliceWindow.Z + 1.05f);
            default: throw new IllegalArgumentException(kind.name());
        }
    }

    private NpcNavigation.Destination point(String name, float x, float z) {
        return new NpcNavigation.Destination(name, x, world.floorNear(x, z, 0f), z);
    }

    private Plan findSwimmingApproach(NpcSystem.Actor resident) {
        for (WaterSystem.ShoreTransition shore : water.residentShoreTransitions(-49.079f, 347.195f, 6f)) {
            if (!shore.canExit) continue;
            NpcNavigation.Destination target = new NpcNavigation.Destination("Спуск к Матисову каналу",
                    shore.landX, shore.landY, shore.landZ);
            Plan candidate = planTo(NpcOuting.SWIM, resident, target, shore);
            if (candidate != null) return candidate;
        }
        return null;
    }

    private Plan planTo(NpcOuting kind, NpcSystem.Actor resident, NpcNavigation.Destination target,
                        WaterSystem.ShoreTransition shore) {
        if (!world.walkable(target.x, target.z, target.y)) return null;
        float[] route = npcs.routeForGuide(resident, target);
        return route == null ? null : new Plan(kind, target, route, shore);
    }

    boolean begin(Plan proposed, NpcSystem.Actor resident, float x, float y, float z) {
        if (companion != null || proposed == null || Math.abs(resident.y - y) > .65f) return false;
        boolean jogging = proposed.kind == NpcOuting.JOG;
        if (!npcs.startOutingWalk(resident, proposed.destination, proposed.route, x, z, jogging)
                && !npcs.startOutingWalk(resident, proposed.destination, npcs.routeForGuide(resident, proposed.destination),
                x, z, jogging)) return false;
        companion = resident;
        companionId = resident.id;
        plan = proposed;
        heardWindow = false;
        if (plan.kind == NpcOuting.WINDOW) window.rearm();
        enter(Phase.WALKING);
        return true;
    }

    NpcSystem.GuideView guidance() { return view; }

    NpcSystem.Actor companion() { return companion; }

    NpcOuting kind() { return plan == null ? null : plan.kind; }

    Phase phase() { return phase; }

    boolean ownsPlayerPose() { return phase == Phase.ACTIVITY && (clip() != NpcDailyClip.NONE || kind() == NpcOuting.DANCE); }

    boolean suppressOtherGreeters() { return companion != null; }

    void windowFinished() { if (kind() == NpcOuting.WINDOW) heardWindow = true; }

    boolean stopByPlayer(NpcSystem.Actor actor) {
        if (companion == null || companion != actor || phase == Phase.LEAP || phase == Phase.SWIM) return false;
        reset();
        return true;
    }

    void step(Runner hero, float dt, boolean inPlay) {
        if (companion == null) return;
        if (!inPlay || npcs.find(companionId) != companion || !companion.livingHuman()
                || phase != Phase.LEAP && companion.mood != NpcAgent.Mood.CALM) {
            reset();
            return;
        }
        age += dt;
        float gap = distance(hero.x, hero.z, companion.x, companion.z);
        if (phase != Phase.LEAP && phase != Phase.SWIM && phase != Phase.ROOF) {
            away = gap > 11f || Math.abs(hero.y - companion.y) > 4.5f ? away + dt : 0f;
            if (away > 40f) { reset(); return; }
        }
        switch (phase) {
            case WALKING:
                if (!npcs.outingWalking(companion) || age > 1800f) { reset(); return; }
                if (npcs.outingArrived(companion)) {
                    npcs.holdOuting(companion);
                    enter(Phase.READY);
                }
                break;
            case READY:
                if (age > 75f) { reset(); return; }
                if (kind() == NpcOuting.WALK || kind() == NpcOuting.JOG) {
                    if (gap < REACH && Math.abs(hero.y - companion.y) < .7f) finishActivity();
                } else if (kind() == NpcOuting.WINDOW && heardWindow && gap < 4.5f) finishActivity();
                else if (kind() == NpcOuting.SWIM && water.swimming()) startSwimming(hero, dt);
                break;
            case ROOF:
                walkRoof(hero, dt);
                break;
            case LEAP:
                companionLeap.step(rooftopRunner, dt);
                copyRoofRunner();
                companion.outingPitch = companionLeap.visualPitch();
                companion.outingLift = companionLeap.visualLift();
                if (!companionLeap.active()) finishActivity();
                break;
            case ACTIVITY:
                if (gap > 3.4f || hero.fallen) { reset(); return; }
                animateActivity();
                break;
            case SWIM:
                if (companion.residentWater != null && companion.residentWater.swimming() && water.swimming() && gap < 8f)
                    swimmingTogether += dt;
                boolean backOnLand = !water.ownsRunner() || hero.grounded && !water.swimming()
                        && Math.abs(hero.y - plan.shore.landY) < .14f
                        && distance(hero.x, hero.z, plan.shore.landX, plan.shore.landZ) < .4f;
                if (companion.mobilityTrip == null && backOnLand) {
                    if (swimmingTogether >= .25f) finishActivity();
                    else reset();
                } else if (age > 47f) reset();
                break;
            case FINISHED:
                if (age > 22f || gap > 9f) reset();
                break;
        }
        if (openingWait > 0f) openingWait = Math.max(0f, openingWait - dt);
    }

    private void startSwimming(Runner hero, float dt) {
        WaterSystem.ShoreTransition shore = plan.shore;
        if (distance(hero.x, hero.z, shore.waterX, shore.waterZ) > 7f) return;
        if (distance(companion.x, companion.z, shore.landX, shore.landZ) > .26f) {
            npcs.mobilityWalkStep(companion, shore.landX, shore.landZ, dt, hero);
            return;
        }
        if (mobility.startOutingSwim(companion, shore)) {
            swimmingTogether = 0f;
            enter(Phase.SWIM);
        } else reset();
    }

    String action(Runner hero) {
        if (phase == Phase.ACTIVITY && ownsPlayerPose()) return "Закончить занятие";
        if (phase != Phase.READY || !hero.grounded || hero.fallen
                || Math.abs(hero.y - companion.y) > .45f || distance(hero.x, hero.z, companion.x, companion.z) > REACH)
            return null;
        switch (kind()) {
            case COFFEE:
                NpcDailySite station = NpcDailySite.PLAZA_CAFE_GUEST;
                return distance(hero.x, hero.z, station.x, station.z) < 1.15f ? "Выпить кофе вместе" : null;
            case BENCH:
                return distance(hero.x, hero.z, NpcDailySite.BENCH.x, NpcDailySite.BENCH.z) < 1.54f ? "Сесть рядом" : null;
            case STRETCH:
                return distance(hero.x, hero.z, companion.x, companion.z) >= .92f ? "Размяться вместе" : null;
            case DANCE:
                return distance(hero.x, hero.z, companion.x, companion.z) >= .92f ? "Танцевать вместе" : null;
            case ELEPHANT: return elephant.action(hero);
            default: return null;
        }
    }

    boolean interact(Runner hero) {
        if (action(hero) == null) return false;
        if (phase == Phase.ACTIVITY) { reset(); return true; }
        switch (kind()) {
            case COFFEE:
                if (!positionAtFixture(hero, NpcDailySite.PLAZA_CAFE, NpcDailySite.PLAZA_CAFE_GUEST.x,
                        NpcDailySite.PLAZA_CAFE_GUEST.z, NpcDailySite.PLAZA_CAFE.x, NpcDailySite.PLAZA_CAFE.z)) return false;
                break;
            case BENCH:
                NpcDailySite bench = NpcDailySite.BENCH;
                float playerSide = hero.x >= bench.x ? .45f : -.45f;
                if (!positionAtFixture(hero, bench, bench.x + playerSide, bench.z, bench.x - playerSide, bench.z)) return false;
                break;
            case ELEPHANT:
                if (elephant.interact(hero) == null) return false;
                aimAt(hero, SchoolElephant.X, SchoolElephant.Z);
                break;
            default:
                if (distance(hero.x, hero.z, companion.x, companion.z) < .92f) return false;
                aimAt(hero, companion.x, companion.z);
                companion.heading = bearing(hero.x - companion.x, hero.z - companion.z);
                break;
        }
        enter(Phase.ACTIVITY);
        animateActivity();
        return true;
    }

    private boolean positionAtFixture(Runner hero, NpcDailySite site, float x, float z, float npcX, float npcZ) {
        if (!floorClear(x, site.y, z) || !floorClear(npcX, site.y, npcZ)
                || distance(companion.x, companion.z, npcX, npcZ) > 1.65f
                || distance(hero.x, hero.z, x, z) > 1.85f) return false;
        hero.x = x;
        hero.y = site.y;
        hero.z = z;
        hero.heading = site.heading;
        hero.vx = hero.vy = hero.vz = hero.speed = 0f;
        companion.x = npcX;
        companion.y = site.y;
        companion.z = npcZ;
        companion.heading = site.heading;
        return true;
    }

    private boolean floorClear(float x, float y, float z) {
        return world.walkable(x, z, y) && !world.solidAt(x, z, .28f, y + .36f);
    }

    private void aimAt(Runner hero, float x, float z) {
        hero.heading = bearing(x - hero.x, z - hero.z);
        hero.vx = hero.vy = hero.vz = hero.speed = 0f;
        companion.heading = bearing(x - companion.x, z - companion.z);
    }

    private void animateActivity() {
        NpcDailyClip current = clip();
        companion.dailyClip = current;
        companion.dailyClipTime = clipTime();
        if (kind() == NpcOuting.DANCE) companion.outingDance = Math.min(1f, Math.min(age, 7.4f - age) * 2f);
        if (kind() == NpcOuting.COFFEE && age >= 2.1f) prepareOpening();
        float end;
        switch (kind()) {
            case COFFEE: end = 10.2f; break;
            case BENCH: end = 8.4f; break;
            case STRETCH: end = NpcDailyClip.STRETCH.duration; break;
            case DANCE: end = 7.4f; break;
            case ELEPHANT: end = SchoolElephant.REPLY_SECONDS; break;
            default: throw new IllegalStateException(kind().name());
        }
        if (age >= end) finishActivity();
    }

    NpcDailyClip clip() {
        if (phase != Phase.ACTIVITY) return NpcDailyClip.NONE;
        switch (kind()) {
            case COFFEE: return age < 1.2f ? NpcDailyClip.COFFEE_PICKUP : NpcDailyClip.COFFEE_SIP;
            case BENCH: return age < 1.2f ? NpcDailyClip.BENCH_SIT : age < 7.3f ? NpcDailyClip.BENCH_REST : NpcDailyClip.BENCH_RISE;
            case STRETCH: return NpcDailyClip.STRETCH;
            default: return NpcDailyClip.NONE;
        }
    }

    float clipTime() {
        NpcDailyClip current = clip();
        switch (current) {
            case COFFEE_SIP: return Math.min(2.30f, age - 1.2f) + Math.max(0f, age - 9.70f);
            case BENCH_REST: return Math.min(current.duration, age - 1.2f);
            case BENCH_RISE: return age - 7.3f;
            default: return age;
        }
    }

    float danceTime() { return phase == Phase.ACTIVITY && kind() == NpcOuting.DANCE ? age : -1f; }

    boolean canTakeRoofAccess() { return kind() != NpcOuting.HAY_LEAP || phase != Phase.WALKING; }

    void useRoofAccess(Runner hero, boolean upstairs) {
        if (kind() != NpcOuting.HAY_LEAP || phase != (upstairs ? Phase.READY : Phase.ROOF)) return;
        if (!upstairs) {
            companion.x = plan.destination.x;
            companion.y = plan.destination.y;
            companion.z = plan.destination.z;
            enter(Phase.READY);
            return;
        }
        if (distance(companion.x, companion.z, plan.destination.x, plan.destination.z) > 2f) return;
        float sideZ = RoofHaySite.ROOF_Z + ROOF_LANE;
        if (!floorClear(hero.x, hero.y, sideZ)) return;
        companion.x = hero.x;
        companion.y = hero.y;
        companion.z = sideZ;
        companion.heading = hero.heading;
        enter(Phase.ROOF);
    }

    private void walkRoof(Runner hero, float dt) {
        if (age > 90f || Math.abs(hero.y - RoofHaySite.ROOF_Y) > 1.65f) { reset(); return; }
        float stanceZ = RoofHaySite.STANCE_Z + ROOF_LANE;
        if (distance(companion.x, companion.z, RoofHaySite.STANCE_X, stanceZ) > .12f)
            npcs.mobilityWalkStep(companion, RoofHaySite.STANCE_X, stanceZ, dt, hero);
        else {
            companion.speed = 0f;
            companion.heading = (float) (-Math.PI / 2f);
        }
    }

    boolean startRoofLeap() {
        if (kind() != NpcOuting.HAY_LEAP || phase != Phase.ROOF) return true;
        if (distance(companion.x, companion.z, RoofHaySite.STANCE_X, RoofHaySite.STANCE_Z + ROOF_LANE) > .33f)
            return false;
        rooftopRunner = new Runner(world);
        rooftopRunner.x = companion.x;
        rooftopRunner.y = companion.y;
        rooftopRunner.z = companion.z;
        rooftopRunner.heading = companion.heading;
        companionLeap.begin(rooftopRunner);
        enter(Phase.LEAP);
        return true;
    }

    private void copyRoofRunner() {
        companion.x = rooftopRunner.x;
        companion.y = rooftopRunner.y;
        companion.z = rooftopRunner.z;
        companion.heading = rooftopRunner.heading;
        companion.speed = rooftopRunner.speed;
    }

    private void finishActivity() {
        companion.dailyClip = NpcDailyClip.NONE;
        companion.outingDance = companion.outingPitch = companion.outingLift = 0f;
        companion.speed = 0f;
        enter(Phase.FINISHED);
        prepareOpening();
    }

    private void prepareOpening() {
        if (openingStarted || openingPending) return;
        openingPending = true;
        openingWait = .65f;
    }

    boolean wantsToTalk() { return openingPending && openingWait == 0f; }

    void openingSent() {
        openingStarted = true;
        openingPending = false;
    }

    private void enter(Phase next) {
        phase = next;
        age = away = 0f;
        if (next == Phase.WALKING) { view = null; return; }
        String caption;
        if (next == Phase.ROOF) caption = "Вместе к краю над стогом";
        else if (next == Phase.SWIM) caption = "Поплавайте рядом и вернитесь к спуску";
        else if (next == Phase.READY && kind() == NpcOuting.SWIM) caption = "Спустись к воде. NPC поплывёт рядом";
        else if (next == Phase.READY && kind() == NpcOuting.HAY_LEAP) caption = "Поднимитесь на крышу через подъезд";
        else if (next == Phase.READY && kind() == NpcOuting.COFFEE) caption = "Подойди ко второй стойке";
        else if (next == Phase.READY && kind() == NpcOuting.WINDOW) caption = "Подойди к светящемуся окну и дослушай запись";
        else if (next == Phase.FINISHED) caption = "Вместе · " + kind().title;
        else caption = kind().title;
        view = new NpcSystem.GuideView(plan.destination, caption);
    }

    void reset() {
        if (companion != null && npcs.find(companionId) == companion) {
            if (phase == Phase.LEAP) {
                companion.x = RoofHaySite.HAY_X;
                companion.y = companionLeap.hayFloor;
                companion.z = RoofHaySite.HAY_Z + ROOF_LANE;
            }
            npcs.finishOuting(companion);
        }
        companionLeap.reset();
        rooftopRunner = null;
        companion = null;
        plan = null;
        phase = null;
        view = null;
        openingPending = openingStarted = false;
        openingWait = 0f;
    }

    private static float bearing(float x, float z) { return (float) Math.atan2(x, -z); }

    private static float distance(float x, float z, float tx, float tz) { return (float) Math.hypot(x - tx, z - tz); }
}
