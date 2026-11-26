package ru.pearl.walk;

/** Retargets the water poses to the same eight vectors as the land rig. */
final class SwimPose {
    private static final float TAU=(float)(2*Math.PI);
    private static final float HIP=.90f;

    // Phase, upper-arm pitch, elbow flexion and outward roll.
    private static final float[][] SWIM_ARMS={
        {0,    2.36f,.26f,-.27f},
        {.19f, 2.11f,.41f,-.74f},
        {.43f,  .96f,1.52f,.90f},
        {.59f, 1.14f,1.30f,.60f},
        {.82f, 1.88f,.66f,-.19f},
        {1,    2.36f,.26f,-.27f}
    };
    // Phase, ankle height, setback, half spread, shoe pitch and body pitch.
    private static final float[][] SWIM_KICK={
        {0,    .105f,.060f,.120f,-1.17f,-1.18f},
        {.23f, .112f,.085f,.130f, -.82f,-1.14f},
        {.45f, .208f,.230f,.202f, -.23f, -.92f},
        {.61f, .282f,.312f,.273f, -.15f, -.97f},
        {.75f, .166f,.175f,.305f, -.93f,-1.09f},
        {1,    .105f,.060f,.120f,-1.17f,-1.18f}
    };
    // The grip slides aft on the pull. The opposite hand keeps the top grip high.
    private static final float[][] SUP_ARMS={
        {0,     1.01f,.13f,.045f, 1.66f,1.14f,-.98f},
        {.19f,   .86f,.13f,.008f, 1.56f,1.72f,-.95f},
        {.43f,  -.11f,1.11f,.16f, 1.51f,1.77f,-1.10f},
        {.62f,  -.20f,1.48f,.61f, 1.45f,1.05f,-1.40f},
        {.80f,   .56f,.60f,.83f, 1.56f,.53f,-1.40f},
        {1,     1.01f,.13f,.045f, 1.66f,1.14f,-.98f}
    };

    final float[] uniforms=new float[32];
    private final float[] swim=new float[32], seat=new float[32], wade=new float[32];
    private final float[] armSample=new float[3], kickSample=new float[5], supSample=new float[6];
    private float pitch, lift, idlePhase, seatedWeight;
    private float wadeAmount, wadePhase, wadeMovement;
    private int seatedBoard=-1;

    float pitch(){return pitch;}
    float lift(){return lift;}

    float bodyTop(){
        // Transform the upper torso point with the same chest and water pivots as the mesh.
        float y=rotY(.72f,0f,uniforms[12]),z=rotZ(.72f,0f,uniforms[12]);
        float x=rotY(0f,z,uniforms[13]);
        z=rotZ(0f,z,uniforms[13])+uniforms[10];
        y=rotZ(x,y,uniforms[14])+uniforms[9]+uniforms[30];
        return Math.max(.18f,HIP+rotY(y,z,pitch)+lift);
    }
    float seatedWeight(){return seatedWeight;}
    int seatedBoard(){return seatedBoard;}

    void update(WaterSystem water,Runner runner,float dt,float[] landPose){
        float elapsed=Math.max(0,dt);
        seatedWeight=water.boardWeight();
        seatedBoard=water.poseBoard();
        boolean wading=water.wading();
        if(wading&&wadeAmount==0){
            float landPhase=runner.phase/TAU;
            wadePhase=landPhase-(float)Math.floor(landPhase);
        }
        wadeAmount=clamp(wadeAmount+(wading?1:-1)*elapsed*5,0,1);
        if(wadeAmount==0)wadeMovement=0;

        float seatWeight=water.seatPoseWeight();
        float floatOrWalk=1-seatWeight;
        float swimming=Math.min(floatOrWalk,water.swimWeight());
        float dry=floatOrWalk-swimming;
        float shallows=dry*smooth(wadeAmount);
        if(swimming==0&&seatWeight==0&&shallows==0){
            System.arraycopy(landPose,0,uniforms,0,uniforms.length);
            pitch=0;
            lift=0;
            return;
        }

        idlePhase=(idlePhase+elapsed*.43f)%1;
        float sway=(float)Math.sin(idlePhase*TAU);
        float effort=water.stroke(), phase=water.strokePhase();
        pitch=0;
        lift=0;
        if(swimming>0)updateSwim(water,runner,swimming,effort,phase,sway);
        if(seatWeight>0)updateSeat(effort,phase,sway,water.seatFootExtension());
        if(shallows>0)updateWade(water,runner,elapsed);
        float walking=dry-shallows;
        for(int i=0;i<uniforms.length;i++){
            uniforms[i]=landPose[i]*walking+swim[i]*swimming+seat[i]*seatWeight+wade[i]*shallows;
        }
    }

