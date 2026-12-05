package ru.pearl.walk;

/** Northwest corner of the Konovalova housing block, OSM part 138470238. */
final class RoofHaySite {
    static final float HAY_X=287.75f,HAY_Z=379.1f;
    static final float DOOR_X=290.297f,DOOR_Z=376.8f,ENTRY_X=289.40f;
    static final float ROOF_X=294.5f,ROOF_Z=379.1f,ROOF_Y=58.55f,EDGE_Y=59.43f;
    static final float LAUNCH_X=290.18f,LAUNCH_Z=379.1f;
    static final float STANCE_X=291.70f,STANCE_Z=379.1f;
    static final String UP="Подняться на крышу", DOWN="Спуститься в подъезд", LEAP="Прыгнуть в стог";
    private static final float VAULT_SECONDS=1.04f;
    private static final float PLANT_X=291.30f, PLANT_TIME=.43f, PUSH_TIME=.54f, RIM_TIME=.80f, CROSS_TIME=.745f;
    private static final float[][] PROPS={
            {293.35f,376.12f,295.65f,377.61f,60.55f},
            {292.03f,381.02f,293.13f,382.15f,59.46f},
            {295.68f,381.15f,297.10f,382.22f,59.44f}
    };

    final float hayFloor;
    final RoofHayLeap leap;
    private final float launchZ;
    private final RoofHayLeap.Sample sample=new RoofHayLeap.Sample();
    private float age=-1f,startX,startZ,startHeading,turn,approachDistance,leadSide;
    private final boolean ready;

    RoofHaySite(World world){this(world,0f);}

    RoofHaySite(World world,float lane){
        launchZ=LAUNCH_Z+lane;
        hayFloor=world.floor(HAY_X,HAY_Z+lane);
        leap=new RoofHayLeap(LAUNCH_X,EDGE_Y,launchZ,HAY_X,hayFloor,HAY_Z+lane);
        ready=world.roofHayAvailable()&&world.walkable(ENTRY_X,DOOR_Z)
                &&world.walkable(HAY_X,HAY_Z+lane)&&world.walkable(ROOF_X,ROOF_Z+lane,ROOF_Y);
    }

    boolean active(){return age>=0f;}
    float leapAge(){return age-VAULT_SECONDS;}
    boolean ready(){return ready;}
    void reset(){age=-1f;}

    float cameraWeight(){
        return active()?ease(age,.025f,.68f)*(1f-ease(leapAge(),leap.recoverTime+.085f,leap.duration)):0f;
    }

    float landingFraming(float y){return active()?1f-ease(y-hayFloor,14f,32f):0f;}

    /** Render-only pitch and translation around the shader's hip pivot. */
    float visualPitch(){return active()&&leapAge()>=0f?sample.pitch:0f;}
    float visualLift(){return active()&&leapAge()>=0f?sample.lift:0f;}

    String action(Runner runner){
        if(!ready||active()||!runner.grounded||runner.fallen||runner.climb.active())return null;
        if(Math.abs(runner.y-ROOF_Y)<.23f){
            if(near(runner,STANCE_X,STANCE_Z,.88f))return LEAP;
            if(near(runner,ROOF_X,ROOF_Z,1.15f))return DOWN;
        }
        return Math.abs(runner.y-hayFloor)<.52f&&runner.x<DOOR_X
                &&near(runner,ENTRY_X,DOOR_Z,1.45f)?UP:null;
    }

    void begin(Runner runner){
        startX=runner.x;startZ=runner.z;age=0f;
        startHeading=runner.heading;
        float difference=leap.heading-startHeading;
        turn=(float)Math.atan2(Math.sin(difference),Math.cos(difference));
        approachDistance=(float)Math.hypot(PLANT_X-startX,launchZ-startZ);
        leadSide=runner.leftSupport&&!runner.rightSupport?-1f:1f;
        leap.sample(0f,sample);
        runner.clearBufferedJump();
        runner.resetBackwardRun();
    }

