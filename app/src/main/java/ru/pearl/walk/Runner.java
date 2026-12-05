package ru.pearl.walk;

/**
 * Metre/second character simulation. Velocity damping, contact-normal projection,
 * depenetration and collision substeps are adapted from three.js games_fps:
 * Copyright (c) 2010-2025 three.js authors, MIT. See assets/licenses/threejs.txt.
 * https://github.com/mrdoob/three.js/blob/
 * f265b19cceb299184bcc26653ad53452c4349e70/examples/games_fps.html
 * The contact-driven gait, stair snap, input buffer and stumble model are local work.
 */
final class Runner {
    static final String PLAYER_NAME="Денис Максимыч";
    static final float RADIUS=.28f;
    static final float MOUNT_RADIUS=.51f,MOUNT_HEIGHT=2.37f;
    static final float MOUNT_VAULT_HEIGHT=1.79f;
    private static final float MOUNT_TROT=2.415f,MOUNT_TOP_SPEED=40f/3.6f;
    private static final float STEP_UP=.17f,SNAP_DOWN=.18f;
    private static final float GRAVITY=9.81f,JUMP_SPEED=4.8f,MAX_DT=1f/120;
    private static final float COYOTE_TIME=.10f,JUMP_BUFFER=.14f,JUMP_DEBOUNCE=.16f;
    private static final float BACKWARD_WALK_SPEED=1.45f,BACKWARD_RUN_SPEED=3.55f;
    // Conservative overlapping torso/head spheres, measured from the foot pivot.
    private static final float[] BODY_HEIGHT={.80f,1.10f,1.40f,1.67f};
    private static final float[] BODY_RADIUS={.20f,.23f,.24f,.18f};
    static final float STANDING_HEIGHT=1.85f;
    final World world;
    final FenceClimb climb;
    float x,z,y,vx,vz,vy,heading,phase,stride,compression,tip,tipSpeed,downTime,guard;
    float speed,runBlend,turnRate,stepOffset,travel,landingImpact,backwardBlend;
    // y/grounded retain the terrain-adhesion and explicit jump contract. Tiny
    // locomotion flights live in this separate, physically integrated COM state.
    float comOffset,comVelocity,supportForce=1,leftLoad=.5f,rightLoad=.5f;
    float gaitDuty=StrideDynamics.WALK_DUTY,strideLength=StrideDynamics.WALK_LENGTH*.18f,cadence,gaitReach=1;
    float gaitDutyLeft=StrideDynamics.WALK_DUTY_LEFT,gaitDutyRight=StrideDynamics.WALK_DUTY_RIGHT;
    boolean strideAir,leftSupport=true,rightSupport=true;
    boolean grounded=true,fallen=false;
    int jumps,impacts;
    private float coyote=COYOTE_TIME,jumpBuffer,jumpDebounce;
    private float jumpAimX,jumpAimZ,takeoffFloor;
    private float departureAimX,departureAimZ;
    private boolean explicitJump;
    boolean foodCourtDeparture;
    private boolean vaultRequested,mountedVault;
    private float fallHeading,fallSeverity,restTime,fallCrouch,bodyNX,bodyNZ;
    private boolean recovering,incapacitated,backwardInput,backwardFacing;
    private final World.Contact contact=new World.Contact();
    private final World.Contact bodyContact=new World.Contact();
    private final StrideDynamics gait=new StrideDynamics();

    Runner(World w){
        world=w;climb=new FenceClimb(w);
        x=w.spawnX;z=w.spawnZ;y=w.floor(x,z);heading=w.spawnYaw;
    }

    boolean beginFenceClimb(float directionX,float directionZ,FenceClimb.Obstruction obstruction){
        if(fallen||!grounded||jumpDebounce>0||!climb.begin(this,directionX,directionZ,obstruction))
            return false;
        clearBufferedJump();
        resetBackwardRun();
        gait.suspend();publishGait();
        vx=vz=vy=speed=stride=runBlend=turnRate=stepOffset=0f;
        grounded=false;coyote=0;
        return true;
    }

    void clearBufferedJump(){jumpBuffer=jumpDebounce=0;vaultRequested=mountedVault=false;}

