package ru.pearl.walk;

/** Sample the baked stair tread or ramp directly beneath each animated ankle. */
final class FootPlacement {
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
        float difference=world.floor(r.x+cs*lateral-sn*z,r.z+sn*lateral+cs*z)-floor;
        return Math.max(-.31f,Math.min(.31f,difference));
    }
}
