package ru.pearl.walk;

import java.io.IOException;
import java.io.InputStream;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;

/**
 * Retargets measured gait to the photo mesh. Ground contacts live in world space,
 * rather than being inferred again in the vertex shader. This class deliberately
 * has no Android or GL dependencies: the preview and the phone run the same pose.
 */
final class GaitPose {
    static final int SAMPLES=64,CHANNELS=18,VECTORS=8;
    private static final float PI=(float)Math.PI,TAU=2*PI;
    private static final float HIP=.90f,REACH=.7905f;
    /** 8 vec4s; see world.vert for the matching constant-index GLSL layout. */
    final float[] uniforms=new float[VECTORS*4];
    final float[] measured=new float[CHANNELS];
    private final float[] capture=new float[2*SAMPLES*CHANNELS];
    private final float[] meanHip=new float[2];
    private float neutralTorsoLean;
    private final Foot left=new Foot(1),right=new Foot(-1);
    private float jumpBlend,movingBlend,turn,drive,previousVX,previousVZ,stillTime,hipConstraint,hipVelocity;
    private float hipY,hipX,hipZ,lean,twist,roll,pelvisYaw,pelvisRoll;
    private final Damped chestConstraint=new Damped(),chestPitch=new Damped(),
        chestYaw=new Damped(),chestRoll=new Damped();
    private boolean initialized;

    GaitPose(InputStream stream)throws IOException {
        if(stream==null)throw new IOException("Missing gait capture");
        byte[] bytes=new byte[capture.length*4];
        int offset=0;
        try(InputStream in=stream){
            while(offset<bytes.length){int n=in.read(bytes,offset,bytes.length-offset);if(n<0)break;offset+=n;}
            if(offset!=bytes.length||in.read()!=-1)throw new IOException("gait.bin must be 2 x 64 x 18 float32 samples");
        }
        ByteBuffer buffer=ByteBuffer.wrap(bytes).order(ByteOrder.LITTLE_ENDIAN);
        for(int i=0;i<capture.length;i++){
            float value=buffer.getFloat();
            if(Float.isNaN(value)||Float.isInfinite(value))throw new IOException("Non-finite gait sample "+i);
            capture[i]=value;
        }
        for(int gait=0;gait<2;gait++)for(int frame=0;frame<SAMPLES;frame++)
            meanHip[gait]+=capture[(gait*SAMPLES+frame)*CHANNELS+10]/SAMPLES;
        // The capture's pelvis-to-thorax vector includes the performer's
        // anatomical rest offset. The photo mesh already contains that shape;
        // applying this offset a second time makes a normal walk lean backwards.
        for(int frame=0;frame<SAMPLES;frame++)neutralTorsoLean+=capture[frame*CHANNELS+12]/SAMPLES;
    }

