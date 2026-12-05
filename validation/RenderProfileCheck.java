package ru.pearl.walk;

/** Deterministic checks of the same policy, window sizing and scheduler used by WalkActivity. */
public final class RenderProfileCheck {
    private static void check(boolean correct,String message){
        if(!correct)throw new AssertionError(message);
    }

    private static final class Run {
        final RenderProfile profile;
        int frames;
        long now=10_000_000_000L;

        Run(boolean lowRam,int width,int height){
            profile=new RenderProfile(lowRam);
            profile.resize(width,height);
            baseline();
        }
        void baseline(){profile.record(now,frames);}
        void windows(int count,int fps){
            for(int i=0;i<count;i++){
                now+=3_000_000_000L;frames+=3*fps;
                profile.record(now,frames);
            }
        }
        void thermal(boolean warm,boolean hot){profile.setThermalState(warm,hot);baseline();}
        void size(int w,int h){
            check(profile.bufferWidth()==w&&profile.bufferHeight()==h,
                    "Expected "+w+"x"+h+", got "+profile.bufferWidth()+"x"+profile.bufferHeight());
        }
    }

    private static void heat(int width,int coolHeight,int hotHeight){
        Run run=new Run(false,width,1080);
        run.size(1920,coolHeight);
        check(run.profile.targetFps()==60,"Normal hardware target");
        run.thermal(true,true);
        run.size(1440,hotHeight);
        check(run.profile.targetFps()==30,"Immediate severe thermal response");
        run.windows(20,30);run.size(1440,hotHeight);
        run.thermal(true,false);run.windows(20,30);
        check(run.profile.targetFps()==30,"Wait while moderately hot");
        run.thermal(false,false);
        run.windows(3,30);run.windows(1,28);run.windows(3,30);
        check(run.profile.targetFps()==30,"Interrupted healthy sequence");
        run.windows(1,30);
        check(run.profile.targetFps()==60,"Return to 60 after four consecutive cool windows");
        run.size(1440,hotHeight);
        run.windows(12,60);run.size(1920,coolHeight);
        System.out.printf("%dx1080: cool 1920x%d/60, severe 1440x%d/30, cooled 60 in 12s, full size in another 36s%n",
                width,coolHeight,hotHeight);
    }

    private static void overload(){
        Run run=new Run(false,2640,1080);
        run.windows(5,30);check(run.profile.targetFps()==60,"Try the floor before reducing cadence");
        run.size(854,349);
        run.windows(1,30);check(run.profile.targetFps()==30,"Overload fallback");
        run.windows(4,30);check(run.profile.targetFps()==60,"First recovery probe");
        run.windows(1,30);check(run.profile.targetFps()==30,"Unsustainable probe");
        run.windows(7,30);check(run.profile.targetFps()==30,"Backoff before the next probe");
        run.windows(1,30);check(run.profile.targetFps()==60,"Second recovery probe");
        run.windows(3,60);run.size(854,349);
        run.windows(1,55);run.windows(3,60);run.size(854,349);
        run.windows(1,60);run.size(1014,415);
        System.out.println("Overload: 854x349 before 30; failed 60 probe retried after 24s; partial recovery windows discarded");
    }

    private static void resizingAndModes(){
        Run run=new Run(false,2636,1080);
        run.windows(3,60);
        check(run.profile.resize(1080,840),"Fold layout");
        run.size(1080,840);
        run.now+=18_000_000_000L;run.baseline();run.size(1080,840);
        run.profile.resize(840,1080);run.size(840,1080);
        check(!run.profile.resize(840,1080),"Identical layout");
        check(!run.profile.resize(0,0),"Transient zero layout");
        run.profile.resize(2636,1080);run.size(1920,787);
        run.profile.setRefreshRate(48);run.baseline();run.windows(8,48);run.size(1920,787);
        run.profile.setRefreshRate(60);run.baseline();run.windows(1,30);
        run.windows(2,60);run.profile.setRefreshRate(120);run.windows(2,60);
        run.size(1734,710);
        System.out.println("Resize: native 1080x840 and 840x1080; 18s gap discarded; 48 Hz cap retained quality; 60 to 120 preserved sampling");
    }

