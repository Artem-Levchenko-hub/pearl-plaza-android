package ru.pearl.walk;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicLong;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.BooleanSupplier;

final class NpcQualityCheck {
    private static int checks;

    private static final class World implements NpcSystem.Environment {
        boolean blind, wall;
        float minX, maxX, minZ, maxZ, top;

        World() {}

        World(float minX, float maxX, float minZ, float maxZ, float top) {
            wall = true;
            this.minX = minX;
            this.maxX = maxX;
            this.minZ = minZ;
            this.maxZ = maxZ;
            this.top = top;
        }

        public float floor(float x, float z) { return 0f; }

        public boolean canOccupy(float x, float z, float radius, float y) {
            return !blocked(x, y + .4f, z, radius);
        }

        public boolean lineClear(float x, float y, float z, float tx, float ty, float tz) {
            if (blind) return false;
            int count = Math.max(1, (int) Math.ceil(Math.hypot(tx - x, tz - z) / .15));
            for (int i = 1; i <= count; i++) {
                float t = (float) i / count;
                if (blocked(x + (tx - x) * t, y + (ty - y) * t, z + (tz - z) * t, .08f)) return false;
            }
            return true;
        }

        private boolean blocked(float x, float y, float z, float radius) {
            return wall && y <= top && x > minX - radius && x < maxX + radius &&
                    z > minZ - radius && z < maxZ + radius;
        }
    }

    private static void visionAndHearing() {
        NpcSystem rear = new NpcSystem(new World());
        rear.spawn(NpcSystem.Kind.ZOMBIE, 0f, 0f, 0f, 0);
        walk(rear, 40, .05f, 0f, 0f, 5f, true);
        check(rear.actorAt(0).state == NpcSystem.State.LURK, "quiet hero behind a zombie is outside its sight");
        rear.step(.05f, 0f, 0f, 5f, true, 5.1f, 0f, true);
        rear.step(.05f, 0f, 0f, 5f, true, 5.1f, 3.15f, true);
        for (int i = 0; i < 35; i++) rear.step(.05f, 0f, 0f, 5f, true, 0f, 3.15f, true);
        check(rear.actorAt(0).z > .25f, "single audible strike survives the sensor interval and turns the zombie");

        NpcSystem quiet = new NpcSystem(new World(-10f, 10f, -1.15f, -1.05f, 2f));
        quiet.spawn(NpcSystem.Kind.ZOMBIE, 0f, 0f, 0f, 0);
        quiet.step(.05f, 0f, 0f, -2.5f, true, 1.3f, 0f, true);
        quiet.step(.05f, 0f, 0f, -2.5f, true, 1.3f, 3.15f, true);
        for (int i = 0; i < 30; i++) quiet.step(.05f, 0f, 0f, -2.5f, true, 0f, 3.15f, true);
        check(quiet.actorAt(0).state == NpcSystem.State.LURK, "thin wall blocks vision and attenuates a walk");
        quiet.step(.05f, 0f, 0f, -2.5f, true, 5.2f, 6.29f, true);
        boolean heard = false;
        for (int i = 0; i < 10; i++) {
            quiet.step(.05f, 0f, 0f, -2.5f, true, 0f, 6.29f, true);
            heard |= quiet.actorAt(0).state == NpcSystem.State.ALERT || quiet.actorAt(0).state == NpcSystem.State.SEARCH;
        }
        check(heard, "loud steps are audible through the same wall at reduced range");
        check(quiet.actorAt(0).z > -.76f, "hearing never moves a zombie through the wall");

        NpcSystem upper = new NpcSystem(new World());
        upper.spawn(NpcSystem.Kind.ZOMBIE, 0f, 0f, 0f, 0);
        upper.step(.05f, 0f, 2.8f, -2f, true, 5.2f, 0f, true);
        upper.step(.05f, 0f, 2.8f, -2f, true, 5.2f, 3.15f, true);
        for (int i = 0; i < 20; i++) upper.step(.05f, 0f, 2.8f, -2f, true, 0f, 3.15f, true);
        check(upper.actorAt(0).state == NpcSystem.State.LURK, "other floor cannot cause an alert");
    }

