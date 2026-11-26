package ru.pearl.walk;

import android.content.Context;
import android.opengl.GLES30;
import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import static android.opengl.GLES20.*;

/** Opaque SUP geometry drawn after the city, actor and land vehicles. */
final class WaterRenderer {
    private static final int STRIDE=20;
    private static final int PAINT=0, PAD=64, HARDWARE=127;
    private static final float PADDLE_REST_X=-.135f, PADDLE_REST_Y=.119f, PADDLE_REST_Z=.04f;
    private static final float[][] TOURING={
        {-1.55f,.042f,.081f,.078f}, {-1.47f,.143f,.071f,.062f}, {-1.32f,.235f,.052f,.042f},
        {-1.12f,.309f,.030f,.023f}, {-.90f,.358f,.014f,.010f}, {-.63f,.387f,.004f,.002f},
        {-.29f,.400f,0,0}, {.15f,.396f,0,0}, {.57f,.379f,0,0},
        {.95f,.348f,.007f,.006f}, {1.24f,.290f,.013f,.015f}, {1.44f,.212f,.020f,.026f},
        {1.55f,.101f,.028f,.038f}
    };
    private static final float[][] ALL_ROUND={
        {-1.55f,.084f,.068f,.068f}, {-1.49f,.203f,.062f,.053f}, {-1.36f,.287f,.046f,.036f},
        {-1.14f,.350f,.028f,.018f}, {-.88f,.388f,.013f,.007f}, {-.57f,.400f,.003f,0},
        {-.20f,.399f,0,0}, {.22f,.394f,0,0}, {.64f,.374f,.002f,0},
        {1.00f,.347f,.007f,.006f}, {1.26f,.323f,.013f,.014f}, {1.46f,.272f,.020f,.025f},
        {1.55f,.203f,.026f,.035f}
    };
    private static final int[][] PALETTES={
        {0xEEE3BF,0xDF963A,0x285F70,0x193D50,0x254956,0xD6A255},
        {0xDBE9D7,0xDF806B,0x36857E,0x225A5C,0x294D4D,0x69A69A}
    };

    private final int program, projection, transform, eye, ambient, buffer, array;
    private final int[] hullFirst=new int[2], hullCount=new int[2];
    private final int[] paddleFirst=new int[2], paddleCount=new int[2];
    private final float[] model=new float[16], grips=new float[6];

    WaterRenderer(Context context)throws IOException{
        String version=glGetString(GL_VERSION);
        if(version==null)throw new IllegalStateException("SUP renderer requires a current GLES context");
        boolean vertexArrays=version.startsWith("OpenGL ES 3.");
        program=link(World.text(context,"water_sup.vert"),World.text(context,"water_sup.frag"));
        projection=glGetUniformLocation(program,"uVP");
        transform=glGetUniformLocation(program,"uModel");
        eye=glGetUniformLocation(program,"uEye");
        ambient=glGetUniformLocation(program,"uDayCycle");
        Builder mesh=new Builder();
        for(int i=0;i<hullFirst.length;i++){
            hullFirst[i]=mesh.count();
            board(mesh,i);
            hullCount[i]=mesh.count()-hullFirst[i];
            paddleFirst[i]=mesh.count();
            paddle(mesh,PALETTES[i][1]);
            paddleCount[i]=mesh.count()-paddleFirst[i];
        }

        int[] id=new int[1];
        glGenBuffers(1,id,0);
        buffer=id[0];
        if(vertexArrays){
            GLES30.glGenVertexArrays(1,id,0);
            array=id[0];
            GLES30.glBindVertexArray(array);
        }else array=0;
        glBindBuffer(GL_ARRAY_BUFFER,buffer);
        mesh.bytes.flip();
        glBufferData(GL_ARRAY_BUFFER,mesh.bytes.remaining(),mesh.bytes,GL_STATIC_DRAW);
        if(vertexArrays){
            attributes();
            GLES30.glBindVertexArray(0);
        }
        glBindBuffer(GL_ARRAY_BUFFER,0);
        model[15]=1;
    }

    void draw(float[] vp,WaterSystem water,float eyeX,float eyeY,float eyeZ){
        draw(vp,water,null,null,eyeX,eyeY,eyeZ,null);
    }

    void draw(float[] vp,WaterSystem water,SwimPose pose,Runner runner,float eyeX,float eyeY,float eyeZ){
        draw(vp,water,pose,runner,eyeX,eyeY,eyeZ,null);
    }

