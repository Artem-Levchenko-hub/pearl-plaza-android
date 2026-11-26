package ru.pearl.walk;

/** Shoe envelope and tread sampling shared by the CPU contact solver. */
final class FootPlacement {
    private static final float SUPPORT_REACH=.36f;

    /** Ankle height that puts the lowest rigid shoe corner above its receiver. */
    static float sole(float pitch){
        return .006f+.102f*(float)Math.cos(pitch)+Math.max(.054f*(float)Math.sin(pitch),-.168f*(float)Math.sin(pitch));
    }

    /** Sagittal ankle travel while the heel or forefoot contact stays fixed. */
    static float roll(float pitch){
        float pivot=pitch>0?.054f:-.168f;
        return pivot*(1-(float)Math.cos(pitch))+.102f*(float)Math.sin(pitch);
    }

    static float ground(World world,Runner r,float localX,float localZ,float localYaw){
        float cs=(float)Math.cos(r.heading),sn=(float)Math.sin(r.heading);
        return groundWorld(world,r.x+cs*localX-sn*localZ,r.z+sn*localX+cs*localZ,r.heading+localYaw,r.y);
    }

    /** The sole can straddle a stair riser; sample its toe, heel and both edges. */
    static float groundWorld(World world,float x,float z,float yaw,float referenceY){
        float cs=(float)Math.cos(yaw),sn=(float)Math.sin(yaw);
        float maxY=referenceY+SUPPORT_REACH;
        float floor=world.floorBelow(x,z,maxY);
        float toeX=x+sn*.13f,toeZ=z-cs*.13f;
        float heelX=x-sn*.045f,heelZ=z+cs*.045f;
        floor=Math.max(floor,world.floorBelow(toeX,toeZ,maxY));
        floor=Math.max(floor,world.floorBelow(heelX,heelZ,maxY));
        floor=Math.max(floor,world.floorBelow(toeX+cs*.034f,toeZ+sn*.034f,maxY));
        floor=Math.max(floor,world.floorBelow(toeX-cs*.034f,toeZ-sn*.034f,maxY));
        return floor;
    }

    static float floor(World world,float x,float z,float referenceY){
        return world.floorBelow(x,z,referenceY+SUPPORT_REACH);
    }

    /** Over an atrium, only a surface within leg reach can hold a planted shoe. */
    static boolean reachable(Runner r,float floor){
        return floor>=r.y-SUPPORT_REACH||!r.world.interiorAt(r.x,r.z);
    }

    // Kept for older integrations; v0.3 uses GaitPose's measured world contacts.
    static float offset(World world,Runner r,boolean left,float floor){
        if(!r.grounded||r.fallen)return 0;
        float cycle=(float)(r.phase/(2*Math.PI))+(left?0:.5f);
        cycle-=(float)Math.floor(cycle);
        float duty=.62f-.31f*r.runBlend;
        float reach=(.40f+.12f*r.runBlend)*r.stride;
        // Same fixed stance and Hermite swing as footPose in world.vert.
        float z;
        if(cycle<duty)z=reach*(2*cycle/duty-1);
        else{
            float t=(cycle-duty)/(1-duty);
            z=reach*(1-2*t*t*(3-2*t))+2*reach*(1-duty)/duty*(2*t*t*t-3*t*t+t);
        }
        z+=.005f;
        float lateral=left?.112f:-.112f;
        float cs=(float)Math.cos(r.heading),sn=(float)Math.sin(r.heading);
        float difference=floor(world,r.x+cs*lateral-sn*z,r.z+sn*lateral+cs*z,floor)-floor;
        return Math.max(-.31f,Math.min(.31f,difference));
    }
}
