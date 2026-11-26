package ru.pearl.walk;

import java.util.Arrays;

/** Original ground vehicle controller. World x/z, dimensions in metres, speed in m/s. */
final class RideSystem {
    enum Kind {
        BICYCLE("Велосипед",1.82f,.60f,1.10f,.34f,9.5f,2.0f,5.3f,.64f),
        SCOOTER("Самокат",1.14f,.51f,.85f,.12f,6.9f,2.65f,5.8f,.56f),
        CAR("Машина",4.24f,1.76f,2.55f,.32f,22f,4.5f,8.6f,.54f);
        final String label;
        final float length,width,wheelbase,wheelRadius,topSpeed,acceleration,brakes,maxSteer;
        Kind(String label,float length,float width,float wheelbase,float wheelRadius,
             float topSpeed,float acceleration,float brakes,float maxSteer){
            this.label=label;this.length=length;this.width=width;this.wheelbase=wheelbase;
            this.wheelRadius=wheelRadius;this.topSpeed=topSpeed;this.acceleration=acceleration;
            this.brakes=brakes;this.maxSteer=maxSteer;
        }
    }
    static final class Vehicle {
        final Kind kind;
        float x,z,y,heading,speed,steer,spin,pedal,lean,grade,crossfall,slip,pitch;
        float backPhase,backBlend;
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
            float across=Math.max(0,Math.abs(c*dx+s*dz)-kind.width*.5f);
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
    private static final float BICYCLE_BACK_SPEED=.85f;
    private static final float BICYCLE_BACK_LOOKAHEAD=.24f;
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
            v.speed=v.steer=v.lean=v.slip=v.pitch=v.backPhase=v.backBlend=0;active=null;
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
        for(int i=0;i<n;i++){
            float offset=(i+.5f)*slice-k.length*.5f,px=x-s*offset,pz=z+c*offset;
            if(world.blocksVehicle(px,pz,radius)||
                world.contactHeight(px,pz,radius,v.y+.095f,v.y,v.y+Runner.STANDING_HEIGHT,contact))return false;
            if(Math.abs(world.floor(px,pz)-v.y)>.17f)return false;
            for(Vehicle other:vehicles){
                if(other!=v&&Math.abs(other.x-px)<4&&Math.abs(other.z-pz)<4&&other.gap2(px,pz)<radius*radius)return false;
            }
        }
        return true;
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
        boolean bike=k==Kind.BICYCLE;
        boolean conflictingButtons=bike&&driveButton&&backButton;
        boolean backing=bike&&backButton&&!driveButton&&!brake&&stick>=-.04f;
        float throttle=backing?-1:driveButton?1:stick;
        float old=v.speed,abs=Math.abs(old),ratio=abs/k.topSpeed;
        float steeringLimit=k.maxSteer/(1+2.7f*ratio*ratio);
        v.steer=approach(v.steer,steering*steeringLimit,(k==Kind.CAR?1.75f:2.9f)*dt);
        float drive=Math.abs(throttle);
        // A bicycle finishes braking on a separate substep before changing direction.
        boolean bicycleStop=bike&&(old<0&&!backing||old>0&&backing);
        if(brake||conflictingButtons||bicycleStop)v.speed=approach(old,0,k.brakes*dt);
        else if(old*throttle<-.015f||throttle<0&&k!=Kind.CAR&&!backing)
            v.speed=approach(old,0,k.brakes*drive*dt);
        else if(drive>.04f){
            float target=backing?-BICYCLE_BACK_SPEED:throttle>=0?k.topSpeed*drive:-3.3f*drive;
            float acceleration=backing?1.45f:k.acceleration;
            v.speed=approach(old,target,acceleration*drive*(1-.72f*Math.min(1,ratio))*dt);
        }else v.speed=approach(old,0,(k==Kind.CAR?.28f:.37f)*dt+.013f*abs*dt);
        float distance=(old+v.speed)*.5f*dt;
        float turn=distance*(float)Math.tan(v.steer)/k.wheelbase;
        if(k==Kind.CAR){
            // Finite tyre grip lets the velocity direction lag the chassis in a fast bend.
            float targetSlip=Math.max(-.19f,Math.min(.19f,-v.steer*ratio*1.45f));
            v.slip+=(targetSlip-v.slip)*Math.min(1,dt*5.3f);
            float loadTransfer=Math.max(-.055f,Math.min(.038f,(v.speed-old)/dt*.007f));
            v.pitch+=(loadTransfer-v.pitch)*Math.min(1,dt*6.8f);
        }
        if(distance!=0){
            boolean retreat=bike&&distance<0;
            // Avoid committing a small yaw that would wedge the frame before the rider
            // can retreat. Keep steering when the straight preview is also obstructed.
            float preview=-BICYCLE_BACK_LOOKAHEAD;
            if(retreat&&turn!=0&&travel(v,preview,0,false)
                    &&!travel(v,preview,turn*(preview/distance),false))turn=0;
            boolean moved=travel(v,distance,turn,true)||retreat&&turn!=0&&travel(v,distance,0,true);
            if(!moved)v.speed=0;
            else if(bike){
                if(distance<0){
                    v.backPhase-=distance/BikeRig.PUSH_CYCLE_METRES;
                    if(v.backPhase>=1)v.backPhase%=1;
                }else if(throttle>0&&!brake&&!conflictingButtons){
                    v.pedal=(float)Math.IEEEremainder(v.pedal+distance*1.58f,2*Math.PI);
                }
            }
        }
        if(bike)v.backBlend=approach(v.backBlend,v.speed<0||backing&&v.speed==0?1:0,5.5f*dt);
        float lateral=v.speed*v.speed*(float)Math.tan(v.steer)/k.wheelbase;
        float bank=k==Kind.CAR?.008f:-.042f;
        v.lean+=(Math.max(-.25f,Math.min(.25f,lateral*bank))-v.lean)*Math.min(1,dt*7);
        follow(r);
    }
    private boolean travel(Vehicle v,float distance,float turn,boolean commit){
        float bearing=v.heading+turn*.5f+v.slip,goal=v.heading+turn;
        float x=v.x+(float)Math.sin(bearing)*distance,z=v.z-(float)Math.cos(bearing)*distance;
        if(!fits(v,x,z,goal))return false;
        if(commit){
            v.x=x;v.z=z;v.heading=(float)Math.IEEEremainder(goal,2*Math.PI);v.settle(world);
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
        if(state==null||state.length!=1+vehicles.length*3)return;
        for(float v:state)if(Float.isNaN(v)||Float.isInfinite(v))return;
        int occupied=(int)state[0];
        if(occupied!=state[0]||occupied < -1||occupied>=vehicles.length)return;
        float[] previous=snapshot();
        setPositions(state);
        for(Vehicle v:vehicles)if(!fits(v,v.x,v.z,v.heading)){
            setPositions(previous);
            return;
        }
        active=occupied<0?null:vehicles[occupied];
        if(active!=null)follow(r);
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
        boolean car=v.kind==Kind.CAR;
        float hipX=car?-.37f:0,hipY=car?-.32f:.12f;
        float hipZ=car?-.12f:.04f;
        pose[8]=hipX;pose[9]=hipY;pose[10]=hipZ;
        pose[12]=(car?.02f:-.07f)+v.grade+v.pitch;
        pose[14]=v.lean+v.crossfall;pose[28]=(v.lean+v.crossfall)*.48f;
        for(int i=0;i<2;i++){
            float side=i==0?1:-1;
            int leg=i*4,arm=16+i*4;
            pose[leg]=hipX+side*.115f;
            pose[leg+1]=car?.34f:.262f;
            pose[leg+2]=car?-.58f:-.03f+side*.15f;
            float steerReach=side*(float)Math.sin(v.steer);
            pose[arm]=(car?.65f:.58f)-.22f*steerReach;
            pose[arm+1]=(car?1.48f:.48f)+.18f*steerReach;
            pose[arm+2]=side*(car?-.14f:-.04f);
        }
        return pose;
    }
}