    private static void memoryAndPace() {
        World world = new World();
        NpcSystem npcs = new NpcSystem(world);
        npcs.spawn(NpcSystem.Kind.ZOMBIE, 0f, 0f, 0f, 0);
        NpcSystem.Actor z = npcs.actorAt(0);
        walk(npcs, 26, .05f, 0f, 0f, -7f, true);
        check(z.state == NpcSystem.State.CHASE && z.z < -.5f, "visible hero starts a chase");
        world.blind = true;
        boolean search = false, nearKnownSpot = false, returned = false;
        for (int i = 0; i < 390; i++) {
            float px = z.x, pz = z.z;
            npcs.step(.05f, 5f, 0f, -7f, true);
            if (Math.hypot(z.x - px, z.z - pz) > .11) throw new AssertionError("zombie teleported");
            if (z.state == NpcSystem.State.SEARCH) {
                search = true;
                if (Math.abs(z.x) > .12f) throw new AssertionError("search used live hidden position");
                nearKnownSpot |= Math.abs(z.z + 7f) < .40f;
            }
            returned |= z.state == NpcSystem.State.LURK && Math.abs(z.z) < .25f;
        }
        check(search && nearKnownSpot, "pursuit switches to a search of the last seen position");
        check(returned, "loses the hidden target and walks back to its post");

        World gap = new World();
        NpcSystem again = new NpcSystem(gap);
        again.spawn(NpcSystem.Kind.ZOMBIE, 0f, 0f, 0f, 0);
        walk(again, 20, .05f, 0f, 0f, -7f, true);
        gap.blind = true;
        walk(again, 20, .05f, 0f, 0f, -7f, true);
        check(again.actorAt(0).state == NpcSystem.State.SEARCH, "short occlusion loses direct pursuit");
        gap.blind = false;
        walk(again, 15, .05f, 0f, 0f, -7f, true);
        check(again.actorAt(0).state == NpcSystem.State.CHASE, "a target in sight is reacquired");
        walk(again, 1, .05f, 0f, 0f, -7f, false);
        check(again.actorAt(0).state == NpcSystem.State.RETURN, "non-targetable hero cancels a chase");

        float slow = sprint(0, 60), fast = sprint(2, 60);
        check(fast < slow - .35f, "zombie variants chase at different paces");
        check(Math.abs(slow - sprint(0, 30)) < .24f && Math.abs(slow - sprint(0, 120)) < .24f,
                "pursuit position is comparable at 30, 60, and 120 Hz");
    }

    private static void newSoundWhileSearching() {
        World map = new World();
        NpcSystem n = new NpcSystem(map);
        n.spawn(NpcSystem.Kind.ZOMBIE, 0f, 0f, 0f, 1);
        NpcSystem.Actor z = n.actorAt(0);
        walk(n, 25, .05f, 0f, 0f, -3f, true);
        map.blind = true;
        boolean arrived = false;
        for (int i = 0; i < 110; i++) {
            n.step(.05f, 4f, 0f, -3f, true);
            if (z.state == NpcSystem.State.SEARCH && z.z < -2.60f && z.swing < .04f) {
                arrived = true;
                break;
            }
        }
        check(arrived, "zombie reaches the old point before scanning");
        n.step(.05f, 2.1f, .3f, -3f, true, 0f, 0f, false);
        n.step(.05f, 2.1f, 0f, -3f, true, 0f, 0f, true);
        for (int i = 0; i < 46; i++) n.step(.05f, 2.1f, 0f, -3f, true, 0f, 0f, true);
        check(z.x > .65f, "an isolated audible landing at a new point interrupts scanning");
    }

    private static float sprint(int appearance, int hz) {
        NpcSystem n = new NpcSystem(new World());
        n.spawn(NpcSystem.Kind.ZOMBIE, 0f, 0f, 0f, appearance);
        float phase = n.actorAt(0).phase;
        walk(n, hz * 3, 1f / hz, 0f, 0f, -9f, true);
        if (n.actorAt(0).phase == phase) throw new AssertionError("a real stride must change phase");
        return n.actorAt(0).z;
    }

