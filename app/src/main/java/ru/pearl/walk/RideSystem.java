package ru.pearl.walk;

import java.util.Arrays;
import java.util.HashMap;
import java.util.Map;

/** Original ground vehicle controller. World x/z, dimensions in metres, speed in m/s. */
final class RideSystem {
    static final float RESIDENT_CAR_TOP_SPEED = 130f / 3.6f;

    enum Kind {
        BICYCLE("Велосипед",1.82f,.60f,1.10f,.34f,9.5f,2.0f,5.3f,.64f,.85f,1.45f),
        SCOOTER("Электросамокат",1.14f,.51f,.85f,.12f,35f/3.6f,2.65f,5.8f,.56f,.95f,1.60f),
        CAR("Машина",4.24f,1.76f,2.55f,.32f,22f,4.5f,8.6f,.54f,2.75f,2.45f),
        MOTORCYCLE("Мотоцикл",2*GrishaMotorcycles.HALF_LENGTH,2*GrishaMotorcycles.HALF_WIDTH,
                GrishaMotorcycles.REAR_AXLE-GrishaMotorcycles.FRONT_AXLE,GrishaMotorcycles.FRONT_RADIUS,
                110f/3.6f,9.6f,9.2f,.56f,.95f,1.45f);
        final String label;
        final float length,width,wheelbase,wheelRadius,topSpeed,acceleration,brakes,maxSteer;
        final float reverseSpeed,reverseAcceleration;
        Kind(String label,float length,float width,float wheelbase,float wheelRadius,
             float topSpeed,float acceleration,float brakes,float maxSteer,float reverseSpeed,float reverseAcceleration){
            this.label=label;this.length=length;this.width=width;this.wheelbase=wheelbase;
            this.wheelRadius=wheelRadius;this.topSpeed=topSpeed;this.acceleration=acceleration;
            this.brakes=brakes;this.maxSteer=maxSteer;
            this.reverseSpeed=reverseSpeed;this.reverseAcceleration=reverseAcceleration;
        }
        float parkedHalfWidth(){
            return width*.5f+(this==CAR?.055f:0);
        }
    }
    // Order matches the mesh table written by tools/ride_models.py.
    enum Model {
        BICYCLE(Kind.BICYCLE,15), SCOOTER(Kind.SCOOTER,23), CAR(Kind.CAR,1250),
        SEDAN("sedan",4.797f,2.127f,-1.4f,1.35f,.33f,.81f,-.08f,1.465f,.36f,.19f,1450),
        HATCHBACK("hatchback",4.097f,2.084f,-1.25f,1.2f,.32f,.785f,-.07f,1.505f,.35f,.20f,1150),
        SUV("suv",4.947f,2.288f,-1.45f,1.45f,.38f,.885f,.16f,1.89f,.46f,.27f,1900),
        SPORTS_CAR("sports_car",4.697f,2.231f,-1.4f,1.35f,.33f,.87f,-.31f,1.215f,.27f,.15f,1380),
        MOTORCYCLE("motorcycle",208), SPORT_MOTORCYCLE("sport_motorcycle",185);

        final String key;
        final Kind kind;
        final float length,width,frontAxle,rearAxle,radius,track,seatHeight,height;
        final float step,clearance,mass,yawFactor;

        Model(Kind kind,float mass){
            this.kind=kind;key=kind.name().toLowerCase(java.util.Locale.ROOT);
            length=kind.length;width=kind.parkedHalfWidth()*2;
            frontAxle=-kind.wheelbase*.5f;rearAxle=-frontAxle;radius=kind.wheelRadius;
            track=kind==Kind.CAR?.79f:0;seatHeight=0;height=kind==Kind.CAR?1.58f:0f;
            step=kind==Kind.CAR?.35f:kind==Kind.BICYCLE?.17f:.095f;
            clearance=kind==Kind.CAR?.20f:0f;
            this.mass=mass;yawFactor=12/(length*length+width*width);
        }

        Model(String key,float length,float width,float frontAxle,float rearAxle,float radius,float track,
              float seatHeight,float height,float step,float clearance,float mass){
            this(key,Kind.CAR,length,width,frontAxle,rearAxle,radius,track,seatHeight,height,step,clearance,mass);
        }

        Model(String key,float mass){
            this(key,Kind.MOTORCYCLE,Kind.MOTORCYCLE.length,Kind.MOTORCYCLE.width,
                    GrishaMotorcycles.FRONT_AXLE,GrishaMotorcycles.REAR_AXLE,GrishaMotorcycles.FRONT_RADIUS,
                    0f,.84f,1.18f,.16f,0f,mass);
        }

        Model(String key,Kind kind,float length,float width,float frontAxle,float rearAxle,float radius,float track,
              float seatHeight,float height,float step,float clearance,float mass){
            this.key=key;this.kind=kind;this.length=length;this.width=width;this.frontAxle=frontAxle;
            this.rearAxle=rearAxle;this.radius=radius;this.track=track;this.seatHeight=seatHeight;
            this.height=height;this.step=step;this.clearance=clearance;
            this.mass=mass;yawFactor=12/(length*length+width*width);
        }
    }

    // Horizontal contours from the opaque ride.bin mesh, in Model table order.
    private static final float[][] CAR_OUTLINES={
        World.Footprint.planes(new float[]{ // CAR
            -0.220000f,-2.121000f, 0.220000f,-2.121000f, 0.785000f,-2.117500f, 0.841000f,-1.960000f,
            0.880000f,-1.572600f, 0.932000f,-0.865000f, 0.932000f,-0.715000f, 0.880000f,1.572600f,
            0.841000f,1.960000f, 0.785000f,2.117500f, 0.220000f,2.121000f, -0.220000f,2.121000f,
            -0.785000f,2.117500f, -0.841000f,1.960000f, -0.880000f,1.572600f, -0.932000f,-0.715000f,
            -0.932000f,-0.865000f, -0.880000f,-1.572600f, -0.841000f,-1.960000f, -0.785000f,-2.117500f
        }),
        World.Footprint.planes(new float[]{ // SEDAN
            -0.232000f,-2.399200f, 0.230000f,-2.399200f, 0.763492f,-2.380000f, 0.815756f,-2.300000f,
            0.930000f,-1.721726f, 1.063431f,-0.945000f, 1.063431f,-0.795000f, 0.946000f,1.526735f,
            0.944000f,1.554600f, 0.930000f,1.671726f, 0.856901f,2.100000f, 0.818640f,2.300000f,
            0.763492f,2.380000f, 0.222676f,2.399200f, -0.209545f,2.399200f, -0.230921f,2.398500f,
            -0.763492f,2.380000f, -0.818640f,2.300000f, -0.856901f,2.100000f, -0.930000f,1.671726f,
            -0.944000f,1.554600f, -0.946000f,1.526735f, -1.063431f,-0.795000f, -1.063431f,-0.945000f,
            -0.930000f,-1.721726f, -0.815756f,-2.300000f, -0.763492f,-2.380000f
        }),
        World.Footprint.planes(new float[]{ // HATCHBACK
            -0.232000f,-2.049200f, 0.230000f,-2.049200f, 0.742799f,-2.030000f, 0.793256f,-1.950000f,
            0.905000f,-1.561977f, 1.041925f,-0.795000f, 1.041925f,-0.645000f, 0.921000f,1.371379f,
            0.919000f,1.398400f, 0.900050f,1.564500f, 0.883416f,1.695500f, 0.799679f,1.954500f,
            0.742799f,2.030000f, 0.222600f,2.049200f, -0.209444f,2.049200f, -0.230848f,2.048500f,
            -0.742799f,2.030000f, -0.799679f,1.954500f, -0.883416f,1.695500f, -0.900050f,1.564500f,
            -0.919000f,1.398400f, -0.921000f,1.371379f, -1.041925f,-0.645000f, -1.041925f,-0.795000f,
            -0.905000f,-1.561977f, -0.793256f,-1.950000f, -0.742799f,-2.030000f
        }),
        World.Footprint.planes(new float[]{ // SUV
            -0.232000f,-2.474200f, 0.230000f,-2.474200f, 0.823693f,-2.455000f, 0.884386f,-2.375000f,
            1.005000f,-1.820473f, 1.144030f,-0.925000f, 1.144030f,-0.775000f, 1.021000f,1.653513f,
            1.019000f,1.685600f, 0.991443f,1.984500f, 0.973246f,2.115500f, 0.890868f,2.374500f,
            0.823693f,2.455000f, 0.223078f,2.474200f, -0.210081f,2.474200f, -0.823693f,2.455000f,
            -0.890868f,2.374500f, -0.973246f,2.115500f, -0.991443f,1.984500f, -1.019000f,1.685600f,
            -1.021000f,1.653513f, -1.144030f,-0.775000f, -1.144030f,-0.925000f, -1.005000f,-1.820473f,
            -0.884386f,-2.375000f, -0.823693f,-2.455000f
        }),
        World.Footprint.planes(new float[]{ // SPORTS_CAR
            -0.232000f,-2.349200f, 0.230000f,-2.349200f, 0.819424f,-2.330000f, 0.864505f,-2.250000f,
            0.990000f,-1.721726f, 1.115500f,-0.695000f, 1.115500f,-0.545000f, 1.006000f,1.526735f,
            1.004000f,1.554600f, 0.990000f,1.671726f, 0.914261f,2.050000f, 0.872923f,2.250000f,
            0.819424f,2.330000f, 0.230000f,2.349200f, -0.232000f,2.349200f, -0.819424f,2.330000f,
            -0.872923f,2.250000f, -0.914261f,2.050000f, -0.990000f,1.671726f, -1.004000f,1.554600f,
            -1.006000f,1.526735f, -1.115500f,-0.545000f, -1.115500f,-0.695000f, -0.990000f,-1.721726f,
            -0.864505f,-2.250000f, -0.819424f,-2.330000f
        })
    };
    // Encloses the wheels, handlebar and body of both motorcycle variants.
    private static final float[] MOTORCYCLE_OUTLINE=World.Footprint.planes(new float[]{
            -.094f,-1.085f,.094f,-1.085f,.43f,-.52f,.43f,-.32f,.16f,1.085f,
            -.16f,1.085f,-.43f,-.32f,-.43f,-.52f
    });

    static final class Vehicle {
        private final RideSystem fleet;
        final Model model;
        final Kind kind;
        final int id,paint;
        final float homeX,homeZ,homeY,homeHeading;
        float x,z,y,heading,speed,steer,spin,pedal,lean,grade,crossfall,slip,pitch;
        float rearSpin,brakeLight;
        private float reboundX,reboundZ,reboundYaw;
        private boolean queued;
        final GroundSample ground=new GroundSample();
        float backPhase,backBlend;
        float kickTravel,kickBlend;
        boolean straightAssist,courier,traffic,placed=true;
        MotorcycleRider motorcycleRider;
        private boolean residentDriver;
        private int cell=-1;
        private Vehicle previousInCell,nextInCell;

        Vehicle(RideSystem fleet,int id,Model model,int paint,float x,float z,float heading){
            this.fleet=fleet;
            this.id=id;this.model=model;this.kind=model.kind;this.paint=paint;
            World w=fleet.world;
            this.x=x;this.z=z;this.heading=heading;y=w.floor(x,z);settle(w);
            homeX=x;homeZ=z;homeY=y;homeHeading=heading;
        }

        void settle(World w){
            float s=(float)Math.sin(heading),c=(float)Math.cos(heading);
            // A saved bicycle seat's average floor can be slightly below the
            // front wheel on an indoor ramp.
            float step=model.step+(kind==Kind.BICYCLE?.035f:0);
            ground.sample(w,model,x,z,s,c,y+step,y+step);
            setGround(ground);
        }

        private void setGround(GroundSample sample){
            ground.copyFrom(sample);
            float front=ground.front(),rear=ground.rear();
            y=ground.level();
            grade=(float)Math.atan2(front-rear,model.rearAxle-model.frontAxle);
            if(kind==Kind.CAR){
                float difference=(ground.frontRight+ground.rearRight-ground.frontLeft-ground.rearLeft)*.5f;
                crossfall=(float)Math.atan2(difference,2*model.track);
            }
            fleet.index(this);
        }

        void stop(){
            speed=steer=lean=slip=pitch=backPhase=backBlend=kickTravel=kickBlend=0;
            brakeLight=0;
            reboundX=reboundZ=reboundYaw=0;
            straightAssist=false;
        }

        float groundSpeed(){
            return reboundX==0&&reboundZ==0?Math.abs(speed):(float)Math.hypot(reboundX,reboundZ);
        }

