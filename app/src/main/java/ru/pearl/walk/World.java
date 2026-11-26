package ru.pearl.walk;

import android.content.Context;
import org.json.JSONArray;
import org.json.JSONObject;
import java.io.*;
import java.util.ArrayList;

/** Ground-plane collision, in the same metre coordinates as the baked mesh. */
final class World {
    final float[] boundary;
    private static final int CELL=16;
    final ArrayList<ArrayList<Solid>> cells = new ArrayList<>();
    final int columns,rows;
    final float originX,originZ;
    final float[][] supports;
    final float spawnX, spawnZ, spawnYaw;

    World(Context context) throws Exception {
        JSONObject scene = new JSONObject(text(context,"world.json"));
        boundary = points(scene.getJSONArray("play"));
        float lowX=boundary[0],lowZ=boundary[1],highX=lowX,highZ=lowZ;
        for(int i=2;i<boundary.length;i+=2){
            lowX=Math.min(lowX,boundary[i]);highX=Math.max(highX,boundary[i]);
            lowZ=Math.min(lowZ,boundary[i+1]);highZ=Math.max(highZ,boundary[i+1]);
        }
        originX=lowX-10;originZ=lowZ-10;
        columns=(int)Math.ceil((highX+10-originX)/CELL);rows=(int)Math.ceil((highZ+10-originZ)/CELL);
        for(int i=0;i<columns*rows;i++)cells.add(new ArrayList<>());
        JSONArray boxes=scene.getJSONArray("supports");
        supports=new float[boxes.length()][5];
        for(int j=0;j<supports.length;j++)for(int k=0;k<5;k++)supports[j][k]=(float)boxes.getJSONArray(j).getDouble(k);
        JSONArray obstaclesJson = scene.getJSONArray("obstacles");
        JSONArray raised=scene.optJSONArray("raised");
        for(int i=0;i<obstaclesJson.length()+(raised==null?0:raised.length());i++){
            Solid s;
            if(i<obstaclesJson.length())s=new Solid(obstaclesJson.getJSONArray(i));
            else{
                JSONArray entry=raised.getJSONArray(i-obstaclesJson.length());
                s=new Solid(entry.getJSONArray(0));s.height=(float)entry.getDouble(1);
                s.step=entry.optBoolean(2,true);
                if(!s.step)s.railProfile();
            }
            int left=Math.max(0,(int)Math.floor((s.minX-originX-1)/CELL));
            int right=Math.min(columns-1,(int)Math.floor((s.maxX-originX+1)/CELL));
            int top=Math.max(0,(int)Math.floor((s.minZ-originZ-1)/CELL));
            int bottom=Math.min(rows-1,(int)Math.floor((s.maxZ-originZ+1)/CELL));
            for(int z=top;z<=bottom;z++)for(int x=left;x<=right;x++)cells.get(z*columns+x).add(s);
        }
        JSONArray spawn = scene.getJSONArray("spawn");
        spawnX=(float)spawn.getDouble(0); spawnZ=(float)spawn.getDouble(1);
        spawnYaw=(float)scene.getDouble("yaw");
    }

    static String text(Context c,String asset) throws IOException {
        try(InputStream in=c.getAssets().open(asset); ByteArrayOutputStream out=new ByteArrayOutputStream()){
            byte[] buffer=new byte[4096]; int n;
            while((n=in.read(buffer))!=-1) out.write(buffer,0,n);
            return out.toString("UTF-8");
        }
    }

    static float[] points(JSONArray ring) throws Exception {
        float[] out=new float[ring.length()*2];
        for(int i=0;i<ring.length();i++){
            JSONArray p=ring.getJSONArray(i);
            out[i*2]=(float)p.getDouble(0);out[i*2+1]=(float)p.getDouble(1);
        }
        return out;
    }

    static boolean inside(float[] ring,float x,float z){
        boolean in=false;
        for(int i=2;i<ring.length;i+=2){
            float ax=ring[i-2],az=ring[i-1],bx=ring[i],bz=ring[i+1];
            if((az>z)!=(bz>z) && x<(bx-ax)*(z-az)/(bz-az)+ax) in=!in;
        }
        return in;
    }

    static boolean near(float[] ring,float x,float z,float radius){
        for(int i=2;i<ring.length;i+=2){
            float ax=ring[i-2],az=ring[i-1],dx=ring[i]-ax,dz=ring[i+1]-az;
            float len=dx*dx+dz*dz;
            float t=len==0?0:Math.max(0,Math.min(1,((x-ax)*dx+(z-az)*dz)/len));
            // Use the identical closest-point arithmetic as Contact.nearest:
            // mixing (x-a)-t*d and x-(a+t*d) disagrees at float boundaries.
            float qx=ax+t*dx,qz=az+t*dz,rx=x-qx,rz=z-qz;
            if(rx*rx+rz*rz<radius*radius)return true;
        }
        return false;
    }

