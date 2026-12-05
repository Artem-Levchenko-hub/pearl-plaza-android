package ru.pearl.walk;

import java.util.Locale;

/** Physical gait checks against the production controller and reaction forces. */
public final class StrideCheck {
    private static int assertions;
    private static void check(boolean value,String message){assertions++;if(!value)throw new AssertionError(message);}
    private static Runner open()throws Exception{
        World w=new World(new android.content.Context());
        for(java.util.ArrayList<World.Solid> cell:w.cells)cell.clear();
        for(float[] b:w.supports){b[0]=b[2]=10000;b[1]=b[3]=10000;b[4]=0;}
        return onLane(w);
    }
    private static Runner onLane(World world){
        Runner r=new Runner(world);r.x=-50;r.z=510;r.y=world.floor(r.x,r.z);r.heading=0;return r;
    }
    private static void advance(Runner r,float dx,float dz,int hz,float seconds){
        for(int i=0;i<Math.round(seconds*hz);i++)r.step(dx,dz,1f/hz);
    }
    private static float[] gait(int hz,float input)throws Exception{
        Runner r=open();advance(r,0,-input,hz,3);
        check(input<1?r.speed>1.3f&&r.speed<1.6f:r.speed>5.0f&&r.speed<5.11f,"calibrated steady speed at "+hz+" Hz: "+r.speed);
        check(input<1?r.strideLength>1.28f&&r.strideLength<1.34f:r.strideLength>2.93f&&r.strideLength<2.96f,
            "motion reach must retain the measured cycle distance at "+hz+" Hz: "+r.strideLength);
        int flight=0,doubleSupport=0,left=0,right=0;
        float low=1,high=-1,force=0,peakForce=0,start=r.z,startPhase=r.phase,startLength=r.strideLength;
        float startVX=r.vx,startVZ=r.vz;
        for(int i=0;i<6*hz;i++){
            boolean wasAir=r.strideAir;float previousV=r.comVelocity,previousX=r.vx,previousZ=r.vz;
            float previousY=r.comOffset;
            r.step(0,-input,1f/hz);
            check(r.grounded,"gait flight must retain the terrain/jump contract");
            if(r.strideAir)flight++;
            if(r.leftSupport&&r.rightSupport)doubleSupport++;
            if(r.leftSupport)left++;if(r.rightSupport)right++;
            check(r.strideAir==(!r.leftSupport&&!r.rightSupport),"flight must mean no supporting shoe");
            check(r.supportForce>=0&&r.supportForce<=4.001f,"normal reaction must be finite and unilateral");
            if(r.strideAir)check(r.supportForce==0,"flight must have no ground reaction");
            if(hz==120){
                float acceleration=(r.comVelocity-previousV)*hz;
                check(Math.abs(acceleration-(r.supportForce-1)*9.81f)<.003f,"COM velocity must integrate the reported ground force and gravity");
                if(wasAir&&r.strideAir){
                    check(Math.abs(acceleration+9.81f)<.003f,"run flight must be ballistic");
                    check(Math.hypot(r.vx-previousX,r.vz-previousZ)<.00001f,"aerial gait must preserve horizontal momentum");
                }
            }
            check(Math.abs(r.comOffset-previousY)<.04f,"COM must move continuously through contact changes");
            low=Math.min(low,r.comOffset);high=Math.max(high,r.comOffset);
            force+=r.supportForce;peakForce=Math.max(peakForce,r.supportForce);
        }
        float count=6f*hz,air=flight/count,two=doubleSupport/count,meanForce=force/count;
        if(input<1){
            check(flight==0,"walking must retain at least one supporting shoe");
            check(two>.20f&&two<.33f,"walking must include double support: "+two);
            check(high-low>.003f&&high-low<.065f,"walking COM excursion must remain restrained: "+(high-low));
        }else{
            check(air>.35f&&air<.48f,"running must contain two flight intervals each cycle: "+air);
            check(doubleSupport==0,"running must not retain walking double support");
            check(left/count>.26f&&left/count<.32f&&right/count>.26f&&right/count<.32f,"each running shoe must have a finite stance");
            check(high-low>.012f&&high-low<.09f,"running COM excursion must remain restrained: "+(high-low));
            check(peakForce>1.5f,"running support must supply an actual landing/takeoff reaction");
            check(r.cadence*120>195&&r.cadence*120<220,"sprint cadence must fit the calibrated reach: "+r.cadence*120);
        }
        check(Math.abs(meanForce-1)<.06f,"cycle-mean normal reaction must balance body weight: "+meanForce);
        float expectedTravel=(r.phase-startPhase)/(float)(2*Math.PI)*startLength;
        check(Math.abs((start-r.z)-expectedTravel)<.004f,"phase distance must match calibrated full-cycle length");
        check(Math.abs(r.vx-startVX)<.001f&&Math.abs(r.vz-startVZ)<.001f,"steady contact impulses must not pump horizontal speed");
        System.out.printf(Locale.ROOT,"%3d Hz | %-4s | %.3f m/s | %.1f footfalls/min | flight %.3f | double %.3f | COM %.3f m | normal mean %.3f peak %.3f BW%n",
            hz,input<1?"walk":"run",r.speed,r.cadence*120,air,two,high-low,meanForce,peakForce);
        return new float[]{r.x,r.z,r.comOffset,r.comVelocity,r.phase,r.speed,air,two,meanForce};
    }
    private static void releaseAndBufferedRunJump(int hz)throws Exception{
        Runner r=open();advance(r,0,-1,hz,3);
        for(int i=0;i<hz&&!r.strideAir;i++)r.step(0,-1,1f/hz);
        check(r.strideAir,"jump test must start during a running flight");
        float bodyY=r.y+r.comOffset;r.jump();
        check(r.jumps==0,"an aerial run jump must wait for the next supporting shoe");
        for(int i=0;i<Math.ceil(.18f*hz)&&r.jumps==0;i++)r.step(0,-1,1f/hz);
        check(r.jumps==1&&!r.grounded,"buffered running jump must launch on the next contact");
        check(r.y+r.comOffset>bodyY-.1f,"buffered jump must preserve COM continuity");
        advance(r,0,0,hz,3);
        check(r.grounded&&!r.strideAir&&r.leftSupport&&r.rightSupport,"release must settle into two-foot support");
        check(r.speed==0&&Math.abs(r.comOffset)<.003f&&Math.abs(r.comVelocity)<.015f,"released body must settle without horizontal or vertical drift");
        float x=r.x,z=r.z,phase=r.phase;advance(r,0,0,hz,1);
        check(r.x==x&&r.z==z&&r.phase==phase,"an idle body must not creep or cycle");
    }
    private static void rateAgreement(float[][] values){
        for(int row=1;row<values.length;row++)for(int field=0;field<6;field++)
            check(Math.abs(values[row][field]-values[0][field])<.004f,"30/60/120 Hz displacement, velocity and COM must agree, field "+field);
        for(int row=1;row<values.length;row++)for(int field=6;field<9;field++)
            check(Math.abs(values[row][field]-values[0][field])<.025f,"sampled duty and force must agree across display rates, field "+field);
    }
    private static void captureContactTopology(){
        StrideDynamics s=new StrideDynamics();float tau=(float)(2*Math.PI);
        // Hand-selected samples around the asymmetric walking toeoffs.
        s.prepare(.15f*tau,1.45f,1,0,true,false);
        check(s.left&&s.right,"right walking stance must persist through phase .15");
        s.prepare(.16f*tau,1.45f,1,0,true,false);
        check(s.left&&!s.right,"right walking stance must release before phase .16");
        s.prepare(.64f*tau,1.45f,1,0,true,false);
        check(s.left&&s.right,"left walking stance must persist through phase .64");
        s.prepare(.65f*tau,1.45f,1,0,true,false);
        check(!s.left&&s.right,"left walking stance must release before phase .65");
        boolean previous=false;int flights=0;
        for(int sample=0;sample<360;sample++){
            s.prepare(sample*tau/360,5.1f,1,1,true,false);
            check(!(s.left&&s.right),"recorded running cycle must not contain double support");
            if(s.air&&!previous)flights++;previous=s.air;
        }
        check(flights==2,"left-to-left running cycle must contain exactly two flight intervals");
    }
    private static float stop(Runner r)throws Exception{
        float start=r.z;
        for(int i=0;i<240&&r.speed>.001f;i++){
            boolean air=r.strideAir;float vx=r.vx,vz=r.vz;
            r.step(0,0,1f/120);
            if(air&&r.strideAir)check(Math.hypot(r.vx-vx,r.vz-vz)<.00001f,"release must not brake the body in flight");
        }
        check(r.speed<.002f,"release must finish braking");
        return Math.abs(r.z-start);
    }
    private static void reachReleasePhase(Runner runner,float input,int phase){
        advance(runner,0,-input,120,3);
        float cycle=(float)(2*Math.PI);
        float target=((float)Math.floor(runner.phase/cycle)+1+phase/8f)*cycle;
        for(int tick=0;tick<180&&runner.phase<target-.0001f;tick++){
            float dt=Math.min(1f/120,(target-runner.phase)/(runner.cadence*cycle));
            runner.step(0,-input,dt);
        }
    }

