package ru.pearl.walk;

import android.content.Context;

/** Exercises the shipped food-court profile and the route into the hay. */
public final class TraversalCheck {
    private static final float DT=1f/120f;

    public static void main(String[] args)throws Exception{
        Context context=new Context();
        World world=new World(context);
        FoodCourtGlass glass=world.foodCourtGlass;
        WebSwing web=new WebSwing(context,world);
        require(glass.panes.length==17,"all surveyed dining panes must load");
        for(int i=0;i<glass.panes.length;i++){
            testWindow(world,glass,web,i,false);
            testWindow(world,glass,web,i,true);
        }
        testCoastingImpact(world,glass);
        testMountedLaunch(world,glass,false);
        testMountedLaunch(world,glass,true);
        testContinuousSwing(world,web);
        testRoof(world);
        System.out.println("Traversal: window impacts, mounted exits, continuous web travel and clear roof landing passed.");
    }

    private static void testWindow(World world,FoodCourtGlass glass,WebSwing web,int index,boolean mounted){
        glass.restore(0);
        FoodCourtWindow pane=glass.panes[index];
        Runner runner=new Runner(world);
        runner.x=index==2?-65.65f:(pane.left+pane.right)*.5f;
        runner.y=FoodCourtWindow.FLOOR_Y;
        runner.z=pane.innerZ(runner.x)+(mounted?1.8f:.64f);
        runner.vz=mounted?-4.1f:-1.72f;
        if(mounted)runner.jumpMounted(0f,-1f);
        else runner.jump(0f,-1f);
        for(int i=0;i<155&&!glass.learned();i++){
            float x=runner.x,y=runner.y,z=runner.z;
            if(mounted){
                runner.stepMounted(0f,-1f,DT);
                runner.recordMountedCrossing(x,y,z);
            }else runner.step(0f,-1f,DT);
        }
        require(pane.broken(),"impact must break pane "+index);
        require(glass.learned()==(index>=2),"head clearance or unlock in pane "+index+" with mounted="+mounted);
        int state=glass.snapshot();
        glass.restore(0);
        glass.restore(state);
        require(glass.snapshot()==state,"pane and web state round trip");
        if(!glass.learned())return;
        web.control(runner,false,0f,-1f,DT);
        for(int i=0;i<22&&!web.attached();i++){
            web.control(runner,true,0f,-1f,DT);
            if(!web.attached())runner.step(0f,-1f,DT);
        }
        require(web.attached()&&web.length>=2.7f,"nearby real facade must accept the web from pane "+index);
        float vx=runner.vx,vy=runner.vy,vz=runner.vz;
        web.control(runner,false,0f,-1f,DT);
        require(!web.attached()&&runner.vx==vx&&runner.vy==vy&&runner.vz==vz,"releasing preserves momentum");
    }

    private static void testRoof(World world){
        RoofHaySite site=new RoofHaySite(world);
        require(site.ready(),"door, roof support and hay must fit the baked building");
        RoofHayLeap.Sample flight=new RoofHayLeap.Sample();
        site.leap.sample(site.leap.impactTime*.55f,flight);
        require(Math.hypot(flight.x-RoofHaySite.HAY_X,flight.z-RoofHaySite.HAY_Z)<.09f,
                "the lower descent must start above the hay crown");
        site.leap.sample(site.leap.impactTime-.001f,flight);
        require(flight.x==RoofHaySite.HAY_X&&flight.z==RoofHaySite.HAY_Z&&flight.vx==0f&&flight.vz==0f
                &&flight.pitch<-2.94f,"the final descent must be vertical and head-first at the center");
        site.leap.sample(site.leap.settleTime+.17f,flight);
        require(!flight.finished&&flight.grounded&&flight.lift<-.65f,
                "the recovery must turn beneath the top of the hay before rising");
        Runner runner=new Runner(world);
        runner.x=RoofHaySite.ENTRY_X;runner.z=RoofHaySite.DOOR_Z;
        runner.y=world.floor(runner.x,runner.z);
        require(RoofHaySite.UP.equals(site.action(runner)),"nearest entrance offers access");
        runner.x=RoofHaySite.ROOF_X;runner.z=RoofHaySite.ROOF_Z;
        runner.y=world.floorNear(runner.x,runner.z,RoofHaySite.ROOF_Y);
        require(runner.y==RoofHaySite.ROOF_Y&&RoofHaySite.DOWN.equals(site.action(runner)),"roof supports normal play");
        for(int i=0;i<250&&!RoofHaySite.LEAP.equals(site.action(runner));i++)runner.step(-.73f,0f,DT);
        require(RoofHaySite.LEAP.equals(site.action(runner)),"step to the launch");
        site.begin(runner);
        World.Contact contact=new World.Contact();
        float[] rig=new float[32];
        boolean openedArms=false,tucked=false;
        for(int i=0;i<750&&site.active();i++){
            site.step(runner,DT);
            if(site.leapAge()>=0f)require(!world.contactHeight(runner.x,runner.z,Runner.RADIUS,
                    runner.y+.01f,runner.y,runner.y+Runner.STANDING_HEIGHT,contact),"clear dive path");
            if(site.active()&&!runner.grounded){
                site.applyPose(rig);
                if(site.leapAge()>1f&&site.leapAge()<2.6f&&rig[18]-rig[22]>2f)openedArms=true;
                if(site.leapAge()>2.8f&&site.visualPitch()<-2f&&rig[17]>.75f)tucked=true;
            }
        }
        require(openedArms&&tucked,"the fall must open the arms and then tuck before settling");
        require(!site.active()&&runner.grounded&&runner.x==RoofHaySite.HAY_X&&runner.z==RoofHaySite.HAY_Z
                &&runner.y==site.hayFloor,"grounded inside hay with controls restored");
    }