    /** Plant on the deck, press over the parapet, then hand over to gravity. */
    void step(Runner runner,float dt){
        if(!active()||!(dt>=0f)||Float.isInfinite(dt))return;
        age+=dt;
        float elapsed=leapAge();
        runner.tip=runner.tipSpeed=0f;
        runner.stride=runner.runBlend=runner.turnRate=runner.stepOffset=0f;
        runner.comOffset=runner.comVelocity=0f;
        runner.strideAir=false;
        if(elapsed<0f){
            float approach=phase(age,0f,PLANT_TIME), lift=phase(age,PUSH_TIME,RIM_TIME);
            float cross=phase(age,CROSS_TIME,VAULT_SECONDS), crossingSeconds=VAULT_SECONDS-CROSS_TIME;
            float distance=PLANT_X-LAUNCH_X;
            // Match the horizontal launch velocity as the supporting toes leave the lip.
            float exitSlope=leap.horizontalSpeed*crossingSeconds/distance;
            float crossing=cross*cross*((3f-exitSlope)+(exitSlope-2f)*cross);
            float crossingRate=cross*(2f*(3f-exitSlope)+3f*(exitSlope-2f)*cross)/crossingSeconds;
            float stepRate=6f*approach*(1f-approach)/PLANT_TIME;
            runner.x=mix(startX,PLANT_X,smooth(approach))-distance*crossing;
            runner.z=mix(startZ,launchZ,smooth(approach));
            runner.y=mix(ROOF_Y,EDGE_Y,smooth(lift));
            runner.vx=(PLANT_X-startX)*stepRate-distance*crossingRate;
            runner.vz=(launchZ-startZ)*stepRate;
            runner.vy=(EDGE_Y-ROOF_Y)*6f*lift*(1f-lift)/(RIM_TIME-PUSH_TIME);
            runner.heading=approachHeading();
            runner.grounded=age<=PUSH_TIME;
            runner.compression=.68f*load();
            runner.landingImpact=0f;
        }else{
            leap.sample(elapsed,sample);
            runner.x=sample.x;runner.y=sample.y;runner.z=sample.z;
            runner.vx=sample.vx;runner.vy=sample.vy;runner.vz=sample.vz;
            runner.grounded=sample.grounded;
            runner.heading=leap.heading;
            runner.compression=sample.compression;
            runner.landingImpact=sample.compression*.6f;
            if(sample.finished)reset();
        }
        runner.speed=(float)Math.hypot(runner.vx,runner.vz);
        runner.leftSupport=runner.rightSupport=runner.grounded;
        runner.leftLoad=runner.rightLoad=runner.grounded?.5f:0f;
        runner.supportForce=runner.grounded?1f:0f;
    }

    /** Apply the action to a copy of the current gait rig immediately before drawing. */
    void applyPose(float[] rig){
        if(!active())return;
        float elapsed=leapAge();
        if(elapsed<0f){
            preparationPose(rig,ease(age,0f,.14f));
            float release=ease(age,RIM_TIME,VAULT_SECONDS);
            if(release>0f)flightPose(rig,0f,release);
        }else{
            float recover=ease(elapsed,leap.recoverTime,leap.duration);
            flightPose(rig,elapsed,1f-recover);
        }
    }

    private void preparationPose(float[] rig,float weight){
        float load=load(), lift=ease(age,PUSH_TIME,RIM_TIME);
        blend(rig,8,.025f*leadSide*load,weight);
        blend(rig,9,-.205f*load+.028f*lift,weight);
        blend(rig,10,-.027f*load,weight);
        blend(rig,11,.075f*leadSide*load,weight);
        blend(rig,12,-.272f*load-.075f*lift,weight);
        blend(rig,13,-.063f*leadSide*load,weight);
        blend(rig,14,.066f*leadSide*load,weight);
        blend(rig,15,0f,weight);
        blend(rig,19,.047f*leadSide*load,weight);
        blend(rig,23,0f,weight);
        blend(rig,28,.032f*leadSide*load,weight);
        blend(rig,29,.13f*load,weight);
        blend(rig,30,0f,weight);
        blend(rig,31,0f,weight);
        for(int leg=0;leg<2;leg++){
            float side=leg==0?1f:-1f;
            boolean leading=side==leadSide;
            preparationFoot(rig,leg,side,leading,lift,weight);
            float swing=.92f*lift-.72f*load+(leading?-.10f:.10f)*(1f-lift)*load;
            arm(rig,leg,swing,.27f+.52f*load+.16f*lift,side*(.13f+.27f*lift),weight);
        }
    }

    private void preparationFoot(float[] rig,int leg,float side,boolean leading,float lift,float weight){
        float setup=ease(age,0f,PLANT_TIME);
        float step=phase(age,leading?0f:.135f,leading?.315f:PLANT_TIME);
        float stepHeight=16f*step*step*(1f-step)*(1f-step)*Math.min(.13f,.21f*approachDistance);
        float width=.115f*side;
        float across=(float)Math.cos(startHeading), ahead=(float)Math.sin(startHeading);
        float footX=mix(startX+width*across,PLANT_X+(leading?-.175f:.155f),smooth(step));
        float footZ=mix(startZ+width*ahead,launchZ-width,smooth(step));
        float dx=footX-mix(startX,PLANT_X,setup), dz=footZ-mix(startZ,launchZ,setup);
        float yaw=approachHeading(), c=(float)Math.cos(yaw), s=(float)Math.sin(yaw);
        float release=leading?ease(age,.49f,.65f):ease(age,PUSH_TIME,.665f);
        float pitch=(leading?.04f:-.48f)*ease(age,.48f,.59f)*(1f-release);
        float y=mix(FootPlacement.sole(pitch)+stepHeight-(EDGE_Y-ROOF_Y)*lift,leading?.43f:.235f,release);
        float z=mix(-s*dx+c*dz+FootPlacement.roll(pitch),leading?-.225f:.145f,release);
        ankle(rig,leg,side,mix(c*dx+s*dz,width,release),y,z,pitch,.05f*side,(1f-release)*(1f-stepHeight*6f),weight);
    }