    private static float forwardRunout(Runner runner,float dx,float dz){
        float start=runner.z,flightChange=0;
        for(int tick=0;tick<240&&runner.vz<-.02f;tick++){
            float vx=runner.vx,vz=runner.vz;
            boolean air=runner.strideAir;
            runner.step(dx,dz,1f/120);
            if(air&&runner.strideAir)
                flightChange=Math.max(flightChange,(float)Math.hypot(runner.vx-vx,runner.vz-vz));
        }
        check(runner.vz>=-.02f,"Nearly released stick must arrest the old sprint");
        check(flightChange<.00001f,"Nearly released stick must retain ballistic momentum in flight");
        return start-runner.z;
    }

    private static void deadZoneBraking()throws Exception{
        World world=open().world;
        float worst=0;
        // A stick at .046 has crossed the .045 dead zone by just one thousandth.
        for(int phase=0;phase<8;phase++){
            Runner released=onLane(world),opposed=onLane(world),lateral=onLane(world);
            reachReleasePhase(released,1,phase);
            reachReleasePhase(opposed,1,phase);
            reachReleasePhase(lateral,1,phase);
            float reference=forwardRunout(released,0,0);
            float opposite=forwardRunout(opposed,0,.046f);
            float side=forwardRunout(lateral,.046f,0);
            float difference=Math.max(Math.abs(opposite-reference),Math.abs(side-reference));
            check(difference<.025f,"Small input crossed the braking envelope at phase "+phase
                    +": release "+reference+" m, opposite "+opposite+" m, lateral "+side+" m");
            worst=Math.max(worst,difference);
        }
        System.out.printf(Locale.ROOT,"Near-dead-zone sprint braking across 8 phases: max runout difference %.1f mm%n",
            worst*1000);
    }

