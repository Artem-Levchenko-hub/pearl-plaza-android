package ru.pearl.walk;

import android.content.Context;
import org.json.JSONArray;

/** A retracting, tension-only line and the normal scene's collision solver. */
final class WebSwing {
    static final float HAND_HEIGHT=1.39f;
    private static final float REACH=54f,MIN_LENGTH=2.7f;
    private static final float REEL_SPEED=2.1f,MAX_REEL_SPEED=18.8f,MAX_TENSION_ACCEL=14.5f;
    private static final float RAY_INTERVAL=.12f,RETRY_DELAY=.13f,TRANSFER_DELAY=.38f;
    private static final int SHORTLIST=18,STRIDE=5;
    private final float[] anchors;
    private final float[] scores=new float[SHORTLIST];
    private final int[] candidates=new int[SHORTLIST];
    private final World world;
    private final World.Contact contact=new World.Contact();

    float anchorX,anchorY,anchorZ,length;
    private int anchorIndex=-1;
    private float retry,groundGrace,rayCheck,transferCheck,reelSpeed;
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
    void release(){
        attached=false;
        anchorIndex=-1;
        groundGrace=rayCheck=transferCheck=reelSpeed=0f;
    }

    void control(Runner runner,boolean held,float aimX,float aimZ,float dt){
        if(!held){
            release();
            retry=0f;
            return;
        }
        if(runner.fallen||runner.climb.active()){
            release();
            return;
        }
        if(!(dt>0f)||!Float.isFinite(dt))return;
        float aimLength=(float)Math.hypot(aimX,aimZ);
        if(!(aimLength>.05f)||!Float.isFinite(aimLength)){
            aimX=(float)Math.sin(runner.heading);
            aimZ=-(float)Math.cos(runner.heading);
        }else{
            aimX/=aimLength;
            aimZ/=aimLength;
        }
        if(attached){
            checkTransfer(runner,aimX,aimZ,dt);
            return;
        }
        retry=Math.max(0f,retry-dt);
        if(retry>0f)return;
        retry=RETRY_DELAY;
        if(attach(runner,aimX,aimZ,Float.NEGATIVE_INFINITY)&&runner.grounded){
            groundGrace=.20f;
            runner.jump(aimX,aimZ);
        }
    }

    private void checkTransfer(Runner runner,float aimX,float aimZ,float dt){
        if(runner.grounded)return;
        transferCheck-=dt;
        if(transferCheck>0f)return;
        transferCheck=RAY_INTERVAL;
        float lead=(anchorX-runner.x)*aimX+(anchorZ-runner.z)*aimZ;
        float speed=runner.vx*aimX+runner.vz*aimZ;
        if(lead>5f+.68f*Math.max(0f,speed))return;
        if(attach(runner,aimX,aimZ,Math.max(5f,lead+5f)))return;
        // Let the player coast out of a spent swing if there is no clear
        // continuation. Ordinary movement still owns the resulting flight.
        if(lead< -3.2f&&speed>3.2f)releaseForRetry();
    }

    private boolean attach(Runner runner,float aimX,float aimZ,float minimumLead){
        boolean transfer=attached;
        float hand=runner.y+HAND_HEIGHT;
        float speed=distance(runner.vx,runner.vy,runner.vz);
        int count=0;
        for(int i=0;i<anchors.length;i+=STRIDE){
            if(i==anchorIndex)continue;
            float dx=anchors[i]-runner.x,dy=anchors[i+1]-hand,dz=anchors[i+2]-runner.z;
            if(dy<1.3f||dy>34f||Math.abs(dx)>REACH||Math.abs(dz)>REACH)continue;
            float distanceSquared=dx*dx+dy*dy+dz*dz;
            if(distanceSquared<9f||distanceSquared>REACH*REACH)continue;
            if(dx*anchors[i+3]+dz*anchors[i+4]>.14f)continue;
            float lead=dx*aimX+dz*aimZ;
            if(lead<minimumLead)continue;
            float horizontal=(float)Math.hypot(dx,dz);
            float aim=horizontal>.05f?lead/horizontal:1f;
            if(aim<-.10f)continue;
            float span=(float)Math.sqrt(distanceSquared);
            float approach=(runner.vx*dx+runner.vy*dy+runner.vz*dz)/span;
            if(transfer&&approach< -Math.max(2.2f,speed*.24f))continue;
            float score=aim*2.6f+Math.min(dy*.039f,.66f)-span*.035f;
            if(transfer)score+=.045f*Math.min(approach,10f);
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
            float dx=x-runner.x,dy=y-hand,dz=z-runner.z;
            float span=distance(dx,dy,dz);
            // Check the body's room to take up line, as a clear ray can
            // still lead immediately into a wall beside the player.
            float probe=.22f/span;
            if((transfer||!runner.foodCourtDeparture)&&!fitsCorrection(runner,dx*probe,dy*probe,dz*probe))continue;
            if(!clearLine(runner.x,hand,runner.z,x,y,z))continue;
            // Check the line again from a short distance along the current
            // flight so a handoff immediately behind a corner is skipped.
            if(transfer&&!clearLine(runner.x+runner.vx*.13f,hand+runner.vy*.13f,
                    runner.z+runner.vz*.13f,x,y,z))continue;
            anchorX=x;anchorY=y;anchorZ=z;
            anchorIndex=i;
            // A new line starts at its actual span. Give a handoff a little
            // payout to gather tension without cancelling the current flight.
            length=span+(transfer?.35f:0f);
            rayCheck=RAY_INTERVAL;
            transferCheck=TRANSFER_DELAY;
            reelSpeed=0f;
            attached=true;
            return true;
        }
        return false;
    }