    private static void fallbacks(){
        for(String renderer:new String[]{"SwiftShader Device","llvmpipe (LLVM 18.1, 256 bits)","SOFTPIPE"})
            check(RenderProfile.isSoftwareRenderer(renderer),"Expected software preset for "+renderer);
        for(String renderer:new String[]{"Adreno (TM) 650","Mali-G78","ANGLE (Qualcomm, Adreno (TM) 660)",null})
            check(!RenderProfile.isSoftwareRenderer(renderer),"Unexpected software preset for "+renderer);
        Run low=new Run(true,2640,1080);
        low.size(960,393);low.windows(20,30);
        check(low.profile.targetFps()==30,"Low RAM cap");
        check(low.profile.useSoftwareRenderer(),"Software detection");
        low.baseline();low.size(480,196);low.windows(8,9);low.size(320,131);
        low.windows(20,20);low.size(480,196);
        check(low.profile.targetFps()==20&&!low.profile.useSoftwareRenderer(),"Software cap");
        low.profile.resize(240,160);low.baseline();low.windows(8,9);low.size(240,160);
        low.profile.resize(2640,1080);low.size(480,196);
        System.out.println("Fallbacks: low-RAM 960/30; SwiftShader/LLVMpipe/Softpipe 480/20 to 320/20 and back; Adreno/Mali retain hardware profile");
    }

    private static void resolutionRetry(){
        Run run=new Run(false,800,480);
        check(run.profile.useSoftwareRenderer(),"Software capacity probe");
        run.baseline();
        run.windows(1,14);run.size(394,236);
        run.windows(4,20);run.size(480,288);
        run.windows(1,14);run.size(394,236);
        run.windows(7,20);run.size(394,236);
        run.windows(1,20);run.size(480,288);
        run.windows(1,14);run.size(394,236);
        run.windows(15,20);run.size(394,236);
        run.windows(1,20);run.size(480,288);
        run.windows(4,20);run.size(480,288);
        run.windows(1,14);run.size(394,236);
        run.windows(4,20);run.size(480,288);
        check(run.profile.targetFps()==20,"Resolution retries must preserve cadence");
        Run differentLoad=new Run(false,800,480);
        differentLoad.profile.useSoftwareRenderer();
        differentLoad.baseline();
        differentLoad.windows(1,14);differentLoad.size(394,236);
        differentLoad.windows(4,20);differentLoad.size(480,288);
        differentLoad.windows(1,14);differentLoad.size(394,236);
        differentLoad.windows(1,14);differentLoad.size(323,194);
        differentLoad.windows(3,20);differentLoad.size(323,194);
        differentLoad.windows(1,20);differentLoad.size(480,288);
        System.out.println("Resolution recovery: 24s and 48s after failures; fresh size recovers in 12s");
    }

    private static void detailProfile(){
        Run run=new Run(false,2640,1080);
        check(run.profile.setDetailMode(true)&&run.profile.detailMode(),"Enable detail profile");
        run.size(2080,851);
        check(run.profile.targetFps()==30,"Detail target");
        run.baseline();run.windows(1,30);
        check(run.profile.measuredFps()==30,"Completed render count");
        run.thermal(true,true);
        run.size(1440,589);
        check(run.profile.setDetailMode(false),"Switch to auto in severe thermal state");
        check(run.profile.targetFps()==30,"Profile switch preserves thermal cap");
        run.size(1440,589);
        run.thermal(false,false);
        run.windows(4,30);
        check(run.profile.targetFps()==60,"Auto recovers after cooling");
        Run software=new Run(false,800,480);
        software.profile.useSoftwareRenderer();
        software.profile.setDetailMode(true);
        software.size(640,384);
        software.baseline();software.windows(10,9);
        software.size(320,192);
        check(software.profile.targetFps()==20,"Software detail retains adaptive fallback");
        System.out.println("Detail profile: 2080/30; severe cap preserved; software 640 adapts to 320");
    }

    private static void cadence(int refresh,int fps){
        FrameClock clock=new FrameClock();clock.setRefreshRate(refresh);
        int requests=0,callbacks=0,last=-1;
        for(int i=0;i<10*refresh;){
            long vsync=10_000_000_000L+Math.round(i*1_000_000_000d/refresh);
            if(clock.draw(vsync,fps)){
                check(last<0||i-last==refresh/fps,"Cadence "+refresh+" Hz / "+fps);
                last=i;requests++;
            }
            long delay=clock.callbackDelayMillis(vsync+700_000L);
            i+=Math.max(1,(int)Math.ceil((delay+.7)*refresh/1000d));
            callbacks++;
        }
        check(requests==fps*10,"Request count");
        if(refresh==120&&fps==30)check(callbacks<=600,"Low-target callback throttling");
        System.out.printf("%d Hz, %d target: %d render requests / %d scheduler callbacks over 10 synthetic seconds%n",
                refresh,fps,requests,callbacks);
    }

    public static void main(String[] args){
        heat(2636,787,590);heat(2640,785,589);
        overload();resizingAndModes();fallbacks();resolutionRetry();detailProfile();
        for(int hz:new int[]{60,120})for(int fps:new int[]{60,30,20})cadence(hz,fps);
        System.out.println("PASS RenderProfileCheck");
    }
}