    private static void releasePhases(float input)throws Exception{
        float minimum=10,maximum=0,sum=0;
        StringBuilder distances=new StringBuilder();
        for(int release=0;release<8;release++){
            Runner r=open();
            reachReleasePhase(r,input,release);
            float distance=stop(r);
            minimum=Math.min(minimum,distance);maximum=Math.max(maximum,distance);sum+=distance;
            distances.append(String.format(Locale.ROOT,"%s%.3f",release==0?"":", ",distance));
        }
        Runner reference=open();advance(reference,0,-input,120,2);float standard=stop(reference);
        if(input<1)check(standard>.11f&&standard<.18f,"reference walk release should stay near .14 m: "+standard);
        else{
            check(standard>.55f&&standard<.85f,"reference run release should approach .71 m: "+standard);
            check(maximum-minimum>.1f,"running release must retain the measured phase dependence of flight");
            check(maximum<1.6f,"even the least favourable release phase must stop in a bounded distance");
        }
        Runner reverse=open();advance(reverse,0,-input,120,2);float time=0;
        while(reverse.vz<0&&time<2){reverse.step(0,input,1f/120);time+=1f/120;}
        if(input==1)check(time>.55f&&time<.90f,"run reversal should retain roughly .7 s of weight transfer: "+time);
        System.out.printf(Locale.ROOT,"%-4s release reference %.3f m | 8 phases [%s] | range %.3f..%.3f, mean %.3f m | reverse %.3f s%n",
            input<1?"walk":"run",standard,distances,minimum,maximum,sum/8,time);
    }
    public static void main(String[] args)throws Exception{
        captureContactTopology();
        releasePhases(.58f);releasePhases(1);
        deadZoneBraking();
        float[][] walk=new float[3][],run=new float[3][];int index=0;
        for(int hz:new int[]{30,60,120}){walk[index]=gait(hz,.58f);run[index]=gait(hz,1);releaseAndBufferedRunJump(hz);index++;}
        rateAgreement(walk);rateAgreement(run);
        System.out.println("Stride checks passed: "+assertions+" assertions (30, 60 and 120 Hz).");
    }
}