        boolean drifting(){
            return reboundX!=0||reboundZ!=0||reboundYaw!=0;
        }

        boolean strikeMotorcycleRider(float sourceX,float sourceZ,float strength){
            float dx=x-sourceX,dz=z-sourceZ;
            float distance=(float)Math.hypot(dx,dz);
            if(distance<.001f)return false;
            return fleet.dislodgeRider(this,dx/distance,dz/distance,strength);
        }

        void placeChassis(World.Footprint footprint,float x,float z,float heading){
            float[] outline=kind==Kind.MOTORCYCLE?MOTORCYCLE_OUTLINE:CAR_OUTLINES[model.ordinal()-Model.CAR.ordinal()];
            footprint.place(outline,x,z,
                    (float)Math.cos(heading),(float)Math.sin(heading),.5f*(float)Math.hypot(model.length,model.width));
        }

        private void rollWheels(float distance){
            spin=wrap(spin-distance/model.radius);
            if(kind==Kind.MOTORCYCLE)rearSpin=wrap(rearSpin-distance/GrishaMotorcycles.REAR_RADIUS);
        }

        boolean coversHeight(float pointY,float radius){
            return pointY+radius>=y-.04f&&pointY-radius<=y+model.height;
        }

        // Squared distance to the oriented footprint, including the ends.
        float gap2(float px,float pz){
            return gap2(px,pz,x,z,heading);
        }
        private float gap2(float px,float pz,float cx,float cz,float angle){
            float dx=px-cx,dz=pz-cz,c=(float)Math.cos(angle),s=(float)Math.sin(angle);
            float across=Math.max(0,Math.abs(c*dx+s*dz)-model.width*.5f);
            float along=Math.max(0,Math.abs(-s*dx+c*dz)-model.length*.5f);
            return across*across+along*along;
        }
    }
    final World world;
    final Vehicle[] vehicles,motorcycles;
    private final Vehicle[] cellHeads, neighbors, drifting;
    private int driftingCount;
    private final Map<Integer,Vehicle> byId=new HashMap<>();
    final float[] pose=new float[32];
    private final float[] passengerExit=new float[3];
    private final World.Contact contact=new World.Contact();
    private final World.Footprint chassis=new World.Footprint();
    private float probeX,probeZ,probeHeading;
    private final GroundSample candidateGround=new GroundSample(),sweepGround=new GroundSample();
    private final GroundSample beforePedestrianContact=new GroundSample();
    private boolean impactContact;
    private float impactX,impactZ,impactRadius,impactFloor;
    private Vehicle impactVehicle;
    private float vehicleNX,vehicleNZ;
    Vehicle active;
    PedestrianContacts pedestrianContacts;
    ImpactListener impactListener;
    private WaterDrop waterDrop;
    private WaterSystem residentWater;
    private Runner frontPassenger,residentPedestrian;
    private Vehicle residentMoving;

    interface ImpactListener {
        /** A committed substep. The vehicle already holds the new pose. */
        void moved(Vehicle ride,float fromX,float fromY,float fromZ,float fromHeading,float dt);
        /** A resolved contact. The normal points from the obstacle towards the moving ride. */
        void collided(Vehicle ride,Vehicle other,World.Solid solid,float x,float y,float z,
                      float nx,float nz,float closingSpeed);
    }

    interface PedestrianContacts {
        boolean separate(Vehicle car,float fromX,float fromY,float fromZ,float fromHeading,float dt);
    }

    interface MotorcycleRider {
        boolean eject(float nx,float nz,float vx,float vz,float strength);
    }

    private static final class WaterDrop {
        final float x,z,y,heading,ux,uz,rollout,shoreX,shoreZ,radius;
        float speed,travelled,vy;
        WaterDrop(Vehicle v,float ux,float uz,float rollout,float shoreX,float shoreZ,float radius){
            x=v.x;z=v.z;y=v.y;heading=v.heading;
            this.ux=ux;this.uz=uz;this.rollout=rollout;this.shoreX=shoreX;this.shoreZ=shoreZ;this.radius=radius;
            speed=Math.max(.85f,Math.abs(v.speed));
        }
    }

    private static final float EXIT_SPEED=.40f;
    private static final float FRONT_SEAT_X=.37f, FRONT_SEAT_Z=-.12f, DOOR_CLEARANCE=.48f;
    private static final float WALKER_RADIUS=.28f, MAX_WALKER_PUSH=.32f;
    private static final float MOTION_SAMPLE=.12f, PARK_CLEARANCE=.025f;
    private static final float REBOUND_THRESHOLD=3f, REBOUND_RESTITUTION=.28f, REBOUND_DRAG=7.8f;
    private static final float FENCE_BREAK_SPEED=6.8f, TREE_BREAK_SPEED=10.2f;
    private static final float PARKED_DRAG=2.55f, MIN_IMPULSE_SPEED=.12f, IMPACT_EVENT_SPEED=.65f;
    private static final float RIDER_MASS=75f, MAX_IMPACT_SPIN=3.2f;
    private static final float KICK_STROKE=.40f, MIN_KICK_CYCLE=.78f;
    private static final float SCOOTER_DECK=.1625f;
    private static final float MOTORCYCLE_CORNER_GRIP=7.4f;
    private static final float WALKER_EJECTION_SPEED=3.65f, VEHICLE_EJECTION_SPEED=3.25f;
    private static final float[] RESTORE_NUDGE={.025f,.06f,.12f,.24f,.40f};
    private static final float[] RESTORE_SEARCH={.45f,.90f,1.35f,1.80f,2.4f,3.2f,4.4f,6f};
    private static final int RESTORE_DIRECTIONS=8;
    private static final int LEGACY_VEHICLES=3, SAVE_VERSION=-41, SAVE_HEADER=2, SAVE_FIELDS=5;
    private static final float[] EXIT_ACROSS={-1,1,-1,1,0,0};
    private static final float[] EXIT_ALONG={0,0,.32f,.32f,1,-1};
    private static final float[] CAR_EXITS={FRONT_SEAT_Z,.48f,-.70f,.74f,-.96f};

    RideSystem(World w){this(w,new World.VehicleSpawn[0]);}

    RideSystem(World w,World.VehicleSpawn[] courierParking){
        world=w;
        World.VehicleSpawn[] grishaParking=GrishaMotorcycles.parking(w);
        World.VehicleSpawn[] parking=Arrays.copyOf(grishaParking,grishaParking.length+courierParking.length);
        System.arraycopy(courierParking,0,parking,grishaParking.length,courierParking.length);
        vehicles=new Vehicle[LEGACY_VEHICLES+w.vehicleSpawns.length+parking.length];
        cellHeads=new Vehicle[w.columns*w.rows];neighbors=new Vehicle[vehicles.length+GrishaMotorcycles.TRAFFIC_COUNT];
        drifting=new Vehicle[neighbors.length];
        vehicles[0]=new Vehicle(this,1,Model.BICYCLE,-1,-56.8f,518.6f,.05f);
        vehicles[1]=new Vehicle(this,2,Model.SCOOTER,-1,-47.8f,518.9f,-.12f);
        vehicles[2]=new Vehicle(this,3,Model.CAR,-1,-68,506,0);
        Map<String,Model> models=new HashMap<>();
        for(Model model:Model.values())models.put(model.key,model);
        for(int i=0;i<w.vehicleSpawns.length+parking.length;i++){
            World.VehicleSpawn spawn=i<w.vehicleSpawns.length?w.vehicleSpawns[i]:parking[i-w.vehicleSpawns.length];
            Model model=models.get(spawn.model);
            if(model==null)throw new IllegalArgumentException("Unknown ride model "+spawn.model);
            vehicles[i+LEGACY_VEHICLES]=new Vehicle(this,spawn.id,model,spawn.paint,spawn.x,spawn.z,wrap(spawn.heading));
        }
        for(Vehicle v:vehicles)if(byId.put(v.id,v)!=null)throw new IllegalArgumentException("Duplicate vehicle "+v.id);
        motorcycles=Arrays.stream(vehicles).filter(v->v.kind==Kind.MOTORCYCLE).toArray(Vehicle[]::new);
    }

    private static int cell(float value,float origin,int count){
        return Math.max(0,Math.min(count-1,(int)((value-origin)/World.CELL)));
    }

    private void index(Vehicle v){
        int next=cell(v.z,world.originZ,world.rows)*world.columns+cell(v.x,world.originX,world.columns);
        if(v.cell==next)return;
        if(v.previousInCell!=null)v.previousInCell.nextInCell=v.nextInCell;
        else if(v.cell>=0)cellHeads[v.cell]=v.nextInCell;
        if(v.nextInCell!=null)v.nextInCell.previousInCell=v.previousInCell;
        v.cell=next;
        v.previousInCell=null;
        v.nextInCell=cellHeads[next];
        if(v.nextInCell!=null)v.nextInCell.previousInCell=v;
        cellHeads[next]=v;
    }

    // A reusable buffer keeps the collision and render loops allocation-free.
    int collect(float x,float z,float range,Vehicle[] out){
        return collect(x,z,range,out,false);
    }

    private int collect(float x,float z,float range,Vehicle[] out,boolean traffic){
        int left=cell(x-range,world.originX,world.columns),right=cell(x+range,world.originX,world.columns);
        int top=cell(z-range,world.originZ,world.rows),bottom=cell(z+range,world.originZ,world.rows);
        int count=0;
        for(int row=top;row<=bottom;row++)for(int col=left;col<=right;col++){
            for(Vehicle v=cellHeads[row*world.columns+col];v!=null;v=v.nextInCell){
                if(v.placed&&(traffic||!v.traffic)&&Math.abs(v.x-x)<=range&&Math.abs(v.z-z)<=range)out[count++]=v;
            }
        }
        return count;
    }

    boolean overlapsParked(float x,float z,float radius){
        return overlapsParked(x,z,radius,Float.NaN);
    }

    private boolean overlapsParked(float x,float z,float radius,float floor){
        return overlapsVehicles(x,z,radius,floor,residentMoving==null?active:residentMoving);
    }

    boolean overlapsVehicles(float x,float z,float radius,float floor){
        return overlapsVehicles(x,z,radius,floor,null);
    }

    private boolean overlapsVehicles(float x,float z,float radius,float floor,Vehicle ignored){
        return overlappingVehicle(x,z,radius,floor,ignored)!=null;
    }

    private Vehicle overlappingVehicle(float x,float z,float radius,float floor,Vehicle ignored){
        int count=collect(x,z,3+radius,neighbors,true);
        for(int i=0;i<count;i++){
            Vehicle v=neighbors[i];
            if(v==ignored||Math.abs(v.y-floor)>.65f)continue;
            if(v.gap2(x,z)<radius*radius)return v;
        }
        return null;
    }

    boolean vehicleSolidAt(float x,float z,float radius,float height){
        return vehicleSolidAt(x,z,radius,height,null);
    }

    boolean vehicleSolidAt(float x,float z,float radius,float height,Vehicle exempt){
        int count=collect(x,z,3+radius,neighbors,true);
        Vehicle ignored=residentMoving==null?active:residentMoving;
        for(int i=0;i<count;i++){
            Vehicle v=neighbors[i];
            if(v==ignored||v==exempt||v.model.height==0||!v.coversHeight(height,0))continue;
            if(v.gap2(x,z)<radius*radius)return true;
        }
        return false;
    }

    void guardWalker(Runner r,float oldX,float oldZ){
        float floor=r.grounded?r.y:world.floorBelow(oldX,oldZ,r.y);
        Vehicle blocking=overlappingVehicle(r.x,r.z,WALKER_RADIUS,floor,active);
        if(blocking==null)return;
        if(blocking.motorcycleRider!=null&&r.grounded&&!r.fallen&&Math.abs(r.y-blocking.y)<=.42f){
            blocking.placeChassis(chassis,blocking.x,blocking.z,blocking.heading);
            if(chassis.circleContact(r.x,r.z,WALKER_RADIUS,contact)){
                float nx=contact.nx,nz=contact.nz;
                float closing=(velocityX(blocking)-r.vx)*nx+(velocityZ(blocking)-r.vz)*nz;
                if(closing>=WALKER_EJECTION_SPEED&&(r.x-oldX)*nx+(r.z-oldZ)*nz<-.001f
                        &&clearLine(oldX,oldZ,r.x,r.z,floor,WALKER_RADIUS))
                    dislodgeRider(blocking,-nx,-nz,Math.min(1f,.64f+(closing-WALKER_EJECTION_SPEED)*.14f));
            }
        }
        // A car can drift over a point that was safe before its own substep.
        if(blocking.gap2(oldX,oldZ)<WALKER_RADIUS*WALKER_RADIUS&&pushWalkerClear(r,blocking,floor))return;
        boolean xFree=!overlapsParked(r.x,oldZ,WALKER_RADIUS,floor)&&world.walkable(r.x,oldZ,floor);
        boolean zFree=!overlapsParked(oldX,r.z,WALKER_RADIUS,floor)&&world.walkable(oldX,r.z,floor);
        boolean slideX=xFree&&(!zFree||Math.abs(r.vx)>=Math.abs(r.vz));
        if(!slideX){r.x=oldX;r.vx=0;}
        if(slideX||!zFree){r.z=oldZ;r.vz=0;}
        r.speed=(float)Math.hypot(r.vx,r.vz);
        if(r.grounded){
            float support=world.floorNear(r.x,r.z,r.y);
            if(support>Float.NEGATIVE_INFINITY)r.y=support;
        }
    }