    void update(World world,Runner runner,float dt){
        if(Float.isNaN(dt)||Float.isInfinite(dt)||dt<0)dt=0;
        dt=Math.min(dt,.1f);
        float run=clamp(runner.runBlend,0,1);
        sample(runner.phase,run);
        float movement=smooth(runner.speed/.65f)*clamp(runner.stride,0,1);
        float response=1-(float)Math.exp(-14*dt);
        float airTarget=runner.grounded?0:1;
        if(!initialized){
            movingBlend=movement;jumpBlend=airTarget;
            previousVX=runner.vx;previousVZ=runner.vz;
        }else{
            movingBlend+=(movement-movingBlend)*response;
            jumpBlend+=(airTarget-jumpBlend)*(1-(float)Math.exp(-(airTarget>jumpBlend?19:15)*dt));
        }
        float guard=smooth((runner.tip-.12f)/.98f);
        float cs=(float)Math.cos(runner.heading),sn=(float)Math.sin(runner.heading);
        float acceleration=dt>1e-5f?((runner.vx-previousVX)*sn-(runner.vz-previousVZ)*cs)/dt:0;
        previousVX=runner.vx;previousVZ=runner.vz;
        turn+=(clamp(runner.turnRate*runner.speed/18,-1,1)-turn)*(1-(float)Math.exp(-9*dt));
        drive+=(clamp(acceleration/8,-1,1)-drive)*(1-(float)Math.exp(-8*dt));
        stillTime=runner.speed<.10f&&runner.grounded&&!runner.fallen?stillTime+dt:0;

        float gaitWeight=movingBlend*(1-jumpBlend)*(1-guard);
        // Mean capture posture and the dynamic COM are separate quantities. The
        // small residual describes pelvic posture; COM bounce comes from force
        // integration in Runner, including true ballistic running flight.
        float mean=mix(meanHip[0],meanHip[1],run);
        hipY=(mean+.15f*(measured[10]-mean))*gaitWeight+runner.comOffset;
        // The terrain root snaps to a riser immediately. The pelvis transfers
        // weight onto the new tread over the existing step response.
        hipY+=runner.stepOffset;
        hipY+=.012f*(1-run)*gaitWeight;
        hipY-=.105f*runner.compression+.025f*jumpBlend+.05f*guard;
        hipX=measured[11]*gaitWeight-.024f*turn*(1-jumpBlend)*(1-guard);
        hipZ=-.018f*drive*(1-jumpBlend)*(1-guard);
        lean=clamp(measured[12]-neutralTorsoLean,-.42f,.25f)*gaitWeight-.052f*drive*(1-jumpBlend);
        lean-=.10f*runner.compression+.035f*jumpBlend+.10f*guard;
        twist=clamp(measured[13],-.24f,.24f)*gaitWeight+.045f*turn*(1-guard);
        roll=clamp(measured[14],-.14f,.14f)*gaitWeight-.065f*turn*(1-jumpBlend)*(1-guard);
        pelvisYaw=clamp(measured[17],-.22f,.22f)*gaitWeight-.025f*turn;
        pelvisRoll=-.42f*roll;

        prepare(left,0,runner,world,gaitWeight,guard,run);
        prepare(right,5,runner,world,gaitWeight,guard,run);
        boolean contacts=runner.grounded&&!runner.strideAir&&!runner.fallen&&jumpBlend<.30f;
        boolean supportL=contacts&&(runner.leftSupport||movingBlend<.10f);
        boolean supportR=contacts&&(runner.rightSupport||movingBlend<.10f);
        // Keep a resting pair planted through the first acceleration frames.
        // A stationary trailing foot is settled in a short, lifted step, rather
        // than dragged along the floor as the locomotion envelope decays.
        if(stillTime>.09f){
            Foot first=left.restError(runner)>right.restError(runner)?left:right;
            Foot second=first==left?right:left;
            if(first.settling||second.settling){
                if(left.settling)supportL=false;
                if(right.settling)supportR=false;
            }else if(first.restError(runner)>.008f){
                first.beginSettle(runner);if(first==left)supportL=false;else supportR=false;
            }
        }
        place(left,world,runner,supportL,dt);
        place(right,world,runner,supportR,dt);

        // The support chain constrains pelvis height before GPU IK. We lower the
        // pelvis to reach a stair or a long stance, never lengthen either bone.
        float limit=Math.min(supportLimit(left,runner,gaitWeight,run),supportLimit(right,runner,gaitWeight,run));
        float constraint=Math.min(0,limit-hipY);
        // Contact may lower the pelvis immediately to preserve bone length.
        // On release, posture recovers over time instead of popping upwards.
        float omega=25f,decay=(float)Math.exp(-omega*dt);
        float rate=hipVelocity+omega*hipConstraint;
        float released=(hipConstraint+rate*dt)*decay;
        if(constraint<released){
            hipVelocity=dt>.0001f?clamp((constraint-hipConstraint)/dt,-1.35f,0):0;
            hipConstraint=constraint;
        }else{
            hipVelocity=(hipVelocity-omega*rate*dt)*decay;
            hipConstraint=released;
        }
        hipY+=hipConstraint;
        hipY=clamp(hipY,-.34f,.17f);
        limitReach(left);limitReach(right);

        // The foot-reach correction acts on the pelvic girdle at toe-off. Its
        // abrupt release is not an impulse on the thorax. Keep the physical
        // COM trajectory common to both, damping only this internal correction.
        // The bounded residual is spread up the back, below the base of the neck.
        float pelvicPosture=hipY-runner.comOffset-runner.stepOffset;
        float settled=chestConstraint.track(pelvicPosture,8,dt,initialized);
        // A running trunk starts slightly flexed; this leaves room to extend
        // over the trailing leg without lifting the head through a straight spine.
        float spinalLift=clamp(settled-pelvicPosture-.022f*run*gaitWeight,-.055f,.055f);
        lean=chestPitch.track(lean,44,dt,initialized);
        twist=chestYaw.track(twist,49,dt,initialized);
        roll=chestRoll.track(roll,49,dt,initialized);
        packFoot(left,0);packFoot(right,4);
        uniforms[8]=hipX;uniforms[9]=hipY;uniforms[10]=hipZ;uniforms[11]=pelvisYaw;
        uniforms[12]=lean;uniforms[13]=twist;uniforms[14]=roll;uniforms[15]=gaitWeight;
        arm(0,16,1,run,gaitWeight,guard,runner);
        arm(5,20,-1,run,gaitWeight,guard,runner);
        uniforms[24]=left.yaw;uniforms[25]=right.yaw;
        uniforms[26]=left.contact;uniforms[27]=right.contact;
        float gaze=(1-.55f*guard)*(1-.35f*jumpBlend);
        uniforms[19]=-.67f*twist*gaze;
        uniforms[23]=-.64f*roll*gaze;
        uniforms[28]=pelvisRoll;uniforms[29]=-.42f*lean*gaze;
        uniforms[30]=spinalLift;uniforms[31]=guard;
        initialized=true;
    }

