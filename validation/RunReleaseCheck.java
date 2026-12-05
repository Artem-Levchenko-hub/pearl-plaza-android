package ru.pearl.walk;

import java.io.FileInputStream;
import java.util.Locale;

/** Replays jogging and sprinting on the level service lane at 120 physics Hz. */
public final class RunReleaseCheck {
    private static void check(float stick) throws Exception {
        World world = new World(new android.content.Context());
        Runner runner = new Runner(world);
        runner.x = 79;
        runner.z = 465;
        runner.y = world.floor(runner.x, runner.z);
        runner.heading = 0;
        GaitPose pose = new GaitPose(new FileInputStream("app/src/main/assets/gait.bin"));
        boolean[] planted = new boolean[2];
        float[] lastY = new float[2];
        float[] lastZ = new float[2], previousSpeedZ = new float[2];
        int[] steps = new int[2];
        float[] largestChange = new float[2];
        float[] largestVelocityChange = new float[2];
        for (int frame = 0; frame < 1460; frame++) {
            runner.step(0, -stick, 1f / 120);
            pose.update(world, runner, 1f / 120);
            for (int side = 0; side < 2; side++) {
                boolean support = side == 0 ? runner.leftSupport : runner.rightSupport;
                float ankle = runner.y + pose.uniforms[side * 4 + 1];
                float forwardPosition = runner.z + pose.uniforms[side * 4 + 2];
                float speedZ = (forwardPosition-lastZ[side])*120;
                if (frame > 160 && runner.speed > 2 && planted[side] && !support) {
                    largestChange[side] = Math.max(largestChange[side], Math.abs(ankle - lastY[side]));
                    largestVelocityChange[side]=Math.max(largestVelocityChange[side],Math.abs(speedZ-previousSpeedZ[side]));
                    steps[side]++;
                }
                lastY[side] = ankle;
                lastZ[side]=forwardPosition;
                previousSpeedZ[side]=speedZ;
                planted[side] = support;
            }
        }
        for (int side = 0; side < 2; side++) {
            if (steps[side] < 12 || largestChange[side] > .0025f || largestVelocityChange[side]>3.3f)
                throw new AssertionError("Toe-off discontinuity at input " + stick + ", foot " + side
                    + ", steps " + steps[side] + ", metres in one tick " + largestChange[side]
                    + ", forward velocity change " + largestVelocityChange[side]);
        }
        System.out.printf(Locale.ROOT,"toe-off %.2f stick: %d/%d steps, max %.2f/%.2f mm%n",
                          stick,steps[0],steps[1],largestChange[0]*1000,largestChange[1]*1000);
    }

    /** Native frame deltas and the identical draw-loop substep rule on a flat lane. */
    private static void transitions(World world,float stick,int hz,boolean shortRestart)throws Exception{
        Runner runner=new Runner(world);
        runner.x=79;runner.z=465;runner.y=world.floor(runner.x,runner.z);runner.heading=0;
        GaitPose pose=new GaitPose(new FileInputStream("app/src/main/assets/gait.bin"));
        float[][] position=new float[2][3],velocity=new float[2][3],pivot=new float[2][2];
        boolean[] planted=new boolean[2];
        float maxVelocityChange=0,maxSlide=0,maxReach=0;
        long previous=1_000_000_000L;
        for(int frame=0;frame<(shortRestart?4:20)*hz;frame++){
            long timestamp=1_000_000_000L+Math.round((frame+1)*1_000_000_000d/hz);
            float dt=FrameClock.simulationSeconds(previous,timestamp);previous=timestamp;
            int steps=Math.max(1,(int)Math.ceil(dt*120));
            float sub=dt/steps;
            float input=frame<4*hz?stick:frame<7*hz?0:frame<11*hz?stick:frame<16*hz?-stick:0;
            float inputX=0,inputZ=-input;
            if(shortRestart){
                // Restart at 135 degrees while the trailing foot is midway through its settling step.
                int tick=frame*120/hz;
                float diagonal=stick*(float)Math.sqrt(.5);
                inputX=tick>=316?diagonal:0;
                inputZ=tick<248?-stick:tick<316?0:diagonal;
            }
            for(int step=0;step<steps;step++){
                runner.step(inputX,inputZ,sub);pose.update(world,runner,sub);
                float c=(float)Math.cos(runner.heading),s=(float)Math.sin(runner.heading);
                float[] g=pose.uniforms;
                for(int side=0;side<2;side++){
                    int at=side*4;
                    float x=runner.x+c*g[at]-s*g[at+2],y=runner.y+g[at+1],z=runner.z+s*g[at]+c*g[at+2];
                    float vx=(x-position[side][0])/sub,vy=(y-position[side][1])/sub,vz=(z-position[side][2])/sub;
                    if(frame>hz/5){
                        float ax=vx-velocity[side][0],ay=vy-velocity[side][1],az=vz-velocity[side][2];
                        maxVelocityChange=Math.max(maxVelocityChange,(float)Math.sqrt(ax*ax+ay*ay+az*az));
                    }
                    position[side][0]=x;position[side][1]=y;position[side][2]=z;
                    velocity[side][0]=vx;velocity[side][1]=vy;velocity[side][2]=vz;
                    float offset=side==0?.098f:-.098f;
                    float hx=offset*(float)Math.cos(g[11]),hzLocal=offset*(float)Math.sin(g[11]);
                    float dx=g[at]-g[8]-hx*(float)Math.cos(g[28]);
                    float dy=g[at+1]-.90f-g[9]-hx*(float)Math.sin(g[28]);
                    float dz=g[at+2]-g[10]-hzLocal;
                    maxReach=Math.max(maxReach,(float)Math.sqrt(dx*dx+dy*dy+dz*dz));
                    float roll=FootPlacement.roll(g[at+3]),yaw=runner.heading+g[24+side];
                    float px=x+(float)Math.sin(yaw)*roll,pz=z-(float)Math.cos(yaw)*roll;
                    boolean firm=g[26+side]>.98f;
                    if(firm&&planted[side])maxSlide=Math.max(maxSlide,(float)Math.hypot(px-pivot[side][0],pz-pivot[side][1]));
                    planted[side]=firm;pivot[side][0]=px;pivot[side][1]=pz;
                }
            }
        }
        if(maxVelocityChange>6f||maxSlide>.001f||maxReach>.791f)
            throw new AssertionError((shortRestart?"Interrupted settling":"Restart / turnaround")+" at "+hz+" Hz, input "+stick
                +", ankle velocity change "+maxVelocityChange+", planted slide "+maxSlide+", leg reach "+maxReach);
        System.out.printf(Locale.ROOT,"%d Hz, %.2f stick: %s ankle delta-v %.2f m/s, slide %.3f mm, reach %.4f m%n",
            hz,stick,shortRestart?"interrupted settling":"restart / reverse",maxVelocityChange,maxSlide*1000,maxReach);
    }

    public static void main(String[] args) throws Exception {
        check(.80f);
        check(1f);
        World world=new World(new android.content.Context());
        for(java.util.ArrayList<World.Solid> cell:world.cells)cell.clear();
        for(float[] support:world.supports){support[0]=support[1]=support[2]=support[3]=10000;support[4]=0;}
        for(int hz:new int[]{30,60,120}){
            for(float stick:new float[]{.8f,1})transitions(world,stick,hz,false);
            transitions(world,.8f,hz,true);
        }
        BackwardRunCheck.run(world);
    }
}
