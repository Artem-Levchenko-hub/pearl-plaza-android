package ru.pearl.walk;

/** Resolves the actual camera eye, including its floor clearance, before rendering. */
final class ChaseCamera {
    interface Solid {
        boolean at(float x,float z,float radius,float y);
    }

    interface Floor {
        float at(float x,float z);
    }

    static final float RADIUS=.17f, STANDING_BODY_TOP=1.62f;
    private static final float SAMPLE=.12f, ABOVE_FLOOR=.25f;
    float distance=3.9f,eyeX,eyeY,eyeZ,targetY;

    void place(Solid solid,Floor floor,float x,float y,float z,
               float backX,float backY,float backZ,float desired,float dt){
        targetY=Math.max(y,floor.at(x,z)+ABOVE_FLOOR);
        float high=eyeHeight(floor,x,z,backX,backY,backZ,desired);
        float limit=clearance(solid,x,z,backX,backZ,desired,high);
        float next=limit<=distance?limit:distance+(limit-distance)*(float)-Math.expm1(-6.2f*dt);
        if(limit-next<.0005f)next=limit;

        // A shorter ray can have a different floor at its endpoint. Recheck the
        // rendered ray with that floor, rather than lifting the eye after the collision test.
        for(int attempt=0;attempt<3;attempt++){
            float endY=next==desired?high:eyeHeight(floor,x,z,backX,backY,backZ,next);
            float safe=next==desired?limit:clearance(solid,x,z,backX,backZ,next,endY);
            if(safe==next){
                distance=next;eyeX=x+backX*next;eyeY=endY;eyeZ=z+backZ*next;
                return;
            }
            next=safe;
        }
        distance=0;eyeX=x;eyeY=targetY;eyeZ=z;
    }

    private float eyeHeight(Floor floor,float x,float z,float backX,float backY,float backZ,float reach){
        return Math.max(targetY+backY*reach,floor.at(x+backX*reach,z+backZ*reach)+ABOVE_FLOOR);
    }

    private float clearance(Solid solid,float x,float z,float backX,float backZ,float reach,float endY){
        if(reach<=0)return 0;
        float perMetre=(endY-targetY)/reach;
        int steps=Math.max(1,(int)Math.ceil(reach/SAMPLE));
        float clear=0;
        for(int i=1;i<=steps;i++){
            float d=i==steps?reach:reach*i/steps;
            if(solid.at(x+backX*d,z+backZ*d,RADIUS,targetY+perMetre*d)){
                for(int refine=0;refine<7;refine++){
                    float mid=(clear+d)*.5f;
                    if(solid.at(x+backX*mid,z+backZ*mid,RADIUS,targetY+perMetre*mid))d=mid;
                    else clear=mid;
                }
                return Math.max(0,clear-.004f);
            }
            clear=d;
        }
        return reach;
    }

    float actorCoverage(float x,float feetY,float z,float bodyTop){
        float dx=eyeX-x,dz=eyeZ-z;
        float dy=Math.max(0,Math.max(feetY+.18f-eyeY,eyeY-(feetY+bodyTop)));
        float separation=(float)Math.sqrt(dx*dx+dy*dy+dz*dz);
        float t=Math.max(0,Math.min(1,(separation-.50f)/.34f));
        return t*t*(3-2*t);
    }
}