    /** One press event, not a held-button state. Duplicate touch events debounce. */
    void jump(){jump(0,0);}
    void jump(float aimX,float aimZ){requestJump(aimX,aimZ,false);}
    void jumpMounted(float aimX,float aimZ){
        boolean coasting=aimX*aimX+aimZ*aimZ<.01f;
        requestJump(aimX,aimZ,world.foodCourtGlass.mountedApproach(this,coasting?vx:aimX,coasting?vz:aimZ));
    }
    private void requestJump(float aimX,float aimZ,boolean vault){
        if(fallen||climb.active()||jumpDebounce>0)return;
        jumpAimX=aimX;jumpAimZ=aimZ;
        vaultRequested=vault;
        jumpDebounce=JUMP_DEBOUNCE;jumpBuffer=JUMP_BUFFER;
        if(grounded?!strideAir:coyote>0)launchJump();
    }

    private void launchJump(){
        // The last contact can push a standing player towards the stick.
        // Once the sole leaves the surface, horizontal momentum is conserved.
        float input=(float)Math.hypot(jumpAimX,jumpAimZ);
        if(grounded&&input>.10f){
            float nx=jumpAimX/input,nz=jumpAimZ/input;
            float takeoff=vaultRequested?3.65f:1.72f*Math.min(1,input);
            float push=Math.max(0,takeoff-(vx*nx+vz*nz));
            if(vaultRequested||vx*vx+vz*vz<2.96f){vx+=nx*push;vz+=nz*push;}
        }
        takeoffFloor=y;
        departureAimX=input<.10f?vx:jumpAimX;
        departureAimZ=input<.10f?vz:jumpAimZ;
        mountedVault=vaultRequested;
        vaultRequested=false;
        // Near a frame, take off from the collision sole. The gallop's
        // compressed spring can otherwise put the pair below the deck.
        if(mountedVault)vy=3.43f;
        else {y+=gait.offset;vy=JUMP_SPEED+gait.velocity;}
        gait.suspend();publishGait();
        grounded=false;coyote=0;jumpBuffer=0;jumps++;
        explicitJump=true;
        foodCourtDeparture=false;
    }

    void step(float dx,float dz,float dt){
        step(dx,dz,false,dt,false);
    }

    void stepMounted(float dx,float dz,float dt){step(dx,dz,false,dt,true);}
    boolean mountedVault(){return mountedVault;}
    float mountedHeight(){return mountedVault?MOUNT_VAULT_HEIGHT:MOUNT_HEIGHT;}

    void bodyBump(float strength){
        float retain=1f-.17f*strength;
        vx*=retain;vz*=retain;speed*=retain;
        compression=Math.max(compression,.11f*strength);
    }

    /** The stick selects facing independently of the velocity used by the terrain solver. */
    void stepOnFoot(float dx,float dz,float stickX,float stickY,float dt){
        float down=-stickY;
        // Hysteresis around the lower diagonals keeps a moving thumb from flipping the body.
        backwardInput=down>.045f&&down>=Math.abs(stickX)*(backwardInput?.85f:1.15f);
        step(dx,dz,backwardInput,dt,false);
    }

    /** Water owns the runner's heading and motion until it returns to dry land. */
    void resetBackwardRun(){
        backwardInput=backwardFacing=false;
        backwardBlend=0;
    }

    private void step(float dx,float dz,boolean backwards,float dt,boolean mounted){
        if(Float.isNaN(dt)||Float.isInfinite(dt)||dt<=0)return;
        if(Float.isNaN(dx)||Float.isInfinite(dx)||Float.isNaN(dz)||Float.isInfinite(dz)){dx=0;dz=0;}
        float raw=(float)Math.hypot(dx,dz),amount=Math.min(1,raw);
        if(amount>.045f){
            amount=(amount-.045f)/.955f;
            float walkSpeed=mounted?MOUNT_TROT:backwards?BACKWARD_WALK_SPEED:1.75f;
            float runRange=mounted?MOUNT_TOP_SPEED-MOUNT_TROT:backwards?BACKWARD_RUN_SPEED-BACKWARD_WALK_SPEED:3.35f;
            float desiredSpeed=amount<=.68f?walkSpeed*amount/.68f:
                walkSpeed+runRange*smooth((amount-.68f)/.32f);
            dx=dx/raw*desiredSpeed;dz=dz/raw*desiredSpeed;
        }else {dx=0;dz=0;}
        // Like the upstream example, substeps prevent crossing a thin wall in a
        // slow frame. A time-based ceiling gives identical 60 and 120 Hz steps.
        dt=Math.min(.1f,dt);
        int count=Math.max(1,(int)Math.ceil(dt/MAX_DT-1e-5f));
        float sub=dt/count;
        float radius=mounted?MOUNT_RADIUS:RADIUS;
        for(int i=0;i<count;i++)integrate(dx,dz,backwards,sub,radius,mounted?mountedHeight():STANDING_HEIGHT,mounted);
    }

