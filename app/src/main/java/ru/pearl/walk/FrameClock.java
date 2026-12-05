package ru.pearl.walk;

/** Allocation-free render requests on the Choreographer timestamp timeline. */
final class FrameClock {
    private static final long TOLERANCE_NS=600_000L;
    private long next,lastVsync;
    private long vsyncPeriod=16_666_667L;
    private int rate;
    static float simulationSeconds(long previous,long presentation){
        return Math.min(.10f,presentationSeconds(previous,presentation));
    }
    static float presentationSeconds(long previous,long presentation){
        if(previous==0||presentation<=previous)return 0;
        return (presentation-previous)*1e-9f;
    }
    static float movementSeconds(float elapsed,int targetFps){
        // A missed presentation must not turn into a burst of movement in one visible frame.
        float limit=2f/Math.max(1,targetFps);
        return Math.min(elapsed,Math.min(.10f,limit));
    }
    void reset(){rate=0;}
    void setRefreshRate(float hz){
        if(!(hz>0))return;
        long period=Math.max(1,Math.round(1_000_000_000d/hz));
        if(period!=vsyncPeriod){vsyncPeriod=period;reset();}
    }
    // At low targets skip some intermediate callbacks, with a full refresh of
    // lead time for the UI thread. Fractional refresh ratios keep every vsync.
    long callbackDelayMillis(long currentTime){
        if(rate<=0||rate>30)return 0;
        long interval=1_000_000_000L/rate;
        long stride=(interval+vsyncPeriod/2)/vsyncPeriod;
        if(stride<3||Math.abs(stride*vsyncPeriod-interval)>TOLERANCE_NS)return 0;
        return Math.max(0,(next-currentTime-vsyncPeriod-1_000_000L)/1_000_000L);
    }
    boolean draw(long now,int fps){
        fps=Math.max(1,fps);
        long interval=1_000_000_000L/fps;
        if(fps!=rate){next=now;lastVsync=now;rate=fps;}
        boolean missedVsync=now-lastVsync>vsyncPeriod+vsyncPeriod/2;
        lastVsync=now;
        if(now+TOLERANCE_NS<next)return false;
        // Preserve the alternating intervals for rates such as 90 Hz / 60 fps.
        // After missing a deadline, start a fresh interval at the actual draw.
        if(missedVsync||now-next>=interval)next=now;
        next+=interval;
        return true;
    }
}
