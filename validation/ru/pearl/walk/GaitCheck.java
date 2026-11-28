package ru.pearl.walk;

import java.io.FileInputStream;

/** Checks the exported production pose, including the world-space contact lock. */
public final class GaitCheck {
    static final float DT=1f/120;
    static GaitPose pose()throws Exception{
        return new GaitPose(new FileInputStream("app/src/main/assets/gait.bin"));
    }
    public static void main(String[] args)throws Exception{
        World world=new World(new android.content.Context());
        float worstSlide=0,worstJump=0,maxRecovery=0,maxArm=0;
        int lockFrames=0;
        for(int mode=0;mode<3;mode++){
            Runner r=new Runner(world);r.heading=0;
            GaitPose pose=pose(),replay=pose();
            float[][] previous=new float[2][3];
            boolean[] held={false,false};
            float previousHip=0;
            for(int frame=0;frame<120*8;frame++){
                float input=frame<120*5?(mode==1?1:.68f):0;
                float angle=mode==2?Math.max(0,frame*DT-1)*1.25f:0;
                r.step(input*(float)Math.sin(angle),-input*(float)Math.cos(angle),DT);
                pose.update(world,r,DT);replay.update(world,r,DT);
                for(int i=0;i<32;i++){
                    if(!Float.isFinite(pose.uniforms[i]))throw new AssertionError("Non-finite pose");
                    if(Float.floatToIntBits(pose.uniforms[i])!=Float.floatToIntBits(replay.uniforms[i]))
                        throw new AssertionError("Replay diverged at "+frame+"/"+i);
                }
                float cs=(float)Math.cos(r.heading),sn=(float)Math.sin(r.heading);
                for(int foot=0;foot<2;foot++){
                    int at=foot*4;
                    float x=r.x+cs*pose.uniforms[at]-sn*pose.uniforms[at+2];
                    float z=r.z+sn*pose.uniforms[at]+cs*pose.uniforms[at+2];
                    float yaw=r.heading+pose.uniforms[24+foot];
                    float roll=FootPlacement.roll(pose.uniforms[at+3]);
                    x+=(float)Math.sin(yaw)*roll;
                    z-=(float)Math.cos(yaw)*roll;
                    boolean contact=pose.uniforms[26+foot]>.98f&&!r.strideAir;
                    if(contact&&held[foot]){
                        float delta=(float)Math.hypot(x-previous[foot][0],z-previous[foot][1]);
                        worstSlide=Math.max(worstSlide,delta);lockFrames++;
                        if(delta>.009f)throw new AssertionError("Planted foot slides "+delta+" mode"+mode+" frame"+frame);
                        if(Math.abs(wrap(yaw-previous[foot][2]))>.025f)throw new AssertionError("Planted shoe twists");
                    }
                    previous[foot][0]=x;previous[foot][1]=z;previous[foot][2]=yaw;held[foot]=contact;
                    maxRecovery=Math.max(maxRecovery,pose.uniforms[at+1]);
                }
                if(frame>1){
                    float change=Math.abs(pose.uniforms[9]-previousHip);
                    if(change>.045f)System.out.printf("hip jump mode%d frame%d %.3f -> %.3f phase%.3f speed%.3f com%.3f feet z%.3f/%.3f y%.3f/%.3f support %s/%s%n",mode,frame,previousHip,pose.uniforms[9],r.phase,r.speed,r.comOffset,pose.uniforms[2],pose.uniforms[6],pose.uniforms[1],pose.uniforms[5],r.leftSupport,r.rightSupport);
                    worstJump=Math.max(worstJump,change);
                }
                previousHip=pose.uniforms[9];
                maxArm=Math.max(maxArm,Math.max(Math.abs(pose.uniforms[16]),Math.abs(pose.uniforms[20])));
            }
            // Idle settles to its stance after a real stop.
            if(Math.abs(pose.uniforms[2]-.005f)>.11f||Math.abs(pose.uniforms[6]-.005f)>.11f)
                throw new AssertionError("Trailing foot did not settle after stop");
        }
        if(lockFrames<300)throw new AssertionError("No sustained world contacts");
        if(maxRecovery<.30f)throw new AssertionError("Missing measured running heel recovery");
        if(maxArm<.16f)throw new AssertionError("Missing measured arm swing");
        if(worstJump>.045f)throw new AssertionError("Pelvis discontinuity "+worstJump);
        jumpAndStairs(world);
        headMotion(world);
        System.out.printf("Pose: deterministic replay, %d planted frames; max contact slide %.6fm; max hip frame delta %.4fm; ankle recovery %.3fm; arm swing %.3frad.%n",lockFrames,worstSlide,worstJump,maxRecovery,maxArm);
    }
    static void jumpAndStairs(World world)throws Exception{
        Runner jump=new Runner(world);GaitPose airborne=pose();
        for(int i=0;i<120;i++){jump.step(0,-.68f,DT);airborne.update(world,jump,DT);}
        float phase=jump.phase,initial=headHeight(jump,airborne),highest=initial;jump.jump();
        for(int i=0;i<60;i++){
            jump.step(0,-.68f,DT);airborne.update(world,jump,DT);
            highest=Math.max(highest,headHeight(jump,airborne));
            if(i==30&&Math.abs(jump.phase-phase)>.001f)throw new AssertionError("Jump reset locomotion phase");
            for(float x:airborne.uniforms)if(!Float.isFinite(x))throw new AssertionError("Jump produced non-finite skeleton");
        }
        if(highest-initial<.75f)throw new AssertionError("Jump lost its vertical excursion");
        // Existing canal stair geometry: the feet must use separate receivers.
        Runner stair=new Runner(world);stair.x=-49;stair.z=357.83f;stair.y=world.floor(stair.x,stair.z);
        stair.heading=0;stair.stride=1;stair.speed=1.3f;stair.phase=0;
        stair.leftSupport=stair.rightSupport=true;
        GaitPose steps=pose();steps.update(world,stair,DT);
        float separation=Math.abs(steps.uniforms[1]-FootPlacement.sole(steps.uniforms[3])-
            steps.uniforms[5]+FootPlacement.sole(steps.uniforms[7]));
        if(separation<.08f)throw new AssertionError("Stair feet use one shared height "+separation);
        float firstHeight=headHeight(stair,steps),minimumHeight=firstHeight;
        for(int i=0;i<450;i++){
            stair.step(0,-.60f,DT);steps.update(world,stair,DT);
            minimumHeight=Math.min(minimumHeight,headHeight(stair,steps));
        }
        if(firstHeight-minimumHeight<.70f)throw new AssertionError("Head did not follow the stair descent");
        // Use a post still present at the parking island after opening the forecourt crossings.
        Runner fall=new Runner(world);fall.x=-64;fall.z=517;fall.heading=0;fall.y=world.floor(fall.x,fall.z);
        GaitPose falling=pose();float low=2;
        for(int i=0;i<120*7;i++){
            fall.step(0,fall.impacts==0?-1:0,DT);falling.update(world,fall,DT);
            low=Math.min(low,headHeight(fall,falling)-fall.y);
        }
        if(fall.impacts!=1||fall.fallen||low>.9f||headHeight(fall,falling)-fall.y<1.50f)
            throw new AssertionError("Head did not follow the fall and recovery");
    }