    private boolean pushWalkerClear(Runner r,Vehicle ride,float floor){
        float c=(float)Math.cos(ride.heading),s=(float)Math.sin(ride.heading);
        float dx=r.x-ride.x,dz=r.z-ride.z;
        float across=c*dx+s*dz,along=-s*dx+c*dz;
        float halfWidth=ride.model.width*.5f+WALKER_RADIUS+.004f;
        float halfLength=ride.model.length*.5f+WALKER_RADIUS+.004f;
        float nearest=MAX_WALKER_PUSH,bestX=r.x,bestZ=r.z,bestSupport=floor;
        for(int side=0;side<4;side++){
            boolean lateral=side<2;
            float edge=(side%2==0?1f:-1f)*(lateral?halfWidth:halfLength);
            float delta=edge-(lateral?across:along);
            float distance=Math.abs(delta);
            if(distance>=nearest)continue;
            float x=r.x+delta*(lateral?c:-s),z=r.z+delta*(lateral?s:c);
            float support=world.floorNear(x,z,floor);
            if(!Float.isFinite(support)||Math.abs(support-floor)>.18f||
                    !world.walkable(x,z,floor)||overlapsParked(x,z,WALKER_RADIUS,support)||
                    !clearLine(r.x,r.z,x,z,floor,WALKER_RADIUS))continue;
            nearest=distance;bestX=x;bestZ=z;bestSupport=support;
        }
        if(nearest==MAX_WALKER_PUSH)return false;
        float nx=(bestX-r.x)/nearest,nz=(bestZ-r.z)/nearest;
        float normalSpeed=r.vx*nx+r.vz*nz;
        float inward=Math.min(0,normalSpeed);
        r.x=bestX;r.z=bestZ;r.vx-=inward*nx;r.vz-=inward*nz;
        if(r.grounded)r.y=bestSupport;
        if(ride.kind==Kind.CAR){
            float movingX=ride.reboundX+s*ride.speed-dz*ride.reboundYaw;
            float movingZ=ride.reboundZ-c*ride.speed+dx*ride.reboundYaw;
            r.stumbleOnImpact(movingX*nx+movingZ*nz-normalSpeed,nx,nz);
        }
        r.speed=(float)Math.hypot(r.vx,r.vz);
        return true;
    }
    private boolean clearLine(float x,float z,float tx,float tz,float floor,float radius){
        int n=Math.max(1,(int)Math.ceil(Math.hypot(tx-x,tz-z)/.16));
        for(int i=1;i<=n;i++){
            float t=(float)i/n,px=x+(tx-x)*t,pz=z+(tz-z)*t;
            if(world.contactHeight(px,pz,radius,floor+.17f,floor,floor+Runner.STANDING_HEIGHT,contact))return false;
        }
        return true;
    }
    Vehicle nearby(Runner r){
        if(r.fallen||!r.grounded||r.tip>.12f)return null;
        boolean indoors=world.interiorAt(r.x,r.z);
        Vehicle closest=null;
        float best=1.55f*1.55f;
        int count=collect(r.x,r.z,4.3f,neighbors);
        for(int i=0;i<count;i++){
            Vehicle v=neighbors[i];
            if(v.courier||v.residentDriver||v.kind==Kind.MOTORCYCLE&&v.drifting()
                    ||indoors&&v.kind!=Kind.BICYCLE||Math.abs(v.y-r.y)>.42f)continue;
            float gap=v.gap2(r.x,r.z);
            if((gap<best||gap==best&&closest!=null&&v.id<closest.id)&&clearLine(r.x,r.z,v.x,v.z,r.y,.12f)){
                closest=v;best=gap;
            }
        }
        return closest;
    }

    Vehicle reserveCourierBike(float x,float z,float radius){
        Vehicle closest=null;
        float best=radius*radius;
        float floor=world.floor(x,z);
        int count=collect(x,z,radius,neighbors);
        for(int i=0;i<count;i++){
            Vehicle v=neighbors[i];
            if(v.kind!=Kind.BICYCLE||v==active||v.courier||v.residentDriver||v.drifting()||Math.abs(v.y-floor)>.22f)continue;
            float dx=v.x-x,dz=v.z-z,distance=dx*dx+dz*dz;
            if(distance<best&&clearLine(x,z,v.x,v.z,floor,.12f)){
                closest=v;best=distance;
            }
        }
        if(closest!=null)closest.courier=true;
        return closest;
    }

    Vehicle availableCourierRide(int id){
        Vehicle v=byId.get(id);
        return v!=null&&v!=active&&v.placed&&!v.courier&&!v.residentDriver&&!v.drifting()?v:null;
    }

    void setResidentWater(WaterSystem water){residentWater=water;}

    boolean residentRideAvailable(Vehicle v){
        return v!=null&&byId.get(v.id)==v&&v!=active&&v.placed&&!v.courier&&!v.residentDriver
                &&!v.drifting()&&Math.abs(v.speed)<=.02f;
    }

    Vehicle reserveResidentRide(Vehicle v){
        if(!residentRideAvailable(v)||!npcDriveFits(v,v.x,v.z,v.heading,v.ground,null))return null;
        v.stop();
        v.residentDriver=true;
        return v;
    }

    boolean residentDriving(Vehicle v){
        return v!=null&&v.fleet==this&&v.residentDriver;
    }

    void releaseResidentRide(Vehicle v){
        if(!residentDriving(v))return;
        v.stop();
        v.residentDriver=false;
        v.motorcycleRider=null;
        if(v==active&&frontPassenger!=null)exitResidentPassenger(frontPassenger);
    }

    boolean residentPassenger(){return active!=null&&frontPassenger!=null;}

    static float residentDoorX(Vehicle v,boolean passenger){
        return pointX(v,doorSide(v,passenger),v.kind==Kind.CAR?FRONT_SEAT_Z:0f);
    }

    static float residentDoorZ(Vehicle v,boolean passenger){
        return pointZ(v,doorSide(v,passenger),v.kind==Kind.CAR?FRONT_SEAT_Z:0f);
    }

    private static float doorSide(Vehicle v,boolean passenger){
        return Math.copySign(v.model.width*.5f+DOOR_CLEARANCE,passenger?1f:-1f);
    }

    private static float pointX(Vehicle v,float across,float along){
        return v.x+(float)Math.cos(v.heading)*across-(float)Math.sin(v.heading)*along;
    }

    private static float pointZ(Vehicle v,float across,float along){
        return v.z+(float)Math.sin(v.heading)*across+(float)Math.cos(v.heading)*along;
    }

    boolean residentDoorClear(Vehicle v,boolean passenger){
        return v!=null&&v.placed&&residentDoorFits(v,v.x,v.z,v.heading,v.y,passenger,
                v.kind==Kind.CAR?FRONT_SEAT_Z:0f,null);
    }

    boolean residentBoardable(Vehicle v,Runner r){
        if(active!=null||r==null||r.fallen||!r.grounded||r.climb.active()||r.tip>.12f||!finite(r.y)
                ||!residentDriving(v)||!v.placed||v.kind!=Kind.CAR||v.groundSpeed()>EXIT_SPEED||v.drifting()
                ||Math.abs(v.y-r.y)>.42f||v.gap2(r.x,r.z)>1.55f*1.55f)return false;
        float dx=r.x-v.x,dz=r.z-v.z,c=(float)Math.cos(v.heading),s=(float)Math.sin(v.heading);
        float across=c*dx+s*dz,along=c*dz-s*dx;
        boolean rightSide=across>=0f;
        float x=residentDoorX(v,rightSide),z=residentDoorZ(v,rightSide);
        return Math.abs(across)>=v.model.width*.5f&&Math.abs(along-FRONT_SEAT_Z)<=1.05f
                &&Math.abs(world.floorNear(x,z,v.y)-r.y)<=.20f&&residentDoorClear(v,rightSide)
                &&residentWalkLine(v,r.x,r.z,x,z,r.y);
    }

    boolean boardResidentPassenger(Vehicle v,Runner r){
        if(!residentBoardable(v,r))return false;
        active=v;
        frontPassenger=r;
        follow(r);
        return true;
    }

    boolean exitResidentPassenger(Runner r){
        if(!residentPassenger()||r!=frontPassenger||active.groundSpeed()>EXIT_SPEED||active.drifting())return false;
        Vehicle v=active;
        if(!npcPassengerExitFits(v,v.x,v.z,v.heading,v.y,passengerExit))return false;
        active=null;
        frontPassenger=null;
        r.x=passengerExit[0];r.y=passengerExit[1];r.z=passengerExit[2];r.heading=v.heading;
        r.vx=r.vy=r.vz=r.speed=r.turnRate=0f;
        r.grounded=true;
        return true;
    }

    /** Tests the exact live passenger egress against an uncommitted car pose. */
    boolean npcPassengerExitFits(Vehicle v,float x,float z,float heading,float y,float[] exit){
        if(v==null||v.kind!=Kind.CAR||exit!=null&&exit.length<3)return false;
        for(int option=0;option<CAR_EXITS.length*2;option++){
            if(residentExitFits(v,x,z,heading,y,true,option,exit))return true;
        }
        return false;
    }

    boolean npcDriverExitFits(Vehicle v,float x,float z,float heading,float y){
        if(v==null)return false;
        for(int option=0;option<residentDriverExitCount(v);option++){
            if(residentExitFits(v,x,z,heading,y,false,option,null))return true;
        }
        return false;
    }

    static int residentDriverExitCount(Vehicle v){
        return v.kind==Kind.CAR?CAR_EXITS.length*2:1;
    }

    boolean residentDriverExit(Vehicle v,int option,float[] exit){
        return residentExitFits(v,v.x,v.z,v.heading,v.y,false,option,exit);
    }

    private boolean residentExitFits(Vehicle v,float x,float z,float heading,float y,
                                     boolean passenger,int option,float[] exit){
        if(v.kind!=Kind.CAR)return residentDoorFits(v,x,z,heading,y,false,0f,exit);
        boolean rightSide=option<CAR_EXITS.length?passenger:!passenger;
        return residentDoorFits(v,x,z,heading,y,rightSide,CAR_EXITS[option%CAR_EXITS.length],exit);
    }

    private boolean residentDoorFits(Vehicle v,float x,float z,float heading,float y,boolean passenger,float along,float[] exit){
        if(v.fleet!=this||!finite(x)||!finite(z)||!finite(heading)||!finite(y))return false;
        float side=doorSide(v,passenger),c=(float)Math.cos(heading),s=(float)Math.sin(heading);
        float fromX=x-s*along,fromZ=z+c*along,doorX=fromX+c*side,doorZ=fromZ+s*side;
        float floor=world.floorNear(doorX,doorZ,y);
        if(!(Math.abs(floor-y)<=.17f)||!world.walkable(doorX,doorZ,floor)
                ||!residentWalkLine(v,fromX,fromZ,doorX,doorZ,floor))return false;
        if(exit!=null){exit[0]=doorX;exit[1]=floor;exit[2]=doorZ;}
        return true;
    }

    private boolean residentWalkLine(Vehicle v,float x,float z,float tx,float tz,float floor){
        int samples=Math.max(1,(int)Math.ceil(Math.hypot(tx-x,tz-z)/.16f));
        for(int i=1;i<=samples;i++){
            float t=(float)i/samples,px=x+(tx-x)*t,pz=z+(tz-z)*t;
            if(residentWet(px,pz,floor)
                    ||world.contactHeight(px,pz,WALKER_RADIUS,floor+.17f,floor,floor+Runner.STANDING_HEIGHT,contact)
                    ||overlapsVehicles(px,pz,WALKER_RADIUS,floor,v))return false;
        }
        return true;
    }

