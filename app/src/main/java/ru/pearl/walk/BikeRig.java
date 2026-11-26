package ru.pearl.walk;

/** Hand and shoe targets in the same metre coordinates as the bicycle mesh. */
final class BikeRig {
    static final float STEER_Y=.65f, STEER_Z=-.42f, STEER_RAKE=.28f;
    static final float PUSH_CYCLE_METRES=.78f;
    private static final float GRIP_X=.25f, GRIP_Y=1.016f, GRIP_Z=-.46f;
    private static final float CRANK_Y=.325f, CRANK_Z=-.09f, CRANK_RADIUS=.16f;
    private static final float PEDAL_X=.154f, PEDAL_TOP=.0115f, BALL_FROM_ANKLE=.060f;
    private static final float STANCE=.57f;

    static void pose(RideSystem.Vehicle bike,World world,float[] out){
        float back=bike.backBlend, roll=bike.lean, grade=bike.grade;
        bodyPoint(out,8,0,.88f-.062f*back,.13f,roll,grade);
        out[9]-=.90f;
        out[12]=-.56f+.11f*back+grade;
        out[14]=roll;
        out[28]=roll*.62f;
        out[26]=roll*(1-back);out[27]=grade*(1-back);

        float steerSin=(float)Math.sin(bike.steer),steerCos=(float)Math.cos(bike.steer);
        float rakeSin=(float)Math.sin(STEER_RAKE),rakeCos=(float)Math.cos(STEER_RAKE);
        float dy=GRIP_Y-STEER_Y,dz=GRIP_Z-STEER_Z;
        float up=dy*rakeCos+dz*rakeSin, fore=-dy*rakeSin+dz*rakeCos;
        float crankSin=(float)Math.sin(bike.pedal),crankCos=(float)Math.cos(bike.pedal);
        for(int i=0;i<2;i++){
            float side=i==0?1:-1,grip=side*GRIP_X;
            float x=grip*steerCos-fore*steerSin,z=grip*steerSin+fore*steerCos;
            bodyPoint(out,16+i*4,x,STEER_Y+up*rakeCos-z*rakeSin,STEER_Z+up*rakeSin+z*rakeCos,roll,grade);
            float pedalY=CRANK_Y+side*CRANK_RADIUS*crankCos;
            float pedalZ=CRANK_Z-side*CRANK_RADIUS*crankSin;
            int foot=i*4;
            bodyPoint(out,foot,side*PEDAL_X,pedalY+PEDAL_TOP+FootPlacement.sole(0),pedalZ+BALL_FROM_ANKLE,roll,grade);
            if(back>0)pushFoot(bike,world,out,foot,i,side,back,.243f);
        }
    }

    static void pushFoot(RideSystem.Vehicle vehicle,World world,float[] out,int foot,int index,float side,float blend,float lateral){
        float phase=vehicle.backPhase+.5f*index;
        if(phase>=1)phase-=1;
        // The foot stays planted as the vehicle moves. Only the returning foot lifts.
        float x=side*lateral,z=.22f-PUSH_CYCLE_METRES*phase,lift=0;
        if(phase>=STANCE){
            float t=(phase-STANCE)/(1-STANCE);
            z=.22f-PUSH_CYCLE_METRES*STANCE*(1-t*t*(3-2*t));
            lift=.105f*(float)Math.sin(t*Math.PI);
        }
        float c=(float)Math.cos(vehicle.heading),s=(float)Math.sin(vehicle.heading);
        float y=FootPlacement.groundWorld(world,vehicle.x+c*x-s*z,vehicle.z+s*x+c*z,vehicle.heading,vehicle.y)
                -vehicle.y+FootPlacement.sole(0)+lift;
        out[foot]+=(x-out[foot])*blend;
        out[foot+1]+=(y-out[foot+1])*blend;
        out[foot+2]+=(z-out[foot+2])*blend;
    }

    static void bodyPoint(float[] out,int at,float x,float y,float z,float roll,float grade){
        float cr=(float)Math.cos(roll),sr=(float)Math.sin(roll);
        float cg=(float)Math.cos(grade),sg=(float)Math.sin(grade);
        float bankedY=x*sr+y*cr;
        out[at]=x*cr-y*sr;
        out[at+1]=bankedY*cg-z*sg;
        out[at+2]=bankedY*sg+z*cg;
    }
}