    private boolean clearLine(float x,float y,float z,float endX,float endY,float endZ){
        float dx=endX-x,dy=endY-y,dz=endZ-z;
        float span=distance(dx,dy,dz);
        int count=Math.max(1,(int)Math.ceil(span/.42f));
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
        float driveX=inputX*6.2f,driveZ=inputZ*6.2f;
        float input=(float)Math.hypot(inputX,inputZ);
        if(input>.05f){
            float sideX=-inputZ/input,sideZ=inputX/input;
            float drift=(runner.vx*sideX+runner.vz*sideZ)*1.9f;
            float damping=Math.max(-8f,Math.min(8f,drift))*Math.min(1f,input);
            driveX-=sideX*damping;
            driveZ-=sideZ*damping;
        }
        float projection=(driveX*dx+driveZ*dz)/(span*span);
        runner.vx+=(driveX-dx*projection)*dt;
        runner.vy-=dy*projection*dt;
        runner.vz+=(driveZ-dz*projection)*dt;
        float speed=distance(runner.vx,runner.vy,runner.vz);
        if(speed>22f){
            float ratio=22f/speed;
            runner.vx*=ratio;runner.vy*=ratio;runner.vz*=ratio;
        }
        // Gather line as the hand approaches the anchor. A fixed reel leaves
        // the line slack through a running jump before it can support a swing.
        float closing=-(runner.vx*dx+runner.vy*dy+runner.vz*dz)/span;
        float reel=Math.min(MAX_REEL_SPEED,REEL_SPEED+Math.max(0f,closing));
        reelSpeed=Math.min(reel,Math.max(0f,length-MIN_LENGTH)/dt);
        length-=dt*reelSpeed;
    }

    void finishStep(Runner runner,float dt){
        if(!attached)return;
        if(runner.fallen||runner.climb.active()){release();return;}
        if(runner.grounded){
            groundGrace-=dt;
            if(groundGrace<=0f)releaseForRetry();
            return;
        }
        groundGrace=0f;
        rayCheck-=dt;
        if(rayCheck<=0f){
            rayCheck=RAY_INTERVAL;
            if(!clearLine(runner.x,runner.y+HAND_HEIGHT,runner.z,anchorX,anchorY,anchorZ)){
                releaseForRetry();
                return;
            }
        }
        float dx=runner.x-anchorX,dy=runner.y+HAND_HEIGHT-anchorY,dz=runner.z-anchorZ;
        float span=distance(dx,dy,dz);
        if(span<length||span<.01f)return;
        float excess=span-length;
        if(excess>.18f){
            releaseForRetry();
            return;
        }
        float shorten=excess/span;
        float moveX=-dx*shorten,moveY=-dy*shorten,moveZ=-dz*shorten;
        if(!fitsCorrection(runner,moveX,moveY,moveZ)){
            releaseForRetry();
            return;
        }
        runner.x+=moveX;runner.y+=moveY;runner.z+=moveZ;
        float outward=(runner.vx*dx+runner.vy*dy+runner.vz*dz)/span;
        // The reel may draw the runner in, while a taut line removes motion
        // away from its anchor. Limit the pull per step and keep the tangent.
        float pull=Math.min(MAX_TENSION_ACCEL*dt,Math.max(0f,outward+reelSpeed))/span;
        runner.vx-=dx*pull;runner.vy-=dy*pull;runner.vz-=dz*pull;
        runner.speed=(float)Math.hypot(runner.vx,runner.vz);
    }

    private void releaseForRetry(){
        release();
        retry=RETRY_DELAY;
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