    boolean moveCourierBike(Vehicle bike,float x,float z,float heading,float dt){
        return moveCourierBike(bike,x,z,heading,dt,null);
    }

    boolean moveCourierBike(Vehicle bike,float x,float z,float heading,float dt,Runner pedestrian){
        if(bike==null||!bike.courier||byId.get(bike.id)!=bike)return false;
        return moveScriptedBike(bike,x,z,heading,dt,pedestrian);
    }

    Vehicle createTrafficMotorcycle(int index,GrishaMotorcycles.Bike pose){
        Model model=pose.variant==1?Model.SPORT_MOTORCYCLE:Model.MOTORCYCLE;
        Vehicle bike=new Vehicle(this,-1-index,model,pose.paint,pose.x,pose.z,pose.heading);
        bike.traffic=true;
        bike.placed=false;
        return bike;
    }

    boolean placeTrafficMotorcycle(Vehicle bike,GrishaMotorcycles.RoadPose pose,Runner pedestrian){
        float floor=world.floor(pose.x,pose.z);
        float rise=bike.model.step;
        sweepGround.sample(world,bike.model,pose.x,pose.z,(float)Math.sin(pose.heading),(float)Math.cos(pose.heading),
                floor+rise,floor+rise);
        if(pedestrian!=null&&active==null&&Math.abs(pedestrian.y-floor)<.55f
                &&bike.gap2(pedestrian.x,pedestrian.z,pose.x,pose.z,pose.heading)<.31f*.31f)return false;
        if(!fitsAt(bike,pose.x,pose.z,pose.heading,sweepGround))return false;
        bike.stop();
        bike.placed=true;
        bike.x=pose.x;bike.z=pose.z;bike.heading=pose.heading;bike.setGround(candidateGround);
        bike.speed=pose.speed;bike.lean=pose.lean;bike.steer=pose.steer;
        bike.spin=pose.spin;bike.rearSpin=pose.rearSpin;
        return true;
    }

    boolean moveTrafficMotorcycle(Vehicle bike,GrishaMotorcycles.RoadPose pose,float dt,Runner pedestrian){
        if(!bike.placed||bike.motorcycleRider==null)return false;
        if(!moveScriptedBike(bike,pose.x,pose.z,pose.heading,dt,active==null?pedestrian:null))return false;
        bike.lean=pose.lean;
        bike.steer=pose.steer;
        return true;
    }

    private boolean moveScriptedBike(Vehicle bike,float x,float z,float heading,float dt,Runner pedestrian){
        if(!(dt>0)||!finite(dt)||!finite(x)||!finite(z)||!finite(heading))return false;
        float dx=x-bike.x,dz=z-bike.z,turn=wrap(heading-bike.heading);
        float distance=(float)Math.hypot(dx,dz);
        if(distance>bike.kind.topSpeed*dt+.035f)return false;
        int steps=Math.max(1,(int)Math.ceil((distance+Math.abs(turn)*bike.model.length)/MOTION_SAMPLE));
        sweepGround.copyFrom(bike.ground);
        for(int i=1;i<=steps;i++){
            float t=(float)i/steps;
            float px=bike.x+dx*t,pz=bike.z+dz*t,angle=bike.heading+turn*t;
            boolean overlaps=pedestrian!=null&&Math.abs(pedestrian.y-sweepGround.level())<.55f&&
                    bike.gap2(pedestrian.x,pedestrian.z,px,pz,angle)<.28f*.28f;
            if(overlaps&&bike.traffic){
                bike.placeChassis(chassis,px,pz,angle);
                overlaps=chassis.circleContact(pedestrian.x,pedestrian.z,WALKER_RADIUS,contact);
                if(overlaps&&pedestrian.grounded&&!pedestrian.fallen){
                    float nx=contact.nx,nz=contact.nz;
                    float closing=(dx/dt-pedestrian.vx)*nx+(dz/dt-pedestrian.vz)*nz;
                    if(closing>=WALKER_EJECTION_SPEED&&clearLine(bike.x,bike.z,pedestrian.x,pedestrian.z,bike.y,.08f)
                            &&dislodgeRider(bike,-nx,-nz,Math.min(1f,.64f+(closing-WALKER_EJECTION_SPEED)*.14f)))return false;
                }
            }
            if(overlaps||!fitsAt(bike,px,pz,angle,sweepGround)){
                if(bike.traffic&&!overlaps&&active!=null&&impactVehicle==active
                        &&resolveRideImpact(bike,dx/dt,dz/dt,turn/dt))return false;
                bike.speed=bike.steer=0;
                if(bike.kind==Kind.MOTORCYCLE)bike.brakeLight=1f;
                return false;
            }
            sweepGround.copyFrom(candidateGround);
        }
        bike.x=x;bike.z=z;bike.heading=wrap(heading);bike.setGround(sweepGround);
        float nextSpeed=distance/dt;
        if(bike.kind==Kind.MOTORCYCLE)bike.brakeLight=nextSpeed<bike.speed-1.5f*dt?1f:0f;
        bike.speed=nextSpeed;
        float steer=distance<.002f?0:(float)Math.atan(turn*bike.kind.wheelbase/distance);
        bike.steer=approach(bike.steer,Math.max(-bike.kind.maxSteer,Math.min(bike.kind.maxSteer,steer)),2.9f*dt);
        bike.rollWheels(distance);
        if(bike.kind==Kind.BICYCLE)bike.pedal=wrap(bike.pedal+distance*1.58f);
        return true;
    }

    void releaseCourierBike(Vehicle bike){
        if(bike==null||!bike.courier||byId.get(bike.id)!=bike)return;
        bike.stop();bike.courier=false;bike.motorcycleRider=null;
    }

    boolean interact(Runner r){
        if(residentPassenger())return exitResidentPassenger(r);
        if(active==null){
            active=nearby(r);
            if(active==null)return false;
            follow(r);
            return true;
        }
        if(waterDrop!=null||active.groundSpeed()>EXIT_SPEED)return false;
        Vehicle v=active;
        float c=(float)Math.cos(v.heading),s=(float)Math.sin(v.heading);
        if(!passableSide(v,c,s,-1)&&!passableSide(v,c,s,1))return false;
        for(int i=0;i<EXIT_ACROSS.length;i++){
            float side=EXIT_ACROSS[i]*(v.model.width*.5f+.48f);
            float along=EXIT_ALONG[i]*(v.model.length*.5f+.58f);
            float x=v.x+c*side-s*along,z=v.z+s*side+c*along;
            float floor=world.floorNear(x,z,v.y);
            if(Math.abs(floor-v.y)>.17f||v.gap2(x,z)<.30f*.30f||overlapsParked(x,z,.30f,floor))continue;
            if(!clearLine(v.x,v.z,x,z,v.y,.29f))continue;
            r.x=x;r.z=z;r.y=floor;r.heading=v.heading;
            r.vx=r.vy=r.vz=r.speed=r.turnRate=0;
            v.stop();
            active=null;
            return true;
        }
        return false;
    }
    private boolean passableSide(Vehicle v,float c,float s,int side){
        // Leave a continuous pedestrian-width strip along at least one flank when parking.
        float offset=side*(v.model.width*.5f+.34f),length=v.model.length+.64f;
        int n=(int)Math.ceil(length/.22f);
        for(int i=0;i<=n;i++){
            float along=length*((float)i/n-.5f);
            float x=v.x+c*offset-s*along,z=v.z+s*offset+c*along;
            float floor=world.floorNear(x,z,v.y);
            if(Math.abs(v.y-floor)>.22f||overlapsParked(x,z,.29f,floor)||
                world.contactHeight(x,z,.29f,v.y+.17f,v.y,v.y+Runner.STANDING_HEIGHT,contact))return false;
        }
        return true;
    }
    static final class GroundSample {
        float frontLeft,frontRight,rearLeft,rearRight,bodyLift;

        void copyFrom(GroundSample source){
            frontLeft=source.frontLeft;frontRight=source.frontRight;
            rearLeft=source.rearLeft;rearRight=source.rearRight;bodyLift=source.bodyLift;
        }

        void sample(World world,Model model,float x,float z,float s,float c,float frontLimit,float rearLimit){
            float fx=x-s*model.frontAxle,fz=z+c*model.frontAxle;
            float rx=x-s*model.rearAxle,rz=z+c*model.rearAxle;
            float dx=c*model.track,dz=s*model.track;
            frontLeft=world.floorBelow(fx-dx,fz-dz,frontLimit);
            rearLeft=world.floorBelow(rx-dx,rz-dz,rearLimit);
            frontRight=model.track>0f?world.floorBelow(fx+dx,fz+dz,frontLimit):frontLeft;
            rearRight=model.track>0f?world.floorBelow(rx+dx,rz+dz,rearLimit):rearLeft;
            bodyLift=0f;
        }

        float front(){return (frontLeft+frontRight)*.5f;}
        float rear(){return (rearLeft+rearRight)*.5f;}
        float level(){return (front()+rear())*.5f+bodyLift;}

        float floorAt(float rearWeight,float rightWeight){
            float left=frontLeft+(rearLeft-frontLeft)*rearWeight;
            float right=frontRight+(rearRight-frontRight)*rearWeight;
            return left+(right-left)*rightWeight;
        }

        private static boolean withinStep(float to,float from,float rise,float drop){
            float change=to-from;
            return change<=rise&&change>=-drop;
        }

        boolean reachable(GroundSample from,float rise,float drop){
            return withinStep(frontLeft,from.frontLeft,rise,drop)&&withinStep(frontRight,from.frontRight,rise,drop)
                &&withinStep(rearLeft,from.rearLeft,rise,drop)&&withinStep(rearRight,from.rearRight,rise,drop);
        }

        float riseFrom(GroundSample from){
            return Math.max(Math.max(frontLeft-from.frontLeft,frontRight-from.frontRight),
                    Math.max(Math.max(rearLeft-from.rearLeft,rearRight-from.rearRight),bodyLift-from.bodyLift));
        }
    }

    boolean fits(Vehicle v,float x,float z,float heading){
        return fitsAt(v,x,z,heading,v.ground);
    }

    boolean npcDriveFits(Vehicle v,float x,float z,float heading,GroundSample from,GroundSample out){
        if(v==null||v.fleet!=this||from==null||!finite(x)||!finite(z)||!finite(heading)
                ||!fitsAt(v,x,z,heading,from,null,true))return false;
        if(out!=null)out.copyFrom(candidateGround);
        return true;
    }

    boolean residentTrafficAt(Vehicle driver,float x,float z,float heading){
        float s=(float)Math.sin(heading),c=(float)Math.cos(heading);
        int count=collect(x,z,driver.model.length*.5f+3f,neighbors,true);
        for(int i=0;i<count;i++){
            Vehicle other=neighbors[i];
            if(other!=driver&&Math.abs(driver.y-other.y)<1.35f&&parkedContact(driver.model,x,z,s,c,other))return true;
        }
        return false;
    }

    private boolean fitsAt(Vehicle v,float x,float z,float heading,GroundSample from){
        return fitsAt(v,x,z,heading,from,null);
    }

    private boolean fitsAt(Vehicle v,float x,float z,float heading,GroundSample from,WaterSystem shore){
        return fitsAt(v,x,z,heading,from,shore,v.residentDriver||v==active&&frontPassenger!=null);
    }