    private static void testContinuousSwing(World world,WebSwing web){
        Runner runner=new Runner(world);
        runner.x=-125f;runner.z=479f;runner.y=world.floorNear(runner.x,runner.z,0f);
        runner.heading=(float)(Math.PI*.5);
        web.control(runner,false,1f,0f,DT);
        int transfers=0;
        float highest=runner.y;
        for(int i=0;i<960;i++){
            boolean swinging=web.attached()&&!runner.grounded;
            float ax=web.anchorX,az=web.anchorZ,x=runner.x,y=runner.y,z=runner.z;
            float vx=runner.vx,vy=runner.vy,vz=runner.vz;
            web.control(runner,true,1f,0f,DT);
            if(swinging&&web.attached()&&(ax!=web.anchorX||az!=web.anchorZ)){
                transfers++;
                require(x==runner.x&&y==runner.y&&z==runner.z&&vx==runner.vx&&vy==runner.vy&&vz==runner.vz,
                        "changing anchors must keep position and momentum at the handoff");
            }
            web.steer(runner,1f,0f,DT);
            runner.stepOnFoot(1f,0f,0f,1f,DT);
            web.finishStep(runner,DT);
            highest=Math.max(highest,runner.y);
        }
        require(transfers>=2&&runner.x>-68f&&highest>3f,"one hold must carry the runner along the promenade");
        web.control(runner,false,1f,0f,DT);
    }

    private static void testCoastingImpact(World world,FoodCourtGlass glass){
        for(float speed:new float[]{2.90f,3.30f}){
            glass.restore(0);
            Runner runner=new Runner(world);
            runner.x=-58f;runner.z=381f;runner.y=FoodCourtWindow.FLOOR_Y;runner.vz=-speed;
            runner.jump();
            for(int i=0;i<130&&!glass.learned();i++)runner.step(0f,0f,DT);
            require(glass.panes[6].broken(),"coasting must break the glass after releasing the stick");
            if(speed<3f)require(glass.learned(),"a coasting jump below the lintel must cross the pane");
        }
    }

    private static void testMountedLaunch(World world,FoodCourtGlass glass,boolean atRest)throws Exception{
        glass.restore(0);
        RideSystem rides=new RideSystem(world);
        WaterSystem water=new WaterSystem(world,world.waterData,rides::overlapsVehicles);
        NpcSystem cast=new NpcSystem(new NpcSystem.Environment(){
            @Override public float floor(float x,float z){return world.floorNear(x,z,FoodCourtWindow.FLOOR_Y);}
            @Override public boolean canOccupy(float x,float z,float radius,float y){return world.walkable(x,z,y);}
            @Override public boolean lineClear(float x,float y,float z,float tx,float ty,float tz){return true;}
        });
        MarkEncounter mark=new MarkEncounter(cast);
        Runner rider=new Runner(world);
        rider.x=-58f;rider.z=383.8f;rider.y=FoodCourtWindow.FLOOR_Y;rider.heading=0f;
        mark.stageForHandoff(rider.x,rider.z,rider.heading);
        require(mark.mount(rider,rides,water),"Mark mounts on the dining deck");
        // Test the gallop phase recorded on Android and the settled nose contact.
        for(int i=0;i<180;i++){
            mark.stepRiding(rider,rides,water,0f,-1f,DT);
            if(!atRest&&rider.z<379.95f)break;
        }
        require(rider.z<380f&&rider.grounded&&!glass.learned(),"intact window stops the mounted run");
        rider.jumpMounted(0f,-1f);
        for(int i=0;i<150&&!glass.learned();i++){
            float x=rider.x,y=rider.y,z=rider.z;
            mark.stepRiding(rider,rides,water,0f,-1f,DT);
            rider.recordMountedCrossing(x,y,z);
        }
        require(glass.learned()&&rider.foodCourtDeparture&&mark.riding()
                &&mark.actor().z==rider.z,"a blocked leading probe must let the combined jump rise and exit");
    }

    private static void require(boolean value,String error){
        if(!value)throw new AssertionError(error);
    }
}