    private void sample(float phase,float run){
        float phaseFrames=(phase/TAU-(float)Math.floor(phase/TAU))*SAMPLES;
        int frame=(int)phaseFrames,next=(frame+1)%SAMPLES;
        float t=phaseFrames-frame;
        for(int channel=0;channel<CHANNELS;channel++)measured[channel]=captureChannel(frame,next,t,channel,run);
    }

    private float captureChannel(int frame,int next,float t,int channel,float run){
        float walking=mix(capture[frame*CHANNELS+channel],capture[next*CHANNELS+channel],t);
        float running=mix(capture[(SAMPLES+frame)*CHANNELS+channel],capture[(SAMPLES+next)*CHANNELS+channel],t);
        return mix(walking,running,run);
    }

    private void prepare(Foot foot,int channel,Runner r,World world,float weight,float guard,float run){
        foot.pitch=clamp(measured[channel+2],-2.12f,.65f)*weight;
        float sole=FootPlacement.sole(foot.pitch);
        float sampledSole=FootPlacement.sole(measured[channel+2]);
        foot.x=foot.side*(.114f-.014f*run*weight)-measured[11]*.22f*weight;
        float reachWeight=clamp(r.stride,0,1)*r.gaitReach*(1-jumpBlend)*(1-guard);
        foot.z=mix(.005f,measured[channel],reachWeight);
        foot.y=sole+Math.max(0,measured[channel+1]-sampledSole)*weight;
        foot.yaw=foot.side*.045f*(1-.55f*run)-.022f*turn;
        float descending=smooth(-r.vy/3);
        float tuck=mix(.305f,.175f,descending)+.025f*foot.side*(float)Math.cos(r.phase);
        foot.y=mix(foot.y,tuck,jumpBlend);
        foot.z=mix(foot.z,-.16f+.065f*foot.side, jumpBlend);
        foot.pitch=mix(foot.pitch,.10f,jumpBlend);
        foot.y=mix(foot.y,.235f+.035f*foot.side,guard);
        foot.z=mix(foot.z,-.25f+.045f*foot.side,guard);
        foot.pitch=mix(foot.pitch,.28f,guard);
        if(r.grounded&&!r.fallen&&jumpBlend<.35f){
            float floor=FootPlacement.ground(world,r,foot.x,foot.z,foot.yaw);
            foot.y+=clamp(floor-r.y,-.33f,.33f);
        }
    }

