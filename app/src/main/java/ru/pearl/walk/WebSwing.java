package ru.pearl.walk;

import android.content.Context;
import org.json.JSONArray;

/** A retracting, tension-only line and the normal scene's collision solver. */
final class WebSwing {
    static final float HAND_HEIGHT=1.39f;
    private static final float REACH=54f,MIN_LENGTH=2.7f,REEL_SPEED=2.1f;
    private static final int SHORTLIST=18,STRIDE=5;
    private final float[] anchors;
    private final float[] scores=new float[SHORTLIST];
    private final int[] candidates=new int[SHORTLIST];
    private final World world;
    private final World.Contact contact=new World.Contact();

    float anchorX,anchorY,anchorZ,length;
    private float retry,groundGrace,rayCheck;
    private boolean attached;

    WebSwing(Context context,World world)throws Exception{
        this.world=world;
        JSONArray rows=new JSONArray(World.text(context,"web-anchors.json"));
        anchors=new float[rows.length()*STRIDE];
        for(int i=0;i<rows.length();i++){
            JSONArray row=rows.getJSONArray(i);
            for(int j=0;j<STRIDE;j++)anchors[i*STRIDE+j]=(float)row.getDouble(j);
        }
    }

    boolean attached(){return attached;}
    void release(){attached=false;groundGrace=rayCheck=0f;}

    void control(Runner runner,boolean held,float aimX,float aimZ,float dt){
        if(!held){
            release();
            retry=0f;
            return;
        }
        retry=Math.max(0f,retry-dt);
        if(attached||retry>0f)return;
        retry=.24f;
        if(attach(runner,aimX,aimZ)&&runner.grounded){
            groundGrace=.20f;
            runner.jump(aimX,aimZ);
        }
    }

    private boolean attach(Runner runner,float aimX,float aimZ){
        if(runner.fallen||runner.climb.active())return false;
        float hand=runner.y+HAND_HEIGHT;
        int count=0;
        for(int i=0;i<anchors.length;i+=STRIDE){
            float dx=anchors[i]-runner.x,dy=anchors[i+1]-hand,dz=anchors[i+2]-runner.z;
            if(dy<1.3f||dy>34f||Math.abs(dx)>REACH||Math.abs(dz)>REACH)continue;
            float distanceSquared=dx*dx+dy*dy+dz*dz;
            if(distanceSquared<9f||distanceSquared>REACH*REACH)continue;
            if(dx*anchors[i+3]+dz*anchors[i+4]>.14f)continue;
            float horizontal=(float)Math.hypot(dx,dz);
            float aim=horizontal>.05f?(dx*aimX+dz*aimZ)/horizontal:1f;
            if(aim<-.10f)continue;
            float score=aim*2.6f+Math.min(dy*.039f,.66f)-(float)Math.sqrt(distanceSquared)*.035f;
            if(count==SHORTLIST&&score<=scores[SHORTLIST-1])continue;
            int insert=Math.min(count,SHORTLIST-1);
            while(insert>0&&scores[insert-1]<score){
                scores[insert]=scores[insert-1];
                candidates[insert]=candidates[insert-1];
                insert--;
            }
            scores[insert]=score;
            candidates[insert]=i;
            count=Math.min(SHORTLIST,count+1);
        }
        for(int j=0;j<count;j++){
            int i=candidates[j];
            float x=anchors[i],y=anchors[i+1],z=anchors[i+2];
            if(!clearLine(runner.x,hand,runner.z,x,y,z))continue;
            anchorX=x;anchorY=y;anchorZ=z;
            length=distance(x-runner.x,y-hand,z-runner.z);
            rayCheck=.12f;
            attached=true;
            return true;
        }
        return false;
    }

    private boolean clearLine(float x,float y,float z,float endX,float endY,float endZ){
        float dx=endX-x,dy=endY-y,dz=endZ-z;
        float span=distance(dx,dy,dz);
        int count=Math.max(1,(int)Math.ceil(span/.56f));
        for(int i=1;i<count;i++){
            float t=(float)i/count;
            if(world.solidAt(x+dx*t,z+dz*t,.075f,y+dy*t))return false;
        }
        return true;
    }

    void steer(Runner runner,float inputX,float inputZ,float dt){
        if(!attached||runner.grounded||!(dt>0f))return;
        float dx=runner.x-anchorX,dy=runner.y+HAND_HEIGHT-anchorY,dz=runner.z-anchorZ;
        float span=distance(dx,dy,dz);
        if(span<.01f)return;
        float projection=(inputX*dx+inputZ*dz)/(span*span);
        float impulse=6.2f*dt;
        runner.vx+=(inputX-dx*projection)*impulse;
        runner.vy-=dy*projection*impulse;
        runner.vz+=(inputZ-dz*projection)*impulse;
        float speed=distance(runner.vx,runner.vy,runner.vz);
        if(speed>22f){
            float ratio=22f/speed;
            runner.vx*=ratio;runner.vy*=ratio;runner.vz*=ratio;
        }
        length=Math.max(MIN_LENGTH,length-dt*REEL_SPEED);
    }

    void finishStep(Runner runner,float dt){
        if(!attached)return;
        if(runner.fallen||runner.climb.active()){release();return;}
        if(runner.grounded){
            groundGrace-=dt;
            if(groundGrace<=0f){release();retry=.28f;}
            return;
        }
        groundGrace=0f;
        rayCheck-=dt;
        if(rayCheck<=0f){
            rayCheck=.12f;
            if(!clearLine(runner.x,runner.y+HAND_HEIGHT,runner.z,anchorX,anchorY,anchorZ)){
                release();retry=.20f;return;
            }
        }
        float dx=runner.x-anchorX,dy=runner.y+HAND_HEIGHT-anchorY,dz=runner.z-anchorZ;
        float span=distance(dx,dy,dz);
        if(span<length||span<.01f)return;
        float shorten=(span-length)/span;
        float moveX=-dx*shorten,moveY=-dy*shorten,moveZ=-dz*shorten;
        if(!fitsCorrection(runner,moveX,moveY,moveZ)){
            release();retry=.20f;return;
        }
        runner.x+=moveX;runner.y+=moveY;runner.z+=moveZ;
        float outward=(runner.vx*dx+runner.vy*dy+runner.vz*dz)/(span*span);
        if(outward>0f){runner.vx-=dx*outward;runner.vy-=dy*outward;runner.vz-=dz*outward;}
        runner.speed=(float)Math.hypot(runner.vx,runner.vz);
    }

    private boolean fitsCorrection(Runner runner,float dx,float dy,float dz){
        int checks=Math.max(1,(int)Math.ceil(distance(dx,dy,dz)/.19f));
        for(int i=1;i<=checks;i++){
            float t=(float)i/checks,x=runner.x+dx*t,y=runner.y+dy*t,z=runner.z+dz*t;
            float top=y+Runner.STANDING_HEIGHT;
            if(world.floorBelow(x,z,y+.035f,Runner.RADIUS)>y+.015f
                    ||world.contactHeight(x,z,Runner.RADIUS,y+.035f,y,top,contact))return false;
        }
        return true;
    }

    private static float distance(float x,float y,float z){
        return (float)Math.sqrt(x*x+y*y+z*z);
    }
}