    private void integrate(float desiredX,float desiredZ,boolean backwards,float dt,float radius,float height,boolean mounted){
        if(climb.active()){
            climb.advance(this,dt);
            speed=(float)Math.hypot(vx,vz);
            if(!climb.active()){
                coyote=COYOTE_TIME;jumpDebounce=JUMP_DEBOUNCE;
                landingImpact=.34f;compression=.18f;
                strideAir=false;leftSupport=rightSupport=true;
                leftLoad=rightLoad=.5f;supportForce=1f;
            }
            return;
        }
        guard=Math.max(0,guard-dt);jumpDebounce=Math.max(0,jumpDebounce-dt);
        jumpBuffer=Math.max(0,jumpBuffer-dt);
        if(grounded&&!strideAir)coyote=COYOTE_TIME;else coyote=Math.max(0,coyote-dt);
        if(!fallen&&jumpBuffer>0&&(grounded?!strideAir:coyote>0))launchJump();
        FoodCourtGlass glazing=world.foodCourtGlass;
        if(!fallen&&!grounded&&explicitJump){
            boolean moving=vx*vx+vz*vz>.24f;
            glazing.airborneImpact(this,radius,height,mounted,moving?vx:departureAimX,moving?vz:departureAimZ);
        }

        float oldX=x,oldZ=z,oldY=y,oldVX=vx,oldVZ=vz,oldSpeed=(float)Math.hypot(vx,vz);
        boolean wasGrounded=grounded;
        float wishSpeed=(float)Math.hypot(desiredX,desiredZ);
        if(backwards&&wishSpeed>.10f&&!fallen)backwardFacing=true;
        updateBackwardGait(dt);
        float run=smooth((oldSpeed-1.9f+.30f*backwardBlend)/(2.4f-.60f*backwardBlend));
        float envelope=grounded&&!fallen?smooth(oldSpeed/.85f):0;
        stride+=(envelope-stride)*(1-(float)Math.exp(-12*dt));
        runBlend+=(run-runBlend)*(1-(float)Math.exp(-8*dt));
        // Shorter reaches retain an alternating flight at the lower backing pace.
        gaitReach=StrideDynamics.reachScale(oldSpeed,runBlend)*(1-.24f*backwardBlend);
        strideLength=StrideDynamics.cycleLength(runBlend,stride,gaitReach);
        gait.prepare(phase,oldSpeed,stride,runBlend,grounded,fallen);
        if(fallen){desiredX=0;desiredZ=0;wishSpeed=0;}
        // A velocity error requests leg force. The friction cone, driven by
        // actual normal reaction, bounds both acceleration and lateral turns.
        // No supporting shoe means no drive or friction impulse in gait flight,
        // or during an explicit jump. Momentum carries the body through it.
        boolean braking=wishSpeed<.001f;
        float alignment=oldSpeed>.05f&&wishSpeed>.001f?(vx*desiredX+vz*desiredZ)/(oldSpeed*wishSpeed):1;
        // Small commands just outside the stick dead zone mostly request braking
        // at running speed. Recover steering grip as the requested speed grows.
        float brakeWeight=braking?1:(1-smooth(wishSpeed/.75f))*smooth((oldSpeed-wishSpeed)/.25f);
        float brakeGrip=.50f*runBlend*brakeWeight;
        float reverseCost=.40f*runBlend*Math.max(0,-alignment)*(1-brakeWeight);
        float grip=.95f+brakeGrip-reverseCost;
        float response=7.5f+3.5f*brakeWeight;
        float deltaX=(desiredX-vx)*Math.min(1,response*dt);
        float deltaZ=(desiredZ-vz)*Math.min(1,response*dt);
        float requested=(float)Math.hypot(deltaX,deltaZ);
        float available=grip*gait.normalForce*GRAVITY*dt;
        if(requested>available&&requested>0){float scale=available/requested;deltaX*=scale;deltaZ*=scale;}
        vx+=deltaX;vz+=deltaZ;
        if(grounded&&!gait.air&&wishSpeed<.001f&&vx*vx+vz*vz<.0004f){vx=0;vz=0;}
        x+=(oldVX+vx)*.5f*dt;z+=(oldVZ+vz)*.5f*dt;

        float maxFloor=y+(grounded?STEP_UP:.035f),hit=0,hitNX=0,hitNZ=0;
        if(!grounded&&vy>0&&jumps>0&&!world.interiorAt(x,z))maxFloor=Math.max(maxFloor,takeoffFloor+STEP_UP);
        for(int i=0;i<8&&world.contactHeight(x,z,radius,maxFloor,y,y+height,contact,mounted);i++){
            x+=contact.nx*(contact.depth+.00012f);
            z+=contact.nz*(contact.depth+.00012f);
            float inward=vx*contact.nx+vz*contact.nz;
            if(inward<0){
                if(contact.obstacle&&-inward>hit){hit=-inward;hitNX=contact.nx;hitNZ=contact.nz;}
                // Port of playerVelocity.addScaledVector(n,-n.dot(v)). Only
                // cancel inward motion: tangential sliding and separation stay.
                vx-=contact.nx*inward;vz-=contact.nz*inward;
            }
        }
        if(fallen&&!bodyFits(tip,heading,0)){
            // The foot circle alone cannot protect an already inclined torso.
            // Keep the last clear root and remove only motion into its contact;
            // a remaining tangent can still slide on the following substep.
            x=oldX;z=oldZ;
            float inward=vx*bodyNX+vz*bodyNZ;
            if(inward<0){vx-=bodyNX*inward;vz-=bodyNZ*inward;}
            if(bodyNX*bodyNX+bodyNZ*bodyNZ<.5f){vx*=.25f;vz*=.25f;}
        }
        if(!mounted)stumbleOnImpact(hit,hitNX,hitNZ);

        // Only a surface the sole can reach belongs to this step or landing.
        // The legacy exterior still supplies its single terrain height.
        float floor=world.floorBelow(x,z,maxFloor+.001f,radius);
        if(grounded){
            float difference=floor-y;
            if(difference>0&&difference<=STEP_UP+.001f&&floor>riseLimit(radius,height)){
                x=oldX;z=oldZ;vx=vz=0;
                floor=world.floorBelow(x,z,maxFloor+.001f,radius);
                difference=floor-y;
            }
            if(difference>=-.001f&&difference<=STEP_UP+.001f||difference<0&&difference>=-SNAP_DOWN){
                y=floor;vy=0;
                if(Math.abs(y-oldY)>.006f)stepOffset=Math.max(-.22f,Math.min(.22f,stepOffset+oldY-y));
            }else {
                y+=gait.offset;vy=gait.velocity;gait.suspend();grounded=false;
            }
        }
        if(!grounded){
            float nextY=y+vy*dt-.5f*GRAVITY*dt*dt;
            float limit=nextY>y?riseLimit(radius,height):Float.POSITIVE_INFINITY;
            if(nextY>limit){y=limit;vy=0;}
            else{y=nextY;vy-=GRAVITY*dt;}
            if(y<=floor&&vy<=0){
                float landingSpeed=-vy;
                compression=Math.max(compression,Math.min(1,landingSpeed*.16f));
                landingImpact=Math.min(1,Math.max(0,(landingSpeed-3)/5));
                float retain=1-.22f*landingImpact;vx*=retain;vz*=retain;
                y=floor;grounded=true;vy=0;coyote=COYOTE_TIME;explicitJump=false;foodCourtDeparture=false;
                mountedVault=false;
                if(!fallen&&jumpBuffer>0)launchJump();
            }
        }
        if(!mounted&&explicitJump&&!grounded&&!fallen&&!foodCourtDeparture)
            foodCourtDeparture=glazing.crosses(oldX,oldY,oldZ,x,y,z,radius,height);
        compression=Math.max(0,compression-dt*2.9f);
        landingImpact*=(float)Math.exp(-5*dt);stepOffset*=(float)Math.exp(-14*dt);
        updateStumble(dt);

        speed=(float)Math.hypot(vx,vz);
        float distance=(float)Math.hypot(x-oldX,z-oldZ);
        if(wasGrounded&&grounded&&!fallen&&speed>.08f&&distance>.00001f){
            travel+=distance;
            phase+=Math.min(24*dt,distance*(float)(2*Math.PI)/strideLength);
        }
        gait.advance(phase,speed,stride,runBlend,grounded,fallen,dt);
        publishGait();cadence=grounded&&!fallen?speed/strideLength:0;
        float previousTurn=turnRate;
        turnRate=0;
        if((speed>.12f||wishSpeed>.1f)&&!fallen){
            float desired=heading;
            if(backwardFacing){
                // Retain the facing on release and during explicit jumps.
                if(grounded&&wishSpeed>.1f)
                    desired=(float)Math.atan2(backwards?-desiredX:desiredX,backwards?desiredZ:-desiredZ);
            }else{
                desired=(float)Math.atan2(vx,-vz);
                // Turn toward the requested exit while the old momentum is being arrested.
                if(grounded&&wishSpeed>.1f&&speed<2.5f){
                    float intent=(float)Math.atan2(desiredX,-desiredZ);
                    float offset=(float)Math.atan2(Math.sin(intent-desired),Math.cos(intent-desired));
                    if(Math.abs(offset)>3.10f)offset=previousTurn<0?-(float)Math.PI:(float)Math.PI;
                    desired+=offset*smooth((2.5f-speed)/1.75f);
                }
            }
            float difference=(float)Math.atan2(Math.sin(desired-heading),Math.cos(desired-heading));
            float angle=difference*(1-(float)Math.exp(-12*dt));
            float limit=(8-3.8f*run)*dt;
            angle=Math.max(-limit,Math.min(limit,angle));heading+=angle;turnRate=angle/dt;
        }
        if(backwardFacing&&!backwards&&grounded){
            // On a forward restart keep the requested facing through braking and reversal.
            if(wishSpeed>.1f?vx*desiredX+vz*desiredZ>.8f*speed*wishSpeed:speed<=.12f)
                backwardFacing=false;
        }
    }