    private boolean fitsAt(Vehicle v,float x,float z,float heading,GroundSample from,WaterSystem shore,boolean resident){
        impactContact=false;impactVehicle=null;
        Model model=v.model;
        boolean car=v.kind==Kind.CAR;
        float step=model.step,s=(float)Math.sin(heading),c=(float)Math.cos(heading);
        float rise=step+.001f,drop=car?rise+.08f:rise;
        candidateGround.sample(world,model,x,z,s,c,from.front()+rise,from.rear()+rise);
        if(!candidateGround.reachable(from,rise,drop))return false;
        float y=candidateGround.level();
        if(resident&&residentWet(x,z,y))return false;
        Runner walker=v==residentMoving?residentPedestrian:null;
        if(walker!=null&&Math.abs(walker.y-y)<.84f
                &&v.gap2(walker.x,walker.z,x,z,heading)<WALKER_RADIUS*WALKER_RADIUS)return false;
        int count=collect(x,z,model.length*.5f+3,neighbors,true);
        for(int i=0;i<count;i++){
            Vehicle other=neighbors[i];
            if(other!=v&&Math.abs(y-other.y)<1.6f&&parkedContact(v.model,x,z,s,c,other)){
                impactFloor=Math.max(y,other.y);
                return false;
            }
        }

        // The discs enclose every section for terrain support and broad-phase.
        // Confirm car and motorcycle contacts against their mesh outlines.
        World.Footprint footprint=null;
        if((car||v.kind==Kind.MOTORCYCLE)&&shore==null){
            v.placeChassis(chassis,x,z,heading);
            footprint=chassis;
        }
        int rows=car?7:4,columns=car&&model!=Model.CAR?3:1;
        float width=footprint==null&&model==Model.CAR?v.kind.width:model.width;
        float slice=model.length/rows,strip=width/columns,radius=.5f*(float)Math.hypot(strip,slice);
        for(int i=0;i<rows;i++){
            float along=(i+.5f)*slice-model.length*.5f;
            float axle=Math.max(0,Math.min(1,(along-model.frontAxle)/(model.rearAxle-model.frontAxle)));
            for(int j=0;j<columns;j++){
                float across=(j+.5f)*strip-width*.5f;
                float px=x-s*along+c*across,pz=z+c*along+s*across;
                float side=columns==1?.5f:Math.max(0,Math.min(1,.5f+across/(2*model.track)));
                float sole=candidateGround.floorAt(axle,side);
                if(resident&&residentWet(px,pz,sole))return false;
                boolean indoorBlock=v.kind!=Kind.BICYCLE&&world.blocksVehicle(px,pz,radius,footprint);
                if(indoorBlock&&footprint==null)return false;
                boolean contactHere;
                if(shore!=null)contactHere=shore.vehicleShoreContact(px,pz,radius,sole,step,contact);
                else if(footprint!=null)contactHere=world.vehicleContact(px,pz,radius,sole+step,sole,contact,footprint);
                else contactHere=world.contactHeight(px,pz,radius,sole+step,sole,sole+Runner.STANDING_HEIGHT,contact);
                if(contactHere||indoorBlock){
                    if(contactHere&&shore==null&&contact.obstacle){
                        impactContact=true;
                        impactX=px;impactZ=pz;impactRadius=radius;impactFloor=sole;
                    }
                    return false;
                }
                float floor=world.floorBelow(px,pz,sole+step);
                if(floor>sole+rise||(!car&&floor<sole-.171f))return false;
                // Low obstacles between the wheels can push the underbody up.
                if(car)candidateGround.bodyLift=Math.max(candidateGround.bodyLift,floor-sole-model.clearance);
            }
        }
        return true;
    }

    private boolean residentWet(float x,float z,float y){
        return residentWater!=null&&y<=residentWater.level()+.12f&&residentWater.vehicleOverWater(x,z);
    }

    private boolean parkedContact(Model model,float x,float z,float s,float c,Vehicle other){
        float dx=other.x-x,dz=other.z-z;
        float halfLength=model.length*.5f,otherLength=other.model.length*.5f;
        float range=halfLength+otherLength+.5f;
        if(Math.abs(dx)>range||Math.abs(dz)>range)return false;
        float otherS=(float)Math.sin(other.heading),otherC=(float)Math.cos(other.heading);
        float aligned=Math.abs(c*otherC+s*otherS),skew=Math.abs(s*otherC-c*otherS);
        float halfWidth=model.width*.5f,otherWidth=other.model.width*.5f;
        // The shallowest of the four SAT axes gives the separating normal.
        float near=halfWidth+otherWidth*aligned+otherLength*skew+PARK_CLEARANCE-Math.abs(dx*c+dz*s);
        if(near<0)return false;
        float depth=halfLength+otherLength*aligned+otherWidth*skew+PARK_CLEARANCE-Math.abs(dz*c-dx*s);
        if(depth<0)return false;
        float nx=c,nz=s;
        if(depth<near){near=depth;nx=-s;nz=c;}
        depth=otherWidth+halfWidth*aligned+halfLength*skew+PARK_CLEARANCE-Math.abs(dx*otherC+dz*otherS);
        if(depth<0)return false;
        if(depth<near){near=depth;nx=otherC;nz=otherS;}
        depth=otherLength+halfLength*aligned+halfWidth*skew+PARK_CLEARANCE-Math.abs(dz*otherC-dx*otherS);
        if(depth<0)return false;
        if(depth<near){nx=-otherS;nz=otherC;}
        if(dx*nx+dz*nz>0){nx=-nx;nz=-nz;}
        vehicleNX=nx;vehicleNZ=nz;impactVehicle=other;

        // Project the facing features onto the tangent. Two parallel faces
        // share their overlapping span; a skewed corner gives a point.
        float across=c*nx+s*nz,along=c*nz-s*nx;
        float otherAcross=otherC*nx+otherS*nz,otherAlong=otherC*nz-otherS*nx;
        float center=tangentCenter(halfWidth,halfLength,across,along);
        float otherCenter=dz*nx-dx*nz-tangentCenter(otherWidth,otherLength,otherAcross,otherAlong);
        float halfSpan=tangentSpan(halfWidth,halfLength,across,along);
        float otherSpan=tangentSpan(otherWidth,otherLength,otherAcross,otherAlong);
        float tangent=(Math.max(center-halfSpan,otherCenter-otherSpan)+
                Math.min(center+halfSpan,otherCenter+otherSpan))*.5f;
        float normal=-halfWidth*Math.abs(across)-halfLength*Math.abs(along)+PARK_CLEARANCE*.5f;
        impactX=x+normal*nx-tangent*nz;
        impactZ=z+normal*nz+tangent*nx;
        return true;
    }

    private static float tangentCenter(float width,float length,float across,float along){
        return (Math.abs(across)>.001f?Math.copySign(width,across)*along:0)-
                (Math.abs(along)>.001f?Math.copySign(length,along)*across:0);
    }

    private static float tangentSpan(float width,float length,float across,float along){
        return (Math.abs(across)<=.001f?width*Math.abs(along):0)+
                (Math.abs(along)<=.001f?length*Math.abs(across):0);
    }
    private static float approach(float from,float to,float amount){
        return from<to?Math.min(to,from+amount):Math.max(to,from-amount);
    }

    void stepUnoccupied(float dt){
        if(driftingCount==0||!(dt>0)||!finite(dt))return;
        // Newly struck vehicles start moving on the next pass. A chain
        // of contacts never walks the entire parked fleet or recurses.
        int count=driftingCount;
        for(int i=0;i<count;i++){
            Vehicle v=drifting[i];
            if(v==active||v.courier||v.residentDriver||v.traffic&&v.motorcycleRider!=null||!v.placed||!v.drifting())continue;
            float fromX=v.x,fromY=v.y,fromZ=v.z,fromHeading=v.heading;
            advanceRebound(v,false,dt,null);
            notifyMoved(v,fromX,fromY,fromZ,fromHeading,dt);
        }
        int keep=0;
        for(int i=0;i<driftingCount;i++){
            Vehicle v=drifting[i];
            if(v!=active&&!v.courier&&!v.residentDriver&&(!v.traffic||v.motorcycleRider==null)&&v.placed&&v.drifting())drifting[keep++]=v;
            else v.queued=false;
        }
        Arrays.fill(drifting,keep,driftingCount,null);
        driftingCount=keep;
    }

    void step(Runner r,float steering,float throttle,boolean brake,float dt){
        step(r,steering,throttle,brake,dt,null);
    }
    void step(Runner r,float steering,float longitudinal,boolean brake,float dt,WaterSystem water){
        if(!(dt>0)||!finite(dt))return;
        stepUnoccupied(dt);
        Vehicle v=active;
        if(v==null)return;
        if(residentPassenger()){
            if(!v.residentDriver&&v.drifting())drive(v,frontPassenger,0f,0f,true,dt,null);
            else follow(frontPassenger);
            return;
        }
        if(waterDrop!=null){
            advanceWaterDrop(r,v,water,dt);
            return;
        }
        drive(v,r,steering,longitudinal,brake,dt,water);
    }

    void stepResidentRide(Vehicle v,float steering,float longitudinal,boolean brake,float dt,Runner pedestrian){
        if(!residentDriving(v)||!v.placed||!(dt>0f)||!finite(dt)||!finite(steering)||!finite(longitudinal))return;
        residentMoving=v;
        residentPedestrian=active==null?pedestrian:null;
        try{
            drive(v,v==active?frontPassenger:null,Math.max(-1f,Math.min(1f,steering)),longitudinal,brake,
                    Math.min(dt,.10f),null);
        }finally{
            residentPedestrian=null;
            residentMoving=null;
        }
    }