    static final class Solid {
        final float[][] rings;
        float height=Float.POSITIVE_INFINITY;
        boolean step=true;
        private float ground00,ground10,ground11,ground01;
        float minX=Float.MAX_VALUE,maxX=-Float.MAX_VALUE,minZ=Float.MAX_VALUE,maxZ=-Float.MAX_VALUE;
        Solid(JSONArray src)throws Exception{
            rings=new float[src.length()][];
            for(int j=0;j<rings.length;j++)rings[j]=points(src.getJSONArray(j));
            for(int i=0;i<rings[0].length;i+=2){
                float x=rings[0][i],z=rings[0][i+1];
                minX=Math.min(minX,x);maxX=Math.max(maxX,x);minZ=Math.min(minZ,z);maxZ=Math.max(maxZ,z);
            }
        }
        boolean hit(float x,float z,float r){
            if(x<minX-r||x>maxX+r||z<minZ-r||z>maxZ+r)return false;
            boolean solid=inside(rings[0],x,z);
            for(int i=0;i<rings.length;i++){
                if(near(rings[i],x,z,r))return true;
                if(i>0&&inside(rings[i],x,z))solid=false;
            }
            return solid;
        }
        boolean contains(float x,float z){
            if(!inside(rings[0],x,z))return false;
            for(int i=1;i<rings.length;i++)if(inside(rings[i],x,z))return false;
            return true;
        }
        void railProfile(){
            // The stair member is one continuous draped box, whose endpoints
            // slope across the treads. Other finite rail runs sit on flat land.
            ground00=GroundRelief.height(minX,minZ);ground10=GroundRelief.height(maxX,minZ);
            ground11=GroundRelief.height(maxX,maxZ);ground01=GroundRelief.height(minX,maxZ);
        }
        float railTop(float x,float z){
            float u=Math.max(0,Math.min(1,(x-minX)/Math.max(.00001f,maxX-minX)));
            float v=Math.max(0,Math.min(1,(z-minZ)/Math.max(.00001f,maxZ-minZ)));
            // Same diagonal and two planar triangles as Mesh.box's top quad.
            float base=v<=u?ground00+u*(ground10-ground00)+v*(ground11-ground10):
                    ground00+u*(ground11-ground01)+v*(ground01-ground00);
            return base+height;
        }
        void contact(float x,float z,float r,Contact out){
            if(x<minX-r||x>maxX+r||z<minZ-r||z>maxZ+r)return;
            out.nearestReset();
            for(float[] ring:rings)out.nearest(ring,x,z);
            float nx=out.edgeZ,nz=-out.edgeX;
            if(contains(out.nearX+nx*.002f,out.nearZ+nz*.002f)){nx=-nx;nz=-nz;}
            out.offer(x,z,r,contains(x,z),nx,nz,true);
        }
    }

    /** A ground-plane capsule contact. The normal points into free space. */
    static final class Contact {
        float nx,nz,depth;
        boolean obstacle;
        private float nearestSquared,nearX,nearZ,edgeX,edgeZ;
        void nearestReset(){nearestSquared=Float.MAX_VALUE;}
        void nearest(float[] ring,float x,float z){
            for(int i=2;i<ring.length;i+=2){
                float ax=ring[i-2],az=ring[i-1],dx=ring[i]-ax,dz=ring[i+1]-az;
                float length=dx*dx+dz*dz;
                if(length<1e-12f)continue;
                float t=Math.max(0,Math.min(1,((x-ax)*dx+(z-az)*dz)/length));
                float qx=ax+dx*t,qz=az+dz*t,rx=x-qx,rz=z-qz;
                float squared=rx*rx+rz*rz;
                if(squared<nearestSquared){
                    nearestSquared=squared;nearX=qx;nearZ=qz;
                    float inv=1/(float)Math.sqrt(length);edgeX=dx*inv;edgeZ=dz*inv;
                }
            }
        }
        void offer(float x,float z,float radius,boolean blocked,float fallbackX,float fallbackZ,boolean wall){
            if(!blocked&&nearestSquared>=radius*radius)return;
            float distance=(float)Math.sqrt(nearestSquared);
            float penetration=radius+(blocked?distance:-distance);
            if(penetration<=depth)return;
            float rx=x-nearX,rz=z-nearZ;
            if(distance>1e-6f){float sign=blocked?-1:1;nx=sign*rx/distance;nz=sign*rz/distance;}
            else {nx=fallbackX;nz=fallbackZ;}
            depth=penetration;obstacle=wall;
        }
        void box(float[] b,float x,float z,float radius){
            if(x<b[0]-radius||x>b[2]+radius||z<b[1]-radius||z>b[3]+radius)return;
            boolean blocked=x>b[0]&&x<b[2]&&z>b[1]&&z<b[3];
            nearX=Math.max(b[0],Math.min(b[2],x));nearZ=Math.max(b[1],Math.min(b[3],z));
            float normalX=0,normalZ=0;
            if(blocked){
                float left=x-b[0],right=b[2]-x,top=z-b[1],bottom=b[3]-z;
                float distance=Math.min(Math.min(left,right),Math.min(top,bottom));
                if(distance==left){nearX=b[0];normalX=-1;}
                else if(distance==right){nearX=b[2];normalX=1;}
                else if(distance==top){nearZ=b[1];normalZ=-1;}
                else {nearZ=b[3];normalZ=1;}
            }else if(x<=b[0])normalX=-1;
            else if(x>=b[2])normalX=1;
            else if(z<=b[1])normalZ=-1;
            else normalZ=1;
            float dx=x-nearX,dz=z-nearZ;nearestSquared=dx*dx+dz*dz;
            offer(x,z,radius,blocked,normalX,normalZ,true);
        }
    }