    /** Final opaque pass. A null pose draws both paddles stowed. */
    void draw(float[] vp,WaterSystem water,SwimPose pose,Runner runner,float eyeX,float eyeY,float eyeZ,
              float[] lighting){
        boolean bound=false;
        for(int i=0;i<water.boardCount();i++){
            WaterSystem.Board board=water.board(i);
            float dx=board.x-eyeX, dz=board.z-eyeZ;
            if(dx*dx+dz*dz>125*125)continue;
            if(!bound){
                glUseProgram(program);
                glUniformMatrix4fv(projection,1,false,vp,0);
                glUniform3f(eye,eyeX,eyeY,eyeZ);
                if(lighting!=null)glUniform4fv(ambient,1,lighting,0);
                else glUniform4f(ambient,0,0,0,0);
                if(array!=0)GLES30.glBindVertexArray(array);
                else{
                    glBindBuffer(GL_ARRAY_BUFFER,buffer);
                    attributes();
                }
                bound=true;
            }
            int variant=i%hullFirst.length;
            float c=(float)Math.cos(board.heading), s=(float)Math.sin(board.heading);
            column(0,1,0,0,c,s);
            column(4,0,1,0,c,s);
            column(8,0,0,1,c,s);
            position(board,0,0,0,c,s);
            glUniformMatrix4fv(transform,1,false,model,0);
            glDrawArrays(GL_TRIANGLES,hullFirst[variant],hullCount[variant]);

            if(pose!=null&&runner!=null&&pose.seatedBoard()==i&&pose.seatedWeight()>0)
                heldPaddle(board,runner,pose,c,s);
            else{
                column(0,0,0,-1,c,s);
                column(4,-1,0,0,c,s);
                column(8,0,1,0,c,s);
                position(board,PADDLE_REST_X,PADDLE_REST_Y,PADDLE_REST_Z,c,s);
            }
            glUniformMatrix4fv(transform,1,false,model,0);
            glDrawArrays(GL_TRIANGLES,paddleFirst[variant],paddleCount[variant]);
        }
        if(!bound)return;
        if(array!=0)GLES30.glBindVertexArray(0);
        else{
            glDisableVertexAttribArray(0);
            glDisableVertexAttribArray(1);
            glDisableVertexAttribArray(2);
            glBindBuffer(GL_ARRAY_BUFFER,0);
        }
    }

    private void heldPaddle(WaterSystem.Board board,Runner runner,SwimPose pose,float c,float s){
        pose.paddleGrips(grips);
        float tx=runner.x-board.x, tz=runner.z-board.z;
        float x=c*tx+s*tz, y=runner.y-board.y, z=-s*tx+c*tz;
        float delta=runner.heading-board.heading;
        float dc=(float)Math.cos(delta), ds=(float)Math.sin(delta);
        float influence=pose.seatedWeight();
        // Blend stowed and held grip points in board space. They remain rigidly
        // joined by a single shaft during boarding and during the return to the deck.
        for(int offset=0;offset<6;offset+=3){
            float gx=grips[offset], gz=grips[offset+2];
            grips[offset]=mix(PADDLE_REST_X,x+dc*gx-ds*gz,influence);
            grips[offset+1]=mix(PADDLE_REST_Y,y+grips[offset+1],influence);
            grips[offset+2]=mix(PADDLE_REST_Z+(offset==0?-.27f:.27f),z+ds*gx+dc*gz,influence);
        }
        float ax=grips[0]-grips[3], ay=grips[1]-grips[4], az=grips[2]-grips[5];
        float length=(float)Math.sqrt(ax*ax+ay*ay+az*az);
        if(length<.001f){ax=0;ay=0;az=-1;}
        else{ax/=length;ay/=length;az/=length;}
        float normalX=-ds*influence, normalY=1-influence, normalZ=dc*influence;
        float bx=normalY*az-normalZ*ay, by=normalZ*ax-normalX*az, bz=normalX*ay-normalY*ax;
        float bLength=(float)Math.sqrt(bx*bx+by*by+bz*bz);
        if(bLength<.001f){
            bx=-ay;
            by=ax;
            bz=0;
            bLength=(float)Math.hypot(bx,by);
            if(bLength<.001f){bx=1;by=0;bLength=1;}
        }
        bx/=bLength;by/=bLength;bz/=bLength;
        column(0,ax,ay,az,c,s);
        column(4,bx,by,bz,c,s);
        column(8,ay*bz-az*by,az*bx-ax*bz,ax*by-ay*bx,c,s);
        position(board,(grips[0]+grips[3])*.5f,(grips[1]+grips[4])*.5f,(grips[2]+grips[5])*.5f,c,s);
    }

