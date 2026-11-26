package ru.pearl.walk;

import java.util.Arrays;

/** Original ground vehicle controller. World x/z, dimensions in metres, speed in m/s. */
final class RideSystem {
    enum Kind {
        BICYCLE("Велосипед",1.82f,.60f,1.10f,.34f,9.5f,2.0f,5.3f,.64f,.85f,1.45f),
        SCOOTER("Самокат",1.14f,.51f,.85f,.12f,6.9f,2.65f,5.8f,.56f,.95f,1.60f),
        CAR("Машина",4.24f,1.76f,2.55f,.32f,22f,4.5f,8.6f,.54f,2.75f,2.45f);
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
    static final class Vehicle {
        final Kind kind;
        float x,z,y,heading,speed,steer,spin,pedal,lean,grade,crossfall,slip,pitch;
        float backPhase,backBlend;
        float kickTravel,kickCycle=MIN_KICK_CYCLE,kickBlend;
        boolean straightAssist;
        Vehicle(Kind kind,float x,float z,float heading,World w){
            this.kind=kind;this.x=x;this.z=z;this.heading=heading;settle(w);
        }
        void settle(World w){
            float s=(float)Math.sin(heading),c=(float)Math.cos(heading);
            float dz=c*kind.wheelbase*.5f,dx=s*kind.wheelbase*.5f;
            float front=w.floor(x+dx,z-dz),rear=w.floor(x-dx,z+dz);
            y=(front+rear)*.5f;
            grade=(float)Math.atan2(front-rear,kind.wheelbase);
            if(kind==Kind.CAR){
                float right=w.floor(x+c*.79f,z+s*.79f),left=w.floor(x-c*.79f,z-s*.79f);
                crossfall=(float)Math.atan2(right-left,1.58f);
            }
        }
        // Squared distance to the oriented footprint, including the ends.
        float gap2(float px,float pz){
            float dx=px-x,dz=pz-z,c=(float)Math.cos(heading),s=(float)Math.sin(heading);
            float across=Math.max(0,Math.abs(c*dx+s*dz)-kind.parkedHalfWidth());
            float along=Math.max(0,Math.abs(-s*dx+c*dz)-kind.length*.5f);
            return across*across+along*along;
        }
    }
    final World world;
    final Vehicle[] vehicles;
    final float[] pose=new float[32];
    private final World.Contact contact=new World.Contact();
    Vehicle active;
    private static final float EXIT_SPEED=.40f;
    private static final float MOTION_SAMPLE=.12f, PARK_CLEARANCE=.025f;
    private static final float KICK_STROKE=.40f, MIN_KICK_CYCLE=.78f;
    private static final float SCOOTER_DECK=.1625f;
    private static final float[] RESTORE_NUDGE={.025f,.06f,.12f,.24f,.40f};
    private static final float[] RESTORE_SEARCH={.45f,.90f,1.35f,1.80f,2.4f,3.2f,4.4f,6f};
    private static final int INVALID_SEAT=-2, RESTORE_DIRECTIONS=8;
    private static final float[] EXIT_ACROSS={-1,1,-1,1,0,0};
    private static final float[] EXIT_ALONG={0,0,.32f,.32f,1,-1};

