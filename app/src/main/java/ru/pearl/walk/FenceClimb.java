package ru.pearl.walk;

/** A short, checked traversal over a finite rail in the baked map. */
final class FenceClimb {
    private static final float END_MARGIN=.45f;
    private static final float APPROACH_END=.16f, LIFT_END=.48f, CROSS_END=.76f;
    private static final float DURATION=1.32f;
    private static final int PATH_SAMPLES=168;

    interface Obstruction {
        boolean blocked(float x,float z,float radius);
    }

    static final class Rail {
        final World.Solid solid;
        final float x,z,tx,tz,length,gripHeight,halfWidth;

        Rail(World.Solid solid,float ax,float az,float bx,float bz,float gripHeight,float halfWidth){
            this.solid=solid;
            x=ax;z=az;
            length=(float)Math.hypot(bx-ax,bz-az);
            tx=(bx-ax)/length;tz=(bz-az)/length;
            this.gripHeight=gripHeight;this.halfWidth=halfWidth;
        }
    }

    private final World world;
    private final World.Contact contact=new World.Contact();
    private Obstruction obstruction;
    private boolean active;
    private float progress;
    private float startX,startY,startZ,approachX,approachY,approachZ;
    private float landingX,landingY,landingZ,liftY;
    private float railX,railY,railZ,startHeading,turn,initialApproach;
    private float nextX,nextY,nextZ;

    FenceClimb(World world){this.world=world;}

    boolean active(){return active;}
    float progress(){return progress;}
    float railX(){return railX;}
    float railY(){return railY;}
    float railZ(){return railZ;}
    float landingY(){return landingY;}
    float safeX(){return beyondRail()?landingX:startX;}
    float safeY(){return beyondRail()?landingY:startY;}
    float safeZ(){return beyondRail()?landingZ:startZ;}
    float safeHeading(){return beyondRail()?startHeading+turn:startHeading;}

    private boolean beyondRail(){return progress>=(LIFT_END+CROSS_END)*.5f;}

    boolean begin(Runner actor,float intentX,float intentZ,Obstruction blocks){
        if(active||world.climbFences.length==0||world.interiorAt(actor.x,actor.z))return false;
        float facingX=(float)Math.sin(actor.heading),facingZ=-(float)Math.cos(actor.heading);
        float input=(float)Math.hypot(intentX,intentZ);
        boolean directed=input>.17f&&input<Float.POSITIVE_INFINITY;
        float aimX=directed?intentX/input:facingX,aimZ=directed?intentZ/input:facingZ;
        float best=directed?1.09f:.74f;
        Rail chosen=null;
        float acrossX=0,acrossZ=0,gripStation=0;
        for(Rail rail:world.climbFences){
            if(rail.solid.breakable!=null&&rail.solid.breakable.broken)continue;
            float side=(actor.x-rail.x)*-rail.tz+(actor.z-rail.z)*rail.tx;
            float sign=side>=0f?1f:-1f;
            float nx=sign*rail.tz,nz=-sign*rail.tx;
            float toward=aimX*nx+aimZ*nz;
            if(toward<.72f||facingX*nx+facingZ*nz<.35f||
                    Math.abs(side)<Runner.RADIUS+rail.halfWidth-.006f)continue;
            float reach=Math.abs(side)/toward;
            if(!(reach<best))continue;
            float station=(actor.x+aimX*reach-rail.x)*rail.tx+
                    (actor.z+aimZ*reach-rail.z)*rail.tz;
            if(station<END_MARGIN||station>rail.length-END_MARGIN)continue;
            chosen=rail;best=reach;acrossX=nx;acrossZ=nz;gripStation=station;
        }
        if(chosen==null)return false;

        startX=actor.x;startY=actor.y;startZ=actor.z;startHeading=actor.heading;
        railX=chosen.x+chosen.tx*gripStation;railZ=chosen.z+chosen.tz*gripStation;
        float railTop=chosen.solid.railTop(railX,railZ);
        railY=railTop-chosen.solid.height+chosen.gripHeight;
        float minimumSide=chosen.halfWidth+Runner.RADIUS+.070f;
        obstruction=blocks;
        // The rail can stand on a wider cheek or kerb. Look for clear feet on both sides.
        if(!findStance(-acrossX,-acrossZ,minimumSide,startY,.19f)){
            obstruction=null;
            return false;
        }
        approachX=nextX;approachY=nextY;approachZ=nextZ;
        if(!findStance(acrossX,acrossZ,minimumSide,approachY,.58f)){
            obstruction=null;
            return false;
        }
        landingX=nextX;landingY=nextY;landingZ=nextZ;
        liftY=railTop+.085f;
        if(!(liftY-Math.max(approachY,landingY)>=.20f&&liftY-Math.min(approachY,landingY)<=1.49f)){
            obstruction=null;
            return false;
        }
        float desired=(float)Math.atan2(acrossX,-acrossZ);
        turn=(float)Math.atan2(Math.sin(desired-startHeading),Math.cos(desired-startHeading));

        float approachDX=approachX-startX,approachDZ=approachZ-startZ;
        float distance2=approachDX*approachDX+approachDZ*approachDZ;
        initialApproach=distance2>.004f
                ? Math.max(0f,Math.min(1.5f,(actor.vx*approachDX+actor.vz*approachDZ)*
                        (DURATION*APPROACH_END)/distance2))
                : 0f;
        float previousX=startX,previousY=startY,previousZ=startZ;
        for(int i=1;i<=PATH_SAMPLES;i++){
            sample(i/(float)PATH_SAMPLES);
            if(!clearSweep(previousX,previousY,previousZ)){
                obstruction=null;
                return false;
            }
            previousX=nextX;previousY=nextY;previousZ=nextZ;
        }
        progress=0f;active=true;
        return true;
    }

