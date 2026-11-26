package ru.pearl.walk;

import org.json.JSONArray;

/** Deterministic behavioral checks against the Android simulation classes. */
public final class MotionCheck {
    private static int assertions;
    private static void check(boolean value,String message){
        assertions++;
        if(!value)throw new AssertionError(message);
    }
    private static World empty()throws Exception{
        World w=new World(new android.content.Context());
        for(java.util.ArrayList<World.Solid> cell:w.cells)cell.clear();
        for(float[] b:w.supports){b[0]=b[2]=10000;b[1]=b[3]=10000;b[4]=0;}
        return w;
    }
    private static Runner at(World w,float x,float z){
        Runner r=new Runner(w);r.x=x;r.z=z;r.y=w.floor(x,z);return r;
    }
    private static void solid(World w,String ring)throws Exception{
        World.Solid s=new World.Solid(new JSONArray("["+ring+"]"));
        for(java.util.ArrayList<World.Solid> cell:w.cells)cell.add(s);
    }
    private static void advance(Runner r,float dx,float dz,int hz,float seconds){
        for(int i=0;i<Math.round(seconds*hz);i++)r.step(dx,dz,1f/hz);
    }
    private static void contactLimitedDrive()throws Exception{
        Runner r=at(empty(),-50,510);
        r.step(0,-1,1f/120);
        check(r.speed*120<13.8f,"standing acceleration must fit available shoe traction, rather than an arbitrary velocity ease");
        r.jump();float vx=r.vx,vz=r.vz;
        advance(r,1,0,120,.12f);
        check(Math.hypot(r.vx-vx,r.vz-vz)<.0001f,"airborne input must not propel a body without ground contact");
    }
    private static void analogWalkAndRun(int hz)throws Exception{
        Runner walk=at(empty(),-50,510),run=at(empty(),-50,510);
        advance(walk,0,-.58f,hz,2);advance(run,0,-1,hz,2);
        float walkSpeed=(float)Math.hypot(walk.vx,walk.vz);
        check(walkSpeed>1.2f&&walkSpeed<1.9f,"partial stick must be walking pace at "+hz+" Hz: "+walkSpeed);
        check(Math.hypot(run.vx,run.vz)>5.0,"full stick must reach the calibrated running pace");
        float release=run.z;advance(run,0,0,hz,1);
        // Contact-only stopping depends on the release phase. The reference
        // release is about .70 m; a release after toeoff can travel about 1.4 m.
        check(Math.hypot(run.vx,run.vz)<.002&&release-run.z<1.8f,"ground friction must settle within a finite stopping distance");
        Runner diagonal=at(empty(),-50,510);
        advance(diagonal,1,-1,hz,1);
        check(Math.hypot(diagonal.vx,diagonal.vz)<5.11,"diagonal input must not exceed run speed");
    }
    private static void obliqueWallSlide(int hz)throws Exception{
        World w=empty();
        solid(w,"[[-20,480],[20,520],[30,510],[-10,470],[-20,480]]");
        Runner r=at(w,-4,500);
        advance(r,1,0,hz,2);
        check(r.x>1&&r.z>502,"oblique wall must preserve tangential travel at "+hz+" Hz: "+r.x+", "+r.z);
        check(r.vx>1&&r.vz>1&&!r.fallen,"glancing contact must slide without a head-on fall");
        check(w.walkable(r.x,r.z),"oblique slide must finish outside the collider");
    }
    private static void cornerDoesNotPenetrate(int hz)throws Exception{
        World w=empty();
        solid(w,"[[0,480],[20,480],[20,525],[0,525],[0,480]]");
        solid(w,"[[-20,480],[20,480],[20,500],[-20,500],[-20,480]]");
        Runner r=at(w,-2,502);
        for(int i=0;i<3*hz;i++){
            r.step(1,-1,1f/hz);
            check(w.walkable(r.x,r.z),"circle must remain outside both corner walls");
        }
        check(r.x<=-.279f&&r.z>=500.279f,"inside corner must retain body clearance");
        float phase=r.phase;advance(r,1,-1,hz,.5f);
        check(Math.abs(r.phase-phase)<.01f,"blocked body must not continue its walking cycle");
    }
    private static void stairsStayGrounded(int hz)throws Exception{
        World w=empty();
        w.supports[0]=new float[]{-5,500,5,504,.12f};
        w.supports[1]=new float[]{-5,501,5,504,.24f};
        w.supports[2]=new float[]{-5,502,5,504,.36f};
        Runner r=at(w,0,498.5f);
        for(int i=0;i<4*hz&&r.z<502.6f;i++){
            r.step(0,.65f,1f/hz);
            check(r.grounded,"ordinary stair risers must not cause airborne oscillation");
        }
        check(r.z>502.4f&&Math.abs(r.y-.36f)<.001,"walk must climb three risers");
        advance(r,0,-.65f,hz,2.5f);
        check(r.grounded&&r.y<.241f,"small descending stairs must retain ground contact");
    }
    private static void bufferedJumpAndDebounce(int hz)throws Exception{
        Runner r=at(empty(),-50,510);r.jump();
        check(!r.grounded&&r.jumps==1,"jump press must launch immediately");
        advance(r,0,0,hz,.05f);r.jump();
        boolean queued=false;
        for(int i=0;i<2*hz;i++){
            if(!queued&&!r.grounded&&r.vy<0&&r.y<.18f){r.jump();queued=true;}
            r.step(0,0,1f/hz);
        }
        check(queued&&r.jumps==2,"a fresh press just before landing must be buffered at "+hz+" Hz");
        check(r.grounded,"buffered jump must eventually land and must not auto-repeat");
    }
    private static void coyoteJump(int hz)throws Exception{
        World w=empty();w.supports[0]=new float[]{-5,500,0,520,.53f};
        Runner r=at(w,-.5f,510);
        for(int i=0;i<hz&&!(!r.grounded);i++)r.step(.65f,0,1f/hz);
        check(!r.grounded,"walking off a high ledge must become airborne");
        r.step(.65f,0,1f/hz);r.jump();
        check(r.jumps==1&&r.vy>4,"a jump just after leaving an edge must still launch");
    }
    private static void frameRateAgreement()throws Exception{
        Runner a=at(empty(),-50,510),b=at(empty(),-50,510);
        advance(a,0,-.58f,60,2);advance(b,0,-.58f,120,2);
        check(Math.abs(a.z-b.z)<.002&&Math.abs(a.vz-b.vz)<.002,"walk must agree at 60/120 Hz");
        advance(a,1,0,60,.5f);advance(b,1,0,120,.5f);
        check(Math.hypot(a.x-b.x,a.z-b.z)<.003,"turning integration must agree at 60/120 Hz");
    }
    private static void embankmentTreads(int hz)throws Exception{
        Runner side=at(empty(),-83,361.5f);
        for(int i=0;i<8*hz;i++){
            side.step(.65f,0,1f/hz);
            check(side.grounded,"side embankment treads must keep contact at "+hz+" Hz");
        }
        check(side.y< -1.69f&&side.x> -72.418f,"side stairs must descend to the -1.7 m platform");
        Runner lower=at(empty(),-49,361.1f);
        for(int i=0;i<8*hz;i++){
            lower.step(0,-.65f,1f/hz);
            check(lower.grounded,"lower embankment treads must keep contact at "+hz+" Hz");
        }
        check(lower.y< -3.6f,"lower stairs must reach the water platform");
    }
    private static void mappedCollisionRoam()throws Exception{
        World w=new World(new android.content.Context());
        java.util.Random random=new java.util.Random(0x51deL);
        for(int route=0;route<30;route++){
            float x,z;
            do{x=-180+random.nextFloat()*250;z=345+random.nextFloat()*175;}while(!w.walkable(x,z));
            Runner r=at(w,x,z);float dx=0,dz=0;
            for(int i=0;i<720;i++){
                if(i%120==0){double angle=random.nextDouble()*Math.PI*2;dx=(float)Math.cos(angle);dz=(float)Math.sin(angle);}
                if(i==240)r.jump();
                r.step(dx,dz,1f/120);
                check(w.walkable(r.x,r.z),"mapped obstacle penetration on route "+route+" tick "+i+" at "+r.x+", "+r.z);
            }
        }
    }
    private static Runner impactRunner(float normalSpeed,float tangentSpeed,int rear)throws Exception{
        World w=empty();
        solid(w,"[[0,480],[20,480],[20,525],[0,525],[0,480]]");
        if(rear==1)solid(w,"[[-3,480],[-1.05,480],[-1.05,525],[-3,525],[-3,480]]");
        if(rear==2)w.supports[0]=new float[]{-3,500,-.85f,520,.65f};
        Runner r=at(w,-.29f,510);r.vx=normalSpeed;r.vz=tangentSpeed;
        r.heading=(float)Math.atan2(normalSpeed,-tangentSpeed);return r;
    }
    private static void impactImpulseScales(int hz)throws Exception{
        Runner soft=impactRunner(5,0,0),hard=impactRunner(8,0,0);
        soft.step(1,0,1f/hz);hard.step(1,0,1f/hz);
        check(soft.fallen&&hard.fallen,"both frontal impacts must enter a stumble");
        check(hard.tipSpeed>soft.tipSpeed*1.20f,"angular impulse must increase with lost normal velocity");
        check(hard.vx<0&&soft.vx<0,"normal restitution must separate the body from the wall");
    }
    private static void impactDirectionFollowsNormal(int hz)throws Exception{
        Runner r=impactRunner(5.4f,2.1f,0);r.step(1,0,1f/hz);
        check(r.fallen&&r.vz>1.5f,"a steep oblique impact must retain its tangent initially");
        advance(r,0,0,hz,.30f);
        float backX=-(float)Math.sin(r.heading),backZ=(float)Math.cos(r.heading);
        check(backX<-.90f&&backZ>.015f,"fall direction must follow the separating normal and retained tangent");
    }
    private static float fallPeak(Runner r,int hz)throws Exception{
        r.step(1,0,1f/hz);check(r.fallen,"test setup must produce a frontal stumble");
        float peak=r.tip,last=r.tip,lastCrouch=r.compression;
        for(int i=0;i<4*hz&&r.fallen;i++){
            r.step(0,0,1f/hz);peak=Math.max(peak,r.tip);
            check(Math.abs(r.tip-last)<.12f,"contact-limited fall angle must change continuously");
            check(Math.abs(r.compression-lastCrouch)<.20f,"shortened fall pose must blend continuously");
            check(r.world.walkable(r.x,r.z),"fall root must retain wall clearance");
            last=r.tip;lastCrouch=r.compression;
        }
        check(!r.fallen&&r.tip==0,"a settled stumble must eventually recover");return peak;
    }
    private static void rearClearanceLimitsFall(int hz)throws Exception{
        Runner open=impactRunner(5.8f,0,0),tight=impactRunner(5.8f,0,1);
        float full=fallPeak(open,hz),shortened=fallPeak(tight,hz);
        check(full>1.0f,"an unobstructed impact must retain a full visible fall");
        check(shortened<.55f&&shortened<full*.55f,"a rear wall must prevent the body swinging through it");
    }
    private static void raisedSupportLimitsFall(int hz)throws Exception{
        float peak=fallPeak(impactRunner(5.8f,0,2),hz);
        float wall=fallPeak(impactRunner(5.8f,0,1),hz);
        // The .65 m platform is closer than the rear wall, but the upper body
        // can lean above it. The bounce of the root also consumes free space.
        check(peak>wall+.03f&&peak<1.05f,"raised support must constrain the lower body while leaving more room than a tall wall: "+peak+" versus "+wall);
    }
    private static void recoveryWaitsForRest(int hz)throws Exception{
        Runner r=impactRunner(5.8f,0,0);r.step(1,0,1f/hz);
        for(int i=0;i<Math.round(1.6f*hz);i++){r.vz=2;r.step(0,0,1f/hz);}
        check(r.fallen&&r.tip>.9f,"a still-moving body must not stand up on a fixed timer");
        advance(r,0,0,hz,3);
        check(!r.fallen&&r.tip==0&&r.grounded,"body must recover once its motion has settled");
    }
    private static void deterministicStumble()throws Exception{
        Runner a=impactRunner(5.8f,1.4f,1),b=impactRunner(5.8f,1.4f,1);
        for(int i=0;i<720;i++){
            float dx=i==0?1:0;
            a.step(dx,0,1f/120);b.step(dx,0,1f/120);
            float[] av={a.x,a.z,a.y,a.vx,a.vz,a.vy,a.heading,a.phase,a.stride,a.compression,a.tip,a.tipSpeed,a.downTime,a.guard,a.speed,a.runBlend,a.turnRate,a.stepOffset,a.travel,a.landingImpact,a.comOffset,a.comVelocity,a.supportForce,a.leftLoad,a.rightLoad,a.gaitDuty,a.gaitDutyLeft,a.gaitDutyRight,a.strideLength,a.cadence,a.gaitReach};
            float[] bv={b.x,b.z,b.y,b.vx,b.vz,b.vy,b.heading,b.phase,b.stride,b.compression,b.tip,b.tipSpeed,b.downTime,b.guard,b.speed,b.runBlend,b.turnRate,b.stepOffset,b.travel,b.landingImpact,b.comOffset,b.comVelocity,b.supportForce,b.leftLoad,b.rightLoad,b.gaitDuty,b.gaitDutyLeft,b.gaitDutyRight,b.strideLength,b.cadence,b.gaitReach};
            for(int j=0;j<av.length;j++)check(Float.floatToIntBits(av[j])==Float.floatToIntBits(bv[j]),"repeated stumble must be bit-identical at tick "+i+" field "+j);
            check(a.grounded==b.grounded&&a.fallen==b.fallen&&a.jumps==b.jumps&&a.impacts==b.impacts,"stumble event counters must be deterministic");
            check(a.strideAir==b.strideAir&&a.leftSupport==b.leftSupport&&a.rightSupport==b.rightSupport,"gait contacts must be deterministic");
        }
    }
    private static void mappedCurb(int hz)throws Exception{
        World w=new World(new android.content.Context());
        // Real west edge of the right-hand grass island at the south forecourt.
        final float edge=-40.26787f,z=500;
        check(w.floor(edge-.32f,z)<.025f&&w.floor(edge+.32f,z)>.10f,"mapped lawn has a raised edge");
        Runner walker=at(w,edge-.7f,z);
        boolean stepped=false;
        for(int i=0;i<hz;i++){walker.step(.55f,0,1f/hz);stepped|=walker.grounded&&walker.y>.10f;}
        check(stepped&&!walker.fallen,"a walking foot must step onto the curb");
        for(float approach:new float[]{0,.55f,1f}){
            Runner r=at(w,edge-(approach==1?3.3f:approach==0?.38f:1.4f),z);
            if(approach>0){
                int limit=hz*3;
                while(r.x<edge-(approach==1?1.05f:.46f)&&limit-->0)r.step(approach,0,1f/hz);
            }
            float startX=r.x;r.jump(1,0);
            float highest=0;boolean clear=false,land=false;
            for(int i=0;i<hz*2;i++){
                r.step(0,0,1f/hz);highest=Math.max(highest,r.y);
                if(r.x>edge&&r.y>w.floor(r.x,z)+.04f)clear=true;
                if(r.jumps>0&&r.grounded){land=true;break;}
            }
            check(clear&&land&&r.x>edge+.1f&&highest>.6f&&!r.fallen,"jump must cross mapped curb, approach="+approach);
            if(hz==120)System.out.printf("Mapped 11 cm curb, approach %.2f, horizontal %.2f m, peak %.2f m, landed %.3f m%n",approach,r.x-startX,highest,r.y);
        }
    }
    public static void main(String[] args)throws Exception{
        int failures=0;
        try{contactLimitedDrive();}catch(AssertionError failure){failures++;System.err.println("FAIL: "+failure.getMessage());}
        for(int hz:new int[]{60,120}){
            mappedCurb(hz);
            for(int test=0;test<12;test++)try{
                switch(test){
                    case 0:analogWalkAndRun(hz);break;
                    case 1:obliqueWallSlide(hz);break;
                    case 2:cornerDoesNotPenetrate(hz);break;
                    case 3:stairsStayGrounded(hz);break;
                    case 4:bufferedJumpAndDebounce(hz);break;
                    case 5:coyoteJump(hz);break;
                    case 6:embankmentTreads(hz);break;
                    case 7:impactImpulseScales(hz);break;
                    case 8:impactDirectionFollowsNormal(hz);break;
                    case 9:rearClearanceLimitsFall(hz);break;
                    case 10:raisedSupportLimitsFall(hz);break;
                    case 11:recoveryWaitsForRest(hz);break;
                }
            }catch(AssertionError failure){failures++;System.err.println("FAIL "+hz+" Hz: "+failure.getMessage());}
        }
        try{frameRateAgreement();}catch(AssertionError failure){failures++;System.err.println("FAIL: "+failure.getMessage());}
        try{mappedCollisionRoam();}catch(AssertionError failure){failures++;System.err.println("FAIL: "+failure.getMessage());}
        try{deterministicStumble();}catch(AssertionError failure){failures++;System.err.println("FAIL: "+failure.getMessage());}
        if(failures>0)throw new AssertionError(failures+" motion cases failed");
        System.out.println("Motion checks passed: "+assertions+" assertions (60 and 120 Hz). ");
    }
}
