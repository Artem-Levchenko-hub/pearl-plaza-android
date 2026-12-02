package ru.pearl.walk;

/** Northwest corner of the Konovalova housing block, OSM part 138470238. */
final class RoofHaySite {
    static final float HAY_X=287.75f,HAY_Z=379.1f;
    static final float DOOR_X=290.297f,DOOR_Z=376.8f,ENTRY_X=289.40f;
    static final float ROOF_X=294.5f,ROOF_Z=379.1f,ROOF_Y=58.55f,EDGE_Y=59.43f;
    static final float LAUNCH_X=290.18f,LAUNCH_Z=379.1f;
    static final float STANCE_X=291.70f,STANCE_Z=379.1f;
    static final String UP="Подняться на крышу", DOWN="Спуститься в подъезд", LEAP="Прыгнуть в стог";
    private static final float VAULT_SECONDS=.86f;
    private static final float[][] PROPS={
            {293.35f,376.12f,295.65f,377.61f,60.55f},
            {292.03f,381.02f,293.13f,382.15f,59.46f},
            {295.68f,381.15f,297.10f,382.22f,59.44f}
    };

    private final World world;
    final float hayFloor;
    final RoofHayLeap leap;
    private final RoofHayLeap.Sample sample=new RoofHayLeap.Sample();
    private float age=-1f,startX,startZ;
    private final boolean ready;

    RoofHaySite(World world){
        this.world=world;
        hayFloor=world.floor(HAY_X,HAY_Z);
        leap=new RoofHayLeap(LAUNCH_X,EDGE_Y,LAUNCH_Z,HAY_X,hayFloor,HAY_Z);
        ready=world.roofHayAvailable()&&world.walkable(ENTRY_X,DOOR_Z)
                &&world.walkable(HAY_X,HAY_Z)&&world.walkable(ROOF_X,ROOF_Z,ROOF_Y);
    }

    boolean active(){return age>=0f;}
    float leapAge(){return age-VAULT_SECONDS;}
    boolean ready(){return ready;}
    void reset(){age=-1f;}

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
        runner.clearBufferedJump();
        runner.resetBackwardRun();
    }

    /** A step onto the parapet, one launch impulse, then gravity and compression. */
    void step(Runner runner,float dt){
        age+=Math.max(0f,dt);
        float elapsed=leapAge();
        runner.heading=leap.heading;
        if(elapsed<0f){
            float t=age/VAULT_SECONDS;
            float approach=ease(Math.min(1f,t*2f));
            float lift=ease(Math.max(0f,Math.min(1f,(t-.18f)/.44f)));
            float vault=ease(Math.max(0f,(t-.43f)/.57f));
            runner.x=startX+(STANCE_X-startX)*approach+(LAUNCH_X-STANCE_X)*vault;
            runner.z=startZ+(LAUNCH_Z-startZ)*approach;
            runner.y=ROOF_Y+(EDGE_Y-ROOF_Y)*lift;
            runner.vx=runner.vz=runner.vy=runner.speed=0f;
            runner.grounded=t<.25f;
            runner.compression=.29f*(1f-lift);
        }else{
            leap.sample(elapsed,sample);
            runner.x=sample.x;runner.y=sample.y;runner.z=sample.z;
            runner.vx=sample.vx;runner.vy=sample.vy;runner.vz=sample.vz;
            runner.grounded=sample.grounded;
            runner.tip=sample.pitch;
            runner.speed=(float)Math.hypot(sample.vx,sample.vz);
            runner.compression=sample.compression;
            runner.landingImpact=sample.compression*.6f;
            if(sample.finished)reset();
        }
    }

    private static boolean near(Runner runner,float x,float z,float reach){
        float dx=runner.x-x,dz=runner.z-z;
        return dx*dx+dz*dz<=reach*reach;
    }

    static void contactProps(float x,float z,float radius,float sole,World.Contact out){
        for(float[] prop:PROPS)if(sole<prop[4])out.box(prop,x,z,radius);
    }

    private static float ease(float t){return t*t*(3f-2f*t);}
}