    private static void navigateAndStop() {
        World curb = new World(-1.4f, 1.4f, -.14f, .14f, .65f);
        NpcSystem n = new NpcSystem(curb);
        n.spawn(NpcSystem.Kind.ZOMBIE, 0f, .53f, 0f, 2);
        NpcSystem.Actor z = n.actorAt(0);
        boolean wentAround = false;
        for (int i = 0; i < 400; i++) {
            n.step(.05f, 0f, 0f, -4f, true);
            if (!curb.canOccupy(z.x, z.z, NpcSystem.RADIUS, z.y)) throw new AssertionError("crossed curb");
            wentAround |= z.z < -.50f && Math.abs(z.x) > 1.25f;
        }
        check(wentAround, "zombie takes a genuine detour around a visible low obstruction");

        World sealed = new World(-25f, 25f, -.14f, .14f, .65f);
        NpcSystem s = new NpcSystem(sealed);
        s.spawn(NpcSystem.Kind.ZOMBIE, 0f, .53f, 0f, 0);
        boolean leftChase = false;
        for (int i = 0; i < 180; i++) {
            s.step(.05f, 0f, 0f, -4f, true);
            NpcSystem.Actor actor = s.actorAt(0);
            leftChase |= actor.state == NpcSystem.State.SEARCH;
            if (actor.z < .43f) throw new AssertionError("sealed curb crossed");
        }
        check(leftChase, "visible but inaccessible goal cannot lock the chase state");

        NpcSystem stop = new NpcSystem(new World());
        stop.spawn(NpcSystem.Kind.ZOMBIE, 0f, 127.17f, (float) Math.PI, 0);
        NpcSystem.Actor still = stop.actorAt(0);
        float phase = still.phase;
        walk(stop, 140, .05f, 0f, 0f, 128f, true);
        check(still.phase == phase && still.swing == 0f, "stopped actor does not march in place");
    }

    private static void survivors() {
        NpcSystem group = new NpcSystem(new World());
        group.spawn(NpcSystem.Kind.HUMAN, -1f, 0f, 0f, 0);
        group.spawn(NpcSystem.Kind.HUMAN, 1f, 0f, 0f, 1);
        group.spawn(NpcSystem.Kind.HUMAN, 1f, 2f, 0f, 3);
        group.spawn(NpcSystem.Kind.ZOMBIE, 0f, -2f, 0f, 0);
        walk(group, 6, .05f, 30f, 0f, 30f, false);
        check(group.actorAt(0).cue == NpcSystem.Cue.FLEE && group.actorAt(1).cue == NpcSystem.Cue.RETREAT &&
                group.actorAt(2).cue == NpcSystem.Cue.WARN, "same threat, varied reactions with no targetable player");
        check(group.actorAt(0).guard > .25f && group.actorAt(1).guard > .25f,
                "one caption is not required for two visible fear poses");

        World barrier = new World(1.1f, 1.24f, -4f, -.5f, 2.4f);
        NpcSystem cover = new NpcSystem(barrier);
        cover.spawn(NpcSystem.Kind.HUMAN, 0f, 0f, 0f, 0);
        int mainDanger = cover.spawn(NpcSystem.Kind.ZOMBIE, 3f, 0f, 0f, 0);
        cover.spawn(NpcSystem.Kind.ZOMBIE, 3.8f, 0f, 0f, 1);
        NpcSystem.Actor actor = cover.actorAt(0);
        boolean reached = false, walked = false, lookedBack = false;
        walk(cover, 6, .05f, 30f, 0f, 30f, false);
        check(actor.cue == NpcSystem.Cue.FLEE, "survivor plans to run before it can say it reached cover");
        for (int i = 0; i < 100 && !reached; i++) {
            cover.step(.05f, 30f, 0f, 30f, false);
            if (!barrier.canOccupy(actor.x, actor.z, NpcSystem.RADIUS, actor.y)) throw new AssertionError("survivor crossed a wall");
            walked |= actor.running > .65f;
            lookedBack |= Math.abs(actor.lookYaw) > .50f;
            reached = actor.cue == NpcSystem.Cue.SHELTER;
        }
        check(reached && !barrier.lineClear(3f, 1.2f, 0f, actor.x, 1.18f, actor.z),
                "shelter cue needs a reachable route and occlusion on arrival");
        check(walked && lookedBack, "flight has a distinct run blend and over-shoulder look");
        walk(cover, 110, .05f, 30f, 0f, 30f, false);
        check(actor.state == NpcSystem.State.HOLD && actor.cue == NpcSystem.Cue.SHELTER,
                "cover does not cause a false return to an active threat");
        check(cover.applyContact(mainDanger, 2.5f, 0f), "first fictional opponent can be staggered");
        walk(cover, 12, .05f, 30f, 0f, 30f, false);
        check(cover.applyContact(mainDanger, 2.5f, 0f), "first fictional opponent can be removed");
        walk(cover, 85, .05f, 30f, 0f, 30f, false);
        check(actor.state == NpcSystem.State.HOLD, "a second visible threat can still make the exit unsafe");
        cover.clearZombies();
        boolean recovering = false, returned = false;
        for (int i = 0; i < 220; i++) {
            cover.step(.05f, 30f, 0f, 30f, false);
            recovering |= actor.state == NpcSystem.State.RETURN;
            returned |= recovering && Math.hypot(actor.x, actor.z) < .30;
        }
        check(returned, "when safe, the survivor follows the route back on foot");

        NpcSystem blocked = new NpcSystem(new World(-3f, 3f, -1f, -.45f, 2.2f));
        blocked.spawn(NpcSystem.Kind.HUMAN, 0f, 0f, 0f, 0);
        blocked.spawn(NpcSystem.Kind.ZOMBIE, 0f, -2f, 0f, 0);
        walk(blocked, 18, .05f, 30f, 0f, 30f, false);
        check(blocked.actorAt(0).cue == NpcSystem.Cue.NONE, "survivor does not see through a wall");

        NpcSystem nearest = new NpcSystem(new World());
        nearest.spawn(NpcSystem.Kind.HUMAN, 0f, 0f, 0f, 0);
        nearest.spawn(NpcSystem.Kind.ZOMBIE, 0f, -5f, 0f, 0);
        nearest.spawn(NpcSystem.Kind.ZOMBIE, 0f, 1.1f, 0f, 0);
        walk(nearest, 29, .05f, 30f, 0f, 30f, false);
        check(nearest.actorAt(0).z < -.65f, "the nearer visible threat determines the initial flight direction");

        NpcSystem pinch = new NpcSystem(new World());
        pinch.spawn(NpcSystem.Kind.HUMAN, 0f, 0f, 0f, 0);
        pinch.spawn(NpcSystem.Kind.ZOMBIE, 0f, 1.1f, 0f, 0);
        pinch.spawn(NpcSystem.Kind.ZOMBIE, 0f, -2.2f, 0f, 0);
        NpcSystem.Actor subject = pinch.actorAt(0);
        for (int i = 0; i < 70; i++) {
            pinch.step(.05f, 30f, 0f, 30f, false);
            if (Math.hypot(subject.x, subject.z + 2.2f) < 1.50) throw new AssertionError("flight closed on a second visible zombie");
        }
        check(Math.abs(subject.x) > .50f, "survivor can take a lateral route away from multiple threats");
    }