    private void updateBackwardGait(float dt){
        if(!backwardFacing&&backwardBlend==0)return;
        // Transition with actual motion in body space, so the old stride can finish braking.
        float backSpeed=vz*(float)Math.cos(heading)-vx*(float)Math.sin(heading);
        float target=backwardFacing&&grounded&&!fallen?smooth((backSpeed-.10f)/.72f):0;
        backwardBlend+=(target-backwardBlend)*(1-(float)Math.exp(-12*dt));
        if(backwardBlend<.001f)backwardBlend=0;
    }

    private float riseLimit(float radius,float height){
        float ceiling=world.ceilingAbove(x,z,radius,y+height);
        // Roundoff at an already touching head cannot pull the sole down.
        return Math.max(y,ceiling-height);
    }

    void recordMountedCrossing(float oldX,float oldY,float oldZ){
        if(explicitJump&&!grounded&&!fallen&&!foodCourtDeparture)
            foodCourtDeparture=world.foodCourtGlass.crosses(oldX,oldY,oldZ,x,y,z,MOUNT_RADIUS,mountedHeight());
    }

    private void publishGait(){
        comOffset=gait.offset;comVelocity=gait.velocity;supportForce=gait.normalForce;
        leftLoad=gait.leftLoad;rightLoad=gait.rightLoad;gaitDuty=gait.duty;
        gaitDutyLeft=gait.dutyLeft;gaitDutyRight=gait.dutyRight;
        strideAir=gait.air;leftSupport=gait.left;rightSupport=gait.right;
    }