    private void place(Foot foot,World world,Runner r,boolean support,float dt){
        float cs=(float)Math.cos(r.heading),sn=(float)Math.sin(r.heading);
        float wx=r.x+cs*foot.x-sn*foot.z,wz=r.z+sn*foot.x+cs*foot.z;
        if(foot.settling){
            if(r.speed>.30f||!r.grounded||r.fallen)foot.settling=false;
            else{
                foot.settleTime=Math.min(.21f,foot.settleTime+dt);
                float t=foot.settleTime/.21f,h=smooth(t);
                float restX=r.x+cs*foot.side*.114f-sn*.005f;
                float restZ=r.z+sn*foot.side*.114f+cs*.005f;
                wx=mix(foot.settleX,restX,h);wz=mix(foot.settleZ,restZ,h);
                float dx=wx-r.x,dz=wz-r.z;
                foot.x=cs*dx+sn*dz;foot.z=-sn*dx+cs*dz;
                foot.pitch*=1-h;
                foot.y=FootPlacement.sole(foot.pitch)+clamp(world.floor(wx,wz)-r.y,-.33f,.33f)
                    +.045f*(float)Math.sin(PI*t);
                foot.yaw=angleLerp(foot.settleYaw-r.heading,foot.side*.045f,h);
                support=t>=1;
                if(support)foot.settling=false;
            }
        }
        if(!support)foot.brokenSupport=false;
        if(foot.brokenSupport)support=false;
        float targetX=foot.x,targetZ=foot.z;
        if(support){
            if(!foot.locked){
                foot.releaseTime=0;
                foot.lockYaw=r.heading+foot.yaw;
                float shift=FootPlacement.roll(foot.pitch);
                foot.lockX=wx+(float)Math.sin(foot.lockYaw)*shift;
                foot.lockZ=wz-(float)Math.cos(foot.lockYaw)*shift;
                foot.lockFloor=FootPlacement.groundWorld(world,foot.lockX,foot.lockZ,foot.lockYaw);
                foot.locked=true;
            }
            float shift=FootPlacement.roll(foot.pitch);
            float dx=foot.lockX-(float)Math.sin(foot.lockYaw)*shift-r.x;
            float dz=foot.lockZ+(float)Math.cos(foot.lockYaw)*shift-r.z;
            float lx=cs*dx+sn*dz,lz=-sn*dx+cs*dz;
            float separation=(float)Math.hypot(lx-foot.side*.10f,lz);
            float headingError=wrap(foot.lockYaw-r.heading);
            // A reversal or teleport must release contact before the knee can
            // cross behind the other leg or the planted shoe twists >65 degrees.
            if(separation>.64f||Math.abs(headingError)>1.12f||foot.side*lx<-.075f){
                foot.locked=false;foot.brokenSupport=true;support=false;
                foot.release(lx,lz,dt,.11f);
            }else{
                foot.x=lx;foot.z=lz;foot.yaw=headingError;
                foot.y=FootPlacement.sole(foot.pitch)+clamp(foot.lockFloor-r.y,-.36f,.36f);
            }
        }else if(foot.locked){
            float shift=FootPlacement.roll(foot.pitch);
            float dx=foot.lockX-(float)Math.sin(foot.lockYaw)*shift-r.x;
            float dz=foot.lockZ+(float)Math.cos(foot.lockYaw)*shift-r.z;
            foot.release(cs*dx+sn*dz,-sn*dx+cs*dz,dt,.075f);
            foot.locked=false;
        }
        if(!support&&foot.releaseTime>0&&!foot.settling){
            // Carry the contact's position and velocity into swing, then remove
            // both offsets smoothly. Holding a world anchor after toe-off would
            // drag the trailing leg beyond its reach and pull down the pelvis.
            float remaining=foot.releaseTime/foot.releaseDuration;
            float t=1-remaining,weight=smooth(remaining);
            float tangent=foot.releaseDuration*t*remaining*remaining;
            foot.x+=foot.offsetX*weight+foot.deltaVX*tangent;
            foot.z+=foot.offsetZ*weight+foot.deltaVZ*tangent;
            float plantY=FootPlacement.sole(foot.pitch)+clamp(foot.lockFloor-r.y,-.36f,.36f);
            foot.y=mix(foot.y,plantY,weight);
            foot.yaw=angleLerp(foot.yaw,wrap(foot.lockYaw-r.heading),weight);
            foot.releaseTime=Math.max(0,foot.releaseTime-dt);
        }
        foot.targetX=targetX;foot.targetZ=targetZ;
        foot.previousX=foot.x;foot.previousZ=foot.z;
        foot.contact+=( (support?1:0)-foot.contact)*(1-(float)Math.exp(-35*dt));
        if(!initialized)foot.contact=support?1:0;
    }