    private static void fakeTransport() throws Exception {
        AtomicLong clock = new AtomicLong();
        AtomicInteger requests = new AtomicInteger(), approvals = new AtomicInteger();
        AtomicReference<JSONObject> body = new AtomicReference<>();
        try (NpcDialogue dialogue = new NpcDialogue(() -> "mock", (ignored, payload) -> {
            body.set(new JSONObject(new String(payload, StandardCharsets.UTF_8)));
            int call = requests.incrementAndGet();
            if (call == 2) throw new IOException("offline");
            if (call == 3) return envelope("Постой, не уходи.", "fear", "flee");
            if (call == 4) return envelope("Сюда! Быстрее!", "fear", "warn");
            return envelope("Сюда! Быстрее!", "shock", "flee");
        }, clock::get)) {
            NpcDialogue.Reply offline = ask(dialogue, approvals);
            check(offline.intent == NpcDialogue.Intent.FLEE && requests.get() == 0, "remote off yields immediate local line");
            dialogue.setEnabled(true);
            for (int i = 0; i < 50; i++) ask(dialogue, approvals);
            waitFor(() -> approvals.get() == 1);
            check(requests.get() == 1, "only one mock request in the first rate window");
            check(body.get().getString("model").equals("deepseek-v4.1-flash"), "model is preserved");
            JSONObject schema = body.get().getJSONObject("response_format").getJSONObject("json_schema")
                    .getJSONObject("schema").getJSONObject("properties");
            check(schema.getJSONObject("line").getJSONArray("enum").length() == 3 &&
                    schema.getJSONObject("intent").getJSONArray("enum").getString(0).equals("flee"),
                    "request is scoped to lines for the selected intent");
            clock.addAndGet(TimeUnit.MILLISECONDS.toNanos(3999));
            for (int i = 0; i < 20; i++) ask(dialogue, approvals);
            check(requests.get() == 1, "four seconds is a minimum interval");
            clock.addAndGet(TimeUnit.MILLISECONDS.toNanos(1));
            ask(dialogue, approvals);
            waitFor(() -> requests.get() == 2);
            for (int call = 3; call <= 20; call++) {
                clock.addAndGet(TimeUnit.SECONDS.toNanos(4));
                ask(dialogue, approvals);
                final int count = call;
                waitFor(() -> requests.get() == count);
                if (call >= 5) waitFor(() -> approvals.get() == count - 3);
            }
            check(approvals.get() == 17, "transport failure, unapproved text and incompatible intent fall back");
            dialogue.setEnabled(false);
            dialogue.setEnabled(true);
            clock.addAndGet(TimeUnit.SECONDS.toNanos(10));
            for (int i = 0; i < 30; i++) ask(dialogue, approvals);
            check(requests.get() == 20, "attempt budget survives toggling within the same activity");
        }

        CountDownLatch entered = new CountDownLatch(1), complete = new CountDownLatch(1);
        AtomicInteger replies = new AtomicInteger();
        AtomicInteger calls = new AtomicInteger();
        AtomicLong lateClock = new AtomicLong();
        try (NpcDialogue dialogue = new NpcDialogue(() -> "mock", (ignored, payload) -> {
            if (calls.incrementAndGet() == 1) {
                entered.countDown();
                try {
                    if (!complete.await(2, TimeUnit.SECONDS)) throw new IOException("test timeout");
                } catch (InterruptedException interrupted) {
                    Thread.currentThread().interrupt();
                    throw new IOException(interrupted);
                }
            }
            return envelope("Сюда! Быстрее!", "shock", "flee");
        }, lateClock::get)) {
            dialogue.setEnabled(true);
            ask(dialogue, replies);
            check(entered.await(2, TimeUnit.SECONDS), "mock worker begins asynchronously");
            lateClock.addAndGet(TimeUnit.SECONDS.toNanos(8));
            dialogue.setEnabled(false);
            dialogue.setEnabled(true);
            complete.countDown();
            ask(dialogue, replies);
            waitFor(() -> replies.get() == 1);
            check(calls.get() == 2, "old generation cannot deliver a stale response");
        }
    }

