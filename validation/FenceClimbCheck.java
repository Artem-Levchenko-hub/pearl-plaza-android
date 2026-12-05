package ru.pearl.walk;

import android.content.Context;
import android.content.res.AssetManager;
import java.io.ByteArrayInputStream;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import org.json.JSONArray;
import org.json.JSONObject;

public final class FenceClimbCheck {
    private static final float STEP=1f/120;

    private static JSONArray values(Object... entries) {
        JSONArray a=new JSONArray();
        for(Object entry:entries)a.put(entry);
        return a;
    }

    private static JSONArray box(float x0,float z0,float x1,float z1){
        return values(values(x0,z0),values(x1,z0),values(x1,z1),values(x0,z1),values(x0,z0));
    }

    private static World fixture(boolean metadata,boolean wall,boolean cheek) throws Exception {
        return fixture(metadata,wall,cheek,false);
    }

    private static World fixture(boolean metadata,boolean wall,boolean cheek,boolean kerb) throws Exception {
        JSONArray obstacles=wall?values(values(box(.045f,-1f,.055f,1f))):values();
        JSONArray raised=values(values(values(box(-.03f,-1.7f,.03f,1.7f)),.96f,false));
        if(cheek)raised.put(values(values(box(-.145f,-1.7f,.145f,1.7f)),.53f,true));
        if(kerb)raised.put(values(values(box(-.45f,-1.7f,-.18f,1.7f)),.13f,true));
        JSONObject data=new JSONObject().put("play",box(-8,-8,8,8))
                .put("spawn",values(-.73f,0)).put("yaw",Math.PI*.5)
                .put("supports",values()).put("obstacles",obstacles)
                .put("raised",raised);
        if(metadata)data.put("climbFences",values(values(0,0,-1.7f,0,1.7f,.96f,.03f)));
        byte[] json=data.toString().getBytes(StandardCharsets.UTF_8);
        return new World(new Context(){
            @Override public AssetManager getAssets(){
                return new AssetManager(){
                    @Override public InputStream open(String name){
                        need("world.json".equals(name),"Unexpected asset "+name);
                        return new ByteArrayInputStream(json);
                    }
                };
            }
        });
    }

    private static void need(boolean ok,String label){
        if(!ok)throw new AssertionError(label);
    }

    private static Runner at(World world,float x,float z,float dirX,float dirZ){
        Runner runner=new Runner(world);
        runner.x=x;runner.z=z;runner.y=world.floor(x,z);
        runner.heading=(float)Math.atan2(dirX,-dirZ);
        return runner;
    }

    private static void cross(World world,float centreX,float centreZ,float tx,float tz,String label){
        float nx=tz,nz=-tx;
        for(int side:new int[]{1,-1}){
            float dirX=side*nx,dirZ=side*nz;
            Runner runner=at(world,centreX-.75f*dirX,centreZ-.75f*dirZ,dirX,dirZ);
            float oldX=runner.x,oldZ=runner.z,peak=runner.y;
            need(runner.beginFenceClimb(dirX,dirZ,null),label+" rejected side "+side);
            for(int i=0;i<180&&runner.climb.active();i++){
                runner.step(0,0,STEP);
                peak=Math.max(peak,runner.y);
            }
            float past=(runner.x-centreX)*dirX+(runner.z-centreZ)*dirZ;
            need(!runner.climb.active()&&runner.grounded&&runner.jumps==0&&past>.34f,label+" did not land");
            need(peak>.94f&&runner.y<peak-.20f,label+" did not clear the rail");
            need(Math.hypot(runner.x-oldX,runner.z-oldZ)>1f,label+" did not cross");
            need(!runner.beginFenceClimb(dirX,dirZ,null),label+" repeated after landing");
        }
    }

    public static void main(String[] args) throws Exception {
        World world=fixture(true,false,false);
        cross(world,0,0,0,1,"Fixture");
        cross(fixture(true,false,true),0,0,0,1,"Rail with a wide support cheek");
        cross(fixture(true,false,false,true),0,0,0,1,"Rail beside a normal kerb");
        Runner stationary=at(world,-.64f,0,1,0);
        need(stationary.beginFenceClimb(0,0,null),"Facing with Space should climb");
        for(int i=0;i<70;i++)stationary.step(0,0,STEP);
        stationary.collapseAwayFrom(-1,0);
        need(!stationary.climb.active()&&stationary.fallen&&
                Math.abs(stationary.x+.64f)<.001f&&Math.abs(stationary.y)<.001f,
                "Interrupted climb kept a checked grounded position");

        Runner wrong=at(world,-.72f,0,1,0);
        need(!wrong.beginFenceClimb(.18f,1f,null),"Alongside the fence started climbing");
        wrong=at(world,-.72f,1.32f,1,0);
        need(!wrong.beginFenceClimb(1,0,null),"Too close to end of rail");
        wrong=at(world,-.72f,0,1,0);
        need(!wrong.beginFenceClimb(1,0,(x,z,r)->x>.29f),"Parked vehicle on landing");
        World blocked=fixture(true,true,false);
        need(blocked.walkable(.38f,0),"Thin-wall fixture keeps the landing free");
        wrong=at(blocked,-.72f,0,1,0);
        need(!wrong.beginFenceClimb(1,0,null),"Thin wall between the safe endpoints");

        Runner legacy=at(fixture(false,false,false),-.72f,0,1,0);
        need(!legacy.beginFenceClimb(1,0,null),"Unexpected climb without metadata");
        legacy.jump(1,0);
        need(legacy.jumps==1&&!legacy.grounded,"Ordinary jump on legacy maps");

        World baked=new World(new Context());
        if(baked.climbFences.length>0){
            cross(baked,-136.210f,509.425f,1,0,"South parking");
            cross(baked,-136.205f,517.355f,1,0,"South parking second rail");
            System.out.println("FenceClimb: "+baked.climbFences.length+" marked segments; both south rails in both directions");
        }else if(args.length!=0&&"--require-map".equals(args[0])){
            throw new AssertionError("New map is missing climbFences");
        }
        System.out.println("PASS FenceClimbCheck");
    }
}
