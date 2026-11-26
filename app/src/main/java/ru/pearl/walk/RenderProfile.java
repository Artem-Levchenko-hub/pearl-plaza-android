package ru.pearl.walk;

/** UI-thread policy. Only completed GL frames count towards the three-second samples. */
final class RenderProfile {
    private static final long WINDOW_NS=3_000_000_000L;
    private static final int HEALTHY_WINDOWS=4;
    private final boolean lowRam;
    private boolean software, warm, hot, probing;
    private int width,height,limit,target;
    private int healthyWindows,slowWindows,retryWindows=HEALTHY_WINDOWS;
    private float refreshHz=60;
    private long sampleStart=-1;
    private int initialFrames;

    RenderProfile(boolean lowRam){
        this.lowRam=lowRam;
        limit=maximumLimit();
        target=normalTarget();
    }

    int targetFps(){return target;}
    static boolean isSoftwareRenderer(String renderer){
        if(renderer==null)return false;
        String name=renderer.toLowerCase(java.util.Locale.ROOT);
        return name.contains("swiftshader")||name.contains("llvmpipe")||name.contains("softpipe");
    }
    private int maximumLimit(){return software?480:(lowRam?960:1920);}
    private int normalTarget(){return software?20:(lowRam?30:60);}
    private int viewport(){return Math.max(width,height);}
    private int effectiveLimit(){return Math.min(viewport(),limit);}

    boolean resize(int w,int h){
        if(w<=0||h<=0||(width==w&&height==h))return false;
        width=w;height=h;
        resetSamples();
        return true;
    }

    int bufferWidth(){return scaled(width);}
    int bufferHeight(){return scaled(height);}
    private int scaled(int dimension){
        if(viewport()==0)return 0;
        return Math.max(1,Math.round(dimension*(effectiveLimit()/(float)viewport())));
    }

    void resetSamples(){
        sampleStart=-1;
        healthyWindows=slowWindows=0;
    }

    void setRefreshRate(float hz){
        if(!(hz>0))return;
        // A mode switch between 60 and 120 Hz has the same 60-fps sample budget.
        if(Math.abs(Math.min(target,hz)-Math.min(target,refreshHz))>.5f)resetSamples();
        refreshHz=hz;
    }

    boolean useSoftwareRenderer(){
        if(software)return false;
        software=true;target=normalTarget();limit=Math.min(limit,maximumLimit());probing=false;
        resetSamples();
        return true;
    }

    void setThermalState(boolean moderate,boolean severe){
        if(warm==moderate&&hot==severe)return;
        warm=moderate;hot=severe;
        resetSamples();
        if(severe){
            target=Math.min(target,30);
            limit=Math.min(limit,1440);
            probing=false;retryWindows=HEALTHY_WINDOWS;
        }
    }

    boolean record(long now,int frames){
        if(viewport()==0)return false;
        if(sampleStart<0){sampleStart=now;initialFrames=frames;return false;}
        long elapsed=now-sampleStart;
        if(elapsed<WINDOW_NS)return false;
        float fps=(frames-initialFrames)*1_000_000_000f/elapsed;
        float expected=Math.min(target,refreshHz);
        sampleStart=now;initialFrames=frames;
        int oldLimit=effectiveLimit(),oldTarget=target;
        if(fps<expected*.90f){
            healthyWindows=0;
            if(++slowWindows>=2||fps<expected*.76f){
                slowWindows=0;
                int floor=Math.min(viewport(),software?320:854);
                if(effectiveLimit()>floor){
                    limit=Math.max(floor,Math.round(effectiveLimit()*.82f));
                }else if(target>30){
                    target=30;
                    if(probing)retryWindows=Math.min(retryWindows*2,32);
                    probing=false;
                }
            }
        }else{
            slowWindows=0;
            if(warm||hot||fps<expected*.95f){
                healthyWindows=0;
            }else if(++healthyWindows>=(target<normalTarget()?retryWindows:HEALTHY_WINDOWS)){
                healthyWindows=0;
                if(target<normalTarget()){
                    // Try the faster cadence first, with the current pixel cost.
                    target=normalTarget();probing=true;
                }else{
                    probing=false;retryWindows=HEALTHY_WINDOWS;
                    if(effectiveLimit()<Math.min(viewport(),maximumLimit()))
                        limit=Math.min(maximumLimit(),effectiveLimit()+160);
                }
            }
        }
        return effectiveLimit()!=oldLimit||target!=oldTarget;
    }
}