    private static void captionsNeverDriveMovement() throws Exception {
        CountDownLatch entered = new CountDownLatch(1), finish = new CountDownLatch(1);
        AtomicInteger requests = new AtomicInteger();
        NpcSystem n = new NpcSystem(new World());
        n.spawn(NpcSystem.Kind.HUMAN, 0f, 0f, 0f, 0);
        n.spawn(NpcSystem.Kind.ZOMBIE, 0f, -2f, 0f, 0);
        NpcSystem.Actor subject = n.actorAt(0);
        NpcDialogue model = new NpcDialogue(() -> "mock", (ignored, payload) -> {
            requests.incrementAndGet();
            entered.countDown();
            try {
                if (!finish.await(2, TimeUnit.SECONDS)) throw new IOException("timeout");
            } catch (InterruptedException interrupted) {
                Thread.currentThread().interrupt();
                throw new IOException(interrupted);
            }
            return envelope("Сюда! Быстрее!", "shock", "flee");
        });
        try (NpcEncounters encounters = new NpcEncounters(n, model, (a,b,c,d,e,f) -> true)) {
            encounters.setRemoteEnabled(true);
            walk(n, 5, .05f, 0f, 0f, 2f, false);
            encounters.update(.05f, 0f, 0f, 2f, 0f, true, true);
            check(encounters.speech() != null && encounters.speech().caption.endsWith("Они рядом! Уходим!"),
                    "local caption matches the movement without waiting for remote");
            check(entered.await(2, TimeUnit.SECONDS), "caption remote request was queued");
            walk(n, 10, .05f, 0f, 0f, 2f, false);
            check(subject.state == NpcSystem.State.RETREAT, "survivor is already retreating");
            finish.countDown();
            waitFor(() -> {
                encounters.update(.001f, 0f, 0f, 2f, 0f, true, true);
                return encounters.speech() != null && encounters.speech().caption.endsWith("Сюда! Быстрее!");
            });
            check(subject.state == NpcSystem.State.RETREAT && encounters.speech().emotion == NpcDialogue.Emotion.SHOCK,
                    "approved remote line and emotion never restart the pose");
            encounters.update(.05f, 0f, 0f, 2f, 0f, true, false);
            check(encounters.speech() == null && requests.get() == 1, "scenario exit clears the old caption");
        }
    }