    private void flightPose(float[] rig,float elapsed,float weight){
        float pushed=1f-ease(elapsed,0f,.39f), spread=sample.spread, tuck=sample.tuck;
        float compression=sample.compression;
        blend(rig,8,.019f*leadSide*(pushed+spread),weight);
        blend(rig,9,.014f*spread-.171f*compression,weight);
        blend(rig,10,.019f*spread,weight);
        blend(rig,11,.071f*leadSide*(pushed+.56f*spread),weight);
        blend(rig,12,-.071f-.059f*tuck,weight);
        blend(rig,13,.043f*leadSide*spread,weight);
        blend(rig,14,.056f*leadSide*spread,weight);
        blend(rig,15,0f,weight);
        blend(rig,19,-.036f*leadSide*spread,weight);
        blend(rig,23,-.046f*leadSide*spread,weight);
        blend(rig,28,.033f*leadSide*spread,weight);
        blend(rig,29,-.17f*tuck+.11f*spread,weight);
        blend(rig,30,.012f*spread,weight);
        blend(rig,31,0f,weight);
        for(int leg=0;leg<2;leg++){
            float side=leg==0?1f:-1f;
            boolean leading=side==leadSide;
            float y=.143f+(leading?.20f:.092f)*pushed+.291f*tuck;
            float z=.078f+side*.038f*spread+(leading?-.237f:.087f)*pushed-.255f*tuck;
            ankle(rig,leg,side,side*(.112f+.042f*tuck),y,z,-.28f*spread+.27f*tuck,
                    side*(.055f+.10f*tuck),-.26f*tuck,weight);
            float shoulder=.197f+.48f*pushed+.51f*tuck+(leading?.11f:-.09f)*spread;
            arm(rig,leg,shoulder,.22f+.28f*pushed+.61f*spread+.94f*tuck,
                    side*(.125f+1.10f*spread+.19f*pushed),weight);
        }
    }

    private static void ankle(float[] rig,int leg,float side,float x,float y,float z,float pitch,
                              float yaw,float contact,float weight){
        float hipX=rig[8]+side*.098f, hipY=.90f+rig[9], hipZ=rig[10];
        float dx=x-hipX,dy=y-hipY,dz=z-hipZ;
        float scale=Math.min(1f,.788f/(float)Math.sqrt(dx*dx+dy*dy+dz*dz));
        int at=leg*4;
        blend(rig,at,hipX+dx*scale,weight);
        blend(rig,at+1,hipY+dy*scale,weight);
        blend(rig,at+2,hipZ+dz*scale,weight);
        blend(rig,at+3,pitch,weight);
        blend(rig,24+leg,yaw,weight);
        blend(rig,26+leg,contact,weight);
    }

    private static void arm(float[] rig,int leg,float shoulder,float elbow,float spread,float weight){
        int at=16+leg*4;
        blend(rig,at,shoulder,weight);
        blend(rig,at+1,elbow,weight);
        blend(rig,at+2,spread,weight);
    }

    private static boolean near(Runner runner,float x,float z,float reach){
        float dx=runner.x-x,dz=runner.z-z;
        return dx*dx+dz*dz<=reach*reach;
    }

    static void contactProps(float x,float z,float radius,float sole,World.Contact out){
        for(float[] prop:PROPS)if(sole<prop[4])out.box(prop,x,z,radius);
    }

    private float approachHeading(){return startHeading+turn*ease(age,0f,.31f);}
    private float load(){return ease(age,.18f,.46f)*(1f-ease(age,PUSH_TIME,.72f));}
    private static float phase(float time,float from,float to){return Math.max(0f,Math.min(1f,(time-from)/(to-from)));}
    private static float smooth(float t){return t*t*(3f-2f*t);}
    private static float ease(float time,float from,float to){return smooth(phase(time,from,to));}
    private static float mix(float a,float b,float t){return a+(b-a)*t;}
    private static void blend(float[] rig,int index,float value,float weight){rig[index]=mix(rig[index],value,weight);}
}