    void collapseAwayFrom(float attackerX,float attackerZ){
        if(incapacitated)return;
        incapacitated=true;
        climb.cancel(this);
        clearBufferedJump();
        if(fallen&&!recovering)return;
        float dx=x-attackerX,dz=z-attackerZ;
        float distance=(float)Math.hypot(dx,dz);
        float nx=distance>.001f?dx/distance:-(float)Math.sin(heading);
        float nz=distance>.001f?dz/distance:(float)Math.cos(heading);
        startStumble(5.6f,nx,nz);
    }

    void stumbleOnImpact(float hit,float nx,float nz){
        if(hit>4.75f&&grounded&&!fallen&&guard<=0){
            startStumble(hit,nx,nz);
            vx+=nx*hit*.17f;vz+=nz*hit*.17f;
        }
    }

    private void startStumble(float hit,float nx,float nz){
        fallen=true;recovering=false;impacts++;downTime=0;restTime=0;fallCrouch=0;
        // Per unit mass, the contact impulse is (1+restitution)*normal speed.
        // A .46 effective lever/inertia ratio turns it into angular velocity.
        tipSpeed=Math.min(4.4f,hit*1.17f*.46f);
        fallSeverity=Math.min(1,hit*hit/64);
        // Most rotation follows the separating normal. The preserved tangent
        // adds a small roll-away component instead of reversing the whole body.
        float dx=nx+vx*.075f,dz=nz+vz*.075f;
        float desired=(float)Math.atan2(-dx,dz);
        fallHeading=heading+(float)Math.atan2(Math.sin(desired-heading),Math.cos(desired-heading));
    }