    private void updateWade(WaterSystem water,Runner runner,float dt){
        float travel=Math.min(1.55f,Math.max(0,runner.speed));
        float movement=smooth(clamp(travel/.55f,0,1));
        wadeMovement+=clamp(movement-wadeMovement,-7*dt,7*dt);
        wadePhase=(wadePhase+travel*dt/.53f)%1;
        float reach=(.106f+.038f*travel)*wadeMovement;
        float c=(float)Math.cos(runner.heading), s=(float)Math.sin(runner.heading);
        wadeFoot(water,runner,0,wadePhase,reach,c,s);
        wadeFoot(water,runner,4,(wadePhase+.5f)%1,reach,c,s);

        // Water resistance shortens the steps and keeps the arms out for balance.
        float swing=(float)Math.cos(wadePhase*TAU);
        float load=(float)Math.cos(wadePhase*TAU*2);
        wade[9]=(-.038f+.013f*load)*wadeMovement;
        wade[12]=-.089f*wadeMovement;
        wade[14]=.035f*swing*wadeMovement;
        wade[28]=-.038f*swing*wadeMovement;
        wade[29]=.037f*wadeMovement;
        setArm(wade,16,.065f+.26f*swing*wadeMovement,.18f+.32f*wadeMovement,.24f*wadeMovement);
        setArm(wade,20,.065f-.26f*swing*wadeMovement,.18f+.32f*wadeMovement,-.24f*wadeMovement);
    }

    private void wadeFoot(WaterSystem water,Runner runner,int index,float phase,float reach,float c,float s){
        float stance=.61f;
        float lift=0, pitch=0, z;
        if(phase<stance){
            z=mix(-reach,reach,phase/stance);
        }else{
            float swing=(phase-stance)/(1-stance);
            float arch=(float)Math.sin(Math.PI*swing);
            z=mix(reach,-reach,smooth(swing));
            lift=.13f*arch*arch*wadeMovement;
            pitch=.15f*(1-2*swing)*arch*wadeMovement;
        }
        int side=index==0?1:-1;
        float ankleX=side*.114f, ankleZ=.005f+z;
        float worldX=runner.x+c*ankleX-s*ankleZ, worldZ=runner.z+s*ankleX+c*ankleZ;
        // The runner's buoyancy smooths the root while each shoe follows the local slope.
        float floorOffset=clamp(water.wadeFloor(worldX,worldZ)-runner.y,-.17f,.17f);
        setFoot(wade,index,ankleX,.108f+floorOffset+lift,ankleZ,pitch,side*.06f*wadeMovement,1-lift/.13f);
    }

    private void updateSwim(WaterSystem water,Runner runner,float weight,float effort,float phase,float sway){
        sample(SWIM_ARMS,phase,armSample);
        sample(SWIM_KICK,phase,kickSample);
        float scull=.11f*sway*(1-effort);
        float armPitch=mix(.84f,armSample[0],effort);
        float elbow=mix(1.20f,armSample[1],effort);
        float opening=mix(.67f,armSample[2],effort);
        setArm(swim,16,armPitch+scull,elbow,opening+scull);
        setArm(swim,20,armPitch-scull,elbow,-opening+scull);

        float ankleY=mix(.18f,kickSample[0],effort);
        float kick=mix(.18f,kickSample[1],effort);
        float spread=mix(.20f,kickSample[2],effort);
        float shoe=mix(-.47f,kickSample[3],effort);
        float tread=.045f*sway*(1-effort);
        float turn=.15f+.16f*smooth((spread-.12f)/.17f);
        setFoot(swim,0,spread,ankleY+tread,kick,shoe,turn,0);
        setFoot(swim,4,-spread,ankleY-tread,kick,shoe,-turn,0);

        swim[9]=-.066f+.013f*sway;
        swim[12]=-.05f-.045f*effort;
        swim[14]=.026f*sway*(1-.55f*effort);
        swim[28]=-.019f*sway;
        float tilt=mix(-.82f+.025f*sway,kickSample[4],effort);
        swim[29]=-.73f*tilt+.048f;
        pitch=tilt*weight;

        // Keep the registered lips clear for the breath. During the glide the
        // motion controller lowers the rig by the same dip used for hair contact.
        float faceAngle=swim[29];
        float mouthY=rotY(.0513f,-.093f,faceAngle)+.69f;
        float mouthZ=rotZ(.0513f,-.093f,faceAngle);
        float chestY=rotY(mouthY,mouthZ,swim[12])*(float)Math.cos(swim[14])+swim[9];
        float chestZ=rotZ(mouthY,mouthZ,swim[12]);
        float lipHeight=HIP+rotY(chestY,chestZ,tilt);
        float depth=water.level()-runner.y;
        float restDepth=.80f+.52f*clamp(depth-.80f,-.25f,.25f);
        float buoyancyLift=clamp(restDepth+.116f+.011f*sway-lipHeight,-.60f,.34f);
        lift=(buoyancyLift-water.headDip())*weight;
    }

