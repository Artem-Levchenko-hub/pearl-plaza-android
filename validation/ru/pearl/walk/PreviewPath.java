package ru.pearl.walk;
import java.util.Locale;
public class PreviewPath {
    public static void main(String[] args)throws Exception{
        World w=new World(new android.content.Context());
        Runner r=new Runner(w);float yaw=w.spawnYaw;
        for(int frame=0;frame<225;frame++){
            if(frame==56)r.jump();
            float input=frame<184?1:0;
            for(int sub=0;sub<5;sub++)r.step(input*(float)Math.sin(yaw),-input*(float)Math.cos(yaw),1f/125);
            System.out.printf(Locale.ROOT,"%.5f,%.5f,%.5f,%.5f,%.5f,%.5f,%.5f,%.5f%n",
                  r.x,r.z,r.y,r.heading,r.phase,r.stride,r.tip,r.compression+(r.grounded?0:.48f));
        }
    }
}