    private float supportLimit(Foot foot,Runner r,float weight,float run){
        if(!foot.locked)return Float.POSITIVE_INFINITY;
        float hx=hipX+foot.side*.098f*(float)Math.cos(pelvisYaw);
        float hz=hipZ+foot.side*.098f*(float)Math.sin(pelvisYaw);
        float dx=foot.x-hx,dz=foot.z-hz;
        float limit=reachHeight(foot.y,dx,dz);
        if(r.cadence<.35f||r.fallen)return limit;
        // The foot is already planted. Predict its terminal stance reach and
        // begin lowering the pelvis before that geometric limit is reached.
        // This distributes the load over late stance instead of folding the
        // hip in a single simulation tick. The planted shoe never moves.
        float cycle=r.phase/TAU+(foot.side<0?.5f:0);
        cycle-=(float)Math.floor(cycle);
        float duty=foot.side>0?r.gaitDutyLeft:r.gaitDutyRight;
        float remaining=(duty-cycle)/r.cadence;
        if(remaining<=0||remaining>.125f)return limit;
        float frameAtOff=(duty+(foot.side<0?.5f:0)) * SAMPLES;
        int frame=(int)frameAtOff%SAMPLES;
        float pitch=captureChannel(frame,(frame+1)%SAMPLES,frameAtOff-(float)Math.floor(frameAtOff),
            foot.side>0?2:7,run)*weight;
        float shift=FootPlacement.roll(pitch)-FootPlacement.roll(foot.pitch);
        float floor=foot.y-FootPlacement.sole(foot.pitch);
        // Leave a centimetre of extension at full sprint for the first free
        // sample. Without this small margin the reach clamp snaps the ankle
        // forward immediately after the trailing toe unloads.
        float end=reachHeight(floor+FootPlacement.sole(pitch),dx,dz+r.speed*(remaining+.002f*run)+shift);
        float anticipation=1-smooth((remaining-.075f)/.05f);
        return mix(limit,Math.min(limit,end+.30f*remaining),anticipation);
    }

    private static float reachHeight(float ankleY,float dx,float dz){
        return ankleY+(float)Math.sqrt(Math.max(.028f,REACH*REACH-dx*dx-dz*dz))-HIP;
    }

    private void limitReach(Foot foot){
        float hx=hipX+foot.side*.098f*(float)Math.cos(pelvisYaw);
        float hy=HIP+hipY+foot.side*.098f*(float)Math.sin(pelvisRoll);
        float hz=hipZ+foot.side*.098f*(float)Math.sin(pelvisYaw);
        float dx=foot.x-hx,dy=foot.y-hy,dz=foot.z-hz;
        float distance=(float)Math.sqrt(dx*dx+dy*dy+dz*dz);
        if(distance>REACH){
            float scale=REACH/distance;
            float sy=scale,sxz=scale;
            if(!foot.locked&&foot.releaseTime>0){
                // Keep the sole at its rolling height as load leaves the toe.
                // Recover the horizontal reach by drawing the trailing leg in;
                // a free leg must not pull down the runner's hip or head.
                float weight=smooth(foot.releaseTime/foot.releaseDuration);
                float y=clamp(dy,-REACH,REACH);
                float reach=(float)Math.sqrt(Math.max(0,REACH*REACH-y*y));
                float horizontal=(float)Math.sqrt(dx*dx+dz*dz);
                if(horizontal>.0001f)sxz=mix(scale,Math.min(1,reach/horizontal),weight);
                if(Math.abs(dy)>.0001f)sy=mix(scale,y/dy,weight);
            }
            foot.x=hx+dx*sxz;foot.y=hy+dy*sy;foot.z=hz+dz*sxz;
        }
    }