    private void column(int at,float x,float y,float z,float c,float s){
        model[at]=c*x-s*z;
        model[at+1]=y;
        model[at+2]=s*x+c*z;
    }
    private void position(WaterSystem.Board board,float x,float y,float z,float c,float s){
        model[12]=board.x+c*x-s*z;
        model[13]=board.y+y;
        model[14]=board.z+s*x+c*z;
    }

    private static void board(Builder mesh,int variant){
        float[][] shape=variant==0?TOURING:ALL_ROUND;
        int[] colors=PALETTES[variant];
        V[] last=ring(shape[0]);
        cap(mesh,last,colors[1],false);
        for(int i=1;i<shape.length;i++){
            V[] next=ring(shape[i]);
            for(int side=0;side<last.length;side++){
                int following=(side+1)%last.length;
                boolean deck=side==0||side==8;
                boolean tip=i<=3||i==shape.length-1;
                int color=deck?(tip?colors[1]:colors[0]):side==1||side==7?colors[2]:colors[3];
                mesh.quad(last[side],last[following],next[following],next[side],color,PAINT);
            }
            last=next;
        }
        cap(mesh,last,colors[2],true);

        deckPad(mesh,shape,new float[][]{{-.58f,.182f},{-.49f,.267f},{-.19f,.282f},
                  {.42f,.272f},{.85f,.239f},{.93f,.179f}},colors[4]);
        deckPad(mesh,shape,new float[][]{{-1.023f,.174f},{-.96f,.216f},{-.69f,.241f},
                  {-.625f,.202f}},colors[2]);

        // Forward cargo lacing with four molded attachment eyes.
        for(int sign=-1;sign<=1;sign+=2){
            float x=sign*.208f;
            mesh.tube(v(x,.081f,-.93f),v(x,.103f,-.93f),.024f,0x233742,HARDWARE,8);
            mesh.tube(v(x,.078f,-.70f),v(x,.102f,-.70f),.024f,0x233742,HARDWARE,8);
            mesh.tube(v(x,.106f,-.93f),v(-x,.105f,-.70f),.008f,0x293D42,HARDWARE,6);
        }

        // A side-positioned carrying strap clears the rider's seat.
        V a=v(.237f,.078f,.115f), b=v(.250f,.110f,.155f);
        V c=v(.250f,.110f,.263f), d=v(.237f,.078f,.303f);
        mesh.tube(a,b,.018f,0x293A42,HARDWARE,7);
        mesh.tube(b,c,.020f,0x293A42,HARDWARE,7);
        mesh.tube(c,d,.018f,0x293A42,HARDWARE,7);
        mesh.tube(v(.093f,.079f,1.116f),v(.093f,.102f,1.116f),.040f,colors[5],HARDWARE,12);
        mesh.tube(v(.093f,.102f,1.116f),v(.093f,.109f,1.116f),.029f,0x293940,HARDWARE,12);

        // A recessed rear leash attachment away from the seat and valve.
        float leashZ=1.29f, leashY=padHeight(shape,leashZ);
        mesh.tube(v(-.126f,leashY-.020f,leashZ),v(-.126f,leashY-.002f,leashZ),
                  .035f,colors[4],HARDWARE,8);
        V eyeLeft=v(-.147f,leashY-.004f,leashZ), eyeRight=v(-.105f,leashY-.004f,leashZ);
        V eyeTopLeft=v(-.141f,leashY+.016f,leashZ), eyeTopRight=v(-.111f,leashY+.016f,leashZ);
        mesh.tube(eyeLeft,eyeTopLeft,.006f,0x69797F,HARDWARE,6);
        mesh.tube(eyeTopLeft,eyeTopRight,.006f,0x69797F,HARDWARE,6);
        mesh.tube(eyeTopRight,eyeRight,.006f,0x69797F,HARDWARE,6);

        // The rear fin has its own swept profile, box and thickness below the hull.
        mesh.plate(new V[]{v(0,-.048f,.865f),v(0,-.217f,1.080f),v(0,-.257f,1.183f),
            v(0,-.242f,1.232f),v(0,-.146f,1.259f),v(0,-.043f,1.415f)},v(-.018f,0,0),colors[3],HARDWARE);
        mesh.plate(new V[]{v(0,-.044f,.804f),v(0,-.078f,.832f),v(0,-.081f,1.382f),
            v(0,-.044f,1.419f)},v(-.034f,0,0),colors[3],HARDWARE);
    }

