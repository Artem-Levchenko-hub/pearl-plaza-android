package ru.pearl.walk;

import android.opengl.GLES30;
import java.io.DataInputStream;
import java.io.IOException;
import java.nio.ByteBuffer;
import static android.opengl.GLES20.*;

/** Instances share a VBO for each model. Wheels and steering animate in the vertex shader. */
final class RideRenderer {
    private static final int STRIDE=20;
    private static final int MODELS=7;  // Packed ride.bin table, from BICYCLE through SPORTS_CAR.
    private static final float DRAW_RANGE=120f;
    private final int[] buffers=new int[MODELS], arrays=new int[MODELS], solid=new int[MODELS], blend=new int[MODELS];
    private int program,vp,body,motion,wheel,wheelGround,surface,eye,bikeSteering,cabinHeight,paint;
    private int bodyDent,bodyDentNormal;
    private boolean dentBound;
    private boolean vao;
    private RideSystem.Vehicle[] nearby;
    void load(Scene scene,boolean useVao)throws IOException{
        vao=useVao;
        nearby=new RideSystem.Vehicle[scene.rides.vehicles.length];
        program=scene.link(World.text(scene.context,"ride.vert"),World.text(scene.context,"ride.frag"));
        vp=glGetUniformLocation(program,"uVP");body=glGetUniformLocation(program,"uBody");
        motion=glGetUniformLocation(program,"uMotion");wheel=glGetUniformLocation(program,"uWheel");
        wheelGround=glGetUniformLocation(program,"uWheelGround");
        surface=glGetUniformLocation(program,"uSurface");
        paint=glGetUniformLocation(program,"uPaint");cabinHeight=glGetUniformLocation(program,"uCabinHeight");
        bikeSteering=glGetUniformLocation(program,"uBikeSteering");
        eye=glGetUniformLocation(program,"uEye");
        bodyDent=glGetUniformLocation(program,"uBodyDent");
        bodyDentNormal=glGetUniformLocation(program,"uBodyDentNormal");
        dentBound=false;
        glGenBuffers(MODELS,buffers,0);
        if(vao)GLES30.glGenVertexArrays(MODELS,arrays,0);
        try(DataInputStream in=new DataInputStream(scene.context.getAssets().open("ride.bin"))){
            if(in.readInt()!=0x52494432)throw new IOException("Invalid ride.bin");
            for(int i=0;i<MODELS;i++){
                solid[i]=Integer.reverseBytes(in.readInt());blend[i]=Integer.reverseBytes(in.readInt());
                int count=solid[i]+blend[i];
                if(solid[i]<3||blend[i]<0||count<3||count>60000)throw new IOException("Invalid ride mesh count");
                byte[] bytes=new byte[count*STRIDE];in.readFully(bytes);
                ByteBuffer buffer=ByteBuffer.allocateDirect(bytes.length);buffer.put(bytes).position(0);
                if(vao)GLES30.glBindVertexArray(arrays[i]);
                glBindBuffer(GL_ARRAY_BUFFER,buffers[i]);
                glBufferData(GL_ARRAY_BUFFER,bytes.length,buffer,GL_STATIC_DRAW);
                if(vao)attributes();
            }
            if(in.read()!=-1)throw new IOException("Extra ride mesh data");
        }
        if(vao)GLES30.glBindVertexArray(0);
        glBindBuffer(GL_ARRAY_BUFFER,0);
    }
    private static void attributes(){
        glEnableVertexAttribArray(0);glEnableVertexAttribArray(1);glEnableVertexAttribArray(2);
        glVertexAttribPointer(0,3,GL_FLOAT,false,STRIDE,0);
        glVertexAttribPointer(1,4,GL_BYTE,true,STRIDE,12);
        glVertexAttribPointer(2,4,GL_UNSIGNED_BYTE,true,STRIDE,16);
    }
    private static boolean visible(RideSystem.Vehicle v,float[] planes,float eyeX,float eyeZ){
        float dx=v.x-eyeX,dz=v.z-eyeZ;
        if(dx*dx+dz*dz>DRAW_RANGE*DRAW_RANGE)return false;
        float radius=v.model.length*.58f+.24f;
        for(int i=0;i<planes.length;i+=4){
            float a=planes[i],b=planes[i+1],c=planes[i+2];
            if(a*v.x+b*(v.y+.8f)+c*v.z+planes[i+3]+(Math.abs(a)+Math.abs(c))*radius+Math.abs(b)*.94f<0)return false;
        }
        return true;
    }
    void draw(Scene scene,float eyeX,float eyeY,float eyeZ){
        boolean bound=false;
        int lastMesh=-1,count=scene.rides.collect(eyeX,eyeZ,DRAW_RANGE,nearby);
        for(int at=0;at<count;at++){
            RideSystem.Vehicle v=nearby[at];
            RideSystem.Model model=v.model;
            int i=model.ordinal();
            if(i>=MODELS||!visible(v,scene.planes,eyeX,eyeZ))continue;
            if(!bound){
                glUseProgram(program);glUniformMatrix4fv(vp,1,false,scene.vp,0);
                glUniform3f(eye,eyeX,eyeY,eyeZ);
                bound=true;
            }
            if(i!=lastMesh){
                if(vao)GLES30.glBindVertexArray(arrays[i]);
                else {glBindBuffer(GL_ARRAY_BUFFER,buffers[i]);attributes();}
                lastMesh=i;
            }
            glUniform4f(body,v.x,v.y,v.z,v.heading);
            glUniform4f(motion,v.spin,v.steer,v.pedal,v.lean);
            boolean airborne=v==scene.rides.active&&scene.rides.airborne();
            glUniform4f(surface,v.grade,v.crossfall,v.pitch,airborne?1f:0f);
            glUniform4f(wheel,model.frontAxle,model.rearAxle,model.radius,model.track);
            glUniform4f(wheelGround,v.ground.frontLeft-v.y,v.ground.frontRight-v.y,
                    v.ground.rearLeft-v.y,v.ground.rearRight-v.y);
            glUniform1f(cabinHeight,model.seatHeight);
            glUniform4f(paint,((v.paint>>16)&255)/255f,((v.paint>>8)&255)/255f,(v.paint&255)/255f,v.paint<0?0:1);
            glUniform4f(bikeSteering,BikeRig.STEER_Y,BikeRig.STEER_Z,BikeRig.STEER_RAKE,v.kind==RideSystem.Kind.BICYCLE?1:0);
            ImpactEffects.BodyDent damage=scene.impacts.bodyDent(v);
            if(damage!=null){
                glUniform4f(bodyDent,damage.x,damage.y,damage.z,damage.strength);
                glUniform2f(bodyDentNormal,damage.nx,damage.nz);
            }else if(dentBound)glUniform4f(bodyDent,0f,0f,0f,0f);
            dentBound=damage!=null;
            glDrawArrays(GL_TRIANGLES,0,solid[i]);
            glEnable(GL_BLEND);glBlendFunc(GL_SRC_ALPHA,GL_ONE_MINUS_SRC_ALPHA);glDepthMask(false);
            glDrawArrays(GL_TRIANGLES,solid[i],blend[i]);
            glDepthMask(true);glDisable(GL_BLEND);
        }
        if(bound&&vao)GLES30.glBindVertexArray(0);
    }
}