    private boolean findStance(float nx,float nz,float minimumSide,float referenceY,float stepLimit){
        for(float distance=minimumSide;distance<=.62f;distance+=.035f){
            float x=railX+nx*distance,z=railZ+nz*distance;
            float y=world.floorNear(x,z,referenceY);
            if(Math.abs(y-referenceY)<=stepLimit&&
                    clearBody(x,z,Runner.RADIUS+.021f,y,y+Runner.STANDING_HEIGHT)){
                nextX=x;nextY=y;nextZ=z;
                return true;
            }
        }
        return false;
    }

    /** The same small swept volumes are checked in planning and while moving. */
    private boolean clearSweep(float fromX,float fromY,float fromZ){
        float midX=(fromX+nextX)*.5f,midZ=(fromZ+nextZ)*.5f;
        float radius=Runner.RADIUS+.5f*(float)Math.hypot(nextX-fromX,nextZ-fromZ);
        float sole=Math.min(fromY,nextY),head=Math.max(fromY,nextY)+Runner.STANDING_HEIGHT;
        return clearBody(midX,midZ,radius,sole,head);
    }

    private boolean clearBody(float x,float z,float radius,float sole,float head){
        if(world.interiorAt(x,z)||world.floor(x,z)>sole+.028f||
                obstruction!=null&&obstruction.blocked(x,z,radius))return false;
        return !world.contactHeight(x,z,radius,sole+.028f,sole,head,contact)||contact.depth<=.002f;
    }

    void advance(Runner actor,float dt){
        float time=Math.min(1f,progress+dt/DURATION);
        sample(time);
        if(!clearSweep(actor.x,actor.y,actor.z)){
            cancel(actor);
            return;
        }
        actor.vx=(nextX-actor.x)/dt;actor.vz=(nextZ-actor.z)/dt;actor.vy=(nextY-actor.y)/dt;
        actor.x=nextX;actor.y=nextY;actor.z=nextZ;
        actor.heading=startHeading+turn*smooth(Math.min(1f,time/APPROACH_END));
        progress=time;
        if(time>=1f)finish(actor);
    }

    void cancel(Runner actor){
        if(!active)return;
        actor.x=safeX();actor.y=safeY();actor.z=safeZ();
        actor.heading=safeHeading();
        finish(actor);
    }

    private void finish(Runner actor){
        active=false;obstruction=null;
        actor.grounded=true;
        actor.vx=actor.vy=actor.vz=0f;
    }

    private void sample(float time){
        if(time<=APPROACH_END){
            float ratio=time/APPROACH_END;
            boolean steppingUp=approachY-startY>.025f;
            // Clear the riser before translating over a normal kerb.
            float horizontal=steppingUp?Math.max(0f,(ratio-.27f)/.73f):ratio;
            float remaining=1f-horizontal;
            float moved=smooth(horizontal)+initialApproach*horizontal*remaining*remaining;
            float step=steppingUp?smooth(Math.min(1f,ratio/.28f))
                    :smooth(Math.max(0f,(ratio-.73f)/.27f));
            nextX=mix(startX,approachX,moved);nextZ=mix(startZ,approachZ,moved);
            nextY=mix(startY,approachY,step);
        }else if(time<=LIFT_END){
            nextX=approachX;nextZ=approachZ;
            nextY=mix(approachY,liftY,smooth((time-APPROACH_END)/(LIFT_END-APPROACH_END)));
        }else if(time<=CROSS_END){
            float moved=smooth((time-LIFT_END)/(CROSS_END-LIFT_END));
            nextX=mix(approachX,landingX,moved);nextZ=mix(approachZ,landingZ,moved);
            nextY=liftY+.035f*4f*moved*(1f-moved);
        }else{
            nextX=landingX;nextZ=landingZ;
            nextY=mix(liftY,landingY,smooth((time-CROSS_END)/(1f-CROSS_END)));
        }
    }

    private static float mix(float a,float b,float t){return a+(b-a)*t;}
    private static float smooth(float t){return t*t*(3f-2f*t);}
}
