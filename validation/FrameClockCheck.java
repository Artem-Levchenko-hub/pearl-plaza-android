package ru.pearl.walk;

/** Run on the JVM with the production FrameClock and recorded-style vsync times. */
public final class FrameClockCheck {
    private static long tick(int number, int refresh) {
        return 10_000_000_000L + Math.round(number * 1_000_000_000d / refresh);
    }

    private static void check(boolean condition, String message) {
        if (!condition) throw new AssertionError(message);
    }

    private static void cadence(int refresh, int target) {
        FrameClock clock = new FrameClock();
        clock.setRefreshRate(refresh);
        int count = 0;
        int last = -1;
        for (int i = 0; i < refresh * 10; i++) {
            if (!clock.draw(tick(i, refresh), target)) continue;
            if (last >= 0) {
                int spacing = i - last;
                check(spacing >= refresh / target && spacing <= (refresh + target - 1) / target,
                      "Uneven " + refresh + " Hz / " + target + " fps at tick " + i);
            }
            last = i;
            count++;
        }
        check(count == target * 10, "Unexpected request count " + count);
    }

    private static void missedDeadline(int refresh, int target, int missing) {
        FrameClock clock = new FrameClock();
        clock.setRefreshRate(refresh);
        int stride = refresh / target;
        int firstMissing = 3 * stride;
        for (int i = 0; i < firstMissing; i++) clock.draw(tick(i, refresh), target);
        int resume = firstMissing + missing;
        for (int i = resume; i < resume + stride * 5; i++) {
            boolean due = (i - resume) % stride == 0;
            check(clock.draw(tick(i, refresh), target) == due,
                  "Burst or delay after " + missing + " missing callback(s) on "
                  + refresh + " Hz / " + target + " fps at tick " + i);
        }
    }

    private static void fractionalCadenceAfterStall() {
        FrameClock clock = new FrameClock();
        clock.setRefreshRate(90);
        for (int i = 0; i < 3; i++) clock.draw(tick(i, 90), 60);
        // Tick 3 would have requested a frame. Restart the two/one cadence at tick 4.
        for (int i = 4; i < 94; i++) {
            check(clock.draw(tick(i, 90), 60) == ((i - 4) % 3 != 1),
                  "90 Hz / 60 fps fell out of phase after the stall at tick " + i);
        }
    }

    private static void changesAndOverload() {
        FrameClock clock = new FrameClock();
        clock.setRefreshRate(60);
        for (int i = 0; i < 10; i++) clock.draw(tick(i, 60), 30);
        clock.setRefreshRate(120);
        for (int i = 20; i < 120; i++) {
            check(clock.draw(tick(i, 120), 30) == ((i - 20) % 4 == 0), "Refresh change");
        }
        for (int i = 120; i < 180; i++) {
            check(clock.draw(tick(i, 120), 60) == (i % 2 == 0), "Adaptive target change");
        }
        clock.reset();
        check(clock.draw(tick(181, 120), 60), "First frame after resume");
        for (int callbacksPerSecond : new int[]{7, 15, 23, 40, 55}) {
            clock.reset();
            for (int i = 0; i < 300; i++) {
                check(clock.draw(tick(i, callbacksPerSecond), 60), "Skipped a late callback");
            }
        }
    }

    public static void main(String[] args) {
        for (int refresh : new int[]{60, 90, 120}) {
            for (int target : new int[]{20, 30, 60}) {
                cadence(refresh, target);
                if (refresh % target == 0) {
                    for (int missing : new int[]{1, 2, 3, 11}) missedDeadline(refresh, target, missing);
                }
            }
        }
        fractionalCadenceAfterStall();
        changesAndOverload();
        long last=tick(1,60),next=tick(2,60);
        check(FrameClock.simulationSeconds(0,last)==0,"Unexpected advance on resume");
        check(FrameClock.simulationSeconds(last,last)==0,"Double-counted display frame");
        check(Math.abs(FrameClock.simulationSeconds(last,next)-1f/60)<.000001,"Unexpected display delta");
        check(Math.abs(FrameClock.simulationSeconds(last,tick(4,60))-.05f)<.000001,"Lost coalesced frames");
        check(FrameClock.simulationSeconds(last,tick(120,60))==.10f,"Unbounded pause catch-up");
        check(FrameClock.presentationSeconds(0L,tick(120,60))==0f,"A suspended cutscene must keep its position");
        check(Math.abs(FrameClock.presentationSeconds(last,tick(21,60))-1f/3f)<.000001,
                "A slow frame must not slow authored camera timing or sound");
        check(Math.abs(FrameClock.movementSeconds(.10f,60)-1f/30)<.000001,
                "Recovery frame advanced the actor by more than two frame intervals");
        check(FrameClock.movementSeconds(.05f,20)==.05f,"Low-resolution fallback lost normal movement time");
        check(FrameClock.movementSeconds(1f/60,60)==1f/60,"Normal display cadence changed");
        System.out.println("FrameClock cadence and missed vsync checks passed");
    }
}
