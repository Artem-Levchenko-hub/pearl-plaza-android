package ru.pearl.walk;

import android.opengl.GLES30;
import java.io.DataInputStream;
import java.io.IOException;
import java.nio.ByteBuffer;
import static android.opengl.GLES20.*;

/** One immutable VBO per vehicle. Front steering, wheels and crank animate in the vertex shader. */
final class RideRenderer {
    private static final int STRIDE=20;
    private final int[] buffers=new int[3], arrays=new int[3], solid=new int[3], blend=new int[3];
    private int program,vp,body,motion,wheel,surface,eye,bikeSteering;
    private boolean vao;
    void load(Scene scene,boolean useVao)throws IOException{
        vao=useVao;
        program=scene.link(World.text(scene.context,"ride.vert"),World.text(scene.context,"ride.frag"));
        vp=glGetUniformLocation(program,"uVP");body=glGetUniformLocation(program,"uBody");
        motion=glGetUniformLocation(program,"uMotion");wheel=glGetUniformLocation(program,"uWheel");
        surface=glGetUniformLocation(program,"uSurface");
        bikeSteering=glGetUniformLocation(program,"uBikeSteering");
        eye=glGetUniformLocation(program,"uEye");
        glGenBuffers(3,buffers,0);
        if(vao)GLES30.glGenVertexArrays(3,arrays,0);
        try(DataInputStream in=new DataInputStream(scene.context.getAssets().open("ride.bin"))){
            if(in.readInt()!=0x52494431)throw new IOException("Invalid ride.bin");
            for(int i=0;i<3;i++){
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
        if(dx*dx+dz*dz>120*120)return false;
        float radius=v.kind.length*.58f+.24f;
        for(int i=0;i<planes.length;i+=4){
            float a=planes[i],b=planes[i+1],c=planes[i+2];
            if(a*v.x+b*(v.y+.8f)+c*v.z+planes[i+3]+(Math.abs(a)+Math.abs(c))*radius+Math.abs(b)*.94f<0)return false;
        }
        return true;
    }
    void draw(Scene scene,float eyeX,float eyeY,float eyeZ){
        boolean bound=false;
        for(RideSystem.Vehicle v:scene.rides.vehicles){
            if(!visible(v,scene.planes,eyeX,eyeZ))continue;
            if(!bound){
                glUseProgram(program);glUniformMatrix4fv(vp,1,false,scene.vp,0);
                glUniform3f(eye,eyeX,eyeY,eyeZ);
                bound=true;
            }
            int i=v.kind.ordinal();
            if(vao)GLES30.glBindVertexArray(arrays[i]);
            else {glBindBuffer(GL_ARRAY_BUFFER,buffers[i]);attributes();}
            glUniform4f(body,v.x,v.y,v.z,v.heading);
            glUniform4f(motion,v.spin,v.steer,v.pedal,v.lean);
            glUniform3f(surface,v.grade,v.crossfall,v.pitch);
            glUniform3f(wheel,v.kind.wheelbase*.5f,v.kind.wheelRadius,v.kind==RideSystem.Kind.CAR?.79f:0);
            glUniform4f(bikeSteering,BikeRig.STEER_Y,BikeRig.STEER_Z,BikeRig.STEER_RAKE,v.kind==RideSystem.Kind.BICYCLE?1:0);
            glDrawArrays(GL_TRIANGLES,0,solid[i]);
            glEnable(GL_BLEND);glBlendFunc(GL_SRC_ALPHA,GL_ONE_MINUS_SRC_ALPHA);glDepthMask(false);
            glDrawArrays(GL_TRIANGLES,solid[i],blend[i]);
            glDepthMask(true);glDisable(GL_BLEND);
        }
        if(bound&&vao)GLES30.glBindVertexArray(0);
    }
}
