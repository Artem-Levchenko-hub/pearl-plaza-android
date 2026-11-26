package ru.pearl.walk;

import java.util.Locale;

/** Recorded input; every printed pose comes from the same Runner as the APK. */
public class ReelPath {
    static void take(World world,int shot,float x,float z,int count){
        Runner r=new Runner(world);r.x=x;r.z=z;r.y=world.floor(x,z);r.heading=0;
        if(!world.walkable(x,z))throw new IllegalStateException("Blocked starting point "+shot);
        float turn=0,drive=0;
        for(int i=0;i<count;i++){
            float dx=0,dz=0;
            if(shot==0){
                if(i<49)dz=-.59f;
                else if(i<134)dz=-1;
                else if(i<188){dx=.12f;dz=.99f;}
                if(i==81)r.jump();
            }else if(shot==1){
                if(r.impacts==0)dz=-1;
            }else if(shot==2){
                if(i<142)dz=-.58f;
            }
            float prior=r.speed;
            for(int j=0;j<5;j++)r.step(dx,dz,1f/125);
            float hr=(1-(float)Math.exp(-11f/25));
            turn+=(Math.max(-1,Math.min(1,r.turnRate/5f))*Math.min(1,r.speed/5.8f)-turn)*hr;
            drive+=(Math.max(-1,Math.min(1,(r.speed-prior)/(8f/25)))-drive)*hr;
            System.out.printf(Locale.ROOT,"%d,%d,%.5f,%.5f,%.5f,%.5f,%.5f,%.5f,%.5f,%.5f,%.5f,%d,%.5f,%.5f,%.5f,%.5f,%d,%.5f%n",
               shot,i,r.x,r.z,r.y,r.heading,r.phase,r.stride,r.tip,r.compression+(r.grounded?0:.48f)+r.tip*.13f,
               r.runBlend,r.grounded?0:1,world.floor(r.x,r.z),turn,drive,r.speed,r.impacts,r.landingImpact);
        }
        if(shot==1&&(r.impacts<1||r.fallen))throw new IllegalStateException("No complete recovery in take 1");
    }
    public static void main(String[] args)throws Exception{
        World world=new World(new android.content.Context());
        take(world,0,-49,518,222);
        take(world,1,-61,502,140);
        take(world,2,-49,360.9f,169);
    }
}