    private static V[] ring(float[] row){
        float z=row[0], w=row[1], top=.071f+row[2], bottom=-.060f+row[3];
        return new V[]{v(0,top,z),v(-.83f*w,top-.008f,z),v(-w,top-.035f,z),
            v(-.96f*w,bottom+.017f,z),v(-.81f*w,bottom,z),v(.81f*w,bottom,z),
            v(.96f*w,bottom+.017f,z),v(w,top-.035f,z),v(.83f*w,top-.008f,z)};
    }
    private static void cap(Builder mesh,V[] rim,int color,boolean tail){
        V centre=v(0,(rim[0].y+rim[4].y)*.5f,rim[0].z);
        for(int i=0;i<rim.length;i++){
            V a=rim[i], b=rim[(i+1)%rim.length];
            if(tail)mesh.triangle(centre,a,b,color,PAINT);
            else mesh.triangle(centre,b,a,color,PAINT);
        }
    }

    private static float padHeight(float[][] shape,float z){
        int i=1;
        while(i<shape.length-1&&z>shape[i][0])i++;
        float[] a=shape[i-1], b=shape[i];
        return .080f+mix(a[2],b[2],(z-a[0])/(b[0]-a[0]));
    }
    private static void deckPad(Builder mesh,float[][] shape,float[][] outline,int color){
        for(int i=1;i<outline.length;i++){
            float z0=outline[i-1][0], z1=outline[i][0];
            float y0=padHeight(shape,z0), y1=padHeight(shape,z1);
            V a=v(-outline[i-1][1],y0,z0), b=v(outline[i-1][1],y0,z0);
            V c=v( outline[i][1],y1,z1), d=v(-outline[i][1],y1,z1);
            V edge=v(0,.016f,0);
            mesh.quad(a,d,c,b,color,PAD);
            mesh.quad(a,a.minus(edge),d.minus(edge),d,color,PAINT);
            mesh.quad(b,c,c.minus(edge),b.minus(edge),color,PAINT);
            if(i==1)mesh.quad(a,b,b.minus(edge),a.minus(edge),color,PAINT);
            if(i==outline.length-1)mesh.quad(d,d.minus(edge),c.minus(edge),c,color,PAINT);
        }
    }

    private static void paddle(Builder mesh,int accent){
        mesh.tube(v(-.614f,0,0),v(.720f,0,0),.015f,0x28333C,HARDWARE,10);
        mesh.tube(v(-.600f,-.039f,0),v(-.600f,.039f,0),.023f,0x2B3437,HARDWARE,9);
        mesh.tube(v(-.480f,0,0),v(-.345f,0,0),.019f,0x444E52,PAD,9);
        mesh.plate(new V[]{v(.616f,-.014f,0),v(.777f,-.066f,0),v(.935f,-.094f,0),
            v(1.009f,-.073f,0),v(1.030f,-.030f,0),v(1.028f,.055f,0),
            v(.990f,.086f,0),v(.907f,.093f,0),v(.766f,.059f,0),v(.616f,.014f,0)},
            v(0,0,.009f),accent,HARDWARE);
    }

    private static float mix(float a,float b,float t){return a+(b-a)*t;}
    private static V v(float x,float y,float z){return new V(x,y,z);}
    private static final class V {
        final float x,y,z;
        V(float x,float y,float z){this.x=x;this.y=y;this.z=z;}
        V plus(V b){return v(x+b.x,y+b.y,z+b.z);}
        V minus(V b){return v(x-b.x,y-b.y,z-b.z);}
        V times(float t){return v(x*t,y*t,z*t);}
        V cross(V b){return v(y*b.z-z*b.y,z*b.x-x*b.z,x*b.y-y*b.x);}
        float length(){return (float)Math.sqrt(x*x+y*y+z*z);}
        V unit(){return times(1/length());}
    }