    /** Finds the deepest contact without allocating in the simulation loop. */
    boolean contact(float x,float z,float radius,float maxFloor,Contact out){
        return contact(x,z,radius,maxFloor,maxFloor,out);
    }
    boolean contact(float x,float z,float radius,float maxFloor,float sole,Contact out){
        out.depth=0;out.obstacle=false;
        out.nearestReset();out.nearest(boundary,x,z);
        float nx=out.edgeZ,nz=-out.edgeX;
        if(!inside(boundary,out.nearX+nx*.002f,out.nearZ+nz*.002f)){nx=-nx;nz=-nz;}
        out.offer(x,z,radius,!inside(boundary,x,z),nx,nz,false);
        int cx=(int)Math.floor((x-originX)/CELL),cz=(int)Math.floor((z-originZ)/CELL);
        if(cx>=0&&cz>=0&&cx<columns&&cz<rows){
            ArrayList<Solid> nearby=cells.get(cz*columns+cx);
            float localFloor=GroundRelief.height(x,z);
            for(int i=0;i<nearby.size();i++){
                Solid s=nearby.get(i);
                if(Float.isInfinite(s.height))s.contact(x,z,radius,out);
                else if(s.step){
                    if(localFloor+s.height>maxFloor+.001f)s.contact(x,z,radius,out);
                }else if(x>=s.minX-radius&&x<=s.maxX+radius&&z>=s.minZ-radius&&z<=s.maxZ+radius){
                    // Rails remain finite. Sample their own footprint rather
                    // than the runner's side of a sharp terrain transition.
                    out.nearestReset();
                    for(float[] ring:s.rings)out.nearest(ring,x,z);
                    float top=s.railTop(out.nearX,out.nearZ);
                    if(top>sole+.001f)s.contact(x,z,radius,out);
                }
            }
        }
        for(float[] b:supports)if(b[4]>maxFloor+.001f)out.box(b,x,z,radius);
        return out.depth>0;
    }
    boolean solid(float x,float z,float r){
        int cx=(int)Math.floor((x-originX)/CELL),cz=(int)Math.floor((z-originZ)/CELL);
        if(cx<0||cz<0||cx>=columns||cz>=rows)return false;
        ArrayList<Solid> nearby=cells.get(cz*columns+cx);
        for(int i=0;i<nearby.size();i++){
            Solid s=nearby.get(i);
            if(Float.isInfinite(s.height)&&s.hit(x,z,r))return true;
        }
        return false;
    }
    boolean walkable(float x,float z){
        return inside(boundary,x,z)&&!near(boundary,x,z,.28f)&&!solid(x,z,.28f);
    }
    float floor(float x,float z){
        float base=GroundRelief.height(x,z),y=base;
        int cx=(int)Math.floor((x-originX)/CELL),cz=(int)Math.floor((z-originZ)/CELL);
        if(cx>=0&&cz>=0&&cx<columns&&cz<rows){
            ArrayList<Solid> local=cells.get(cz*columns+cx);
            for(int i=0;i<local.size();i++){
                Solid s=local.get(i);
                if(!Float.isInfinite(s.height)&&x>=s.minX&&x<=s.maxX&&z>=s.minZ&&z<=s.maxZ&&s.contains(x,z))
                    y=Math.max(y,s.step?base+s.height:s.railTop(x,z));
            }
        }
        for(float[] b:supports)if(x>b[0]&&x<b[2]&&z>b[1]&&z<b[3])y=Math.max(y,b[4]);
        return y;
    }
}