    private void drive(Vehicle v,Runner r,float steering,float longitudinal,boolean brake,float dt,WaterSystem water){
        float fromX=v.x,fromY=v.y,fromZ=v.z,fromHeading=v.heading;
        float fromSpin=v.spin;
        if(pedestrianContacts!=null&&v.kind==Kind.CAR)beforePedestrianContact.copyFrom(v.ground);
        float demand=Math.max(-1,Math.min(1,longitudinal));
        if(Math.abs(demand)<=.04f)demand=0;
        Kind k=v.kind;
        if(k==Kind.MOTORCYCLE)v.brakeLight=brake||v.speed>0&&demand<0?1f:0f;
        if(v.drifting()){
            double along=v.reboundX*Math.sin(v.heading)-v.reboundZ*Math.cos(v.heading);
            advanceRebound(v,brake||demand*along<0,dt,water);
            finishDryDrive(r,v,fromX,fromY,fromZ,fromHeading,fromSpin,dt);
            return;
        }
        boolean residentCar=v==residentMoving&&k==Kind.CAR;
        float topSpeed=residentCar?RESIDENT_CAR_TOP_SPEED:k.topSpeed;
        float old=v.speed,abs=Math.abs(old),ratio=abs/topSpeed;
        boolean braking=brake||old*demand<0;
        float wheelbase=v.model.rearAxle-v.model.frontAxle;
        float steeringLimit=k.maxSteer/(1+2.7f*ratio*ratio);
        if(k==Kind.MOTORCYCLE){
            // The lateral load is speed squared times curvature.
            steeringLimit=Math.min(k.maxSteer,(float)Math.atan2(MOTORCYCLE_CORNER_GRIP*wheelbase,abs*abs));
        }
        float steerTarget=steering*steeringLimit;
        float manoeuvreSpeed=k==Kind.CAR?4.5f:2.65f;
        v.steer=approach(v.steer,steerTarget,(k==Kind.CAR?1.75f:2.9f)*dt);
        if(k==Kind.MOTORCYCLE)v.steer=Math.max(-steeringLimit,Math.min(steeringLimit,v.steer));

        if(braking){
            // Opposite input slows the vehicle to zero before it can change direction.
            float brakeForce=brake?1:Math.abs(demand);
            v.speed=approach(old,0,k.brakes*brakeForce*dt);
        }else if(demand!=0){
            float strength=Math.abs(demand);
            float target=strength*(demand>0?topSpeed:-k.reverseSpeed);
            if(demand>0&&v.straightAssist)target=Math.min(target,manoeuvreSpeed);
            float fullAcceleration=residentCar?11.4f:k.acceleration;
            float falloff=residentCar?.48f:.72f;
            float acceleration=demand>0?fullAcceleration*(1-falloff*Math.min(1,ratio)):k.reverseAcceleration;
            v.speed=approach(old,target,acceleration*strength*dt);
        }else{
            // Forward momentum coasts. Letting go of reverse quickly stops the manoeuvre.
            float drag=old<0?k.brakes*.68f:(k==Kind.CAR?.28f:k==Kind.SCOOTER?.46f:.37f)+.013f*abs;
            v.speed=approach(old,0,drag*dt);
        }

        float distance=(old+v.speed)*.5f*dt;
        // Centering the stick after an assisted move must not swing the body while the wheels recenter.
        boolean straight=v.straightAssist&&steerTarget==0&&v.steer!=0;
        float turn=straight?0:distance*(float)Math.tan(v.steer)/wheelbase;
        if(k==Kind.CAR){
            // Slip develops only above manoeuvring speed.
            float gripLoss=Math.max(0,(v.speed-manoeuvreSpeed)/topSpeed);
            float targetSlip=Math.max(-.19f,Math.min(.19f,-v.steer*gripLoss*1.45f));
            v.slip=gripLoss==0?0:v.slip+(targetSlip-v.slip)*Math.min(1,dt*5.3f);
        }

        boolean powered=demand>0&&!braking;
        boolean kicked=false;
        if(distance!=0){
            boolean precision=abs<=manoeuvreSpeed||v.straightAssist;
            // Preview the requested steering before it builds up and points the body into a narrow gap.
            if(precision&&turn!=0){
                float ahead=Math.copySign(k==Kind.CAR?.43f:.24f,distance);
                float previewSteer=steerTarget*v.steer>0&&Math.abs(steerTarget)>Math.abs(v.steer)?steerTarget:v.steer;
                float previewTurn=ahead*(float)Math.tan(previewSteer)/wheelbase;
                if(!travel(v,ahead,previewTurn,false)&&travel(v,ahead,0,false)){
                    turn=0;
                    straight=true;
                }
            }
            boolean moved=travel(v,distance,turn,true);
            if(!moved&&precision&&turn!=0){
                turn=0;
                straight=true;
                moved=travel(v,distance,0,true);
            }
            v.straightAssist=straight;
            if(!moved){
                boolean broke=false;
                boolean touchedRide=impactVehicle!=null;
                if(water!=null&&!braking&&startWaterDrop(v,distance,turn,water)){
                    advanceWaterDrop(r,v,water,dt);
                    return;
                }
                float bearing=v.heading+turn*.5f+v.slip;
                if(k==Kind.CAR||k==Kind.MOTORCYCLE||touchedRide){
                    travel(v,distance,turn,true,null,true);
                    float vx=(float)Math.sin(bearing)*distance/dt;
                    float vz=-(float)Math.cos(bearing)*distance/dt;
                    if(impactVehicle!=null){
                        float yaw=turn/dt;
                        float axle=k==Kind.CAR?v.model.rearAxle:0;
                        resolveRideImpact(v,vx+axle*(float)Math.cos(v.heading)*yaw,
                                vz+axle*(float)Math.sin(v.heading)*yaw,yaw);
                    }else if((k==Kind.CAR||k==Kind.MOTORCYCLE)&&impactContact)
                        broke=resolveStaticImpact(v,water,vx,vz)==StaticImpact.BROKE;
                }
                if(!broke)v.speed=v.slip=turn=0;
            }else if(k!=Kind.CAR&&distance<0){
                v.backPhase-=distance/BikeRig.PUSH_CYCLE_METRES;
                if(v.backPhase>=1)v.backPhase%=1;
            }else if(k==Kind.BICYCLE&&powered){
                v.pedal=(float)Math.IEEEremainder(v.pedal+distance*1.58f,2*Math.PI);
            }else if(k==Kind.SCOOTER&&powered&&v.kickTravel<MIN_KICK_CYCLE){
                kicked=true;
                v.kickTravel=Math.min(MIN_KICK_CYCLE,v.kickTravel+distance);
            }
        }
        if(v==residentMoving&&!v.residentDriver){
            finishDryDrive(r,v,fromX,fromY,fromZ,fromHeading,fromSpin,dt);
            return;
        }
        if(k==Kind.CAR){
            float loadTransfer=Math.max(-.055f,Math.min(.038f,(v.speed-old)/dt*.007f));
            v.pitch+=(loadTransfer-v.pitch)*Math.min(1,dt*6.8f);
        }else{
            boolean pushingBack=v.speed<0||demand<0&&!braking&&v.speed==0;
            v.backBlend=approach(v.backBlend,pushingBack?1:0,5.5f*dt);
            if(k==Kind.SCOOTER){
                v.kickBlend=approach(v.kickBlend,kicked?1:0,7f*dt);
                if(v.kickBlend==0&&!kicked&&v.speed<=0)v.kickTravel=0;
            }
        }
        float lateral=v.speed*turn/dt;
        float bank=k==Kind.CAR?.0046f:-.042f;
        float bankLimit=k==Kind.CAR?.075f:.25f;
        float leanTarget=k==Kind.MOTORCYCLE?-(float)Math.atan(lateral/9.81f)
                :Math.max(-bankLimit,Math.min(bankLimit,lateral*bank));
        v.lean+=(leanTarget-v.lean)*Math.min(1,dt*7);
        finishDryDrive(r,v,fromX,fromY,fromZ,fromHeading,fromSpin,dt);
    }

    private void finishDryDrive(Runner r,Vehicle v,float fromX,float fromY,float fromZ,
                                float fromHeading,float fromSpin,float dt){
        if(pedestrianContacts!=null&&v.kind==Kind.CAR&&(fromX!=v.x||fromY!=v.y||fromZ!=v.z||fromHeading!=v.heading)
                &&!pedestrianContacts.separate(v,fromX,fromY,fromZ,fromHeading,dt)){
            // The chassis and a pedestrian could not both fit against the world on this substep.
            v.x=fromX;v.z=fromZ;v.heading=fromHeading;v.spin=fromSpin;
            v.setGround(beforePedestrianContact);
            v.stop();
        }
        if(r!=null)follow(r);
        notifyMoved(v,fromX,fromY,fromZ,fromHeading,dt);
    }

    private void notifyMoved(Vehicle v,float fromX,float fromY,float fromZ,float fromHeading,float dt){
        if(impactListener!=null&&(fromX!=v.x||fromY!=v.y||fromZ!=v.z||fromHeading!=v.heading))
            impactListener.moved(v,fromX,fromY,fromZ,fromHeading,dt);
    }

    private void notifyCollision(Vehicle v,Vehicle other,World.Solid solid,float x,float z,
                                 float nx,float nz,float closing){
        if(impactListener!=null&&closing>=IMPACT_EVENT_SPEED)
            impactListener.collided(v,other,solid,x,impactFloor+.42f,z,nx,nz,closing);
    }

    private float inverseMass(Vehicle v){
        return 1/(v.model.mass+(v==active?RIDER_MASS:0)+(v.residentDriver||v.motorcycleRider!=null?RIDER_MASS:0));
    }

    private static float velocityX(Vehicle v){
        return v.reboundX+(float)Math.sin(v.heading+v.slip)*v.speed;
    }

    private static float velocityZ(Vehicle v){
        return v.reboundZ-(float)Math.cos(v.heading+v.slip)*v.speed;
    }

    private boolean dislodgeRider(Vehicle v,float nx,float nz,float strength){
        float vx=velocityX(v),vz=velocityZ(v);
        if(!ejectRider(v,nx,nz,vx,vz,strength))return false;
        float push=.8f+strength*.85f;
        float twist=((float)Math.sin(v.heading)*nz+(float)Math.cos(v.heading)*nx)*1.3f;
        setDrift(v,vx*.79f+nx*push,vz*.79f+nz*push,twist);
        bankAfterEjection(v,nx,nz,strength);
        return true;
    }

    private static boolean ejectRider(Vehicle v,float nx,float nz,float vx,float vz,float strength){
        if(v.motorcycleRider==null||!v.motorcycleRider.eject(nx,nz,vx,vz,strength))return false;
        v.motorcycleRider=null;
        v.courier=false;
        return true;
    }

    private static void bankAfterEjection(Vehicle v,float nx,float nz,float strength){
        float across=(float)Math.cos(v.heading)*nx+(float)Math.sin(v.heading)*nz;
        v.lean=-Math.copySign(.31f+.23f*strength,Math.abs(across)>.12f?across:v.lean);
        v.brakeLight=0f;
    }

    private boolean resolveRideImpact(Vehicle v,float vx,float vz,float yaw){
        Vehicle other=impactVehicle;
        float nx=vehicleNX,nz=vehicleNZ;
        float arm=(impactX-v.x)*nz-(impactZ-v.z)*nx;
        float otherArm=(impactX-other.x)*nz-(impactZ-other.z)*nx;
        boolean fixed=other.courier||other.traffic&&other.motorcycleRider!=null||other==active&&waterDrop!=null;
        float otherVX=other.reboundX+(float)Math.sin(other.heading)*other.speed;
        float otherVZ=other.reboundZ-(float)Math.cos(other.heading)*other.speed;
        float otherYaw=other.reboundYaw;
        float invMass=inverseMass(v),otherInvMass=inverseMass(other);
        boolean hitRider=false, lostRider=false;
        float strength=0f;
        if(v==active&&other.motorcycleRider!=null||other==active&&v.motorcycleRider!=null){
            float riderClosing=(otherVX-vx)*nx+(otherVZ-vz)*nz-yaw*arm+otherYaw*otherArm;
            float floor=Math.max(v.y,other.y);
            if(riderClosing>=VEHICLE_EJECTION_SPEED&&Math.abs(v.y-other.y)<.55f
                    &&clearLine(v.x,v.z,other.x,other.z,floor,.04f)){
                strength=Math.min(1f,.62f+(riderClosing-VEHICLE_EJECTION_SPEED)*.062f);
                if(v==active)hitRider=ejectRider(other,-nx,-nz,otherVX,otherVZ,strength);
                else lostRider=ejectRider(v,nx,nz,vx,vz,strength);
                if(hitRider)fixed=false;
            }
        }
        if(fixed){otherVX=otherVZ=otherYaw=otherInvMass=0f;}
        // Rotation adds yaw * (r cross n) to velocity at the contact point.
        float closing=(otherVX-vx)*nx+(otherVZ-vz)*nz-yaw*arm+otherYaw*otherArm;
        if(closing<MIN_IMPULSE_SPEED)return false;
        float invInertia=invMass*v.model.yawFactor,otherInvInertia=otherInvMass*other.model.yawFactor;
        float restitution=closing<REBOUND_THRESHOLD?0:REBOUND_RESTITUTION;
        float impulse=closing*(1+restitution)/(invMass+otherInvMass+
                arm*arm*invInertia+otherArm*otherArm*otherInvInertia);
        if(v.traffic&&v.motorcycleRider!=null)v.stop();
        else setDrift(v,vx+impulse*invMass*nx,vz+impulse*invMass*nz,yaw+impulse*arm*invInertia);
        if(!fixed)setDrift(other,otherVX-impulse*otherInvMass*nx,otherVZ-impulse*otherInvMass*nz,
                otherYaw-impulse*otherArm*otherInvInertia);
        if(hitRider)bankAfterEjection(other,-nx,-nz,strength);
        if(lostRider)bankAfterEjection(v,nx,nz,strength);
        notifyCollision(v,other,null,impactX,impactZ,nx,nz,closing);
        return true;
    }

    private void setDrift(Vehicle v,float vx,float vz,float yaw){
        float scale=Math.min(1,v.kind.topSpeed/(float)Math.hypot(vx,vz));
        v.speed=v.slip=0;
        v.reboundX=vx*scale;v.reboundZ=vz*scale;
        v.reboundYaw=Math.max(-MAX_IMPACT_SPIN,Math.min(MAX_IMPACT_SPIN,yaw));
        if(v!=active&&!v.residentDriver&&!v.queued&&v.drifting()){
            v.queued=true;
            drifting[driftingCount++]=v;
        }
    }

    private enum StaticImpact { NONE, BLOCKED, BROKE }