    private static final class Builder {
        final ByteBuffer bytes=ByteBuffer.allocateDirect(12000*STRIDE).order(ByteOrder.nativeOrder());
        int count(){return bytes.position()/STRIDE;}

        void triangle(V a,V b,V c,int color,int finish){
            V normal=b.minus(a).cross(c.minus(a));
            float length=normal.length();
            if(length<1e-8f)return;
            normal=normal.times(1/length);
            vertex(a,normal,color,finish);
            vertex(b,normal,color,finish);
            vertex(c,normal,color,finish);
        }
        void quad(V a,V b,V c,V d,int color,int finish){
            triangle(a,b,c,color,finish);
            triangle(a,c,d,color,finish);
        }
        void vertex(V p,V n,int color,int finish){
            bytes.putFloat(p.x).putFloat(p.y).putFloat(p.z);
            bytes.put((byte)Math.round(127*n.x)).put((byte)Math.round(127*n.y));
            bytes.put((byte)Math.round(127*n.z)).put((byte)finish);
            bytes.put((byte)(color>>16)).put((byte)(color>>8)).put((byte)color).put((byte)255);
        }
        void plate(V[] rim,V depth,int color,int finish){
            for(int i=1;i+1<rim.length;i++){
                triangle(rim[0].plus(depth),rim[i].plus(depth),rim[i+1].plus(depth),color,finish);
                triangle(rim[0].minus(depth),rim[i+1].minus(depth),rim[i].minus(depth),color,finish);
            }
            for(int i=0;i<rim.length;i++){
                V a=rim[i], b=rim[(i+1)%rim.length];
                quad(a.plus(depth),a.minus(depth),b.minus(depth),b.plus(depth),color,finish);
            }
        }
        void tube(V a,V b,float radius,int color,int finish,int sides){
            V axis=b.minus(a).unit();
            V u=axis.cross(Math.abs(axis.y)<.86f?v(0,1,0):v(1,0,0)).unit().times(radius);
            V w=axis.cross(u);
            V prev=u;
            for(int i=1;i<=sides;i++){
                double angle=2*Math.PI*i/sides;
                V next=u.times((float)Math.cos(angle)).plus(w.times((float)Math.sin(angle)));
                quad(a.plus(prev),a.plus(next),b.plus(next),b.plus(prev),color,finish);
                triangle(a,a.plus(next),a.plus(prev),color,finish);
                triangle(b,b.plus(prev),b.plus(next),color,finish);
                prev=next;
            }
        }
    }

    private static void attributes(){
        glEnableVertexAttribArray(0);
        glEnableVertexAttribArray(1);
        glEnableVertexAttribArray(2);
        glVertexAttribPointer(0,3,GL_FLOAT,false,STRIDE,0);
        glVertexAttribPointer(1,4,GL_BYTE,true,STRIDE,12);
        glVertexAttribPointer(2,4,GL_UNSIGNED_BYTE,true,STRIDE,16);
    }
    private static int link(String vertex,String fragment){
        int v=shader(GL_VERTEX_SHADER,vertex), f=0, id=0;
        try{
            f=shader(GL_FRAGMENT_SHADER,fragment);
            id=glCreateProgram();
            glAttachShader(id,v);
            glAttachShader(id,f);
            glBindAttribLocation(id,0,"aPos");
            glBindAttribLocation(id,1,"aNormal");
            glBindAttribLocation(id,2,"aColor");
            glLinkProgram(id);
            int[] ok=new int[1];
            glGetProgramiv(id,GL_LINK_STATUS,ok,0);
            if(ok[0]==0)throw new IllegalStateException("SUP shader link: "+glGetProgramInfoLog(id));
            return id;
        }catch(RuntimeException e){
            if(id!=0)glDeleteProgram(id);
            throw e;
        }finally{
            glDeleteShader(v);
            if(f!=0)glDeleteShader(f);
        }
    }
    private static int shader(int type,String source){
        int id=glCreateShader(type);
        glShaderSource(id,source);
        glCompileShader(id);
        int[] ok=new int[1];
        glGetShaderiv(id,GL_COMPILE_STATUS,ok,0);
        if(ok[0]==0){
            String log=glGetShaderInfoLog(id);
            glDeleteShader(id);
            throw new IllegalStateException("SUP shader compile: "+log);
        }
        return id;
    }
}