    private static void cancelledCaptionDoesNotSpendAnAttempt() throws Exception {
        CountDownLatch first = new CountDownLatch(1), finish = new CountDownLatch(1);
        AtomicLong clock = new AtomicLong();
        AtomicInteger requests = new AtomicInteger(), delivered = new AtomicInteger();
        try (NpcDialogue dialogue = new NpcDialogue(() -> "mock", (ignored, payload) -> {
            if (requests.incrementAndGet() == 1) {
                first.countDown();
                try {
                    if (!finish.await(2, TimeUnit.SECONDS)) throw new IOException("timeout");
                } catch (InterruptedException interrupted) {
                    Thread.currentThread().interrupt();
                    throw new IOException(interrupted);
                }
            }
            return envelope("Сюда! Быстрее!", "fear", "flee");
        }, clock::get)) {
            dialogue.setEnabled(true);
            ask(dialogue, delivered);
            check(first.await(2, TimeUnit.SECONDS), "first fake request occupies the worker");
            clock.addAndGet(TimeUnit.SECONDS.toNanos(4));
            NpcDialogue.Ticket queued = new NpcDialogue.Ticket();
            dialogue.request(NpcDialogue.Event.DANGER, NpcDialogue.Actor.MIRA, queued,
                    reply -> delivered.addAndGet(100));
            queued.cancel();
            clock.addAndGet(TimeUnit.SECONDS.toNanos(4));
            ask(dialogue, delivered);
            finish.countDown();
            waitFor(() -> delivered.get() == 1);
            check(requests.get() == 2, "dismissed caption is cancelled in queue before paying a request");
        }
    }

    private static void jostleWhileSpeaking() {
        NpcSystem n = new NpcSystem(new World());
        n.spawn(NpcSystem.Kind.HUMAN, 0f, 0f, 0f, 0);
        n.spawn(NpcSystem.Kind.HUMAN, 3f, 0f, 0f, 1);
        try (NpcEncounters encounters = new NpcEncounters(n, new NpcDialogue(() -> null, (ignored, payload) -> null),
                (a,b,c,d,e,f) -> true)) {
            encounters.update(.05f, 0f, 0f, -.95f, 0f, true, false);
            check(encounters.speech() != null, "one civilian is already speaking");
            encounters.update(.18f, 3f, 0f, -.75f, 4.5f, true, false);
            NpcSystem.Actor other = n.actorAt(1);
            check(other.state == NpcSystem.State.STARTLED && other.startle > 0f && other.cue == NpcSystem.Cue.BUMP,
                    "second civilian still reacts immediately to a jostle during another caption");
        }
    }

    private static NpcDialogue.Reply ask(NpcDialogue dialogue, AtomicInteger callbackCount) {
        return dialogue.request(NpcDialogue.Event.DANGER, NpcDialogue.Actor.MIRA, reply -> callbackCount.incrementAndGet());
    }

    private static String envelope(String line, String emotion, String intent) {
        JSONObject content = new JSONObject().put("line", line).put("emotion", emotion).put("intent", intent);
        JSONObject choice = new JSONObject().put("finish_reason", "stop")
                .put("message", new JSONObject().put("content", content.toString()));
        return new JSONObject().put("choices", new JSONArray().put(choice)).toString();
    }

    private static void waitFor(BooleanSupplier condition) throws InterruptedException {
        long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(2);
        while (!condition.getAsBoolean()) {
            if (System.nanoTime() >= deadline) throw new AssertionError("mock worker did not reach expected state");
            Thread.sleep(1);
        }
    }

    private static void walk(NpcSystem npcs, int frames, float dt, float x, float y, float z, boolean targetable) {
        for (int i = 0; i < frames; i++) npcs.step(dt, x, y, z, targetable);
    }

    private static void check(boolean condition, String name) {
        if (!condition) throw new AssertionError(name);
        checks++;
    }

    public static void main(String[] args) throws Exception {
        visionAndHearing();
        memoryAndPace();
        newSoundWhileSearching();
        navigateAndStop();
        survivors();
        fakeTransport();
        captionsNeverDriveMovement();
        cancelledCaptionDoesNotSpendAnAttempt();
        jostleWhileSpeaking();
        System.out.println("NPC quality: " + checks + " checks passed");
    }
}