    private void updateSeat(float effort,float phase,float sway,float extension){
        sample(SUP_ARMS,phase,supSample);
        float pull=(float)Math.sin(phase*TAU)*effort;
        // Keep both feet under the hips until the body is over the deck.
        float ankleY=mix(.208f,.112f,extension);
        setFoot(seat,0,mix(.128f,.151f,extension),ankleY,mix(.034f,-.555f,extension),.012f,.20f,1);
        setFoot(seat,4,mix(-.128f,-.156f,extension),ankleY,mix(.030f,-.511f,extension),.012f,-.22f,1);
        seat[9]=-.689f+.006f*sway;
        seat[10]=.135f;
        seat[12]=-.10f-.048f*pull;
        seat[13]=.13f*pull;
        seat[14]=.035f*effort+.024f*sway;
        seat[19]=-.63f*seat[13];
        seat[23]=-.61f*seat[14];
        seat[28]=.016f*sway;
        seat[29]=.061f-.022f*pull;
        setArm(seat,16,mix(.76f,supSample[0],effort),mix(.77f,supSample[1],effort),
                mix(.40f,supSample[2],effort));
        setArm(seat,20,mix(.78f,supSample[3],effort),mix(.79f,supSample[4],effort),
                mix(-.41f,supSample[5],effort));
    }

    /** Palm centres from the solved rig, in actor-local metres including water pitch and lift. */
    void paddleGrips(float[] out){
        palm(uniforms,16,1,out,0);
        palm(uniforms,20,-1,out,3);
    }

    private void palm(float[] rig,int arm,int side,float[] out,int offset){
        // Forearm points undergo elbow rotation about the baked model's elbow.
        float elbowY=rotY(-.360f,-.002f,rig[arm]);
        float elbowZ=rotZ(-.360f,-.002f,rig[arm]);
        float lowerAngle=rig[arm]+rig[arm+1];
        float handY=rotY(-.238f,-.020f,lowerAngle);
        float handZ=rotZ(-.238f,-.020f,lowerAngle);
        float abduction=rig[arm+2];
        float x=rotY(side*.082f,elbowY+handY,abduction)+side*.180f;
        float y=rotZ(side*.082f,elbowY+handY,abduction)+1.465f-HIP;
        float z=elbowZ+handZ;
        float chestY=rotY(y,z,rig[12]);
        float chestZ=rotZ(y,z,rig[12]);
        float chestX=rotY(x,chestZ,rig[13]);
        z=rotZ(x,chestZ,rig[13])+rig[10];
        x=rotY(chestX,chestY,rig[14])+rig[8];
        y=rotZ(chestX,chestY,rig[14])+rig[9]+rig[30];
        out[offset]=x;
        out[offset+1]=HIP+rotY(y,z,pitch)+lift;
        out[offset+2]=rotZ(y,z,pitch);
    }

    private static void setArm(float[] rig,int i,float upper,float elbow,float opening){
        rig[i]=upper;
        rig[i+1]=elbow;
        rig[i+2]=opening;
    }

    private static void setFoot(float[] rig,int i,float x,float y,float z,float pitch,float yaw,float contact){
        rig[i]=x;
        rig[i+1]=y;
        rig[i+2]=z;
        rig[i+3]=pitch;
        rig[24+i/4]=yaw;
        rig[26+i/4]=contact;
    }

    private static void sample(float[][] keys,float phase,float[] values){
        int next=1;
        while(next<keys.length-1&&phase>keys[next][0])next++;
        float[] a=keys[next-1], b=keys[next];
        float alpha=smooth(clamp((phase-a[0])/(b[0]-a[0]),0,1));
        for(int i=0;i<values.length;i++)values[i]=mix(a[i+1],b[i+1],alpha);
    }

    private static float smooth(float t){return t*t*(3-2*t);}
    private static float mix(float a,float b,float t){return a+(b-a)*t;}
    private static float clamp(float x,float a,float b){return Math.max(a,Math.min(b,x));}
    private static float rotY(float y,float z,float angle){return (float)(Math.cos(angle)*y-Math.sin(angle)*z);}
    private static float rotZ(float y,float z,float angle){return (float)(Math.sin(angle)*y+Math.cos(angle)*z);}
}