    RideSystem(World w){
        world=w;
        vehicles=new Vehicle[]{
            new Vehicle(Kind.BICYCLE,-56.8f,518.6f,.05f,w),
            new Vehicle(Kind.SCOOTER,-47.8f,518.9f,-.12f,w),
            new Vehicle(Kind.CAR,-68,506,0,w)
        };
    }
    boolean overlapsParked(float x,float z,float radius){
        for(Vehicle v:vehicles){
            if(v==active||Math.abs(v.x-x)>4+radius||Math.abs(v.z-z)>4+radius)continue;
            if(v.gap2(x,z)<radius*radius)return true;
        }
        return false;
    }
    // Reject a pedestrian substep into a parked vehicle; ordinary walking uses the original solver.
    void guardWalker(Runner r,float oldX,float oldZ){
        if(!overlapsParked(r.x,r.z,.28f))return;
        boolean xFree=!overlapsParked(r.x,oldZ,.28f)&&world.walkable(r.x,oldZ,r.y);
        boolean zFree=!overlapsParked(oldX,r.z,.28f)&&world.walkable(oldX,r.z,r.y);
        boolean slideX=xFree&&(!zFree||Math.abs(r.vx)>=Math.abs(r.vz));
        if(!slideX){r.x=oldX;r.vx=0;}
        if(slideX||!zFree){r.z=oldZ;r.vz=0;}
        r.speed=(float)Math.hypot(r.vx,r.vz);
        if(r.grounded){
            float floor=world.floorNear(r.x,r.z,r.y);
            if(floor>Float.NEGATIVE_INFINITY)r.y=floor;
        }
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
        if(r.fallen||!r.grounded||r.tip>.12f||world.interiorAt(r.x,r.z))return null;
        Vehicle closest=null;
        float best=1.55f*1.55f;
        for(Vehicle v:vehicles){
            if(Math.abs(v.x-r.x)>4||Math.abs(v.z-r.z)>4||Math.abs(v.y-r.y)>.42f)continue;
            float gap=v.gap2(r.x,r.z);
            if(gap<best&&clearLine(r.x,r.z,v.x,v.z,r.y,.12f)){closest=v;best=gap;}
        }
        return closest;
    }
    boolean interact(Runner r){
        if(active==null){
            active=nearby(r);
            if(active==null)return false;
            follow(r);
            return true;
        }
        if(Math.abs(active.speed)>EXIT_SPEED)return false;
        Vehicle v=active;
        float c=(float)Math.cos(v.heading),s=(float)Math.sin(v.heading);
        if(!passableSide(v,c,s,-1)&&!passableSide(v,c,s,1))return false;
        for(int i=0;i<EXIT_ACROSS.length;i++){
            float side=EXIT_ACROSS[i]*(v.kind.width*.5f+.53f);
            float along=EXIT_ALONG[i]*(v.kind.length*.5f+.58f);
            float x=v.x+c*side-s*along,z=v.z+s*side+c*along;
            float floor=world.floorNear(x,z,v.y);
            if(Math.abs(floor-v.y)>.17f||v.gap2(x,z)<.30f*.30f||overlapsParked(x,z,.30f))continue;
            if(!clearLine(v.x,v.z,x,z,v.y,.29f))continue;
            r.x=x;r.z=z;r.y=floor;r.heading=v.heading;
            r.vx=r.vy=r.vz=r.speed=r.turnRate=0;
            v.speed=v.steer=v.lean=v.slip=v.pitch=v.backPhase=v.backBlend=0;
            v.kickTravel=v.kickBlend=0;v.kickCycle=MIN_KICK_CYCLE;
            v.straightAssist=false;
            active=null;
            return true;
        }
        return false;
    }
    private boolean passableSide(Vehicle v,float c,float s,int side){
        // Leave a continuous pedestrian-width strip along at least one flank when parking.
        float offset=side*(v.kind.width*.5f+.37f),length=v.kind.length+.64f;
        int n=(int)Math.ceil(length/.22f);
        for(int i=0;i<=n;i++){
            float along=length*((float)i/n-.5f);
            float x=v.x+c*offset-s*along,z=v.z+s*offset+c*along;
            float floor=world.floorNear(x,z,v.y);
            if(Math.abs(v.y-floor)>.22f||overlapsParked(x,z,.29f)||
                world.contactHeight(x,z,.29f,v.y+.17f,v.y,v.y+Runner.STANDING_HEIGHT,contact))return false;
        }
        return true;
    }
    boolean fits(Vehicle v,float x,float z,float heading){
        // Overlapping discs enclose each longitudinal slice of the body, including its corners.
        Kind k=v.kind;
        int n=k==Kind.CAR?7:4;
        float slice=k.length/n,radius=.5f*(float)Math.hypot(k.width,slice);
        float s=(float)Math.sin(heading),c=(float)Math.cos(heading);
        for(Vehicle other:vehicles){
            if(other!=v&&parkedContact(k,x,z,s,c,other))return false;
        }
        for(int i=0;i<n;i++){
            float offset=(i+.5f)*slice-k.length*.5f,px=x-s*offset,pz=z+c*offset;
            if(world.blocksVehicle(px,pz,radius)||
                world.contactHeight(px,pz,radius,v.y+.095f,v.y,v.y+Runner.STANDING_HEIGHT,contact))return false;
            if(Math.abs(world.floor(px,pz)-v.y)>.17f)return false;
        }
        return true;
    }
    private static boolean parkedContact(Kind k,float x,float z,float s,float c,Vehicle other){
        float dx=other.x-x,dz=other.z-z;
        float halfLength=k.length*.5f,otherLength=other.kind.length*.5f;
        float range=halfLength+otherLength+.5f;
        if(Math.abs(dx)>range||Math.abs(dz)>range)return false;
        float otherS=(float)Math.sin(other.heading),otherC=(float)Math.cos(other.heading);
        float aligned=Math.abs(c*otherC+s*otherS),skew=Math.abs(s*otherC-c*otherS);
        float halfWidth=k.parkedHalfWidth(),otherWidth=other.kind.parkedHalfWidth();
        // A separating axis on any of the four body sides leaves a gap between the rectangles.
        return Math.abs(dx*c+dz*s)<=halfWidth+otherWidth*aligned+otherLength*skew+PARK_CLEARANCE
            &&Math.abs(dz*c-dx*s)<=halfLength+otherLength*aligned+otherWidth*skew+PARK_CLEARANCE
            &&Math.abs(dx*otherC+dz*otherS)<=otherWidth+halfWidth*aligned+halfLength*skew+PARK_CLEARANCE
            &&Math.abs(dz*otherC-dx*otherS)<=otherLength+halfLength*aligned+halfWidth*skew+PARK_CLEARANCE;
    }
    private static float approach(float from,float to,float amount){
        return from<to?Math.min(to,from+amount):Math.max(to,from-amount);
    }
    void step(Runner r,float steering,float throttle,boolean brake,float dt){
        step(r,steering,throttle,false,brake,false,dt);
    }
    void step(Runner r,float steering,float stick,boolean driveButton,boolean brake,boolean backButton,float dt){
        Vehicle v=active;
        if(v==null||dt<=0)return;
        Kind k=v.kind;
        float demand=driveButton?1:backButton?-1:Math.max(-1,Math.min(1,stick));
        if(Math.abs(demand)<=.04f)demand=0;
        boolean stickBrake=!driveButton&&!backButton&&demand<0&&k!=Kind.CAR;
        boolean braking=brake||driveButton&&backButton||stickBrake;
        float old=v.speed,abs=Math.abs(old),ratio=abs/k.topSpeed;
        float steeringLimit=k.maxSteer/(1+2.7f*ratio*ratio);
        float steerTarget=steering*steeringLimit;
        float manoeuvreSpeed=k==Kind.CAR?4.5f:2.65f;
        v.steer=approach(v.steer,steerTarget,(k==Kind.CAR?1.75f:2.9f)*dt);

        if(braking||old*demand<0){
            // Direction changes get a stopped substep. Brake always wins over either pedal.
            float brakeForce=stickBrake&&!brake?-demand:1;
            v.speed=approach(old,0,k.brakes*brakeForce*dt);
        }else if(demand!=0){
            float strength=Math.abs(demand);
            float target=strength*(demand>0?k.topSpeed:-k.reverseSpeed);
            if(demand>0&&v.straightAssist)target=Math.min(target,manoeuvreSpeed);
            float acceleration=demand>0?k.acceleration*(1-.72f*Math.min(1,ratio)):k.reverseAcceleration;
            if(k==Kind.SCOOTER&&demand>0)acceleration*=v.kickTravel<KICK_STROKE?1.47f:.55f;
            v.speed=approach(old,target,acceleration*strength*dt);
        }else{
            // Forward momentum coasts. Letting go of reverse quickly stops the manoeuvre.
            float drag=old<0?k.brakes*.68f:(k==Kind.CAR?.28f:k==Kind.SCOOTER?.46f:.37f)+.013f*abs;
            v.speed=approach(old,0,drag*dt);
        }

        float distance=(old+v.speed)*.5f*dt;
        // Centering the stick after an assisted move must not swing the body while the wheels recenter.
        boolean straight=v.straightAssist&&steerTarget==0&&v.steer!=0;
        float turn=straight?0:distance*(float)Math.tan(v.steer)/k.wheelbase;
        if(k==Kind.CAR){
            // Slip develops only above manoeuvring speed.
            float gripLoss=Math.max(0,(v.speed-manoeuvreSpeed)/k.topSpeed);
            float targetSlip=Math.max(-.19f,Math.min(.19f,-v.steer*gripLoss*1.45f));
            v.slip=gripLoss==0?0:v.slip+(targetSlip-v.slip)*Math.min(1,dt*5.3f);
        }

        boolean powered=demand>0&&!braking&&old>=0;
        boolean kicked=false;
        if(distance!=0){
            boolean precision=abs<=manoeuvreSpeed||v.straightAssist;
            // Preview the requested steering before it builds up and points the body into a narrow gap.
            if(precision&&turn!=0){
                float ahead=Math.copySign(k==Kind.CAR?.43f:.24f,distance);
                float previewSteer=steerTarget*v.steer>0&&Math.abs(steerTarget)>Math.abs(v.steer)?steerTarget:v.steer;
                float previewTurn=ahead*(float)Math.tan(previewSteer)/k.wheelbase;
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
                v.speed=v.slip=turn=0;
            }else if(k!=Kind.CAR&&distance<0){
                v.backPhase-=distance/BikeRig.PUSH_CYCLE_METRES;
                if(v.backPhase>=1)v.backPhase%=1;
            }else if(k==Kind.BICYCLE&&powered){
                v.pedal=(float)Math.IEEEremainder(v.pedal+distance*1.58f,2*Math.PI);
            }else if(k==Kind.SCOOTER&&powered){
                kicked=true;
                v.kickTravel+=distance;
                if(v.kickTravel>=v.kickCycle){
                    v.kickTravel-=v.kickCycle;
                    v.kickCycle=Math.max(MIN_KICK_CYCLE,v.speed*.58f);
                }
            }
        }
        if(k==Kind.CAR){
            float loadTransfer=Math.max(-.055f,Math.min(.038f,(v.speed-old)/dt*.007f));
            v.pitch+=(loadTransfer-v.pitch)*Math.min(1,dt*6.8f);
        }else{
            boolean pushingBack=v.speed<0||demand<0&&!braking&&v.speed==0;
            v.backBlend=approach(v.backBlend,pushingBack?1:0,5.5f*dt);
            if(k==Kind.SCOOTER){
                v.kickBlend=approach(v.kickBlend,kicked?1:0,7f*dt);
                if(v.kickBlend==0&&!kicked){v.kickTravel=0;v.kickCycle=MIN_KICK_CYCLE;}
            }
        }
        float lateral=v.speed*turn/dt;
        float bank=k==Kind.CAR?.0046f:-.042f;
        float bankLimit=k==Kind.CAR?.075f:.25f;
        v.lean+=(Math.max(-bankLimit,Math.min(bankLimit,lateral*bank))-v.lean)*Math.min(1,dt*7);
        follow(r);
    }
    private boolean travel(Vehicle v,float distance,float turn,boolean commit){
        // In the car, steering moves the nose around the rear axle. Test the swept body before moving it.
        float axle=v.kind==Kind.CAR?v.kind.wheelbase*.5f:0;
        float axleX=v.x-(float)Math.sin(v.heading)*axle,axleZ=v.z+(float)Math.cos(v.heading)*axle;
        int steps=commit?Math.max(1,(int)Math.ceil((Math.abs(distance)+Math.abs(turn)*v.kind.length)/MOTION_SAMPLE)):1;
        float x=v.x,z=v.z,heading=v.heading;
        for(int i=1;i<=steps;i++){
            float t=(float)i/steps;
            heading=v.heading+turn*t;
            float bearing=v.heading+turn*t*.5f+v.slip;
            x=axleX+(float)Math.sin(bearing)*distance*t+(float)Math.sin(heading)*axle;
            z=axleZ-(float)Math.cos(bearing)*distance*t-(float)Math.cos(heading)*axle;
            if(!fits(v,x,z,heading))return false;
        }
        if(commit){
            v.x=x;v.z=z;v.heading=(float)Math.IEEEremainder(heading,2*Math.PI);v.settle(world);
            v.spin=(float)Math.IEEEremainder(v.spin-distance/v.kind.wheelRadius,2*Math.PI);
        }
        return true;
    }
    private void follow(Runner r){
        Vehicle v=active;
        float s=(float)Math.sin(v.heading),c=(float)Math.cos(v.heading);
        r.x=v.x;r.z=v.z;r.y=v.y;r.heading=v.heading;
        r.vx=s*v.speed;r.vz=-c*v.speed;r.vy=0;r.speed=Math.abs(v.speed);
        r.tip=r.stepOffset=r.compression=r.stride=r.runBlend=0;r.grounded=true;
    }
    float[] snapshot(){
        float[] state=new float[1+vehicles.length*3];
        state[0]=active==null?-1:active.kind.ordinal();
        for(int i=0;i<vehicles.length;i++){
            Vehicle v=vehicles[i];int at=1+i*3;
            state[at]=v.x;state[at+1]=v.z;state[at+2]=v.heading;
        }
        return state;
    }
    void restore(float[] state,Runner r){
        int occupied=restoredSeat(state);
        if(occupied==INVALID_SEAT){
            if(active==null)restoreWalker(r);
            return;
        }
        float[] previous=snapshot();
        setPositions(state);
        Vehicle seat=occupied<0?null:vehicles[occupied];
        // A saved 0.5.1 convoy can be a few centimetres tighter than the new mirror clearance.
        for(Vehicle v:vehicles){
            if(v!=seat&&!fits(v))placeNear(v,v.x,v.z,v.heading,RESTORE_NUDGE);
        }
        if(seat!=null&&!fits(seat))placeNear(seat,seat.x,seat.z,seat.heading,RESTORE_NUDGE);
        if(!recoverParking(seat,previous)){
            // The previous fleet is the final fallback if no nearby parking is free.
            setPositions(previous);
            seat=null;
        }else if(seat!=null&&!fits(seat)){
            if(!placeAtPreviousParking(seat,previous))setPositions(previous);
            seat=null;
        }
        active=seat;
        if(active!=null)follow(r);
        else restoreWalker(r);
    }
    private int restoredSeat(float[] state){
        if(state==null||state.length!=1+vehicles.length*3)return INVALID_SEAT;
        for(float value:state)if(Float.isNaN(value)||Float.isInfinite(value))return INVALID_SEAT;
        int occupied=(int)state[0];
        return occupied==state[0]&&occupied>=-1&&occupied<vehicles.length?occupied:INVALID_SEAT;
    }
    private boolean fits(Vehicle v){
        return fits(v,v.x,v.z,v.heading);
    }
    private boolean recoverParking(Vehicle seat,float[] previous){
        for(Vehicle v:vehicles)if(v!=seat&&!fits(v)&&!placeAtPreviousParking(v,previous))return false;
        return true;
    }
    private boolean placeAtPreviousParking(Vehicle v,float[] previous){
        int at=1+v.kind.ordinal()*3;
        float x=previous[at],z=previous[at+1],h=previous[at+2];
        return placeIfClear(v,x,z,h)||placeNear(v,x,z,h,RESTORE_SEARCH);
    }
    private boolean placeNear(Vehicle v,float x,float z,float heading,float[] distances){
        for(float distance:distances){
            for(int i=0;i<RESTORE_DIRECTIONS;i++){
                double direction=heading+i*(2*Math.PI/RESTORE_DIRECTIONS);
                float dx=(float)Math.cos(direction)*distance,dz=(float)Math.sin(direction)*distance;
                if(placeIfClear(v,x+dx,z+dz,heading))return true;
            }
        }
        return false;
    }
    private boolean placeIfClear(Vehicle v,float x,float z,float heading){
        float oldX=v.x,oldZ=v.z,oldHeading=v.heading;
        v.x=x;v.z=z;v.heading=heading;v.settle(world);
        if(fits(v))return true;
        v.x=oldX;v.z=oldZ;v.heading=oldHeading;v.settle(world);
        return false;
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
                !overlapsParked(x,z,.28f);
    }
    private void setPositions(float[] data){
        for(int i=0;i<vehicles.length;i++){
            Vehicle v=vehicles[i];int at=1+i*3;
            v.x=data[at];v.z=data[at+1];v.heading=data[at+2];v.settle(world);
        }
    }
    float[] riderPose(){
        Arrays.fill(pose,0);
        Vehicle v=active;
        if(v.kind==Kind.BICYCLE){
            BikeRig.pose(v,world,pose);
            return pose;
        }
        if(v.kind==Kind.SCOOTER){
            scooterPose(v);
            return pose;
        }
        pose[8]=-.37f;pose[9]=-.32f;pose[10]=-.12f;
        pose[12]=.02f+v.grade+v.pitch;
        pose[14]=v.lean+v.crossfall;pose[28]=(v.lean+v.crossfall)*.48f;
        for(int i=0;i<2;i++){
            float side=i==0?1:-1;
            int leg=i*4,arm=16+i*4;
            pose[leg]=pose[8]+side*.115f;
            pose[leg+1]=.34f;
            pose[leg+2]=-.58f;
            float steerReach=side*(float)Math.sin(v.steer);
            pose[arm]=.65f-.22f*steerReach;
            pose[arm+1]=1.48f+.18f*steerReach;
            pose[arm+2]=side*-.14f;
        }
        return pose;
    }

    private void scooterPose(Vehicle v){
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
            float swing=Math.max(0,(v.kickTravel-KICK_STROKE)/(v.kickCycle-KICK_STROKE));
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
