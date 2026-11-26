package ru.pearl.walk;

import java.util.Locale;

/** Small offline timing report using the production controller, not a duplicate. */
public final class MotionMetrics {
    private static Runner open()throws Exception{
        World w=new World(new android.content.Context());
        for(java.util.ArrayList<World.Solid> cell:w.cells)cell.clear();
        for(float[] b:w.supports){b[0]=b[2]=10000;b[1]=b[3]=10000;b[4]=0;}
        Runner r=new Runner(w);r.x=-50;r.z=510;r.y=w.floor(r.x,r.z);r.heading=0;
        return r;
    }
    private static void advance(Runner r,float input,int hz,float seconds){
        for(int i=0;i<Math.round(seconds*hz);i++)r.step(0,-input,1f/hz);
    }
    private static void report(int hz,float input)throws Exception{
        Runner r=open();advance(r,input,hz,2);
        float speed=r.speed,start=r.z,stop=0;
        for(int i=0;i<2*hz&&r.speed>.001f;i++){advance(r,0,hz,1f/hz);stop+=1f/hz;}
        float distance=Math.abs(r.z-start);
        Runner turn=open();advance(turn,input,hz,2);
        float reverse=0,face=0;
        for(int i=0;i<2*hz;i++){
            turn.step(0,input,1f/hz);
            if(reverse==0&&turn.vz>=0)reverse=(i+1f)/hz;
            if(face==0&&Math.cos(turn.heading)<-.95)face=(i+1f)/hz;
        }
        System.out.printf(Locale.ROOT,"%3d Hz | %-6s | speed %.3f m/s | stop %.3f m / %.3f s | reverse %.3f s | face 180 %.3f s%n",
            hz,input==1?"sprint":"walk",speed,distance,stop,reverse,face);
    }
    public static void main(String[] args)throws Exception{
        for(int hz:new int[]{30,60,120}){report(hz,.58f);report(hz,1);}
        Runner fall=open();fall.y=3;fall.grounded=false;fall.vx=5.8f;
        float compression=0,impact=0,air=0;
        for(int i=0;i<240&&!fall.grounded;i++){
            fall.step(0,0,1f/120);air+=1f/120;
            compression=Math.max(compression,fall.compression);impact=Math.max(impact,fall.landingImpact);
        }
        System.out.printf(Locale.ROOT,"3 m drop: %.3f s, compression %.3f, landing response %.3f, horizontal speed %.3f m/s%n",
            air,compression,impact,fall.speed);
    }
}
