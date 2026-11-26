package ru.pearl.walk;

public final class RideCheck {
    static void check(boolean result,String detail){if(!result)throw new AssertionError(detail);}
    static final float DT=1f/120;
    static void atDoor(World w,Runner r,RideSystem.Vehicle v) {
        float right=v.kind.width/2+.48f;
        r.x=v.x+(float)Math.cos(v.heading)*right; r.z=v.z+(float)Math.sin(v.heading)*right;
        r.y=w.floor(r.x,r.z);
    }
    static World fixture(String obstacles)throws Exception{
        String json="{\"play\":[[-140,-700],[140,-700],[140,700],[-140,700],[-140,-700]],\"supports\":[],"+
                "\"spawn\":[0,100],\"yaw\":0,\"obstacles\":["+obstacles+"]}";
        return new World(new android.content.Context(){
            public android.content.res.AssetManager getAssets(){return new android.content.res.AssetManager(){
                public java.io.InputStream open(String name){return new java.io.ByteArrayInputStream(json.getBytes(java.nio.charset.StandardCharsets.UTF_8));}
            };}
        });
    }
    static String box(float x,float z,float w,float d){
        float a=x-w/2,b=x+w/2,c=z-d/2,e=z+d/2;
        return "[[["+a+","+c+"],["+b+","+c+"],["+b+","+e+"],["+a+","+e+"],["+a+","+c+"]]]";
    }
    static void exerciseDynamics(int i)throws Exception{
        World world=fixture(box(0,0,100,.06f));
        Runner r=new Runner(world);RideSystem fleet=new RideSystem(world);RideSystem.Vehicle v=fleet.vehicles[i];
        v.x=0;v.z=-10;v.heading=0;v.settle(world);atDoor(world,r,v);
        check(fleet.interact(r),"open mount");
        for(int t=0;t<28*120;t++)fleet.step(r,0,1,false,DT);
        check(Math.abs(v.kind.topSpeed-v.speed)<.02f,"top speed "+v.kind);
        float speed=v.speed,coastZ=v.z;
        for(int t=0;t<30;t++)fleet.step(r,0,0,false,DT);
        check(v.speed>speed*.9f&&v.speed<speed&&v.z<coastZ,"coast");
        for(int t=0;t<60;t++)fleet.step(r,1,.4f,false,DT);
        check(v.heading>.2f&&v.x>.20f&&v.steer>0,"steering");
        for(int t=0;t<500;t++)fleet.step(r,0,0,true,DT);
        check(v.speed==0,"stop");
        for(int t=0;t<120;t++)fleet.step(r,0,-1,false,DT);
        check(i==2?v.speed<-.5f:v.speed==0,"reverse only car");
        v.heading=0;v.z=8;v.x=0;v.speed=speed;
        for(int t=0;t<600;t++)fleet.step(r,0,1,false,DT);
        check(v.z>v.kind.length*.5f&&v.z<v.kind.length*.5f+1,"thin wall traversal "+v.z);
        check(fleet.fits(v,v.x,v.z,v.heading),"footprint on impact");
        float[] pose=fleet.riderPose();
        for(float value:pose)check(Float.isFinite(value),"pose finite");
        RideSystem restored=new RideSystem(world);restored.restore(fleet.snapshot(),r);
        check(restored.active==restored.vehicles[i]&&restored.active.x==v.x&&restored.active.z==v.z,"lifecycle");
        System.out.printf(java.util.Locale.ROOT,"%s top %.1f km/h, steering / brake / collision / save OK%n",v.kind,speed*3.6f);
    }
    public static void main(String[] args)throws Exception{
        World w=new World(new android.content.Context());
        for(int i=0;i<3;i++){
            Runner r=new Runner(w);
            RideSystem fleet=new RideSystem(w);
            RideSystem.Vehicle v=fleet.vehicles[i];
            check(fleet.fits(v,v.x,v.z,v.heading),"parking "+v.kind);
            atDoor(w,r,v);
            check(w.walkable(r.x,r.z),"door blocked "+v.kind);
            check(fleet.nearby(r)==v,"prompt "+v.kind);
            fleet.interact(r);
            check(fleet.active==v,"mount "+v.kind);
            for(int t=0;t<72;t++)fleet.step(r,0,1,false,DT);
            check(v.speed>.5f && v.spin!=0,"acceleration/rolling at real spawn "+v.kind);
            fleet.interact(r);
            check(fleet.active==v,"cannot exit at speed "+v.kind);
            for(int t=0;t<180;t++)fleet.step(r,0,0,true,DT);
            check(v.speed==0,"braking");
            fleet.interact(r);
            check(fleet.active==null && w.walkable(r.x,r.z) && !fleet.overlapsParked(r.x,r.z,.28f),"exit "+v.kind);
            System.out.printf("%s parking and controls OK, exit (%.2f, %.2f)%n",v.kind,r.x,r.z);
            exerciseDynamics(i);
        }
        World walls=fixture(String.join(",",box(-1.18f,100,.14f,9),box(1.18f,100,.14f,9),box(0,97.35f,5,.20f),box(0,102.65f,5,.20f)));
        Runner r=new Runner(walls);RideSystem fleet=new RideSystem(walls);RideSystem.Vehicle car=fleet.vehicles[2];
        car.x=0;car.z=100;car.heading=0;car.settle(walls);fleet.active=car;
        check(!fleet.interact(r)&&fleet.active==car,"exit through wall");
        System.out.println("Fully obstructed dismount refused");
    }
}
