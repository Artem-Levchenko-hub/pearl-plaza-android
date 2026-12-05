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
        return fixture(obstacles,"","");
    }
    static World fixture(String obstacles,String raised,String vehicles)throws Exception{
        return fixture(obstacles,raised,vehicles,"");
    }
    private static World fixture(String obstacles,String raised,String vehicles,String breakables)throws Exception{
        String json="{\"play\":[[-140,-700],[140,-700],[140,700],[-140,700],[-140,-700]],\"supports\":[],"+
                "\"spawn\":[0,100],\"yaw\":0,\"obstacles\":["+obstacles+"],\"raised\":["+raised+
                "],\"vehicles\":["+vehicles+"],\"breakables\":["+breakables+"]}";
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
        check(v.speed<-.5f&&v.speed>=-v.kind.reverseSpeed,"reverse on "+v.kind);
        for(int t=0;t<120;t++)fleet.step(r,0,0,true,DT);
        for(int t=0;t<120;t++)fleet.step(r,0,-1,false,DT);
        check(v.speed<-.5f,"rear stick reverses "+v.kind);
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

    private static void safeStep(RideSystem rides,Runner r,float steer,float stick,boolean brake){
        RideSystem.Vehicle v=rides.active;
        float x=v.x,z=v.z;
        rides.step(r,steer,stick,brake,DT);
        check(rides.fits(v,v.x,v.z,v.heading),v.kind+" footprint intersects an obstacle");
        check(Math.hypot(v.x-x,v.z-z)<1.17f*v.kind.topSpeed*DT+.005f && r.x==v.x && r.z==v.z && r.y==v.y,
                v.kind+" or rider jumped between steps");
    }

    private static void bicycleWalls()throws Exception{
        World w=fixture(String.join(",",box(0,100,8,.08f),box(0,106.6f,8,.08f)));
        Runner r=new Runner(w);
        RideSystem rides=new RideSystem(w);
        RideSystem.Vehicle bike=rides.vehicles[0];
        bike.x=0;bike.z=104;bike.heading=0;bike.settle(w);
        atDoor(w,r,bike);
        check(rides.interact(r)&&rides.active==bike,"bicycle fixture mount");
        for(int i=0;i<480;i++)safeStep(rides,r,0,1,false);
        float front=bike.z, crank=bike.pedal, frontSpin=bike.spin;
        check(bike.speed==0 && front>100.9f && front<101.2f,"reached front wall under power");
        for(int i=0;i<60;i++){
            safeStep(rides,r,0,-1,true);
            safeStep(rides,r,0,0,true);
        }
        check(bike.z==front&&bike.speed==0,"brake and both buttons hold the bicycle at rest");
        float reverseDistance=0, reverseSpin=0;
        for(int i=0;i<950;i++){
            float oldZ=bike.z, oldSpin=bike.spin;
            safeStep(rides,r,0,-1,false);
            check(bike.speed>=-.851f && bike.speed<=0,"slow reverse only");
            reverseDistance+=bike.z-oldZ;
            reverseSpin+=(float)Math.IEEEremainder(bike.spin-oldSpin,2*Math.PI);
        }
        check(bike.z>105.3f&&bike.z<105.7f&&bike.speed==0,"rear wall holds bicycle at "+bike.z);
        check(bike.pedal==crank && Math.abs(reverseSpin-reverseDistance/bike.kind.wheelRadius)<.01f
                && bike.spin!=frontSpin,"reverse rolls wheels without rotating the crank");

        for(int i=0;i<650;i++)safeStep(rides,r,0,1,false);
        check(bike.z<101.2f&&bike.speed==0 && bike.pedal!=crank,"forward pedals work after backing up");
        for(int i=0;i<280;i++)safeStep(rides,r,1,-1,false);
        check(bike.z>front+1.0f && bike.heading<-.35f && bike.steer>.55f,"back away and turn while steering is held");
        check(bike.backBlend>.95f && Math.min(rides.riderPose()[1],rides.riderPose()[5])<.12f,
                "backing rider keeps a shoe on the ground");
        float brakeZ=bike.z;
        for(int i=0;i<80;i++)safeStep(rides,r,0,-1,true);
        check(bike.speed==0&&Math.abs(bike.z-brakeZ)<.10f,"Brake overrides a held Back button");
        for(int i=0;i<24;i++)safeStep(rides,r,0,-1,false);
        float speed=bike.speed;
        safeStep(rides,r,0,0,false);
        check(speed<bike.speed&&bike.speed<0,"releasing Back brakes reverse motion");
        for(int i=0;i<120;i++)safeStep(rides,r,0,0,true);
        check(bike.speed==0,"brake brings reverse speed to zero");
        check(rides.interact(r)&&rides.active==null && w.walkable(r.x,r.z,r.y)
                && Math.abs(r.y-w.floor(r.x,r.z))<.001 && !rides.overlapsParked(r.x,r.z,.28f),"supported bicycle exit");
        System.out.printf(java.util.Locale.ROOT,"Bicycle front wall -> back %.2f m -> rear wall, wheel %.2f rad, turn and safe exit OK%n",
                reverseDistance,reverseSpin);
    }

    private static void bakedWall(World world){
        Runner r=new Runner(world);
        RideSystem rides=new RideSystem(world);
        RideSystem.Vehicle bike=rides.vehicles[0];
        bike.x=-26;bike.z=469;bike.heading=0;bike.settle(world);
        atDoor(world,r,bike);
        check(rides.interact(r)&&rides.active==bike,"mount beside the real south facade");
        for(int i=0;i<480;i++)safeStep(rides,r,0,1,false);
        float hit=bike.z;
        check(hit>466.2f&&hit<466.5f&&bike.speed==0&&!rides.fits(bike,bike.x,bike.z-.05f,bike.heading),
                "front wheel reaches the baked south facade");
        for(int i=0;i<280;i++)safeStep(rides,r,1,-1,false);
        check(bike.z-hit>1.2f&&bike.heading<-.35f,"turn away from the baked facade");
        for(int i=0;i<120;i++)safeStep(rides,r,0,0,true);
        check(rides.interact(r)&&rides.active==null&&world.walkable(r.x,r.z,r.y),"safe exit near baked facade");
        System.out.printf(java.util.Locale.ROOT,"Baked south facade at z=%.3f: bicycle stops, reverses with steering and exits safely%n",hit);
    }

    private static void bicycleDirectionAndNarrowGap()throws Exception{
        World w=fixture("");
        Runner r=new Runner(w);
        RideSystem rides=new RideSystem(w);
        RideSystem.Vehicle bike=rides.vehicles[0];
        bike.x=0;bike.z=100;bike.heading=0;bike.settle(w);rides.active=bike;
        for(int i=0;i<120;i++)safeStep(rides,r,0,1,false);
        boolean stopped=false;
        for(int i=0;i<120;i++){
            safeStep(rides,r,0,-1,false);
            stopped|=bike.speed==0;
            check(bike.speed>=0||stopped,"forward to reverse must spend a substep stopped");
        }
        check(bike.speed<-.8f,"accelerated backwards after stopping");
        stopped=false;
        for(int i=0;i<120;i++){
            safeStep(rides,r,0,1,false);
            stopped|=bike.speed==0;
            check(bike.speed<=0||stopped,"reverse to forward must spend a substep stopped");
        }
        check(bike.speed>1,"accelerated forwards after stopping");

        w=fixture(String.join(",",box(0,100,4,.08f),box(-.405f,104,.046f,8),box(.405f,104,.046f,8)));
        r=new Runner(w);rides=new RideSystem(w);bike=rides.vehicles[0];
        bike.x=0;bike.z=101.11f;bike.heading=0;bike.settle(w);rides.active=bike;
        float nearWall=bike.z;
        for(int i=0;i<220;i++)safeStep(rides,r,1,-1,false);
        check(bike.z>nearWall+1.1f && Math.abs(bike.heading)<.09f,"straight fallback in a tight gap");
        System.out.println("Bicycle direction changes stop first, and the tight-gap retreat uses the full footprint");
    }

    private static void singleStickDirections()throws Exception{
        World w=fixture("");
        Runner r=new Runner(w);
        for(RideSystem.Kind kind:new RideSystem.Kind[]{RideSystem.Kind.BICYCLE,RideSystem.Kind.SCOOTER,RideSystem.Kind.CAR}){
            RideSystem rides=new RideSystem(w);
            RideSystem.Vehicle v=rides.vehicles[kind.ordinal()];
            v.x=0;v.z=112;v.heading=0;v.settle(w);rides.active=v;
            for(int i=0;i<120;i++)safeStep(rides,r,.35f,.8f,false);
            check(v.speed>.6f&&v.heading>.05f,kind+" accelerates and steers with the same stick");
            boolean zero=false;
            for(int i=0;i<240;i++){
                safeStep(rides,r,0,-1,false);
                zero|=v.speed==0;
                check(v.speed>=0||zero,kind+" forward to back skips the zero-speed substep");
            }
            check(v.speed<-.5f && v.speed>=-kind.reverseSpeed,kind+" reverses from the same stick after stopping");
            float speed=v.speed;
            safeStep(rides,r,0,0,false);
            check(v.speed>speed && v.speed<0,kind+" releasing the stick slows reverse");
            for(int i=0;i<120;i++)safeStep(rides,r,0,1,true);
            check(v.speed==0,kind+" keyboard brake overrides acceleration");
            float z=v.z;
            for(int i=0;i<45;i++)safeStep(rides,r,0,0,true);
            check(v.z==z && v.speed==0,kind+" conflicting directions hold the brake");
            for(int i=0;i<75;i++)safeStep(rides,r,0,-1,false);
            zero=false;
            for(int i=0;i<200;i++){
                safeStep(rides,r,0,1,false);
                zero|=v.speed==0;
                check(v.speed<=0||zero,kind+" back to forward skips the zero-speed substep");
            }
            check(v.speed>.6f,kind+" drive resumes after direction change");
        }
        System.out.println("All road rides: same-stick acceleration, steering, braking and both direction changes passed.");
    }

    private static void constrainedRetreat(RideSystem.Kind kind)throws Exception{
        // Room to roll straight, too little room for a full-lock turn.
        float side=kind==RideSystem.Kind.CAR?1.035f:.359f;
        World w=fixture(String.join(",",box(0,100,6,.08f),box(0,112,6,.08f),
                box(-side,106,.06f,12),box(side,106,.06f,12)));
        Runner r=new Runner(w);
        RideSystem rides=new RideSystem(w);
        RideSystem.Vehicle v=rides.vehicles[kind.ordinal()];
        v.x=0;v.z=106;v.heading=0;v.settle(w);
        check(rides.fits(v,v.x,v.z,v.heading),kind+" starts clear in the narrow bay");
        rides.active=v;
        for(int i=0;i<720;i++)safeStep(rides,r,0,1,false);
        float front=v.z;
        check(v.speed==0 && !rides.fits(v,v.x,front-.08f,v.heading),kind+" reaches the front wall");
        for(int i=0;i<240;i++)safeStep(rides,r,1,-1,false);
        check(v.z-front>1.2f && Math.abs(v.heading)<.13f,kind+" reverses with full steering in the narrow bay");
        for(int i=0;i<1640;i++)safeStep(rides,r,0,-1,false);
        check(v.speed==0 && !rides.fits(v,v.x,v.z+.10f,v.heading),kind+" reaches the rear wall");
        float rear=v.z;
        for(int i=0;i<360;i++)safeStep(rides,r,-1,1,false);
        check(rear-v.z>(rear-front)*.60f,kind+" drives away from the rear wall");
        System.out.printf(java.util.Locale.ROOT,"%s narrow bay: front wall %.3f, rear wall %.3f, retreat both ways OK%n",kind,front,rear);
    }

    private static void parkedFleet()throws Exception{
        World w=fixture("");
        Runner r=new Runner(w);
        for(RideSystem.Kind kind:new RideSystem.Kind[]{RideSystem.Kind.BICYCLE,RideSystem.Kind.SCOOTER,RideSystem.Kind.CAR}){
            for(float direction:new float[]{1,-1}){
                RideSystem rides=new RideSystem(w);
                RideSystem.Vehicle v=rides.vehicles[kind.ordinal()];
                RideSystem.Vehicle other=rides.vehicles[kind==RideSystem.Kind.CAR?1:2];
                other.x=0;other.z=100;other.heading=0;other.settle(w);
                v.x=0;v.z=100+direction*6;v.heading=0;v.settle(w);rides.active=v;
                float bodyGap=(v.model.length+other.model.length)*.5f,closest=Float.POSITIVE_INFINITY;
                for(int i=0;i<1100&&other.groundSpeed()==0;i++){
                    safeStep(rides,r,0,direction,false);
                    closest=Math.min(closest,direction*(v.z-other.z));
                }
                check(closest>=bodyGap&&closest<bodyGap+.14f,kind+" safely contacts parked "+other.kind);
                for(int i=0;i<240;i++){
                    safeStep(rides,r,0,0,true);
                    check(rides.fits(other,other.x,other.z,other.heading),"parked footprint stays clear");
                }
                float stoppedGap=direction*(v.z-other.z);
                for(int i=0;i<240;i++)safeStep(rides,r,0,-direction,false);
                check(direction*(v.z-other.z)>stoppedGap+1.1f,kind+" drives away from contact");
            }
        }
        System.out.println("All vehicles: contact at both ends of parked traffic and drive away without overlap");
    }

    private static void legacyRestore()throws Exception{
        World w=fixture("");
        RideSystem rides=new RideSystem(w);
        Runner r=new Runner(w);
        // 0.5.1 permitted this parallel 1.20 m gap. The new car mirror clearance is 1.215 m.
        float[] legacy={2,12,104,.25f,1.20f,100,0,0,100,0};
        rides.restore(legacy,r);
        RideSystem.Vehicle bike=rides.vehicles[0],scooter=rides.vehicles[1],car=rides.vehicles[2];
        check(rides.active==car && car.x==0 && car.z==100 && r.x==car.x && r.z==car.z,
                "legacy side clearance keeps the saved driver in the car");
        check(bike.x==12 && bike.z==104 && bike.heading==.25f,"unrelated parked bicycle keeps its saved pose");
        check(scooter.x>1.20f && scooter.x<1.27f && scooter.z==100 && scooter.heading==0,
                "only the conflicting scooter gets a small sideways shift");
        for(RideSystem.Vehicle v:rides.vehicles)
            check(rides.fits(v,v.x,v.z,v.heading),"restored fleet clearance "+v.kind);
        float[] migrated=rides.snapshot();
        RideSystem reload=new RideSystem(w);
        reload.restore(migrated,new Runner(w));
        check(java.util.Arrays.equals(reload.snapshot(),migrated),"valid migrated positions round-trip exactly");
        check(rides.interact(r)&&rides.active==null&&w.walkable(r.x,r.z,r.y)&&!rides.overlapsParked(r.x,r.z,.28f),
                "legacy driver can leave the restored car");
        System.out.println("0.5.1 side clearance: active seat and unrelated parking preserved, exact new round-trip and safe exit");
    }

    private static void restoreOnFoot()throws Exception{
        World w=fixture(box(0,100,3,7));
        RideSystem rides=new RideSystem(w);
        Runner r=new Runner(w);
        float[] blocked={2,12,104,.25f,8,100,0,0,100,0};
        rides.restore(blocked,r);
        RideSystem.Vehicle bike=rides.vehicles[0],scooter=rides.vehicles[1],car=rides.vehicles[2];
        check(rides.active==null&&w.walkable(r.x,r.z,r.y)&&!rides.overlapsParked(r.x,r.z,.28f),
                "unrestorable seat leaves the walker outside the obstruction");
        check(bike.x==12 && bike.z==104 && scooter.x==8 && scooter.z==100,
                "only the vehicle in the obstruction needs a new position");
        check(rides.fits(car,car.x,car.z,car.heading),"obstructed car returns to clear parking");

        RideSystem parked=new RideSystem(w);
        Runner walking=new Runner(w);
        RideSystem.Vehicle defaultCar=parked.vehicles[2];
        walking.x=defaultCar.x;walking.z=defaultCar.z;walking.y=defaultCar.y;
        parked.restore(null,walking);
        check(w.walkable(walking.x,walking.z,walking.y)&&!parked.overlapsParked(walking.x,walking.z,.28f),
                "missing ride state cannot strand the restored walker in a parked car");
        System.out.println("Unavailable saved seat and missing ride state recover safely on foot");
    }

    private static void bakedRestore(World w){
        Runner original=new Runner(w);
        RideSystem before=new RideSystem(w);
        RideSystem.Vehicle car=before.vehicles[2];
        atDoor(w,original,car);
        check(before.interact(original)&&before.active==car,"mount before saving on the baked map");
        float[] saved=before.snapshot();

        Runner restored=new Runner(w);
        RideSystem rides=new RideSystem(w);
        rides.restore(saved,restored);
        RideSystem.Vehicle mounted=rides.vehicles[2];
        check(rides.active==mounted&&java.util.Arrays.equals(saved,rides.snapshot()),"exact baked-map save restoration");
        float startZ=mounted.z;
        for(int i=0;i<36;i++)safeStep(rides,restored,0,1,false);
        check(mounted.z<startZ-.10f,"restored car drives on the baked map");
        for(int i=0;i<80;i++)safeStep(rides,restored,0,0,true);
        check(rides.interact(restored)&&rides.active==null&&w.walkable(restored.x,restored.z,restored.y),
                "restored car exits safely on the baked map");
        float x=restored.x,z=restored.z,away=x<mounted.x?-1:1;
        for(int i=0;i<36;i++){
            float oldX=restored.x,oldZ=restored.z;
            restored.step(away,0,DT);
            rides.guardWalker(restored,oldX,oldZ);
            check(!rides.overlapsParked(restored.x,restored.z,.28f),"restored walker stays clear of the fleet");
        }
        check(Math.hypot(restored.x-x,restored.z-z)>.06f,"walking resumes after the restored car exit");
        System.out.println("Baked map: restore -> drive -> brake -> safe exit -> walk OK");
    }

    private static void scooterPose()throws Exception{
        World w=fixture("");
        Runner r=new Runner(w);
        RideSystem rides=new RideSystem(w);
        RideSystem.Vehicle scooter=rides.vehicles[1];
        scooter.x=0;scooter.z=100;scooter.heading=0;scooter.settle(w);rides.active=scooter;

        float[] rig=rides.riderPose();
        float sole=FootPlacement.sole(0), deck=.1625f+sole;
        check(Math.abs(rig[1]-sole)<.001f&&Math.abs(rig[5]-deck)<.001f,"stationary scooter has a planted shoe");
        for(float steer:new float[]{-.56f,0,.56f}){
            scooter.steer=steer;
            rig=rides.riderPose();
            for(int i=0;i<2;i++){
                float side=i==0?1:-1;
                double s=Math.sin(steer),c=Math.cos(steer);
                int arm=16+i*4;
                check(Math.abs(rig[arm]-(.21f*side*c-.035f*s))<.001 && Math.abs(rig[arm+1]-1.16f)<.001
                        && Math.abs(rig[arm+2]-(-.425f+.21f*side*s+.035f*c))<.001,
                        "scooter palms follow the steered grips");
            }
        }
        scooter.steer=0;
        boolean contact=false, swing=false;
        for(int i=0;i<360;i++){
            safeStep(rides,r,0,1,false);
            rig=rides.riderPose();
            contact|=Math.abs(rig[1]-sole)<.009f;
            swing|=rig[1]-sole>.10f;
            check(Math.abs(rig[5]-deck)<.001f&&rig[1]>=sole-.001f,"scooter stance shoe stays on deck");
        }
        check(contact&&swing,"scooter kick cycles through contact and swing");
        check(scooter.speed>1&&Math.abs(rig[1]-deck)<.001f&&Math.abs(rig[5]-deck)<.001f,
                "both scooter shoes stay on the deck under electric power");
        for(int i=0;i<48;i++)safeStep(rides,r,0,0,false);
        rig=rides.riderPose();
        check(scooter.speed>1&&Math.abs(rig[1]-deck)<.001f&&Math.abs(rig[5]-deck)<.001f,
                "both scooter shoes return to the deck when coasting");
        for(int i=0;i<240;i++)safeStep(rides,r,0,-1,false);
        rig=rides.riderPose();
        check(scooter.speed<-.5f&&scooter.backBlend>.95f&&Math.min(rig[1],rig[5])<sole+.006f,
                "scooter backs up with alternating grounded shoes");
        System.out.println("Scooter grip tracking, kick and reverse ground contacts, and two deck shoes while coasting OK");
    }

    private static void bicyclePose()throws Exception{
        World w=fixture("");
        RideSystem rides=new RideSystem(w);
        RideSystem.Vehicle bike=rides.vehicles[0];rides.active=bike;
        bike.pedal=(float)Math.PI*.5f;
        for(float steer:new float[]{-.64f,0,.64f}){
            bike.steer=steer;
            float[] rig=rides.riderPose();
            for(int i=0;i<2;i++){
                float side=i==0?1:-1;
                double cos=Math.cos(steer),sin=Math.sin(steer),uy=Math.cos(.28),uz=Math.sin(.28);
                double x=side*.25,y=.366,z=-.04,along=uy*y+uz*z;
                double gripX=x*cos+(y*uz-z*uy)*sin;
                double gripY=.65+y*cos-x*uz*sin+uy*along*(1-cos);
                double gripZ=-.42+z*cos+x*uy*sin+uz*along*(1-cos);
                int arm=16+i*4,leg=i*4;
                check(Math.abs(rig[arm]-gripX)<.001 && Math.abs(rig[arm+1]-gripY)<.001
                        && Math.abs(rig[arm+2]-gripZ)<.001,"palm follows the fixed steering axis");
                check(Math.abs(rig[leg+1]-FootPlacement.sole(0)-.3365f)<.001
                        && Math.abs(rig[leg+2]-.06f-(-.09f-side*.16f))<.001,"shoe lies flat on quarter-turn pedal");
            }
        }
        System.out.println("Bicycle palms align with the steered grips, and quarter-turn soles align with level platforms");
    }

    private static void mappedCurb(World w){
        RideSystem rides=new RideSystem(w);
        RideSystem.Vehicle bike=rides.vehicles[0];
        Runner r=new Runner(w);
        bike.x=-41.7f;bike.z=500;bike.heading=(float)Math.PI*.5f;bike.settle(w);
        rides.active=bike;
        check(w.floor(-40.56f,500)<.025f&&w.floor(-39.95f,500)>.10f,"real forecourt curb");
        for(int i=0;i<360&&bike.x<=-39.6f;i++)safeStep(rides,r,0,.45f,false);
        check(bike.x>-39.6f&&bike.y>.10f,"bicycle climbs the baked 11 cm curb, x="+bike.x);
        for(int i=0;i<580;i++)safeStep(rides,r,0,-1,false);
        check(bike.x<-41.2f&&bike.y<.025f,"bicycle comes back down the same curb using rear stick");
    }

    private static String raised(String shape,float height,boolean driveOver){
        return "["+shape+","+height+","+driveOver+"]";
    }

    private static void startCar(RideSystem fleet,RideSystem.Vehicle car,float x,float z,float heading){
        car.x=x;car.z=z;car.heading=heading;car.stop();car.settle(fleet.world);
        check(fleet.fits(car,x,z,heading),"car starts on a supported footprint");
        fleet.active=car;
    }

    private static void mappedCarObstacles(World world){
        RideSystem rides=new RideSystem(world);
        RideSystem.Vehicle car=rides.vehicles[2];
        Runner runner=new Runner(world);
        startCar(rides,car,-70.788f,486f,0);
        float rise=0,bank=0;
        for(int i=0;i<960&&car.z>476.5f;i++){
            safeStep(rides,runner,0,.32f,false);
            rise=Math.max(rise,car.ground.frontRight);
            bank=Math.max(bank,Math.abs(car.crossfall));
        }
        check(car.z<=476.5f&&rise>.32f&&bank>.09f,"car crosses a 33 cm obstacle of the shipped forecourt");

        World.Contact clearance=new World.Contact();
        for(float[] point:new float[][]{{-59.7f,484.5f},{-43,484.5f},{-61,493},{-41,493}}){
            float floor=world.floor(point[0],point[1]);
            check(!world.contactHeight(point[0],point[1],.14f,floor+.35f,floor,floor+1.45f,clearance),
                    "The forecourt crossing is still blocked at "+point[0]+", "+point[1]);
        }
        System.out.println("33 cm forecourt obstacle and both unblocked forecourt crossings verified on the baked map.");
    }

    private static void carObstacles()throws Exception{
        World w=fixture("",raised(box(0,99,10,6),.33f,true),"");
        RideSystem rides=new RideSystem(w);
        Runner r=new Runner(w);
        RideSystem.Vehicle car=rides.vehicles[2];
        startCar(rides,car,0,107,0);
        boolean climbed=false,restoredOnStep=false;
        for(int i=0;i<1100&&car.z>92;i++){
            safeStep(rides,r,0,.38f,false);
            climbed|=car.y>.32f;
            if(!restoredOnStep&&car.grade>.10f){
                RideSystem loaded=new RideSystem(w);
                loaded.restore(rides.snapshot(),new Runner(w));
                check(loaded.active!=null&&loaded.active.x==car.x&&loaded.active.z==car.z
                        &&Math.abs(loaded.active.y-car.y)<.005f,"restore while the front axle is on the ledge");
                restoredOnStep=true;
            }
        }
        check(car.z<=92&&car.y<.01f&&climbed&&restoredOnStep,"car climbs then descends a 33 cm ledge, z="+car.z);
        for(int i=0;i<1250&&car.z<107;i++)safeStep(rides,r,0,-1,false);
        check(car.z>=107&&car.y<.01f,"car can use the same ledge in reverse");

        w=fixture("",raised(box(.79f,100,.46f,1.5f),.29f,true),"");
        rides=new RideSystem(w);r=new Runner(w);car=rides.vehicles[2];
        startCar(rides,car,0,105,0);
        float bank=0,oneWheelRise=0;
        for(int i=0;i<760&&car.z>95;i++){
            safeStep(rides,r,0,.34f,false);
            bank=Math.max(bank,car.crossfall);
            oneWheelRise=Math.max(oneWheelRise,car.y);
        }
        check(car.z<=95&&bank>.075f&&oneWheelRise>.055f,"one wheel climbs a block and banks the car");

        for(String obstacle:new String[]{raised(box(0,100,10,.7f),.24f,false),raised(box(0,100,10,1),.62f,true)}){
            w=fixture("",obstacle,"");rides=new RideSystem(w);r=new Runner(w);car=rides.vehicles[2];
            startCar(rides,car,0,107,0);
            car.speed=20;
            for(int i=0;i<190;i++)safeStep(rides,r,0,1,false);
            check(car.z>102&&car.speed==0&&car.y<.01f,"fence and high wall still stop the swept car");
        }
        System.out.println("Car crosses a 33 cm ledge both ways, restores on the step, banks on one wheel and stops at barriers.");

        w=fixture("",raised(box(0,100,10,5),.43f,true),"[5,\"suv\",0,10,107,0],[6,\"sports_car\",0,-10,107,0]");
        rides=new RideSystem(w);r=new Runner(w);car=rides.vehicles[3];
        startCar(rides,car,0,107,0);
        for(int i=0;i<1000&&car.z>95;i++)safeStep(rides,r,0,.45f,false);
        check(car.z<=95&&car.y<.01f,"SUV crosses a 43 cm ledge");
        startCar(rides,car,10,107,0);
        car=rides.vehicles[4];
        startCar(rides,car,0,107,0);
        for(int i=0;i<460;i++)safeStep(rides,r,0,.45f,false);
        check(car.z>102&&car.speed==0&&car.y<.01f,"sports car stops on an obstacle above its clearance");
    }

    private static float[] carOutline(RideSystem.Model model)throws Exception{
        try(java.io.InputStream input=new android.content.Context().getAssets().open("ride.bin")){
            java.nio.ByteBuffer mesh=java.nio.ByteBuffer.wrap(input.readAllBytes())
                    .order(java.nio.ByteOrder.LITTLE_ENDIAN);
            check(mesh.getInt()==0x32444952,"ride mesh header");
            for(int i=0;i<model.ordinal();i++){
                int opaque=mesh.getInt(),blend=mesh.getInt();
                mesh.position(mesh.position()+20*(opaque+blend));
            }
            int opaque=mesh.getInt();
            mesh.getInt();
            float[] points=new float[opaque*2];
            for(int i=0;i<opaque;i++){
                int offset=mesh.position();
                points[2*i]=mesh.getFloat(offset);
                points[2*i+1]=mesh.getFloat(offset+8);
                mesh.position(offset+20);
            }
            return points;
        }
    }

    private static float frontExtent(float[] points,float heading){
        float s=(float)Math.sin(heading),c=(float)Math.cos(heading),reach=0f;
        for(int i=0;i<points.length;i+=2)
            reach=Math.max(reach,-s*points[i]-c*points[i+1]);
        return reach;
    }

    private static void carWallAtSpeed()throws Exception{
        World w=fixture(box(0,100,100,.06f),"","[5,\"sedan\",0,10,107,0]");
        for(int index:new int[]{2,3}){
            RideSystem.Model model=index==2?RideSystem.Model.CAR:RideSystem.Model.SEDAN;
            float[] outline=carOutline(model);
            for(float angle:new float[]{0f,.47f}){
                RideSystem rides=new RideSystem(w);Runner runner=new Runner(w);
                RideSystem.Vehicle car=rides.vehicles[index];
                startCar(rides,car,-1f,107f,angle);
                car.speed=car.kind.topSpeed;
                float impact=Float.NaN,gap=Float.NaN,incident=0f;
                for(int i=0;i<300;i++){
                    float x=car.x,z=car.z,previousSpeed=car.speed;
                    safeStep(rides,runner,0f,0f,false);
                    check(Math.hypot(car.x-x,car.z-z)<.24f,"wall contact teleported the car");
                    float separation=car.z-100.03f-frontExtent(outline,car.heading);
                    check(separation>=-.007f,model+" visible outline crossed the wall: "+separation);
                    if(Float.isNaN(impact)&&previousSpeed>0f&&car.speed==0f){
                        impact=car.z;gap=separation;incident=previousSpeed;
                    }
                }
                check(Math.abs(gap)<.012f&&incident>car.kind.topSpeed*.94f&&car.z-impact>.24f,
                        model+" did not reach and rebound from the visible wall at speed: "+gap);
                System.out.printf(java.util.Locale.ROOT,
                        "%s wall at %.2f rad: %.1f mm visual clearance, %.1f km/h impact.%n",
                        model,angle,gap*1000f,incident*3.6f);
            }
        }
    }

    private static void carRebound(World baked)throws Exception{
        for(float speed:new float[]{1.2f,14f}){
            World w=fixture(box(0,100,.24f,.24f));
            RideSystem rides=new RideSystem(w);
            Runner runner=new Runner(w);
            RideSystem.Vehicle car=rides.vehicles[2];
            startCar(rides,car,0,speed>2?107:103,0);
            car.speed=speed;
            float closest=car.z;
            for(int i=0;i<300;i++){
                safeStep(rides,runner,0,0,false);
                closest=Math.min(closest,car.z);
            }
            float surface=100.12f+frontExtent(carOutline(car.model),0f);
            check(Math.abs(closest-surface)<.012f,"visible bumper reached the post, z="+closest);
            float rebound=car.z-closest;
            check(speed>2?rebound>.30f&&rebound<.85f:rebound<.015f,"post impact at "+speed+" m/s travelled back "+rebound+" m");
        }

        World w=fixture(box(.66f,100,.25f,.25f),"","[5,\"sedan\",0,10,107,0]");
        RideSystem rides=new RideSystem(w);
        Runner runner=new Runner(w);
        RideSystem.Vehicle car=rides.vehicles[3];
        startCar(rides,car,0,107,.05f);
        car.speed=14f;
        float approachX=0,closest=car.z;
        for(int i=0;i<300;i++){
            safeStep(rides,runner,0,0,false);
            if(car.z<closest){closest=car.z;approachX=car.x;}
        }
        check(Math.abs(car.heading-.05f)>.055f&&Math.abs(car.x-approachX)>.08f&&car.z-closest>.17f,
                "an off-centre post contact turns and deflects the car");
        System.out.printf(java.util.Locale.ROOT,"Off-centre post impact: %.2f m lateral, %.2f m return, %.1f° yaw.%n",
                car.x-approachX,car.z-closest,Math.toDegrees(car.heading-.05f));

        rides=new RideSystem(baked);runner=new Runner(baked);car=rides.vehicles[2];
        startCar(rides,car,-63.68f,515f,0);
        car.speed=14;
        float nearest=car.z;
        for(int i=0;i<250;i++){
            safeStep(rides,runner,0,0,false);
            nearest=Math.min(nearest,car.z);
        }
        float surface=508.145f+frontExtent(carOutline(car.model),0f);
        check(Math.abs(nearest-surface)<.012f&&car.z-nearest>.27f&&car.x>-63.58f&&Math.abs(car.heading)>.055f,
                "the baked plaza post deflects and turns the car at the visible contact: "+nearest);
    }

    private static void carGlancingWall()throws Exception{
        World world=fixture(box(0,100,100,.06f));
        RideSystem rides=new RideSystem(world);
        Runner runner=new Runner(world);
        RideSystem.Vehicle car=rides.vehicles[2];
        float heading=(float)Math.acos(.115f);
        float[] closing={0};
        rides.impactListener=new RideSystem.ImpactListener(){
            public void moved(RideSystem.Vehicle ride,float x,float y,float z,float heading,float dt){}
            public void collided(RideSystem.Vehicle ride,RideSystem.Vehicle other,World.Solid solid,
                                 float x,float y,float z,float nx,float nz,float speed){
                check(other==null&&solid!=null&&Math.abs(nx)<.01f&&nz>.999f,
                        "glancing hit uses the wall's normal, got ("+nx+", "+nz+") at "+speed+" m/s");
                closing[0]=speed;
            }
        };
        startCar(rides,car,-16f,102.4f,heading);
        car.speed=20f;
        for(int i=0;i<120&&closing[0]==0;i++)safeStep(rides,runner,0,0,false);
        check(closing[0]>1.8f&&closing[0]<2.6f,"a fast glancing approach has a low normal closing speed");
        float contactX=car.x,contactZ=car.z;
        float separation=contactZ-100.03f-frontExtent(carOutline(car.model),car.heading);
        check(separation>=-.002f&&separation<.012f,"the visible side touches the wall: "+separation);
        for(int i=0;i<48;i++)safeStep(rides,runner,0,0,false);
        check(car.x-contactX>1f&&Math.abs(car.z-contactZ)<.035f,
                "glancing contact must retain motion along the wall: "+(car.x-contactX)+" m");
        System.out.printf(java.util.Locale.ROOT,"Glancing wall: %.1f mm visual clearance, %.2f m/s normal approach, %.2f m onward slide.%n",
                separation*1000f,closing[0],car.x-contactX);
    }

    private static final class ImpactLog implements RideSystem.ImpactListener {
        final java.util.IdentityHashMap<RideSystem.Vehicle,Integer> lastMove=new java.util.IdentityHashMap<>();
        final RideSystem.Vehicle driver,target,third;
        int tick,moves,directHits,chainHits,solidHits;
        float directSpeed,chainSpeed;

        ImpactLog(RideSystem.Vehicle driver,RideSystem.Vehicle target,RideSystem.Vehicle third){
            this.driver=driver;this.target=target;this.third=third;
        }

        public void moved(RideSystem.Vehicle ride,float x,float y,float z,float heading,float dt){
            Integer last=lastMove.put(ride,tick);
            check((last==null||last!=tick)&&dt==DT,"only one committed movement per ride and tick");
            check(ride.x!=x||ride.y!=y||ride.z!=z||ride.heading!=heading,"movement hook has a changed pose");
            check(Math.hypot(ride.x-x,ride.z-z)<ride.kind.topSpeed*DT*1.2f,"movement hook is never a parking teleport");
            moves++;
        }

        public void collided(RideSystem.Vehicle ride,RideSystem.Vehicle other,World.Solid solid,
                             float x,float y,float z,float nx,float nz,float speed){
            check(Float.isFinite(x)&&Float.isFinite(y)&&Float.isFinite(z)&&speed>0&&
                    Math.abs(nx*nx+nz*nz-1)<.005f,"resolved impact has a position, normal and closing speed");
            if(other!=null){
                check(solid==null&&(ride.x-other.x)*nx+(ride.z-other.z)*nz>0,"vehicle normal points towards the mover");
                if(ride==driver&&other==target){directHits++;directSpeed=Math.max(directSpeed,speed);}
                if(ride==target&&other==third){chainHits++;chainSpeed=Math.max(chainSpeed,speed);}
            }else if(ride==(third==null?target:third)&&solid!=null){
                check(x>=solid.minX-.05f&&x<=solid.maxX+.05f&&z>=solid.minZ-.05f&&z<=solid.maxZ+.05f,
                        "solid contact reaches its surface");
                solidHits++;
            }
        }
    }

    private static void mappedParkingImpact(World world){
        RideSystem rides=new RideSystem(world);
        Runner runner=new Runner(world);
        RideSystem.Vehicle car=rides.vehicles[2],target=null;
        for(RideSystem.Vehicle parked:rides.vehicles){
            if(parked.model==RideSystem.Model.SEDAN){target=parked;break;}
        }
        check(target!=null,"the baked fleet includes a sedan");
        target.x=-64f;target.z=511.1f;target.y=world.floor(target.x,target.z);
        target.heading=0;target.settle(world);
        check(rides.fits(target,target.x,target.z,target.heading),"sedan starts legally behind the baked plaza bollard");
        float parkedZ=target.z;
        startCar(rides,car,-63.45f,522f,0);
        ImpactLog log=new ImpactLog(car,target,null);
        rides.impactListener=log;
        check(!rides.fits(car,target.x,target.z,0)&&log.directHits==0&&log.moves==0,
                "a failed probe emits neither a collision nor motion");
        for(int i=0;i<850&&log.directHits==0;i++){
            log.tick++;
            safeStep(rides,runner,0,1,false);
            check(rides.fits(target,target.x,target.z,target.heading),"sedan stays clear on the baked site");
        }
        check(log.directHits==1&&log.directSpeed>5&&target.groundSpeed()>2,
                "a single off-centre impact transfers useful speed");
        for(int i=0;i<90&&car.groundSpeed()>.4f;i++){
            log.tick++;
            safeStep(rides,runner,0,0,true);
        }
        check(target.groundSpeed()>1&&rides.interact(runner)&&rides.active==null,
                "Denis can dismount while the struck car still rolls");
        float exitZ=target.z;

        RideSystem restored=new RideSystem(world);
        RideSystem.Vehicle restoredSedan=restored.vehicles[java.util.Arrays.asList(rides.vehicles).indexOf(target)];
        ImpactLog restoreLog=new ImpactLog(null,restoredSedan,null);
        restored.impactListener=restoreLog;
        restored.restore(rides.snapshot(),new Runner(world));
        restored.stepUnoccupied(DT);
        check(restored.active==null&&restoredSedan.id==target.id&&restoredSedan.x==target.x&&
                restoredSedan.z==target.z&&restoredSedan.heading==target.heading&&
                restoredSedan.groundSpeed()==0&&restoreLog.moves==0&&restoreLog.solidHits==0,
                "a displaced parking pose reloads and settles without callbacks");

        for(int i=0;i<300;i++){
            log.tick++;
            rides.stepUnoccupied(DT);
            check(rides.fits(target,target.x,target.z,target.heading),"moving sedan must always fit the baked site");
        }
        check(log.solidHits==1&&parkedZ-target.z>.25f&&exitZ-target.z>.05f&&
                Math.abs(target.heading)>.02f&&target.groundSpeed()==0,
                "the off-centre shunt continues on foot, turns, and stops at the baked bollard");
        int finalMoves=log.moves;
        for(int i=0;i<120;i++){log.tick++;rides.stepUnoccupied(DT);}
        check(log.moves==finalMoves,"settled vehicles emit no more motion");
        System.out.printf(java.util.Locale.ROOT,"Plaza car contact at %.2f m/s: sedan moved %.3f m (%.3f m on foot), yaw %.1f°, then hit the baked bollard.%n",
                log.directSpeed,parkedZ-target.z,exitZ-target.z,Math.toDegrees(target.heading));
    }

    private static void fastParkingImpact()throws Exception{
        World world=fixture(box(0,100,40,.08f),"",
                "[5,\"sedan\",0,0,111,0],[6,\"suv\",1,0,102.96,0]");
        RideSystem rides=new RideSystem(world);
        Runner runner=new Runner(world);
        RideSystem.Vehicle car=rides.vehicles[2],target=rides.vehicles[3],third=rides.vehicles[4];
        startCar(rides,car,.75f,360,0);
        ImpactLog log=new ImpactLog(car,target,third);
        rides.impactListener=log;
        for(int i=0;i<2400;i++){
            log.tick++;
            safeStep(rides,runner,0,log.directHits==0?1:0,log.directHits!=0);
            check(rides.fits(target,target.x,target.z,target.heading)&&rides.fits(third,third.x,third.z,third.heading),
                    "all cars stay separated from each other and the thin wall");
        }
        check(log.directSpeed>car.kind.topSpeed*.96f&&log.chainHits>0&&log.chainSpeed>3&&log.solidHits>0&&
                third.z<102.90f&&Math.abs(target.heading)>.03f,
                "a top-speed offset hit moves and turns the sedan, then moves the SUV into the wall");
        System.out.printf(java.util.Locale.ROOT,"Offset chain: %.2f m/s initial impact, %.2f m/s into SUV, then thin wall.%n",
                log.directSpeed,log.chainSpeed);
    }

    private static void plazaEntry(World w){
        RideSystem rides=new RideSystem(w);
        RideSystem.Vehicle bike=rides.vehicles[0];
        Runner r=new Runner(w);
        bike.x=-48.10f;bike.z=463.27f;bike.heading=0;bike.settle(w);
        atDoor(w,r,bike);
        check(rides.interact(r)&&rides.active==bike,"mount at Plaza south sliding doors");
        for(int i=0;i<1200&&bike.z>450.75f;i++)safeStep(rides,r,0,.38f,false);
        check(bike.z<=450.75f&&w.interiorAt(bike.x,bike.z),"reach F1 through the baked south portal, z="+bike.z);
        for(int i=0;i<120;i++)safeStep(rides,r,0,0,true);
        float[] save=rides.snapshot();
        RideSystem restored=new RideSystem(w);
        restored.restore(save,r);
        check(restored.active==restored.vehicles[0]&&w.interiorAt(r.x,r.z),"restore a mounted bicycle indoors");
        check(restored.interact(r)&&restored.active==null&&w.interiorAt(r.x,r.z),"dismount on F1");
        check(restored.interact(r)&&restored.active==restored.vehicles[0],"remount on F1");
        for(int i=0;i<2200&&r.z<463f;i++)safeStep(restored,r,0,-1,false);
        check(r.z>=463&&!w.interiorAt(r.x,r.z),"back out the south sliding doors");
    }

    private static void districtFleet(World w){
        RideSystem rides=new RideSystem(w);
        RideSystem same=new RideSystem(w);
        check(java.util.Arrays.equals(rides.snapshot(),same.snapshot()),"district fleet has repeatable parking");
        int[] kinds=new int[RideSystem.Kind.values().length], sectors=new int[2];
        for(RideSystem.Vehicle v:rides.vehicles){
            int kind=v.kind.ordinal();
            kinds[kind]++;
            int sector=(v.x<0?1:2)*(v.z<200?1:4);
            if(kind<2)sectors[kind]|=sector;
        }
        check(kinds[0]>=24&&kinds[1]>=24&&kinds[2]>=50,"baked cars and both two-wheelers across the district: "+java.util.Arrays.toString(kinds));
        check(sectors[0]==15&&sectors[1]==15,"both two-wheelers appear in all four district sectors");
        Runner r=new Runner(w);
        RideSystem.Vehicle[] candidates=new RideSystem.Vehicle[rides.vehicles.length];
        int queried=0,maxQuery=0;
        for(RideSystem.Vehicle v:rides.vehicles){
            String position=v.model+" at "+v.x+", "+v.z;
            int count=rides.collect(v.x,v.z,5.5f,candidates);
            int linear=0;
            for(RideSystem.Vehicle other:rides.vehicles){
                if(Math.abs(v.x-other.x)<=5.5f&&Math.abs(v.z-other.z)<=5.5f)linear++;
            }
            check(count==linear,"spatial query matches a full fleet scan at "+position);
            queried+=count;maxQuery=Math.max(maxQuery,count);
            check(rides.fits(v,v.x,v.z,v.heading),"valid parking for "+position);
            check(approachParking(rides,r,v),"reachable seat for "+position);
            check(rides.interact(r)&&rides.active==v,"mount "+position);
            rides.active=null;
        }
        courierBikes(rides,r);
        savedDistrictCar(w);
        int box=rides.collect(w.spawnX,w.spawnZ,120,candidates), circle=0;
        for(int i=0;i<box;i++)if(Math.hypot(w.spawnX-candidates[i].x,w.spawnZ-candidates[i].z)<=120)circle++;
        System.out.println("All "+rides.vehicles.length+" baked district parking positions fit and mount, counts "+java.util.Arrays.toString(kinds));
        System.out.printf(java.util.Locale.ROOT,"5.5 m fleet query: average %.2f, max %d; 120 m from start: %d square, %d radius before frustum%n",
                (double)queried/rides.vehicles.length,maxQuery,box,circle);
    }

    private static void savedDistrictCar(World w){
        RideSystem moved=new RideSystem(w);
        Runner r=new Runner(w);
        RideSystem.Vehicle chosen=null;
        for(RideSystem.Vehicle v:moved.vehicles){
            if(v.kind!=RideSystem.Kind.CAR||v.model==RideSystem.Model.CAR||!approachParking(moved,r,v))continue;
            float x=v.x+(float)Math.sin(v.heading),z=v.z-(float)Math.cos(v.heading);
            if(moved.fits(v,x,z,v.heading)){chosen=v;break;}
        }
        check(chosen!=null&&moved.interact(r)&&moved.active==chosen,"mount a formerly baked parking car");
        float x=chosen.x,z=chosen.z;
        for(int i=0;i<58;i++)safeStep(moved,r,0,.38f,false);
        check(Math.hypot(chosen.x-x,chosen.z-z)>.1f,"formerly baked car moves");
        float[] save=moved.snapshot();
        RideSystem reloaded=new RideSystem(w);
        RideSystem.Vehicle tmp=reloaded.vehicles[3];
        reloaded.vehicles[3]=reloaded.vehicles[4];reloaded.vehicles[4]=tmp;
        reloaded.restore(save,r);
        check(reloaded.active!=null&&reloaded.active.id==chosen.id&&r.x==chosen.x&&r.z==chosen.z,
                "active nonstarter car survives ordering change");
        reloaded.restore(new float[]{-41,chosen.id,chosen.id,Float.NaN,0,0,0},r);
        check(reloaded.active!=null&&r.x==chosen.x&&r.z==chosen.z,"corrupt save cannot replace the live vehicle");
        RideSystem swimmerFleet=new RideSystem(w);
        swimmerFleet.restoreParked(save);
        RideSystem.Vehicle parked=swimmerFleet.vehicles[java.util.Arrays.asList(moved.vehicles).indexOf(chosen)];
        check(swimmerFleet.active==null&&parked.id==chosen.id&&parked.x==chosen.x&&parked.z==chosen.z,
                "loading parking for a swimmer preserves moves without taking over the player");
        for(int i=0;i<reloaded.vehicles.length;i++){
            RideSystem.Vehicle v=reloaded.vehicles[i];
            RideSystem.Vehicle original=moved.vehicles[i==3?4:i==4?3:i];
            check(v.id==original.id&&v.x==original.x&&v.z==original.z&&v.heading==original.heading,
                    "stable identity of parked vehicle "+v.id);
        }
    }

    private static boolean approachParking(RideSystem rides,Runner r,RideSystem.Vehicle v){
        float c=(float)Math.cos(v.heading),s=(float)Math.sin(v.heading);
        for(int side:new int[]{1,-1}){
            for(float along:new float[]{0,-.6f,.6f,-1.2f,1.2f}){
                float across=side*(v.model.width*.5f+.45f);
                if(canMountFrom(rides,r,v,v.x+c*across-s*along,v.z+s*across+c*along))return true;
            }
            for(float across:new float[]{0,-.5f,.5f}){
                float along=side*(v.model.length*.5f+.45f);
                if(canMountFrom(rides,r,v,v.x+c*across-s*along,v.z+s*across+c*along))return true;
            }
        }
        return false;
    }

    private static boolean canMountFrom(RideSystem rides,Runner r,RideSystem.Vehicle v,float x,float z){
        r.x=x;r.z=z;r.y=rides.world.floorNear(x,z,v.y);
        return rides.world.walkable(x,z,r.y)&&!rides.overlapsParked(x,z,.28f)&&rides.nearby(r)==v;
    }

    private static void courierBikes(RideSystem rides,Runner r){
        for(float[] centre:new float[][]{{-49,505},{-344,541},{490,473}}){
            RideSystem.Vehicle bike=rides.reserveCourierBike(centre[0],centre[1],9.f);
            check(bike!=null&&Math.hypot(bike.x-centre[0],bike.z-centre[1])>=3,"available bike near fictional sign at "+centre[0]);
            check(!approachParking(rides,r,bike),"occupied courier bike cannot be mounted");
            float spin=bike.spin,pedal=bike.pedal,cos=(float)Math.cos(bike.heading),sin=(float)Math.sin(bike.heading);
            check(rides.moveCourierBike(bike,bike.x+sin*.05f,bike.z-cos*.05f,bike.heading,DT),"courier bike can roll");
            check(bike.speed>0&&bike.spin!=spin&&bike.pedal!=pedal,"courier bike wheel/crank animation");
            check(!rides.moveCourierBike(bike,bike.x,bike.z+80,bike.heading,DT),"courier cannot teleport bike");
            rides.releaseCourierBike(bike);
            check(bike.speed==0&&approachParking(rides,r,bike)&&rides.interact(r)&&rides.active==bike,
                    "vacated courier bike is mountable");
            rides.active=null;
        }
    }

    private static void parkedOcclusionAndJump() throws Exception {
        World world = fixture("");
        RideSystem rides = new RideSystem(world);
        RideSystem.Vehicle car = rides.vehicles[2];
        check(rides.vehicleSolidAt(car.x,car.z,.08f,car.y+.72f),"parked car occludes a low ray");
        check(!rides.vehicleSolidAt(car.x,car.z,.08f,car.y+car.model.height+.1f),"ray clears roof");
        rides.active=car;
        check(!rides.vehicleSolidAt(car.x,car.z,.08f,car.y+.72f),"camera can pivot inside Denis's car");
        rides.active=null;

        RideSystem.Vehicle bike=rides.vehicles[0];
        Runner hero=new Runner(world);
        hero.x=bike.x+1.65f;hero.z=bike.z;hero.y=world.floor(hero.x,hero.z);
        hero.jump(-1f,0f);
        float peak=hero.y;
        for(int t=0;t<120;t++){
            float x=hero.x,z=hero.z;
            hero.stepOnFoot(-1f,0f,-1f,0f,DT);
            rides.guardWalker(hero,x,z);
            peak=Math.max(peak,hero.y);
        }
        check(peak>bike.y+.65f&&hero.grounded&&!rides.overlapsParked(hero.x,hero.z,.28f),
                "a jump cannot strand Denis inside the parked bike");
        float from=hero.x;
        for(int t=0;t<150;t++){
            float x=hero.x,z=hero.z;
            hero.stepOnFoot(1f,0f,1f,0f,DT);
            rides.guardWalker(hero,x,z);
        }
        check(hero.x-from>1f,"Denis walks away after landing at the bike");
        System.out.println("Roof-aware car occlusion and free pedestrian retreat after a bike jump OK");
    }

    private static void walkingBesideRollingCar() throws Exception {
        World world = fixture("", "", "[5,\"sedan\",0,0,105,0]");
        RideSystem rides = new RideSystem(world);
        RideSystem.Vehicle driver = rides.vehicles[2];
        RideSystem.Vehicle rolling = rides.vehicles[3];
        Runner driverRunner = new Runner(world);
        startCar(rides, driver, .025f, 112f, 0f);
        driver.speed = 14f;
        for (int i = 0; i < 90 && rolling.groundSpeed() == 0f; i++) safeStep(rides, driverRunner, 0, 0, false);
        check(rolling.groundSpeed() > 3f, "the sedan is rolling from a resolved vehicle impact");

        rides.active = null;
        driver.stop();
        Runner hero = new Runner(world);
        hero.x = rolling.x;
        hero.z = rolling.z - rolling.model.length * .5f - .31f;
        hero.y = world.floor(hero.x, hero.z);
        float startZ = hero.z;
        check(!rides.overlapsParked(hero.x, hero.z, .28f), "Denis starts clear of the sedan");
        for (int i = 0; i < 60; i++) {
            float x = hero.x, z = hero.z;
            rides.stepUnoccupied(DT);
            hero.stepOnFoot(0, 0, 0, 0, DT);
            rides.guardWalker(hero, x, z);
            check(!rides.overlapsParked(hero.x, hero.z, .28f), "a rolling sedan cannot leave Denis inside its footprint");
            check(world.walkable(hero.x, hero.z, hero.y) && Math.hypot(hero.x - x, hero.z - z) < .2f,
                    "each push keeps Denis supported and within one vehicle substep");
        }
        check(startZ - hero.z > .16f, "the moving sedan nudged Denis out of its way");
        check(hero.impacts == 1, "a fast roll makes Denis stumble once");
        for (int i = 0; i < 600; i++) {
            float x = hero.x, z = hero.z;
            rides.stepUnoccupied(DT);
            hero.stepOnFoot(0, 0, 0, 0, DT);
            rides.guardWalker(hero, x, z);
        }
        check(hero.grounded && !hero.fallen && hero.impacts == 1 &&
                !rides.overlapsParked(hero.x, hero.z, .28f), "Denis regains his footing outside the car");
        System.out.printf(java.util.Locale.ROOT, "Rolling sedan stays clear of Denis, pedestrian moved %.2f m.%n", startZ - hero.z);
    }

    public static void main(String[] args)throws Exception{
        World w=new World(new android.content.Context());
        if(args.length>0){
            switch(args[0]){
                case "curb": mappedCurb(w); return;
                case "car-obstacles": carObstacles(); mappedCarObstacles(w); return;
                case "car-rebound": carRebound(w); return;
                case "car-momentum": mappedParkingImpact(w); fastParkingImpact(); return;
                case "car-contact": carWallAtSpeed(); carRebound(w); carGlancingWall(); return;
                case "breakables": carBreakables(w); return;
                case "pedestrian-push": walkingBesideRollingCar(); return;
                case "single-stick": singleStickDirections(); return;
                case "entry": plazaEntry(w); return;
                case "fleet": districtFleet(w); return;
                case "scooter": check(Math.abs(RideSystem.Kind.SCOOTER.topSpeed*3.6f-35)<.001f,"35 km/h scooter cap"); return;
                case "reverse": exerciseDynamics(0); return;
                default: throw new IllegalArgumentException(args[0]);
            }
        }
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
        bicycleWalls();
        bakedWall(w);
        bicycleDirectionAndNarrowGap();
        singleStickDirections();
        constrainedRetreat(RideSystem.Kind.SCOOTER);
        constrainedRetreat(RideSystem.Kind.CAR);
        parkedFleet();
        legacyRestore();
        restoreOnFoot();
        bakedRestore(w);
        scooterPose();
        bicyclePose();
        parkedOcclusionAndJump();
        walkingBesideRollingCar();
        mappedCurb(w);
        carObstacles();
        mappedCarObstacles(w);
        carWallAtSpeed();
        carRebound(w);
        carGlancingWall();
        mappedParkingImpact(w);
        fastParkingImpact();
        carBreakables(w);
        plazaEntry(w);
        districtFleet(w);
        check(Math.abs(RideSystem.Kind.SCOOTER.topSpeed*3.6f-35)<.001f,"35 km/h scooter cap");
    }

    private static void carBreakables(World baked)throws Exception{
        check(java.util.Arrays.stream(baked.breakables).anyMatch(p -> p.kind == World.BreakableKind.TREE)
                        && java.util.Arrays.stream(baked.breakables).anyMatch(p -> p.kind == World.BreakableKind.FENCE),
                "the shipped district includes independently removable tree and fence geometry");
        String walls = String.join(",", box(0,40,.26f,.26f), box(0,31,12,.10f));
        String rails = String.join(",", raised(box(0,50,2.5f,.06f),1.06f,false),
                raised(box(2.5f,50,2.5f,.06f),1.06f,false));
        String breakables = "[\"tree\",[0],0,40,0.26,5,0,[[0,3]]],"
                + "[\"fence\",[0],0,50,2.5,1.06,1.5708,[[3,6]]],"
                + "[\"fence\",[1],2.5,50,2.5,1.06,1.5708,[[6,9]]]";
        World world = fixture(walls, rails, "", breakables);
        RideSystem rides = new RideSystem(world);
        Runner runner = new Runner(world);
        RideSystem.Vehicle car = rides.vehicles[2];
        ImpactEffects effects = new ImpactEffects();
        int[] brokenHits = new int[2];
        int[] solidHits = {0};
        rides.impactListener = new RideSystem.ImpactListener() {
            public void moved(RideSystem.Vehicle ride,float x,float y,float z,float heading,float dt) { }
            public void collided(RideSystem.Vehicle ride,RideSystem.Vehicle other,World.Solid solid,
                                 float x,float y,float z,float nx,float nz,float speed) {
                if (solid != null && solid.breakable != null && solid.breakable.broken) {
                    brokenHits[solid.breakable.kind.ordinal()]++;
                    check(ride.speed > 4f,"hard impacts continue with weight after the object breaks");
                } else if (solid != null && solid.breakable == null) solidHits[0]++;
                effects.contact(solid,other!=null,x,y,z,nx,nz,speed,true);
            }
        };
        startCar(rides, car, 0,55,0);
        car.speed=2f;
        for(int i=0;i<330;i++)safeStep(rides,runner,0,0,false);
        check(!world.breakables[1].broken && car.z>51f && car.z<53f,"slow contact holds the intact fence");
        startCar(rides, car, 0,45,0);
        car.speed=2f;
        for(int i=0;i<330;i++)safeStep(rides,runner,0,0,false);
        check(!world.breakables[0].broken && car.z>41f && car.z<43f,"slow contact holds the intact tree");

        startCar(rides, car, 0,55,0);
        car.speed=17f;
        float closest=car.z;
        for(int i=0;i<300;i++){
            safeStep(rides,runner,0,0,false);
            effects.advance(world,DT);
            closest=Math.min(closest,car.z);
        }
        check(world.breakables[0].broken && world.breakables[1].broken && !world.breakables[2].broken,
                "hard contacts destroy the touched trunk and fence panel, preserving the adjacent panel");
        check(!world.solid(0,40,.05f) && !world.contact(0,50,.28f,0,new World.Contact())
                        && world.contact(2.5f,50,.28f,0,new World.Contact()),
                "the visual gap and the next intact panel must agree with the collision index");
        check(closest>32f && closest<34f && solidHits[0]==1 && world.solid(0,31,.04f),
                "the solid wall still stops the car after both breaks: closest="+closest+", hits="+solidHits[0]);
        long fragments=java.util.Arrays.stream(effects.pieces)
                .filter(p -> p.kind == ImpactEffects.PieceKind.FRAGMENT && p.life>0).count();
        check(fragments>=12,"both fractures emit independently moving, bounded debris");

        startCar(rides,car,0,36,(float)Math.PI);
        car.speed=11f;
        for(int i=0;i<250;i++)safeStep(rides,runner,0,0,false);
        check(car.z>53f && brokenHits[0]==1 && brokenHits[1]==1,"drive back through the same openings without repeat breaks");
        System.out.printf(java.util.Locale.ROOT,"Car destruction: both low-speed contacts hold, both hard impacts break once, %d fragments and return through both gaps.%n",fragments);
    }
}
