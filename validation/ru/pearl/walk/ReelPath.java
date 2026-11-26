package ru.pearl.walk;

import java.io.FileInputStream;

/**
 * Recorded controls; simulation and every vec4 sent to the production vertex
 * shader are exported together. Float.toString round-trips the exact float32
 * values, so the host GLES2 capture does not recreate or approximate the gait.
 */
public final class ReelPath {
    static void take(World world,int shot,float x,float z,int count)throws Exception{
        Runner r=new Runner(world);r.x=x;r.z=z;r.y=world.floor(x,z);r.heading=0;
        if(!world.walkable(x,z))throw new IllegalStateException("Blocked starting point "+shot);
        GaitPose pose=new GaitPose(new FileInputStream("app/src/main/assets/gait.bin"));
        pose.update(world,r,0);
        float turn=0,drive=0;
        for(int frame=0;frame<count;frame++){
            float dx=0,dz=0;
            if(shot==0){
                if(frame>=20&&frame<195)dz=-.54f;
                else if(frame>=195&&frame<325)dz=-1;
                else if(frame>=365&&frame<440){
                    float angle=1.60f+Math.min(1,(frame-365)/55f)*.95f;
                    dx=(float)Math.sin(angle);dz=-(float)Math.cos(angle);
                }
                if(frame==288)r.jump();
            }else if(shot==1){
                if(frame>=10&&r.impacts==0)dz=-1;
            }else if(shot==2){
                if(frame>=12&&frame<166)dz=-.60f;
                else if(frame>=191&&frame<252)dz=.60f;
            }else if(shot==3){
                if(frame>=10&&frame<235)dz=-.54f;
            }else if(shot==4){
                dz=-.87f;
            }
            float prior=r.speed;
            for(int sub=0;sub<5;sub++){
                r.step(dx,dz,1f/125);
                pose.update(world,r,1f/125);
            }
            float response=1-(float)Math.exp(-11f/25);
            turn+=(Math.max(-1,Math.min(1,r.turnRate/5f))*Math.min(1,r.speed/5.1f)-turn)*response;
            drive+=(Math.max(-1,Math.min(1,(r.speed-prior)/(8f/25)))-drive)*response;
            StringBuilder row=new StringBuilder(720);
            row.append(shot>=3?0:shot).append(',').append(frame);
            append(row,r.x);append(row,r.z);append(row,r.y);append(row,r.heading);
            append(row,r.phase);append(row,r.stride);append(row,r.tip);
            append(row,r.compression+(r.grounded?0:.48f)+r.tip*.13f);
            append(row,r.runBlend);append(row,r.grounded?0:1);append(row,world.floor(r.x,r.z));
            append(row,turn);append(row,drive);append(row,r.speed);append(row,r.impacts);append(row,r.landingImpact);
            for(float value:pose.uniforms)append(row,value);
            append(row,r.comOffset);append(row,r.strideAir?1:0);
            append(row,r.leftSupport?1:0);append(row,r.rightSupport?1:0);append(row,r.supportForce);
            System.out.println(row);
        }
        if(shot==1&&(r.impacts<1||r.fallen))throw new IllegalStateException("No complete impact and recovery in take 1");
    }
    static void append(StringBuilder row,float value){row.append(',').append(Float.toString(value));}
    public static void main(String[] args)throws Exception{
        World world=new World(new android.content.Context());
        if(args.length>0&&args[0].equals("--walk")){take(world,3,-49,518,265);return;}
        if(args.length>0&&args[0].equals("--run")){take(world,4,-49,518,160);return;}
        take(world,0,-49,518,475);
        take(world,1,-61,502,180);
        take(world,2,-49,360.9f,280);
    }
}