    // Same rigid neck/chest transforms as world.vert for the photo mesh head centre.
    static float headHeight(Runner r,GaitPose p){
        float[] g=p.uniforms;
        float[] point={0,.10f,.003f};
        rotate(point,1,2,g[29]);rotate(point,0,2,g[19]);rotate(point,0,1,g[23]);
        point[1]+=.69f;
        rotate(point,1,2,g[12]);rotate(point,0,2,g[13]);rotate(point,0,1,g[14]);
        point[1]+=.90f+g[9]+g[30];point[2]+=g[10];
        rotate(point,1,2,r.tip);
        float sine=(float)Math.sin(r.tip);
        return point[1]+r.y+Math.max(0,.13f*sine-.1f)+.065f*sine*(1-g[31]);
    }
    static void rotate(float[] p,int a,int b,float angle){
        float c=(float)Math.cos(angle),s=(float)Math.sin(angle),x=p[a],y=p[b];
        p[a]=c*x-s*y;p[b]=s*x+c*y;
    }
    static void headMotion(World world)throws Exception{
        for(int fps:new int[]{30,60,120})for(float input:new float[]{.54f,.87f,1f}){
            Runner r=new Runner(world);r.x=-49;r.z=518;r.y=world.floor(r.x,r.z);r.heading=0;
            GaitPose p=pose();p.update(world,r,0);
            float last=0,lastVelocity=0,low=3,high=0,peakAcceleration=0;
            for(int frame=0;frame<fps*6;frame++){
                for(int step=0;step<120/fps;step++){r.step(0,-input,DT);p.update(world,r,DT);}
                float y=headHeight(r,p),velocity=(y-last)*fps;
                if(frame>=2*fps){
                    low=Math.min(y,low);high=Math.max(y,high);
                    peakAcceleration=Math.max(peakAcceleration,Math.abs(velocity-lastVelocity)*fps);
                }
                if(Math.abs(p.uniforms[30])>.05501)throw new AssertionError("Spinal displacement exceeded bound");
                last=y;lastVelocity=velocity;
            }
            float excursion=high-low;
            boolean walk=input<.6f;
            if(excursion<(walk?.022f:.055f)||excursion>(walk?.045f:.103f)||peakAcceleration>(walk?7:22))
                throw new AssertionError("Head trajectory outside measured envelope: "+fps+" Hz, input "+input+" excursion "+excursion+" peak acceleration "+peakAcceleration);
            System.out.printf("%d Hz %.2f m/s: head excursion %.4f m, peak vertical acceleration %.2f m/s2%n",fps,r.speed,excursion,peakAcceleration);
        }
    }
    static float wrap(float a){return (float)Math.atan2(Math.sin(a),Math.cos(a));}
}
