package ru.pearl.walk;

import android.content.Context;
import android.opengl.GLES30;
import java.io.IOException;
import java.nio.Buffer;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.FloatBuffer;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.TreeSet;
import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;
import static android.opengl.GLES20.*;

/** Canal craft and the water surface drawn against the city's depth buffer. */
final class WaterRenderer {
    private static final int STRIDE=20;
    private static final int PAINT=0, PAD=64, HARDWARE=127;
    private static final int ROWBOAT_STYLE=2;
    private static final float PADDLE_REST_X=-.135f, PADDLE_REST_Y=.119f, PADDLE_REST_Z=.04f;
    private static final float BOAT_PADDLE_X=-.43f, BOAT_PADDLE_Y=.334f, BOAT_PADDLE_Z=.29f;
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
    private final Canal canal;
    private final BoatPassenger passenger=new BoatPassenger();
    private final int[] hullFirst=new int[3], hullCount=new int[3];
    private final int[] paddleFirst=new int[3], paddleCount=new int[3];
    private final float[] model=new float[16], grips=new float[6];

    WaterRenderer(Context context,JSONObject waterData)throws IOException,JSONException{
        String version=glGetString(GL_VERSION);
        if(version==null)throw new IllegalStateException("SUP renderer requires a current GLES context");
        boolean vertexArrays=version.startsWith("OpenGL ES 3.");
        String vertex=World.text(context,"water_sup.vert");
        String fragment=World.text(context,"water_sup.frag");
        program=link(vertex,fragment);
        projection=glGetUniformLocation(program,"uVP");
        transform=glGetUniformLocation(program,"uModel");
        eye=glGetUniformLocation(program,"uEye");
        ambient=glGetUniformLocation(program,"uDayCycle");
        Builder mesh=new Builder();
        for(int i=0;i<hullFirst.length;i++){
            hullFirst[i]=mesh.count();
            if(i==ROWBOAT_STYLE)rowboat(mesh);
            else board(mesh,i);
            hullCount[i]=mesh.count()-hullFirst[i];
            paddleFirst[i]=mesh.count();
            paddle(mesh,i==ROWBOAT_STYLE?0xCB9158:PALETTES[i][1]);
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
        Surface surface=Surface.load(waterData);
        canal=surface==null?null:new Canal(surface,vertex,fragment,vertexArrays);
    }

    void draw(float[] vp,WaterSystem water,float eyeX,float eyeY,float eyeZ){
        draw(vp,water,null,null,eyeX,eyeY,eyeZ,null);
    }

    void draw(float[] vp,WaterSystem water,SwimPose pose,Runner runner,float eyeX,float eyeY,float eyeZ){
        draw(vp,water,pose,runner,eyeX,eyeY,eyeZ,null);
    }

    /** A null pose draws both paddles stowed. */
    void draw(float[] vp,WaterSystem water,SwimPose pose,Runner runner,float eyeX,float eyeY,float eyeZ,
              float[] lighting){
        boolean bound=false;
        for(int i=0;i<water.craftCount();i++){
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
            int variant=board.boat?ROWBOAT_STYLE:i%PALETTES.length;
            float c=(float)Math.cos(board.heading), s=(float)Math.sin(board.heading);
            column(0,1,0,0,c,s);
            column(4,0,1,0,c,s);
            column(8,0,0,1,c,s);
            position(board,0,0,0,c,s);
            glUniformMatrix4fv(transform,1,false,model,0);
            glDrawArrays(GL_TRIANGLES,hullFirst[variant],hullCount[variant]);

            if(water.residentHoldsPaddle(i))continue;
            if(pose!=null&&runner!=null&&pose.seatedBoard()==i&&pose.seatedWeight()>0)
                heldPaddle(board,runner,pose,c,s);
            else{
                column(0,0,0,-1,c,s);
                column(4,-1,0,0,c,s);
                column(8,0,1,0,c,s);
                position(board,board.boat?BOAT_PADDLE_X:PADDLE_REST_X,board.boat?BOAT_PADDLE_Y:PADDLE_REST_Y,
                        board.boat?BOAT_PADDLE_Z:PADDLE_REST_Z,c,s);
            }
            glUniformMatrix4fv(transform,1,false,model,0);
            glDrawArrays(GL_TRIANGLES,paddleFirst[variant],paddleCount[variant]);
        }
        if(bound){
            if(array!=0)GLES30.glBindVertexArray(0);
            else{
                glDisableVertexAttribArray(0);
                glDisableVertexAttribArray(1);
                glDisableVertexAttribArray(2);
                glBindBuffer(GL_ARRAY_BUFFER,0);
            }
        }
        if(canal!=null)canal.draw(vp,water,eyeX,eyeY,eyeZ,lighting);
    }

    void drawPassenger(Scene scene,NpcRenderer renderer,WaterSystem water,float eyeX,float eyeY,float eyeZ,
                       float[] lighting){
        passenger.draw(scene,renderer,water,eyeX,eyeY,eyeZ,lighting);
    }

    private static final class Canal {
        private static final int STRIDE=4*Float.BYTES;
        private static final float VIEW_DISTANCE=110, WAKE_BIAS=.003f;
        private final Surface surface;
        private final Trail[] trails={new Trail(),new Trail(),new Trail()};
        private final FloatBuffer wakes;
        private final int program, vpUniform, eyeUniform, dayUniform, surfaceUniform, phaseUniform, wakeUniform;
        private final int surfaceBuffer, wakeBuffer, array;
        private final long start=System.nanoTime();

        Canal(Surface surface,String vertex,String fragment,boolean vertexArrays){
            this.surface=surface;
            String define="#define CANAL_SURFACE\n";
            program=link(define+vertex,define+fragment);
            vpUniform=glGetUniformLocation(program,"uVP");
            eyeUniform=glGetUniformLocation(program,"uEye");
            dayUniform=glGetUniformLocation(program,"uDayCycle");
            surfaceUniform=glGetUniformLocation(program,"uSurface");
            phaseUniform=glGetUniformLocation(program,"uPhase");
            wakeUniform=glGetUniformLocation(program,"uWake");
            glUseProgram(program);
            // Scene keeps the shared daylight atlas on unit four.
            glUniform1i(glGetUniformLocation(program,"uDaylight"),4);

            int[] ids=new int[2];
            glGenBuffers(2,ids,0);
            surfaceBuffer=ids[0];
            wakeBuffer=ids[1];
            FloatBuffer vertices=buffer(surface.vertexCount()*4);
            for(int i=0;i<surface.positions.length;i+=3)vertices.put(surface.positions,i,3).put(0);
            ((Buffer)vertices).flip();
            glBindBuffer(GL_ARRAY_BUFFER,surfaceBuffer);
            glBufferData(GL_ARRAY_BUFFER,vertices.remaining()*Float.BYTES,vertices,GL_STATIC_DRAW);
            // Two ribbons per craft with six vertices per link.
            wakes=buffer(trails.length*Trail.CAPACITY*12*4);
            glBindBuffer(GL_ARRAY_BUFFER,wakeBuffer);
            glBufferData(GL_ARRAY_BUFFER,wakes.capacity()*Float.BYTES,null,GL_DYNAMIC_DRAW);
            glBindBuffer(GL_ARRAY_BUFFER,0);
            if(vertexArrays){
                GLES30.glGenVertexArrays(1,ids,0);
                array=ids[0];
            }else array=0;
        }

        void draw(float[] vp,WaterSystem water,float eyeX,float eyeY,float eyeZ,float[] lighting){
            float level=water.level();
            if(eyeY<=level||!surface.near(eyeX,eyeZ,VIEW_DISTANCE))return;
            double now=(System.nanoTime()-start)*1.e-9;
            int count=Math.min(water.craftCount(),trails.length);
            for(int i=0;i<count;i++)trails[i].observe(water.board(i),now);
            if(!surface.visible(vp,level,level+WAKE_BIAS))return;

            if(array!=0)GLES30.glBindVertexArray(array);
            glUseProgram(program);
            glUniformMatrix4fv(vpUniform,1,false,vp,0);
            glUniform3f(eyeUniform,eyeX,eyeY,eyeZ);
            if(lighting!=null)glUniform4fv(dayUniform,1,lighting,0);
            else glUniform4f(dayUniform,0,0,0,0);
            glUniform2f(phaseUniform,phase(now,-.91),phase(now,1.62));
            glEnable(GL_BLEND);
            glBlendFunc(GL_SRC_ALPHA,GL_ONE_MINUS_SRC_ALPHA);
            glDepthMask(false);
            // The baked water is coplanar. Use a depth unit, independent of its screen slope.
            glEnable(GL_POLYGON_OFFSET_FILL);
            glPolygonOffset(0,-1);
            glEnableVertexAttribArray(0);
            surfaceAttribute(surfaceBuffer);
            glUniform3f(surfaceUniform,surface.centreX,surface.minZ,level);
            glUniform1f(wakeUniform,0);
            glDrawArrays(GL_TRIANGLES,0,surface.vertexCount());

            ((Buffer)wakes).clear();
            for(int i=0;i<count;i++)trails[i].write(wakes,surface,now);
            if(wakes.position()>0){
                ((Buffer)wakes).flip();
                surfaceAttribute(wakeBuffer);
                glBufferSubData(GL_ARRAY_BUFFER,0,wakes.remaining()*Float.BYTES,wakes);
                glUniform3f(surfaceUniform,surface.centreX,surface.minZ,level+WAKE_BIAS);
                glUniform1f(wakeUniform,1);
                glDrawArrays(GL_TRIANGLES,0,wakes.remaining()/4);
            }
            if(array!=0)GLES30.glBindVertexArray(0);
            else glDisableVertexAttribArray(0);
            glBindBuffer(GL_ARRAY_BUFFER,0);
            glPolygonOffset(0,0);
            glDisable(GL_POLYGON_OFFSET_FILL);
            glDepthMask(true);
            glDisable(GL_BLEND);
        }

        private static float phase(double time,double rate){
            return (float)((time*rate)%(2*Math.PI));
        }

        private static void surfaceAttribute(int handle){
            glBindBuffer(GL_ARRAY_BUFFER,handle);
            glVertexAttribPointer(0,4,GL_FLOAT,false,STRIDE,0);
        }

        private static FloatBuffer buffer(int floats){
            return ByteBuffer.allocateDirect(floats*Float.BYTES).order(ByteOrder.nativeOrder()).asFloatBuffer();
        }
    }

    private static final class Surface {
        private static final int MAX_FLOATS=512*9;
        private static final float[] SECTION={0,.044f,.16f,.50f,.84f,.956f,1};
        private static final float[] APRON_DISTANCES={.78f,2.05f,4.6f,8};
        final float[] positions;
        final ArrayList<float[]> rings;
        final float minX,maxX,minZ,maxZ,centreX,centreZ,halfX,halfZ;

        Surface(float[] positions,ArrayList<float[]> rings){
            this.positions=positions;
            this.rings=rings;
            float x0=positions[0],x1=x0,z0=positions[1],z1=z0;
            for(int i=3;i<positions.length;i+=3){
                x0=Math.min(x0,positions[i]);x1=Math.max(x1,positions[i]);
                z0=Math.min(z0,positions[i+1]);z1=Math.max(z1,positions[i+1]);
            }
            minX=x0;maxX=x1;minZ=z0;maxZ=z1;
            centreX=(x0+x1)*.5f;centreZ=(z0+z1)*.5f;
            halfX=(x1-x0)*.5f;halfZ=(z1-z0)*.5f;
        }

        static Surface load(JSONObject water)throws JSONException{
            if(water==null)return null;
            ArrayList<float[]> rings=new ArrayList<>(), coast=new ArrayList<>();
            JSONArray areas=array(water,"surfaceAreas");
            if(areas==null)areas=array(water,"areas");
            // Keep the dynamic surface and wakes local to the stone slipway.
            if(areas!=null&&areas.length()>0)readRings(areas.getJSONArray(0),rings);
            JSONArray guards=array(water,"surfaceShoreGuards");
            readRings(guards==null?array(water,"shoreGuards"):guards,coast);
            float edgeZ=readEdgeZ(array(water,"access"));
            if(rings.isEmpty())return null;
            float[] vertices=slice(rings,coast.isEmpty()?rings:coast,edgeZ);
            return vertices==null?null:new Surface(vertices,rings);
        }

        private static JSONArray array(JSONObject source,String name)throws JSONException{
            return source.has(name)?source.getJSONArray(name):null;
        }

        private static float readEdgeZ(JSONArray access)throws JSONException{
            if(access==null||access.length()==0)return Float.NaN;
            JSONArray edge=array(access.getJSONObject(0),"edge");
            if(edge==null)return Float.NaN;
            if(edge.length()!=2)throw new JSONException("Invalid water access edge");
            return coordinate(edge,1);
        }

        private static void readRings(JSONArray source,ArrayList<float[]> rings)throws JSONException{
            if(source==null)return;
            for(int i=0;i<source.length();i++){
                JSONArray points=source.getJSONArray(i);
                float[] ring=new float[points.length()*2];
                for(int j=0;j<points.length();j++){
                    JSONArray point=points.getJSONArray(j);
                    if(point.length()!=2)throw new JSONException("Invalid water ring point");
                    ring[j*2]=coordinate(point,0);
                    ring[j*2+1]=coordinate(point,1);
                }
                if(ring.length>=8)rings.add(ring);
            }
        }

        private static float coordinate(JSONArray point,int index)throws JSONException{
            double value=point.getDouble(index);
            if(Double.isNaN(value)||Double.isInfinite(value))throw new JSONException("Invalid water coordinate");
            return (float)value;
        }

        private static float[] slice(ArrayList<float[]> rings,ArrayList<float[]> coast,float edgeZ){
            TreeSet<Float> rows=new TreeSet<>();
            for(float[] ring:rings)for(int i=1;i<ring.length;i+=2)rows.add(ring[i]);
            float start=rows.first(),end=rows.last();
            for(float z=start+8;z<end;z+=8)rows.add(z);
            for(float d:APRON_DISTANCES){
                float z=edgeZ-d;
                if(start<z&&z<end)rows.add(z);
            }

            float[] data=new float[MAX_FLOATS];
            ArrayList<float[]> crossings=new ArrayList<>();
            float lo=start;
            int next=0;
            for(float hi:rows){
                if(hi-lo<1.e-5f)continue;
                float middle=(lo+hi)*.5f;
                crossings.clear();
                for(float[] ring:rings)for(int i=2;i<ring.length;i+=2){
                    float ax=ring[i-2],az=ring[i-1],bx=ring[i],bz=ring[i+1];
                    if(middle<=Math.min(az,bz)||middle>=Math.max(az,bz))continue;
                    float near=mix(ax,bx,(lo-az)/(bz-az)),far=mix(ax,bx,(hi-az)/(bz-az));
                    crossings.add(new float[]{(near+far)*.5f,near,far});
                }
                Collections.sort(crossings,(a,b)->Float.compare(a[0],b[0]));
                if(crossings.size()%2!=0)return null;
                // Even/odd pairs cover both the concave landing and holes under bridges.
                for(int i=0;i<crossings.size();i+=2){
                    float[] left=crossings.get(i),right=crossings.get(i+1);
                    for(int k=1;k<SECTION.length;k++){
                        float a=SECTION[k-1],b=SECTION[k];
                        float al=mix(left[1],right[1],a),bl=mix(left[1],right[1],b);
                        float ah=mix(left[2],right[2],a),bh=mix(left[2],right[2],b);
                        if(next+18>data.length)return null;
                        if(bh-ah>1.e-5f){
                            next=surfaceVertex(data,next,al,lo,coast);
                            next=surfaceVertex(data,next,ah,hi,coast);
                            next=surfaceVertex(data,next,bh,hi,coast);
                        }
                        if(bl-al>1.e-5f){
                            next=surfaceVertex(data,next,al,lo,coast);
                            next=surfaceVertex(data,next,bh,hi,coast);
                            next=surfaceVertex(data,next,bl,lo,coast);
                        }
                    }
                }
                lo=hi;
            }
            return next==0?null:Arrays.copyOf(data,next);
        }

        private static int surfaceVertex(float[] data,int next,float x,float z,ArrayList<float[]> coast){
            float closest=Float.POSITIVE_INFINITY;
            for(float[] ring:coast)for(int i=2;i<ring.length;i+=2){
                float ax=ring[i-2],az=ring[i-1],dx=ring[i]-ax,dz=ring[i+1]-az;
                float length=dx*dx+dz*dz;
                if(length<=0)continue;
                float t=Math.max(0,Math.min(1,((x-ax)*dx+(z-az)*dz)/length));
                float rx=x-(ax+t*dx),rz=z-(az+t*dz);
                closest=Math.min(closest,rx*rx+rz*rz);
            }
            // Projected bed colour from shoreline distance, using the grade of the stone slope.
            float distance=(float)Math.sqrt(closest);
            data[next++]=x;
            data[next++]=z;
            data[next++]=Math.min(2.15f,.035f+.31f*Math.max(0,distance-.42f));
            return next;
        }

        int vertexCount(){return positions.length/3;}

        boolean near(float eyeX,float eyeZ,float distance){
            float dx=Math.max(0,Math.max(minX-eyeX,eyeX-maxX));
            float dz=Math.max(0,Math.max(minZ-eyeZ,eyeZ-maxZ));
            return dx*dx+dz*dz<=distance*distance;
        }

        boolean visible(float[] vp,float minY,float maxY){
            // Reject by the six clip planes against the horizontal bounds of the surface.
            for(int axis=0;axis<3;axis++){
                for(int side=-1;side<=1;side+=2){
                    float x=vp[3]+side*vp[axis], y=vp[7]+side*vp[4+axis];
                    float z=vp[11]+side*vp[8+axis], w=vp[15]+side*vp[12+axis];
                    if(x*centreX+y*(y>0?maxY:minY)+z*centreZ+w
                            +Math.abs(x)*halfX+Math.abs(z)*halfZ<0)return false;
                }
            }
            return true;
        }

        boolean contains(float x0,float z0,float x1,float z1){
            float cx=(x0+x1)*.5f,cz=(z0+z1)*.5f;
            if(!World.inside(rings.get(0),cx,cz))return false;
            float hx=(x1-x0)*.5f,hz=(z1-z0)*.5f;
            for(int j=0;j<rings.size();j++){
                float[] ring=rings.get(j);
                if(j>0&&World.inside(ring,cx,cz))return false;
                for(int i=2;i<ring.length;i+=2){
                    float ax=ring[i-2],az=ring[i-1],bx=ring[i],bz=ring[i+1];
                    if(Math.max(ax,bx)<x0||Math.min(ax,bx)>x1||
                            Math.max(az,bz)<z0||Math.min(az,bz)>z1)continue;
                    // The box-hull overlap must never straddle the clipping ring or a hole.
                    float dx=bx-ax,dz=bz-az;
                    if(Math.abs(dx*(cz-az)-dz*(cx-ax))<=Math.abs(dx)*hz+Math.abs(dz)*hx)return false;
                }
            }
            return true;
        }
    }

    private static final class Trail {
        static final int CAPACITY=14;
        private static final float LIFE=1.90f, SPACING=.44f;
        private final Sample[] samples=new Sample[CAPACITY];
        private final Sample live=new Sample();
        private int next,size;
        private float lastX,lastZ;
        private double lastFrame=Double.NEGATIVE_INFINITY;

        Trail(){for(int i=0;i<samples.length;i++)samples[i]=new Sample();}

        void observe(WaterSystem.Board board,double time){
            double dt=time-lastFrame;
            float jump=.24f+3.6f*(float)dt;
            if(dt>.38||square(board.x-lastX)+square(board.z-lastZ)>jump*jump)size=0;
            lastFrame=time;
            lastX=board.x;
            lastZ=board.z;
            while(size>0&&time-sample(0).time>=LIFE)size--;
            if(board.speed<.35f){
                if(size>0&&live.strength>0){
                    Sample previous=sample(size-1);
                    if(square(live.x-previous.x)+square(live.z-previous.z)>=.0064f)remember();
                }
                live.strength=0;
                return;
            }

            float s=(float)Math.sin(board.heading),c=(float)Math.cos(board.heading);
            float stern=board.length*.5f-.12f;
            live.set(board.x-stern*s,board.z+stern*c,c,s,
                    .28f*Math.min(1,(board.speed-.28f)/1.55f),time);
            Sample previous=size>0?sample(size-1):null;
            if(previous==null||time-previous.time>.54||
                    square(live.x-previous.x)+square(live.z-previous.z)>=SPACING*SPACING)remember();
        }

        private void remember(){
            samples[next].set(live.x,live.z,live.rx,live.rz,live.strength,live.time);
            next=(next+1)%CAPACITY;
            size=Math.min(size+1,CAPACITY);
        }

        void write(FloatBuffer out,Surface surface,double time){
            for(int i=1;i<size;i++)link(out,surface,sample(i-1),sample(i),time);
            if(size>0&&live.strength>0)link(out,surface,sample(size-1),live,time);
        }

        private Sample sample(int i){return samples[(next-size+i+CAPACITY)%CAPACITY];}

        private static void link(FloatBuffer out,Surface surface,Sample a,Sample b,double time){
            float distanceSquared=square(b.x-a.x)+square(b.z-a.z);
            if(distanceSquared<.0064f||distanceSquared>1.10f*1.10f)return;
            float ageA=(float)(time-a.time),ageB=(float)(time-b.time);
            float strengthA=a.strength*square(1-ageA/LIFE),strengthB=b.strength*square(1-ageB/LIFE);
            for(int side=-1;side<=1;side+=2){
                float spreadA=side*(.275f+.33f*ageA),spreadB=side*(.275f+.33f*ageB);
                float widthA=.072f+.032f*ageA,widthB=.072f+.032f*ageB;
                float ax=a.x+a.rx*(spreadA-widthA),az=a.z+a.rz*(spreadA-widthA);
                float bx=a.x+a.rx*(spreadA+widthA),bz=a.z+a.rz*(spreadA+widthA);
                float cx=b.x+b.rx*(spreadB+widthB),cz=b.z+b.rz*(spreadB+widthB);
                float dx=b.x+b.rx*(spreadB-widthB),dz=b.z+b.rz*(spreadB-widthB);
                if(!surface.contains(Math.min(Math.min(ax,bx),Math.min(cx,dx)),
                        Math.min(Math.min(az,bz),Math.min(cz,dz)),
                        Math.max(Math.max(ax,bx),Math.max(cx,dx)),
                        Math.max(Math.max(az,bz),Math.max(cz,dz))))continue;
                point(out,ax,az,strengthA,-side);point(out,bx,bz,strengthA,side);
                point(out,cx,cz,strengthB,side);point(out,ax,az,strengthA,-side);
                point(out,cx,cz,strengthB,side);point(out,dx,dz,strengthB,-side);
            }
        }

        private static void point(FloatBuffer out,float x,float z,float strength,float side){
            out.put(x).put(z).put(strength).put(side);
        }

        private static float square(float x){return x*x;}

        private static final class Sample {
            float x,z,rx,rz,strength;
            double time;

            void set(float x,float z,float rx,float rz,float strength,double time){
                this.x=x;this.z=z;this.rx=rx;this.rz=rz;this.strength=strength;this.time=time;
            }
        }
    }

    private void heldPaddle(WaterSystem.Board board,Runner runner,SwimPose pose,float c,float s){
        pose.paddleGrips(grips);
        float tx=runner.x-board.x, tz=runner.z-board.z;
        float x=c*tx+s*tz, y=runner.y-board.y, z=-s*tx+c*tz;
        float delta=runner.heading-board.heading;
        float dc=(float)Math.cos(delta), ds=(float)Math.sin(delta);
        float influence=pose.seatedWeight();
        float restX=board.boat?BOAT_PADDLE_X:PADDLE_REST_X;
        float restY=board.boat?BOAT_PADDLE_Y:PADDLE_REST_Y;
        float restZ=board.boat?BOAT_PADDLE_Z:PADDLE_REST_Z;
        // Blend stowed and held grip points in board space. They remain rigidly
        // joined by a single shaft during boarding and during the return to the deck.
        for(int offset=0;offset<6;offset+=3){
            float gx=grips[offset], gz=grips[offset+2];
            grips[offset]=mix(restX,x+dc*gx-ds*gz,influence);
            grips[offset+1]=mix(restY,y+grips[offset+1],influence);
            grips[offset+2]=mix(restZ+(offset==0?-.27f:.27f),z+ds*gx+dc*gz,influence);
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

    private static void rowboat(Builder mesh){
        // Lengthwise stations from the high stem to the gently rounded transom.
        float[][] profile={
                {-1.73f,.035f,.480f}, {-1.60f,.165f,.433f}, {-1.38f,.333f,.396f},
                {-1.09f,.466f,.368f}, {-.74f,.547f,.347f}, {-.37f,.594f,.335f},
                {0,.605f,.331f}, {.41f,.598f,.337f}, {.82f,.563f,.348f},
                {1.18f,.488f,.365f}, {1.48f,.382f,.391f}, {1.65f,.289f,.417f}, {1.73f,.222f,.429f}
        };
        V[][] rows=new V[profile.length][10];
        for(int i=0;i<profile.length;i++){
            float z=profile[i][0], width=profile[i][1], sheer=profile[i][2];
            float rocker=(sheer-.33f)*.85f, floor=.105f+rocker*.48f;
            float inner=Math.max(.015f,width-.042f);
            rows[i]=new V[]{
                    v(-width*.64f,-.148f+rocker,z),v(-width*.91f,.045f+rocker,z),v(-width,sheer,z),
                    v(-inner,sheer-.016f,z),v(-inner*.68f,floor,z),v(inner*.68f,floor,z),
                    v(inner,sheer-.016f,z),v(width,sheer,z),v(width*.91f,.045f+rocker,z),v(width*.64f,-.148f+rocker,z)
            };
        }
        int[] colors={0x204754,0x286170,0xE6D1AC,0x456C6B,0xA77C51,0x456C6B,0xE6D1AC,0x286170,0x204754,0x203D48};
        for(int i=0;i+1<rows.length;i++){
            for(int side=0;side<colors.length;side++){
                int next=(side+1)%colors.length;
                mesh.quad(rows[i][side],rows[i+1][side],rows[i+1][next],rows[i][next],colors[side],PAINT);
            }
        }
        V[] bow=rows[0], stern=rows[rows.length-1];
        mesh.quad(bow[0],bow[2],bow[7],bow[9],0x286170,PAINT);
        mesh.quad(stern[0],stern[9],stern[7],stern[2],0x286170,PAINT);
        mesh.quad(stern[3],stern[2],stern[7],stern[6],0xE6D1AC,HARDWARE);
        for(int i=-2;i<=2;i++){
            float x=i*.125f;
            mesh.quad(v(x-.052f,.124f,-.93f),v(x-.052f,.124f,1.04f),
                    v(x+.052f,.124f,1.04f),v(x+.052f,.124f,-.93f),0xB4885B+(i+2)*0x030201,PAD);
        }
        bench(mesh,WaterSystem.BOAT_RIDER_Z,.492f,.246f);
        bench(mesh,WaterSystem.BOAT_PASSENGER_Z,.473f,BoatPassenger.BENCH_TOP);
        for(int side:new int[]{-1,1}){
            float x=side*.566f;
            mesh.tube(v(x,.328f,.70f),v(x,.398f,.70f),.021f,0x5A6566,HARDWARE,8);
            mesh.tube(v(x-.037f,.395f,.70f),v(x+.037f,.395f,.70f),.014f,0x768D8D,HARDWARE,8);
        }
    }

    private static void bench(Builder mesh,float z,float halfWidth,float y){
        for(int side:new int[]{-1,1}){
            float x=side*(halfWidth-.13f);
            mesh.tube(v(x*.92f,.133f,z),v(x,y-.032f,z),.033f,0x795C47,PAD,4);
        }
        float middle=y-.018f;
        V[] top={v(-halfWidth,middle,z-.117f),v(-halfWidth,middle,z+.117f),
                v(halfWidth,middle,z+.117f),v(halfWidth,middle,z-.117f)};
        mesh.plate(top,v(0,.018f,0),0xB88755,PAD);
        mesh.quad(v(-halfWidth+.022f,y+.001f,z-.107f),v(-halfWidth+.022f,y+.001f,z+.107f),
                v(halfWidth-.022f,y+.001f,z+.107f),v(halfWidth-.022f,y+.001f,z-.107f),0xCA9D6F,PAD);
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