    /** Tests the inclined torso against walls, the play edge and raised floors. */
    private boolean bodyFits(float angle,float yaw,float skin){
        float sine=(float)Math.sin(angle),cosine=(float)Math.cos(angle);
        float backX=-(float)Math.sin(yaw),backZ=(float)Math.cos(yaw);
        float brace=smooth((angle-.12f)/.98f);
        float lift=Math.max(0,.13f*sine-.10f)+.065f*sine*(1-brace);
        for(int i=0;i<BODY_HEIGHT.length;i++){
            float h=BODY_HEIGHT[i]-.12f*compression-.05f*brace;
            float px=x+backX*h*sine,pz=z+backZ*h*sine;
            float radius=BODY_RADIUS[i]+skin,bottom=y+gait.offset+h*cosine+lift-radius;
            if(world.contactHeight(px,pz,radius,bottom,bottom,bottom+2*radius,bodyContact)){
                bodyNX=bodyContact.nx;bodyNZ=bodyContact.nz;return false;
            }
            if(!world.interiorAt(px,pz)&&world.floor(px,pz)>bottom+.002f){
                float gx=world.floor(px+.05f,pz)-world.floor(px-.05f,pz);
                float gz=world.floor(px,pz+.05f)-world.floor(px,pz-.05f);
                float length=(float)Math.hypot(gx,gz);
                bodyNX=length>.0001f?-gx/length:0;bodyNZ=length>.0001f?-gz/length:0;
                return false;
            }
        }
        return true;
    }

    private float clearFallAngle(){
        float clear=0;
        // Sweep the whole arc, rather than testing only its end: a thin wall or
        // a low platform must not be skipped on the way to a clear end pose.
        for(float angle=.08f;angle<1.5401f;angle+=.08f){
            float test=Math.min(1.46f,angle);
            if(!bodyFits(test,heading,.025f)){
                float low=clear,high=test;
                for(int i=0;i<6;i++){
                    float middle=(low+high)*.5f;
                    if(bodyFits(middle,heading,.025f))low=middle;else high=middle;
                }
                return Math.max(0,low-.025f);
            }
            clear=test;if(test==1.46f)break;
        }
        return clear;
    }

    private void updateStumble(float dt){
        if(!fallen)return;
        compression=Math.max(compression,fallCrouch);
        if(incapacitated&&restTime>.20f&&grounded&&vx*vx+vz*vz<.0196f)return;
        downTime+=dt;
        float difference=(float)Math.atan2(Math.sin(fallHeading-heading),Math.cos(fallHeading-heading));
        float rotation=Math.max(-7*dt,Math.min(7*dt,difference*(1-(float)Math.exp(-16*dt))));
        if(bodyFits(tip,heading+rotation,0))heading+=rotation;
        float limit=clearFallAngle();
        float constrained=1-Math.min(1,limit/1.30f);
        float crouch=recovering?0:.13f+.63f*constrained;
        fallCrouch+=(crouch-fallCrouch)*(1-(float)Math.exp(-10*dt));
        compression=Math.max(compression,fallCrouch);
        if(!recovering){
            tipSpeed+=(6.2f*(float)Math.sin(tip+.12f)-tipSpeed*.90f)*dt;
            // Contact damping brakes the angular motion before the swept pose
            // reaches a rear obstacle. The pose approaches its limit smoothly.
            tipSpeed=Math.min(tipSpeed,12*(limit-tip));
            tip=Math.max(0,tip+tipSpeed*dt);
            boolean resting=grounded&&vx*vx+vz*vz<.0196f&&Math.abs(tipSpeed)<.12f&&Math.abs(limit-tip)<.025f;
            restTime=resting?restTime+dt:0;
            if(!incapacitated&&restTime>.15f+.18f*fallSeverity)recovering=true;
        }else {
            tipSpeed+=(-29*tip-10.4f*tipSpeed)*dt;tip=Math.max(0,tip+tipSpeed*dt);
            if(tip<.03f&&Math.abs(tipSpeed)<.16f&&grounded&&vx*vx+vz*vz<.0324f){
                tip=0;tipSpeed=0;fallen=false;fallCrouch=0;guard=.75f+.20f*fallSeverity;
            }
        }
    }

    private static float smooth(float t){t=Math.max(0,Math.min(1,t));return t*t*(3-2*t);}
}