    private StaticImpact resolveStaticImpact(Vehicle v,WaterSystem water,float vx,float vz){
        World.Solid obstacle=contact.solid;
        float nx=contact.nx,nz=contact.nz;
        boolean retest=false;
        if(water!=null&&water.vehicleShoreApproach(v.x,v.z,v.y)){
            if(!water.vehicleShoreContact(impactX,impactZ,impactRadius,impactFloor,v.model.step,contact))
                return StaticImpact.NONE;
            if(obstacle!=contact.solid){
                obstacle=contact.solid;nx=contact.nx;nz=contact.nz;retest=true;
            }
        }
        float hitX=impactX,hitZ=impactZ;
        float speed=(float)Math.hypot(vx,vz);
        if((v.kind==Kind.CAR||v.kind==Kind.MOTORCYCLE)&&obstacle!=null&&!retest&&speed>0
                &&chassis.impact(obstacle,vx/speed,vz/speed)){
            nx=chassis.strikeNX;nz=chassis.strikeNZ;
            hitX=chassis.strikeX;hitZ=chassis.strikeZ;
        }
        float normal=vx*nx+vz*nz;
        if(normal>=0)return StaticImpact.NONE;
        World.Breakable prop=obstacle==null?null:obstacle.breakable;
        if(v.kind==Kind.CAR&&prop!=null){
            boolean fence=prop.kind==World.BreakableKind.FENCE;
            if(-normal>=(fence?FENCE_BREAK_SPEED:TREE_BREAK_SPEED)&&world.breakObstacle(obstacle)){
                // Only the committed contact can break a prop. The next substep starts from the clear pose.
                float retained=fence?.82f:.66f;
                v.speed*=retained;
                v.reboundX*=retained;v.reboundZ*=retained;v.reboundYaw*=retained;
                v.pitch=-Math.min(.09f,.016f-normal*.0035f);
                notifyCollision(v,null,obstacle,hitX,hitZ,nx,nz,-normal);
                return StaticImpact.BROKE;
            }
        }
        // Like Box2D's restitution threshold, a slow contact comes to rest without a bounce.
        if(v.kind==Kind.CAR&&normal<=-REBOUND_THRESHOLD){
            float rebound=-normal*REBOUND_RESTITUTION;
            float lever=(hitX-v.x)*nz-(hitZ-v.z)*nx;
            // The off-centre strike also loads the tires laterally as the chassis turns.
            float shear=Math.max(-1.25f,Math.min(1.25f,lever*(-normal)*.19f));
            v.reboundX=(vx-normal*nx)*.53f+rebound*nx-shear*nz;
            v.reboundZ=(vz-normal*nz)*.53f+rebound*nz+shear*nx;
            float scale=Math.min(1,5.8f/v.groundSpeed());
            v.reboundX*=scale;v.reboundZ*=scale;
            v.reboundYaw=Math.max(-1.55f,Math.min(1.55f,lever*(-normal)*.16f));
            v.pitch=-Math.min(.13f,.028f-normal*.006f);
        }else if(v.kind==Kind.CAR){
            // A light normal impact removes the inward motion. Friction slows travel along the surface.
            float tangentX=vx-normal*nx,tangentZ=vz-normal*nz;
            float tangentSpeed=(float)Math.hypot(tangentX,tangentZ);
            float retained=Math.max(0f,1f+.60f*normal/Math.max(.001f,tangentSpeed));
            v.reboundX=tangentX*retained;v.reboundZ=tangentZ*retained;v.reboundYaw=0f;
        }else v.reboundX=v.reboundZ=v.reboundYaw=0;
        notifyCollision(v,null,obstacle,hitX,hitZ,nx,nz,-normal);
        return StaticImpact.BLOCKED;
    }

    private void advanceRebound(Vehicle v,boolean brake,float dt,WaterSystem water){
        float dx=v.reboundX*dt,dz=v.reboundZ*dt,turn=v.reboundYaw*dt;
        if(!slide(v,dx,dz,turn)){
            boolean resolved=impactVehicle!=null?resolveRideImpact(v,v.reboundX,v.reboundZ,v.reboundYaw):
                    impactContact&&resolveStaticImpact(v,water,v.reboundX,v.reboundZ)!=StaticImpact.NONE;
            if(!resolved){
                v.reboundYaw=0;
                if(turn==0)v.reboundX=v.reboundZ=0;
            }
        }
        float drag=brake?14f:v==active||v.residentDriver?REBOUND_DRAG:PARKED_DRAG;
        float grip=(float)Math.exp(-drag*dt);
        v.reboundX*=grip;v.reboundZ*=grip;v.reboundYaw*=grip;
        v.pitch*=grip;v.lean*=grip;
        if(v.groundSpeed()<.07f&&Math.abs(v.reboundYaw)<.035f)v.reboundX=v.reboundZ=v.reboundYaw=0;
    }

    private boolean slide(Vehicle v,float dx,float dz,float turn){
        float distance=(float)Math.hypot(dx,dz)+Math.abs(turn)*v.model.length;
        int steps=Math.max(1,(int)Math.ceil(distance/MOTION_SAMPLE));
        float clear=0f;
        boolean reached=true;
        sweepGround.copyFrom(v.ground);
        for(int i=1;i<=steps;i++){
            float t=(float)i/steps;
            if(!probeSlide(v,dx,dz,turn,t)){
                reached=false;
                float blocked=t;
                for(int refine=0;refine<6;refine++){
                    float middle=(clear+blocked)*.5f;
                    if(probeSlide(v,dx,dz,turn,middle)){
                        clear=middle;
                        sweepGround.copyFrom(candidateGround);
                    }else blocked=middle;
                }
                probeSlide(v,dx,dz,turn,blocked);
                break;
            }
            clear=t;
            sweepGround.copyFrom(candidateGround);
        }
        v.x+=dx*clear;v.z+=dz*clear;v.heading=wrap(v.heading+turn*clear);v.setGround(sweepGround);
        v.rollWheels(clear*(dx*(float)Math.sin(v.heading)-dz*(float)Math.cos(v.heading)));
        return reached;
    }

    private boolean probeSlide(Vehicle v,float dx,float dz,float turn,float time){
        return fitsAt(v,v.x+dx*time,v.z+dz*time,v.heading+turn*time,sweepGround);
    }

    boolean droppingIntoWater(){return waterDrop!=null;}
    boolean airborne(){return waterDrop!=null&&waterDrop.vy<0;}

    private boolean startWaterDrop(Vehicle v,float distance,float turn,WaterSystem water){
        if(!water.vehicleShoreApproach(v.x,v.z,v.y)||!travel(v,distance,turn,false,water))return false;
        float bearing=v.heading+turn*.5f+v.slip,sign=Math.signum(distance);
        float ux=(float)Math.sin(bearing)*sign,uz=-(float)Math.cos(bearing)*sign;
        // Clear the entire chassis over the lip before it descends. The same
        // discs as the dry drive check every part of the swept approach.
        float radius=.5f*(float)Math.hypot(v.model.length,v.model.width)+.08f;
        float limit=v.model.length+1.15f;
        float shoreX=v.x,shoreZ=v.z;
        boolean crossed=false;
        sweepGround.copyFrom(v.ground);
        for(float along=MOTION_SAMPLE;along<=limit;along+=MOTION_SAMPLE){
            float x=v.x+ux*along,z=v.z+uz*along;
            if(!fitsAt(v,x,z,v.heading,sweepGround,water))return false;
            sweepGround.copyFrom(candidateGround);
            if(!water.vehicleOverWater(x,z)){
                if(crossed)return false;
                shoreX=x;shoreZ=z;
                continue;
            }
            crossed=true;
            if(water.vehicleSplashFits(x,z,radius)){
                waterDrop=new WaterDrop(v,ux,uz,along,shoreX,shoreZ,radius);
                return true;
            }
        }
        return false;
    }

    private void advanceWaterDrop(Runner r,Vehicle v,WaterSystem water,float dt){
        WaterDrop drop=waterDrop;
        if(water==null){
            cancelWaterDrop(r,v,drop);
            return;
        }
        float fromX=v.x,fromY=v.y,fromZ=v.z,fromHeading=v.heading;
        if(drop.travelled<drop.rollout){
            float distance=Math.min(drop.rollout-drop.travelled,drop.speed*dt);
            int samples=Math.max(1,(int)Math.ceil(distance/MOTION_SAMPLE));
            float x=v.x,z=v.z;
            sweepGround.copyFrom(v.ground);
            for(int i=1;i<=samples;i++){
                float along=drop.travelled+distance*i/samples;
                x=drop.x+drop.ux*along;z=drop.z+drop.uz*along;
                if(!fitsAt(v,x,z,v.heading,sweepGround,water)){
                    cancelWaterDrop(r,v,drop);
                    return;
                }
                sweepGround.copyFrom(candidateGround);
            }
            drop.travelled+=distance;
            v.x=x;v.z=z;v.setGround(sweepGround);
            v.rollWheels(Math.copySign(distance,v.speed));
            follow(r);
            notifyMoved(v,fromX,fromY,fromZ,fromHeading,dt);
            return;
        }

        float distance=drop.speed*dt;
        int steps=Math.max(1,(int)Math.ceil(distance/MOTION_SAMPLE));
        for(int i=0;i<steps;i++){
            float x=v.x+drop.ux*distance/steps,z=v.z+drop.uz*distance/steps;
            if(!water.vehicleSplashFits(x,z,drop.radius)||!fitsAt(v,x,z,v.heading,v.ground,water)){
                drop.speed=v.speed=0;
                break;
            }
            v.x=x;v.z=z;
        }
        index(v);
        final float gravity=9.81f;
        v.y=Math.max(water.level(),v.y+drop.vy*dt-.5f*gravity*dt*dt);
        drop.vy-=gravity*dt;
        v.pitch=approach(v.pitch,-.12f*Math.signum(v.speed),.25f*dt);
        follow(r);
        r.grounded=false;r.vy=drop.vy;
        if(v.y>water.level()){
            notifyMoved(v,fromX,fromY,fromZ,fromHeading,dt);
            return;
        }
        if(water.enterFromVehicle(r,drop.shoreX,drop.shoreZ,drop.ux,drop.uz)){
            notifyMoved(v,fromX,fromY,fromZ,fromHeading,dt);
            active=null;waterDrop=null;
            recoverDryVehicle(v,drop);
        }else cancelWaterDrop(r,v,drop);
    }

    private void recoverDryVehicle(Vehicle v,WaterDrop drop){
        v.placed=false;
        if(!restoreParking(v,new float[]{drop.x,drop.z,drop.heading,drop.y},RESTORE_SEARCH) &&
                !restoreParking(v,new float[]{v.homeX,v.homeZ,v.homeHeading,v.homeY},RESTORE_SEARCH) &&
                !restoreParking(v,new float[]{world.spawnX,world.spawnZ,v.homeHeading,
                        world.floor(world.spawnX,world.spawnZ)},RESTORE_SEARCH)){
            setParking(v,v.homeX,v.homeZ,v.homeHeading,v.homeY);
        }
        v.stop();
    }

    private void cancelWaterDrop(Runner r,Vehicle v,WaterDrop drop){
        waterDrop=null;
        recoverDryVehicle(v,drop);
        if(v.placed)follow(r);
        else { active=null; restoreWalker(r); }
    }

    private boolean travel(Vehicle v,float distance,float turn,boolean commit){
        return travel(v,distance,turn,commit,null);
    }

    private boolean travel(Vehicle v,float distance,float turn,boolean commit,WaterSystem shore){
        return travel(v,distance,turn,commit,shore,false);
    }

    private boolean travel(Vehicle v,float distance,float turn,boolean commit,WaterSystem shore,
                           boolean refineImpact){
        // In the car, steering moves the nose around the rear axle.
        float axle=v.kind==Kind.CAR?v.model.rearAxle:0;
        float axleX=v.x-(float)Math.sin(v.heading)*axle,axleZ=v.z+(float)Math.cos(v.heading)*axle;
        int steps=Math.max(1,(int)Math.ceil((Math.abs(distance)+Math.abs(turn)*v.model.length)/MOTION_SAMPLE));
        float x=v.x,z=v.z,heading=v.heading,climb=0f,clear=0f;
        boolean reached=true;
        sweepGround.copyFrom(v.ground);
        for(int i=1;i<=steps;i++){
            float t=(float)i/steps;
            if(!probeTravel(v,distance,turn,axle,axleX,axleZ,t,shore)){
                if(!refineImpact)return false;
                reached=false;
                // Keep the last clear pose and refine only the first blocked
                // interval. Do not retry past it or consume the motion twice.
                float blocked=t;
                for(int refine=0;refine<6;refine++){
                    float middle=(clear+blocked)*.5f;
                    if(probeTravel(v,distance,turn,axle,axleX,axleZ,middle,shore)){
                        clear=middle;x=probeX;z=probeZ;heading=probeHeading;
                        climb=Math.max(climb,candidateGround.riseFrom(sweepGround));
                        sweepGround.copyFrom(candidateGround);
                    }else blocked=middle;
                }
                // Re-evaluate the closest blocked pose for the rebound normal.
                probeTravel(v,distance,turn,axle,axleX,axleZ,blocked,shore);
                break;
            }
            clear=t;x=probeX;z=probeZ;heading=probeHeading;
            if(commit&&v.kind==Kind.CAR)climb=Math.max(climb,candidateGround.riseFrom(sweepGround));
            sweepGround.copyFrom(candidateGround);
        }
        if(commit){
            v.x=x;v.z=z;v.heading=wrap(heading);v.setGround(sweepGround);
            if(climb>.035f)v.speed*=1f-Math.min(.24f,(climb-.035f)*.62f);
            v.rollWheels(distance*clear);
        }
        return reached;
    }