    private void arm(int channel,int at,int side,float run,float weight,float guard,Runner r){
        float upper=clamp(measured[channel+3],-.95f,1.05f)*weight;
        float elbow=mix(.12f,clamp(measured[channel+4],.07f,2.55f),weight);
        upper+=.12f*side*turn*(1-guard);
        elbow+=.15f*Math.abs(turn)+.15f*Math.max(0,-drive)+.38f*r.compression;
        upper=mix(upper,.20f+.14f*side,jumpBlend);
        elbow=mix(elbow,.70f,jumpBlend);
        upper=mix(upper,.45f,guard);elbow=mix(elbow,2.30f,guard);
        uniforms[at]=clamp(upper,-.95f,1.08f);
        uniforms[at+1]=clamp(elbow,.07f,2.55f);
        uniforms[at+2]=side*(.025f+.075f*run*weight+.09f*Math.abs(turn)+.13f*guard);
    }

    /** Exact critically damped response to a goal held over this interval. */
    private static final class Damped {
        private float value,velocity;
        float track(float target,float omega,float dt,boolean ready){
            if(!ready){value=target;velocity=0;return value;}
            float offset=value-target,rate=velocity+omega*offset;
            float decay=(float)Math.exp(-omega*dt);
            value=target+(offset+rate*dt)*decay;
            velocity=(velocity-omega*rate*dt)*decay;
            return value;
        }
    }

    private void packFoot(Foot foot,int at){
        uniforms[at]=foot.x;uniforms[at+1]=foot.y;uniforms[at+2]=foot.z;uniforms[at+3]=foot.pitch;
    }

    private static final class Foot {
        final int side;
        float x,y,z,pitch,yaw,contact,lockX,lockZ,lockFloor,lockYaw;
        float releaseTime,releaseDuration,settleX,settleZ,settleYaw,settleTime;
        float previousX,previousZ,targetX,targetZ,offsetX,offsetZ,deltaVX,deltaVZ;
        boolean locked,settling,brokenSupport;
        Foot(int side){this.side=side;}
        void release(float fromX,float fromZ,float dt,float duration){
            releaseTime=releaseDuration=duration;
            offsetX=fromX-x;offsetZ=fromZ-z;
            float scale=dt>.0001f?1/dt:0;
            deltaVX=clamp((fromX-previousX-x+targetX)*scale,-8,8);
            deltaVZ=clamp((fromZ-previousZ-z+targetZ)*scale,-8,8);
        }
        float restError(Runner r){
            if(!locked)return 0;
            float cs=(float)Math.cos(r.heading),sn=(float)Math.sin(r.heading);
            float rx=r.x+cs*side*.114f-sn*.005f,rz=r.z+sn*side*.114f+cs*.005f;
            float dx=lockX-rx,dz=lockZ-rz;return dx*dx+dz*dz;
        }
        void beginSettle(Runner r){
            settling=true;settleTime=0;settleX=lockX;settleZ=lockZ;settleYaw=lockYaw;
            locked=false;releaseTime=0;
        }
    }

    private static float mix(float a,float b,float t){return a+(b-a)*t;}
    private static float clamp(float x,float a,float b){return Math.max(a,Math.min(b,x));}
    private static float smooth(float t){t=clamp(t,0,1);return t*t*(3-2*t);}
    private static float wrap(float angle){return (float)Math.atan2(Math.sin(angle),Math.cos(angle));}
    private static float angleLerp(float a,float b,float t){return a+wrap(b-a)*t;}
}
