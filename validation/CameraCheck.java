package ru.pearl.walk;

import java.util.Locale;

/** Chase camera regressions against the baked mall and an exterior wall. */
public final class CameraCheck {
    private static void require(boolean ok,String detail){if(!ok)throw new AssertionError(detail);}

    private static float floor(World world,float x,float z,float y){
        return world.interiorAt(x,z)?world.floorNear(x,z,y):GroundRelief.height(x,z);
    }

    private static void frame(ChaseCamera camera,World world,float x,float y,float z,
                              double yaw,double pitch,float desired){
        float plane=(float)Math.cos(pitch);
        camera.place(world::solidAt,(ex,ez)->floor(world,ex,ez,y),x,y+1.10f,z,
                -(float)Math.sin(yaw)*plane,(float)Math.sin(pitch),(float)Math.cos(yaw)*plane,desired,1f/60);
        require(camera.eyeY>=floor(world,camera.eyeX,camera.eyeZ,y)+.249f,"eye under floor");
        require(!world.solidAt(camera.eyeX,camera.eyeZ,ChaseCamera.RADIUS,camera.eyeY),"final eye crosses a surface");
        for(int i=1;i<=100;i++){
            float t=i/100f;
            require(!world.solidAt(x+(camera.eyeX-x)*t,z+(camera.eyeZ-z)*t,ChaseCamera.RADIUS,
                    camera.targetY+(camera.eyeY-camera.targetY)*t),"camera ray crosses a surface at fraction "+t);
        }
    }

    private static void foodCourt(World world,float z){
        float x=-48,y=10.2f;
        require(world.walkable(x,z,y),"food court regression pose is valid");
        ChaseCamera camera=new ChaseCamera();
        frame(camera,world,x,y,z,Math.PI,.035,3.85f);
        float clip=camera.distance;
        require(clip<.24f&&camera.actorCoverage(x,z)==0,"close glass hides the actor");
        frame(camera,world,x,y,z,0,.035,3.85f);
        require(camera.distance>clip && camera.distance<.60f,"distance recovers from the glass smoothly");
        boolean partial=false;
        for(int tick=0;tick<120;tick++){
            float previous=camera.distance;
            frame(camera,world,x,y,z,0,.035,3.85f);
            require(camera.distance>=previous,"camera recovery is monotonic");
            float visibility=camera.actorCoverage(x,z);
            partial|=visibility>0&&visibility<1;
        }
        require(camera.distance>3.849f && camera.actorCoverage(x,z)==1 && partial,"full actor returns through the fade");
        frame(camera,world,x,y,z,0,.035,.88f);
        require(camera.distance==.88f && camera.actorCoverage(x,z)==1,"free 0.88 m portrait keeps the actor fully visible");
        frame(camera,world,x,y,z,Math.PI,.035,3.85f);
        require(Math.abs(camera.distance-clip)<.001f,"shortens in one frame when looking towards the glass again");
        for(int tick=1;tick<=120;tick++){
            double yaw=Math.PI*(1-tick/120.);
            frame(camera,world,x,y,z,yaw,.035,3.85f);
        }
        require(camera.actorCoverage(x,z)==1,"actor returns through a continuous orbit too");
        System.out.printf(Locale.ROOT,"Food court %.2f: clear eye at %.3f m towards glass, safe return to 3.85 m and portrait zoom%n",z,clip);
    }

    public static void main(String[] args)throws Exception{
        World world=new World(new android.content.Context());
        foodCourt(world,379.56f);
        foodCourt(world,379.52f);

        ChaseCamera camera=new ChaseCamera();
        require(world.walkable(-75,411.24f,0),"shopfront regression pose is valid");
        frame(camera,world,-75,0,411.24f,Math.PI,.035,3.85f);
        require(camera.distance<.60f,"plaza shopfront limits camera");
        camera=new ChaseCamera();
        require(world.walkable(-470,433.25f,0),"district wall regression pose is valid");
        frame(camera,world,-470,0,433.25f,0,.035,3.85f);
        require(camera.distance<1.25f,"exterior wall limits camera");
        camera=new ChaseCamera();
        float rampY=world.floorNear(-51.6f,433.8f,2.8f);
        require(rampY>2.6f&&rampY<3,"stair test stands on actual rising flight");
        frame(camera,world,-51.6f,rampY,433.8f,-Math.PI/2,.035,3.85f);
        require(camera.distance<1.05f,"stair rail limits camera at the resolved height");
        System.out.println("Shopfront, exterior wall and mall stair camera paths stay clear");
    }
}