    private boolean probeTravel(Vehicle v,float distance,float turn,float axle,float axleX,float axleZ,
                                float time,WaterSystem shore){
        probeHeading=v.heading+turn*time;
        float bearing=v.heading+turn*time*.5f+v.slip;
        probeX=axleX+(float)Math.sin(bearing)*distance*time+(float)Math.sin(probeHeading)*axle;
        probeZ=axleZ-(float)Math.cos(bearing)*distance*time-(float)Math.cos(probeHeading)*axle;
        return fitsAt(v,probeX,probeZ,probeHeading,sweepGround,shore);
    }
    private void follow(Runner r){
        Vehicle v=active;
        float s=(float)Math.sin(v.heading),c=(float)Math.cos(v.heading);
        if(r==frontPassenger){
            r.x=pointX(v,FRONT_SEAT_X,FRONT_SEAT_Z);
            r.z=pointZ(v,FRONT_SEAT_X,FRONT_SEAT_Z);
        }else{
            r.x=v.x;r.z=v.z;
        }
        r.y=v.y;r.heading=v.heading;
        r.vx=s*v.speed+v.reboundX;r.vz=-c*v.speed+v.reboundZ;r.vy=0;r.speed=v.groundSpeed();
        r.tip=r.stepOffset=r.compression=r.stride=r.runBlend=0;r.grounded=true;
    }
    float[] snapshot(){
        float[] state=new float[SAVE_HEADER+vehicles.length*SAVE_FIELDS];
        state[0]=SAVE_VERSION;
        state[1]=active==null||residentPassenger()?-1:active.id;
        for(int i=0;i<vehicles.length;i++){
            Vehicle v=vehicles[i];int at=SAVE_HEADER+i*SAVE_FIELDS;
            state[at]=v.id;
            if(v==active&&waterDrop!=null){
                state[at+1]=waterDrop.x;state[at+2]=waterDrop.z;
                state[at+3]=waterDrop.heading;state[at+4]=waterDrop.y;
            }else{
                state[at+1]=v.x;state[at+2]=v.z;state[at+3]=v.heading;state[at+4]=v.y;
            }
        }
        return state;
    }

    void restoreParked(float[] state){
        restore(state,null);
    }

    void restore(float[] state,Runner r){
        if(!validSave(state)){
            if(r!=null&&active==null)restoreWalker(r);
            return;
        }
        float[] previous=snapshot();
        Map<Integer,float[]> parking=new HashMap<>();
        Vehicle seat;
        if(state[0]==SAVE_VERSION){
            seat=byId.get((int)state[1]);
            for(int at=SAVE_HEADER;at<state.length;at+=SAVE_FIELDS){
                int id=(int)state[at];
                if(parking.put(id,new float[]{state[at+1],state[at+2],state[at+3],state[at+4]})!=null){
                    if(r!=null&&active==null)restoreWalker(r);
                    return;
                }
            }
        }else{
            // Older versions wrote only the three starter rides, using kind as the seat index.
            seat=state[0]<0?null:vehicles[(int)state[0]];
            for(int i=0;i<LEGACY_VEHICLES;i++){
                int at=1+i*3;
                parking.put(vehicles[i].id,new float[]{state[at],state[at+1],state[at+2],world.floor(state[at],state[at+1])});
            }
        }

        waterDrop=null;
        frontPassenger=null;
        for(Vehicle v:vehicles){v.placed=false;v.residentDriver=false;}
        if(seat!=null&&!restoreParking(seat,parking.get(seat.id),RESTORE_NUDGE))seat=null;
        // Saved rides have priority over the defaults of newly introduced map vehicles.
        for(Vehicle v:vehicles){
            if(!v.placed)restoreParking(v,parking.get(v.id),RESTORE_NUDGE);
        }
        for(int i=0;i<vehicles.length;i++){
            Vehicle v=vehicles[i];
            if(v.placed)continue;
            int at=SAVE_HEADER+i*SAVE_FIELDS;
            float[] fallback={previous[at+1],previous[at+2],previous[at+3],previous[at+4]};
            if(restoreParking(v,fallback,RESTORE_SEARCH))continue;
            // A save must never leave part of the district fleet in an invalid state.
            for(int j=0;j<vehicles.length;j++){
                int pos=SAVE_HEADER+j*SAVE_FIELDS;
                setParking(vehicles[j],previous[pos+1],previous[pos+2],previous[pos+3],previous[pos+4]);
                vehicles[j].placed=true;
            }
            seat=null;
            break;
        }
        active=r==null?null:seat;
        for(int i=0;i<driftingCount;i++)if(drifting[i].traffic){drifting[i].stop();drifting[i].queued=false;}
        Arrays.fill(drifting,0,driftingCount,null);
        driftingCount=0;
        for(Vehicle v:vehicles){
            v.stop();v.courier=false;v.queued=false;v.motorcycleRider=null;
        }
        if(r!=null){
            if(active!=null)follow(r);
            else restoreWalker(r);
        }
    }

    private static boolean validSave(float[] state){
        if(state==null||state.length<2)return false;
        for(float value:state)if(!finite(value))return false;
        if(state[0]!=SAVE_VERSION)
            return state.length==1+LEGACY_VEHICLES*3&&Math.floor(state[0])==state[0]
                    &&state[0]>=-1&&state[0]<LEGACY_VEHICLES;
        if((state.length-SAVE_HEADER)%SAVE_FIELDS!=0||(state[1]!=-1&&!validId(state[1])))return false;
        for(int at=SAVE_HEADER;at<state.length;at+=SAVE_FIELDS)if(!validId(state[at]))return false;
        return true;
    }

    private static boolean validId(float id){
        return id>=1&&id<=0xFFFFFF&&(int)id==id;
    }

    private static boolean finite(float n){
        return !Float.isNaN(n)&&!Float.isInfinite(n);
    }

    private static float wrap(float heading){
        return (float)Math.IEEEremainder(heading,2*Math.PI);
    }

    private boolean restoreParking(Vehicle v,float[] pos,float[] search){
        if(pos==null)return false;
        float x=pos[0],z=pos[1],heading=pos[2],floor=pos[3];
        if(placeIfClear(v,x,z,heading,floor))return true;
        for(float distance:search){
            for(int i=0;i<RESTORE_DIRECTIONS;i++){
                double direction=heading+i*(2*Math.PI/RESTORE_DIRECTIONS);
                float dx=(float)Math.cos(direction)*distance,dz=(float)Math.sin(direction)*distance;
                if(placeIfClear(v,x+dx,z+dz,heading,floor))return true;
            }
        }
        return false;
    }

    private boolean placeIfClear(Vehicle v,float x,float z,float heading,float floor){
        setParking(v,x,z,heading,floor);
        if((world.interiorAt(x,z)&&Math.abs(v.y-floor)>.24f)||!fits(v,x,z,heading))return false;
        if(v.kind==Kind.CAR)v.setGround(candidateGround);
        v.placed=true;
        return true;
    }

    private void setParking(Vehicle v,float x,float z,float heading,float floor){
        v.x=x;v.z=z;v.heading=wrap(heading);v.y=floor;v.settle(world);
    }

    private void restoreWalker(Runner r){
        if(walkerClear(r.x,r.z,r.y))return;
        if(placeWalkerNear(r,r.x,r.z,r.y))return;
        float spawnY=world.floor(world.spawnX,world.spawnZ);
        if(!placeWalker(r,world.spawnX,world.spawnZ,spawnY))
            placeWalkerNear(r,world.spawnX,world.spawnZ,spawnY);
    }
    private boolean placeWalkerNear(Runner r,float x,float z,float reference){
        for(float distance:RESTORE_SEARCH){
            for(int i=0;i<RESTORE_DIRECTIONS;i++){
                double direction=i*(2*Math.PI/RESTORE_DIRECTIONS);
                float dx=(float)Math.cos(direction)*distance,dz=(float)Math.sin(direction)*distance;
                if(placeWalker(r,x+dx,z+dz,reference))return true;
            }
        }
        return false;
    }
    private boolean placeWalker(Runner r,float x,float z,float reference){
        float floor=world.floorNear(x,z,reference);
        if(!walkerClear(x,z,floor))return false;
        r.x=x;r.z=z;r.y=floor;r.grounded=true;
        r.vx=r.vy=r.vz=r.speed=0;
        return true;
    }
    private boolean walkerClear(float x,float z,float floor){
        return !Float.isNaN(floor)&&!Float.isInfinite(floor)&&world.walkable(x,z,floor)&&
                !world.contactHeight(x,z,.28f,floor+.17f,floor,floor+Runner.STANDING_HEIGHT,contact)&&
                !overlapsParked(x,z,.28f,floor);
    }
    float[] riderPose(){
        writeRiderPose(active,pose,residentPassenger());
        return pose;
    }

    void residentRiderPose(Vehicle v,float[] out){
        writeRiderPose(v,out,false);
    }

    private void writeRiderPose(Vehicle v,float[] pose,boolean passenger){
        Arrays.fill(pose,0);
        if(v==null)return;
        if(v.kind==Kind.BICYCLE){
            BikeRig.pose(v,world,pose);
            return;
        }
        if(v.kind==Kind.SCOOTER){
            scooterPose(v,world,pose);
            return;
        }
        if(v.kind==Kind.MOTORCYCLE){
            MotorcycleRig.pose(v,world,pose);
            return;
        }
        pose[8]=passenger?0f:-FRONT_SEAT_X;
        pose[9]=-.32f+v.model.seatHeight;
        pose[10]=passenger?0f:FRONT_SEAT_Z;
        pose[12]=.02f+v.grade+v.pitch;
        pose[14]=v.lean+v.crossfall;pose[28]=(v.lean+v.crossfall)*.48f;
        for(int i=0;i<2;i++){
            float side=i==0?1:-1;
            int leg=i*4,arm=16+i*4;
            pose[leg]=pose[8]+side*.115f;
            pose[leg+1]=.34f+v.model.seatHeight*.33f;
            pose[leg+2]=-.58f-(passenger?FRONT_SEAT_Z:0f);
            float steerReach=side*(float)Math.sin(v.steer);
            pose[arm]=passenger?.16f:.65f-.22f*steerReach;
            pose[arm+1]=passenger?.96f:1.48f+v.model.seatHeight+.18f*steerReach;
            pose[arm+2]=side*(passenger?-.07f:-.14f);
        }
    }

    static void scooterPose(Vehicle v,World world,float[] pose){
        float stopped=Math.max(0,1-Math.abs(v.speed)/1.1f);
        float groundBlend=Math.max(stopped,Math.max(v.kickBlend,v.backBlend));
        float roll=v.lean,grade=v.grade,sole=FootPlacement.sole(0);
        BikeRig.bodyPoint(pose,8,0,.97f-.14f*groundBlend,.045f,roll,grade);
        pose[9]-=.90f;
        pose[12]=-.065f-.11f*v.kickBlend+grade;
        pose[14]=roll;pose[28]=roll*.52f;
        pose[26]=roll*(1-groundBlend);pose[27]=grade*(1-groundBlend);

        float steerSin=(float)Math.sin(v.steer),steerCos=(float)Math.cos(v.steer);
        for(int i=0;i<2;i++){
            float side=i==0?1:-1,grip=side*.21f;
            // The scooter fork in ride.vert turns about the front wheel hub.
            BikeRig.bodyPoint(pose,16+i*4,grip*steerCos-.035f*steerSin,1.16f,
                    -.425f+grip*steerSin+.035f*steerCos,roll,grade);
            BikeRig.bodyPoint(pose,i*4,side*.030f,SCOOTER_DECK+sole,i==0?.19f:-.115f,roll,grade);
        }
        if(stopped>0||v.kickBlend>0){
            float swing=Math.max(0,(v.kickTravel-KICK_STROKE)/(MIN_KICK_CYCLE-KICK_STROKE));
            // During the kick's contact phase, the shoe moves back by the exact distance rolled.
            float kickZ=-.22f+Math.min(v.kickTravel,KICK_STROKE)-KICK_STROKE*swing*swing*(3-2*swing);
            float x=.207f,z=.12f+(kickZ-.12f)*v.kickBlend;
            float c=(float)Math.cos(v.heading),s=(float)Math.sin(v.heading);
            float floor=FootPlacement.groundWorld(world,v.x+c*x-s*z,v.z+s*x+c*z,v.heading,v.y);
            float lift=.15f*(float)Math.sin(swing*Math.PI)*v.kickBlend;
            float blend=Math.max(stopped,v.kickBlend);
            pose[0]+=(x-pose[0])*blend;
            pose[1]+=(floor-v.y+sole+lift-pose[1])*blend;
            pose[2]+=(z-pose[2])*blend;
        }
        if(v.backBlend>0){
            BikeRig.pushFoot(v,world,pose,0,0,1,v.backBlend,.207f);
            BikeRig.pushFoot(v,world,pose,4,1,-1,v.backBlend,.207f);
        }
    }
}
