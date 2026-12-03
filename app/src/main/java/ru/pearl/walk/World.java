package ru.pearl.walk;

import android.content.Context;
import org.json.JSONArray;
import org.json.JSONObject;
import java.io.*;
import java.util.ArrayList;
import java.util.Set;

/** Terrain and finite indoor collision in the same metre coordinates as the baked mesh. */
final class World {
    final float[] boundary;
    final JSONObject waterData;
    static final int CELL=16;
    private static final float WALK_RADIUS=.28f, STEP_UP=.17f, CONTACT_SKIN=.001f;
    private final IndoorSupport interior;
    final FoodCourtGlass foodCourtGlass;
    private final Solid roofHayHull;
    final ArrayList<ArrayList<Solid>> cells = new ArrayList<>();
    final int columns,rows;
    final float originX,originZ;
    final float[][] supports;
    final FenceClimb.Rail[] climbFences;
    final Breakable[] breakables;
    final VehicleSpawn[] vehicleSpawns;
    final float spawnX, spawnZ, spawnYaw;

    World(Context context) throws Exception {
        this(context, "world.json");
    }

    World(Context context, String asset) throws Exception {
        JSONObject scene = new JSONObject(text(context, asset));
        waterData=scene.optJSONObject("water");
        JSONObject indoor = scene.optJSONObject("interior");
        interior = indoor==null?null:new IndoorSupport(indoor);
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
        foodCourtGlass=new FoodCourtGlass(context,indoor!=null&&asset.equals("world.json")
                &&obstaclesJson.length()>412&&indoor.getJSONArray("walls").length()>283);
        JSONArray raised=scene.optJSONArray("raised");
        Solid[] obstacleSolids=new Solid[obstaclesJson.length()];
        Solid[] raisedSolids=new Solid[raised==null?0:raised.length()];
        for(int i=0;i<obstacleSolids.length+raisedSolids.length;i++){
            Solid s;
            if(i<obstacleSolids.length)s=obstacleSolids[i]=new Solid(obstaclesJson.getJSONArray(i));
            else{
                int index=i-obstacleSolids.length;
                JSONArray entry=raised.getJSONArray(index);
                s=new Solid(entry.getJSONArray(0));s.height=(float)entry.getDouble(1);
                raisedSolids[index]=s;
                s.step=entry.optBoolean(2,true);
                if(!s.step)s.railProfile();
            }
            indexSolid(s,true);
        }
        Solid roof=null;
        if(interior!=null){
            for(Solid s:obstacleSolids){
                s.foodCourtWall=foodCourtGlass.wallHull(s);
                if(roof==null&&s.contains(RoofHaySite.ROOF_X,RoofHaySite.ROOF_Z)
                        &&Math.abs(s.minX-289.909f)<.02f&&Math.abs(s.minZ-375.017f)<.02f)roof=s;
            }
        }
        roofHayHull=roof;
        breakables=readBreakables(scene.optJSONArray("breakables"),obstacleSolids,raisedSolids);
        climbFences=readClimbFences(scene.optJSONArray("climbFences"),raisedSolids);
        JSONArray parking=scene.optJSONArray("vehicles");
        vehicleSpawns=new VehicleSpawn[parking==null?0:parking.length()];
        for(int i=0;i<vehicleSpawns.length;i++)vehicleSpawns[i]=new VehicleSpawn(parking.getJSONArray(i));
        JSONArray spawn = scene.getJSONArray("spawn");
        spawnX=(float)spawn.getDouble(0); spawnZ=(float)spawn.getDouble(1);
        spawnYaw=(float)scene.getDouble("yaw");
        if(interior!=null&&asset.equals("world.json"))
            for(NpcDailySite site:NpcDailySite.ALL)indexSolid(site.fixture(),true);
    }

    private void indexSolid(Solid solid,boolean add){
        int left=Math.max(0,(int)Math.floor((solid.minX-originX-1)/CELL));
        int right=Math.min(columns-1,(int)Math.floor((solid.maxX-originX+1)/CELL));
        int top=Math.max(0,(int)Math.floor((solid.minZ-originZ-1)/CELL));
        int bottom=Math.min(rows-1,(int)Math.floor((solid.maxZ-originZ+1)/CELL));
        for(int z=top;z<=bottom;z++)for(int x=left;x<=right;x++){
            ArrayList<Solid> cell=cells.get(z*columns+x);
            if(add)cell.add(solid);else cell.remove(solid);
        }
    }

    boolean roofHayAvailable(){return roofHayHull!=null;}

    private void roofRimContact(float x,float z,float radius,Contact out){
        if(x<roofHayHull.minX-radius||x>roofHayHull.maxX+radius
                ||z<roofHayHull.minZ-radius||z>roofHayHull.maxZ+radius)return;
        out.nearestReset();
        for(float[] ring:roofHayHull.rings)out.nearest(ring,x,z);
        float nx=out.edgeZ,nz=-out.edgeX;
        if(!roofHayHull.contains(out.nearX+nx*.002f,out.nearZ+nz*.002f)){nx=-nx;nz=-nz;}
        float distance=(x-out.nearX)*nx+(z-out.nearZ)*nz;
        float depth=.55f+radius-distance;
        if(distance>=-radius&&depth>out.depth){
            out.nx=nx;out.nz=nz;out.depth=depth;out.obstacle=true;out.solid=roofHayHull;
        }
    }

    enum BreakableKind { TREE, FENCE }

    static final class Breakable {
        final BreakableKind kind;
        final Solid[] solids;
        final float x,z,span,height,angle;
        final int[] meshRanges;
        boolean broken;

        Breakable(JSONArray row,Solid[] obstacles,Solid[] raised)throws Exception{
            String type=row.getString(0);
            if("tree".equals(type))kind=BreakableKind.TREE;
            else if("fence".equals(type))kind=BreakableKind.FENCE;
            else throw new IOException("Unknown destructible scenery type");
            Solid[] source=kind==BreakableKind.TREE?obstacles:raised;
            JSONArray indices=row.getJSONArray(1);
            if(indices.length()==0)throw new IOException("Destructible scenery without collision");
            solids=new Solid[indices.length()];
            for(int i=0;i<solids.length;i++){
                int index=indices.getInt(i);
                if(index<0||index>=source.length||source[index].breakable!=null
                        ||kind==BreakableKind.FENCE&&source[index].step)
                    throw new IOException("Invalid destructible scenery collider");
                solids[i]=source[index];
                solids[i].breakable=this;
            }
            x=(float)row.getDouble(2);z=(float)row.getDouble(3);span=(float)row.getDouble(4);
            height=(float)row.getDouble(5);angle=(float)row.getDouble(6);
            if(!Float.isFinite(x+z+span+height+angle)||span<=0f||height<=0f)
                throw new IOException("Invalid destructible scenery dimensions");
            JSONArray ranges=row.getJSONArray(7);
            if(ranges.length()==0)throw new IOException("Destructible scenery without geometry");
            meshRanges=new int[ranges.length()*2];
            int previous=0;
            for(int i=0;i<ranges.length();i++){
                JSONArray range=ranges.getJSONArray(i);
                int start=range.getInt(0),end=range.getInt(1);
                if(start<previous||end<=start||start%3!=0||end%3!=0)
                    throw new IOException("Invalid destructible scenery index range");
                meshRanges[i*2]=start;meshRanges[i*2+1]=previous=end;
            }
        }
    }

    private static Breakable[] readBreakables(JSONArray rows,Solid[] obstacles,Solid[] raised)throws Exception{
        Breakable[] result=new Breakable[rows==null?0:rows.length()];
        for(int i=0;i<result.length;i++)result[i]=new Breakable(rows.getJSONArray(i),obstacles,raised);
        return result;
    }

    boolean breakObstacle(Solid solid){
        Breakable item=solid.breakable;
        if(item==null||item.broken)return false;
        item.broken=true;
        for(Solid collider:item.solids)indexSolid(collider,false);
        return true;
    }

    static final class VehicleSpawn {
        final int id, paint;
        final String model;
        final float x,z,heading;

        VehicleSpawn(JSONArray row)throws Exception{
            this(row.getInt(0),row.getString(1),row.getInt(2),
                    (float)row.getDouble(3),(float)row.getDouble(4),(float)row.getDouble(5));
            if(id<4||id>0xFFFFFF||paint<0||paint>0xFFFFFF||!finite(x)||!finite(z)||!finite(heading))
                throw new IOException("Invalid parked vehicle "+id);
        }

        VehicleSpawn(int id,String model,int paint,float x,float z,float heading){
            this.id=id;this.model=model;this.paint=paint;
            this.x=x;this.z=z;this.heading=heading;
        }

        private static boolean finite(float value){return !Float.isNaN(value)&&!Float.isInfinite(value);}
    }

    private static FenceClimb.Rail[] readClimbFences(JSONArray rows,Solid[] raised){
        ArrayList<FenceClimb.Rail> result=new ArrayList<>();
        if(rows!=null)for(int i=0;i<rows.length();i++){
            JSONArray row=rows.optJSONArray(i);
            if(row==null||row.length()!=7)continue;
            int index=row.optInt(0,-1);
            if(index<0||index>=raised.length)continue;
            Solid rail=raised[index];
            if(rail.step||!(rail.height>.3f&&rail.height<=1.50f))continue;
            float ax=(float)row.optDouble(1),az=(float)row.optDouble(2);
            float bx=(float)row.optDouble(3),bz=(float)row.optDouble(4);
            float grip=(float)row.optDouble(5),halfWidth=(float)row.optDouble(6);
            double length=Math.hypot(bx-ax,bz-az);
            if(!(length>=1f&&length<=120f&&grip>.25f&&grip<=rail.height+.025f&&
                    halfWidth>.009f&&halfWidth<=.18f))continue;
            if(!rail.hit((ax+bx)*.5f,(az+bz)*.5f,.025f))continue;
            result.add(new FenceClimb.Rail(rail,ax,az,bx,bz,grip,halfWidth));
        }
        return result.toArray(new FenceClimb.Rail[0]);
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
        Breakable breakable;
        float height=Float.POSITIVE_INFINITY;
        boolean step=true;
        boolean foodCourtWall;
        private float ground00,ground10,ground11,ground01;
        float minX=Float.MAX_VALUE,maxX=-Float.MAX_VALUE,minZ=Float.MAX_VALUE,maxZ=-Float.MAX_VALUE;
        Solid(JSONArray src)throws Exception{
            this(readRings(src));
        }
        Solid(float[][] rings){
            this.rings=rings;
            for(int i=0;i<rings[0].length;i+=2){
                float x=rings[0][i],z=rings[0][i+1];
                minX=Math.min(minX,x);maxX=Math.max(maxX,x);minZ=Math.min(minZ,z);maxZ=Math.max(maxZ,z);
            }
        }
        private static float[][] readRings(JSONArray src)throws Exception{
            float[][] result=new float[src.length()][];
            for(int j=0;j<result.length;j++)result[j]=points(src.getJSONArray(j));
            return result;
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
            if(x<minX||x>maxX||z<minZ||z>maxZ||!inside(rings[0],x,z))return false;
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
        void contact(float x,float z,float r,Contact out,Footprint footprint){
            if(x<minX-r||x>maxX+r||z<minZ-r||z>maxZ+r)return;
            if(footprint!=null&&!footprint.overlaps(this))return;
            out.nearestReset();
            for(float[] ring:rings)out.nearest(ring,x,z);
            float nx=out.edgeZ,nz=-out.edgeX;
            if(contains(out.nearX+nx*.002f,out.nearZ+nz*.002f)){nx=-nx;nz=-nz;}
            float before=out.depth;
            out.offer(x,z,r,contains(x,z),nx,nz,true);
            if(out.depth>before)out.solid=this;
        }
    }

    /** Convex chassis silhouette. Circle probes handle broad-phase and vertical support. */
    static final class Footprint {
        private static final float SKIN=.0015f;
        private static final int EDGE_FIELDS=5;
        private final Contact vertexContact=new Contact();
        private float[] edges;
        private float x,z,c,s,radius;
        float strikeX,strikeZ,strikeNX,strikeNZ;
        private float strikeScore;
        private int strikeCount;

        static float[] planes(float[] outline){
            float[] edges=new float[outline.length/2*EDGE_FIELDS];
            for(int at=0,i=0;at<outline.length;at+=2,i+=EDGE_FIELDS){
                int next=(at+2)%outline.length;
                float ax=outline[at],az=outline[at+1];
                float dx=outline[next]-ax,dz=outline[next+1]-az;
                float inverse=1f/(float)Math.hypot(dx,dz);
                float nx=-dz*inverse,nz=dx*inverse;
                edges[i]=nx;edges[i+1]=nz;edges[i+2]=SKIN-nx*ax-nz*az;
                edges[i+3]=ax;edges[i+4]=az;
            }
            return edges;
        }

        void place(float[] edges,float x,float z,float c,float s,float radius){
            this.edges=edges;this.x=x;this.z=z;this.c=c;this.s=s;this.radius=radius+SKIN;
        }

        /** Circle contact against the actual outline, including the rounded distance to vertices. */
        boolean circleContact(float px,float pz,float size,Contact out){
            out.depth=0f;
            float dx=px-x,dz=pz-z,reach=radius+size;
            if(dx*dx+dz*dz>=reach*reach)return false;
            float u=c*dx+s*dz,v=c*dz-s*dx;
            float inward=Float.POSITIVE_INFINITY,near2=Float.POSITIVE_INFINITY,nu=0f,nv=0f;
            int face=0;
            for(int i=0;i<edges.length;i+=EDGE_FIELDS){
                int next=(i+EDGE_FIELDS)%edges.length;
                float ax=edges[i+3],az=edges[i+4];
                float ex=edges[next+3]-ax,ez=edges[next+4]-az;
                float plane=edges[i]*u+edges[i+1]*v+edges[i+2]-SKIN;
                if(plane<inward){inward=plane;face=i;}
                float t=Math.max(0f,Math.min(1f,((u-ax)*ex+(v-az)*ez)/(ex*ex+ez*ez)));
                float xGap=u-(ax+ex*t),zGap=v-(az+ez*t);
                float gap2=xGap*xGap+zGap*zGap;
                if(gap2<near2){near2=gap2;nu=xGap;nv=zGap;}
            }
            if(inward>=0f||near2<1e-12f){
                out.depth=size+inward;
                nu=-edges[face];nv=-edges[face+1];
            }else{
                if(near2>=size*size)return false;
                float gap=(float)Math.sqrt(near2);
                out.depth=size-gap;nu/=gap;nv/=gap;
            }
            out.nx=c*nu-s*nv;out.nz=s*nu+c*nv;
            return out.depth>0f;
        }

        boolean overlaps(Solid solid){
            if(x<solid.minX-radius||x>solid.maxX+radius||z<solid.minZ-radius||z>solid.maxZ+radius)return false;
            if(solid.contains(x,z))return true;
            for(float[] ring:solid.rings){
                for(int i=2;i<ring.length;i+=2){
                    if(segment(ring[i-2],ring[i-1],ring[i],ring[i+1]))return true;
                }
            }
            return false;
        }

        boolean overlapsBox(float[] box){
            float left=box[0],top=box[1],right=box[2],bottom=box[3];
            if(x<left-radius||x>right+radius||z<top-radius||z>bottom+radius)return false;
            return x>left&&x<right&&z>top&&z<bottom||
                    segment(left,top,right,top)||segment(right,top,right,bottom)||
                    segment(right,bottom,left,bottom)||segment(left,bottom,left,top);
        }

        private boolean segment(float ax,float az,float bx,float bz){
            ax-=x;bx-=x;az-=z;bz-=z;
            if(Math.min(ax,bx)>radius||Math.max(ax,bx)<-radius||
                    Math.min(az,bz)>radius||Math.max(az,bz)<-radius)return false;
            // Clip the obstacle segment to the car's local half-planes.
            float p=c*ax+s*az,q=c*az-s*ax,u=c*bx+s*bz,v=c*bz-s*bx;
            float enter=0f,leave=1f;
            for(int i=0;i<edges.length;i+=EDGE_FIELDS){
                float first=edges[i]*p+edges[i+1]*q+edges[i+2];
                float last=edges[i]*u+edges[i+1]*v+edges[i+2];
                if(first>=0f&&last>=0f)continue;
                if(first<0f&&last<0f)return false;
                float t=first/(first-last);
                if(first<0f)enter=Math.max(enter,t);
                else leave=Math.min(leave,t);
                if(enter>leave)return false;
            }
            return true;
        }

        boolean impact(Solid solid,float ux,float uz){
            strikeScore=0f;strikeCount=0;strikeX=strikeZ=0f;
            // An obstacle tip entering a bumper face uses the bumper plane.
            // A bumper corner entering a wall uses the actual wall plane.
            for(float[] ring:solid.rings){
                for(int i=0;i<ring.length-2;i+=2){
                    float dx=ring[i]-x,dz=ring[i+1]-z;
                    if(Math.abs(dx)>radius||Math.abs(dz)>radius)continue;
                    float across=dx*c+dz*s,along=dz*c-dx*s;
                    int closest=0;float depth=Float.POSITIVE_INFINITY;
                    for(int j=0;j<edges.length;j+=EDGE_FIELDS){
                        float distance=edges[j]*across+edges[j+1]*along+edges[j+2];
                        if(distance<depth){depth=distance;closest=j;}
                    }
                    if(depth>=-.002f){
                        float n=edges[closest],m=edges[closest+1];
                        offerStrike(ring[i],ring[i+1],n*c-m*s,n*s+m*c,ux,uz);
                    }
                }
            }
            for(int i=0;i<edges.length;i+=EDGE_FIELDS){
                float across=edges[i+3],along=edges[i+4];
                float px=x+across*c-along*s,pz=z+across*s+along*c;
                vertexContact.depth=0;
                solid.contact(px,pz,.0035f,vertexContact,null);
                if(vertexContact.depth>0)offerStrike(px,pz,vertexContact.nx,vertexContact.nz,ux,uz);
            }
            if(strikeCount==0)return false;
            strikeX/=strikeCount;strikeZ/=strikeCount;
            return true;
        }

        private void offerStrike(float x,float z,float nx,float nz,float ux,float uz){
            float score=-(ux*nx+uz*nz);
            if(score<=0f||score<strikeScore-.012f)return;
            if(strikeCount==0||score>strikeScore+.012f){
                strikeScore=score;strikeX=x;strikeZ=z;strikeCount=1;
                strikeNX=nx;strikeNZ=nz;
            }else if(nx*strikeNX+nz*strikeNZ>.98f){
                strikeX+=x;strikeZ+=z;strikeCount++;
            }
        }
    }

    /** A ground-plane capsule contact. The normal points into free space. */
    static final class Contact {
        float nx,nz,depth;
        boolean obstacle;
        Solid solid;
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
            depth=penetration;obstacle=wall;solid=null;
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
        return contact(x,z,radius,maxFloor,sole,false,out,null,null);
    }
    private boolean contact(float x,float z,float radius,float maxFloor,float sole,boolean passPane,Contact out,
                            Set<Solid> ignored,Footprint footprint){
        out.depth=0;out.obstacle=false;out.solid=null;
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
                if(ignored!=null&&ignored.contains(s))continue;
                if(passPane&&s.foodCourtWall)continue;
                if(s==roofHayHull&&sole>=RoofHaySite.ROOF_Y-CONTACT_SKIN){
                    if(sole<RoofHaySite.EDGE_Y)roofRimContact(x,z,radius,out);
                    continue;
                }
                if(Float.isInfinite(s.height))s.contact(x,z,radius,out,footprint);
                else if(s.step){
                    if(localFloor+s.height>maxFloor+.001f)s.contact(x,z,radius,out,footprint);
                }else if(x>=s.minX-radius&&x<=s.maxX+radius&&z>=s.minZ-radius&&z<=s.maxZ+radius){
                    // Rails remain finite. Sample their own footprint rather
                    // than the runner's side of a sharp terrain transition.
                    out.nearestReset();
                    for(float[] ring:s.rings)out.nearest(ring,x,z);
                    float railTop=s.railTop(out.nearX,out.nearZ);
                    if(railTop>sole+.001f)s.contact(x,z,radius,out,footprint);
                }
            }
        }
        for(float[] b:supports)
            if(b[4]>maxFloor+.001f&&(footprint==null||footprint.overlapsBox(b)))out.box(b,x,z,radius);
        if(roofHayHull!=null&&sole>=RoofHaySite.ROOF_Y-CONTACT_SKIN&&sole<60.55f
                &&x>290f&&x<298f&&z>375f&&z<383f)RoofHaySite.contactProps(x,z,radius,sole,out);
        return out.depth>0;
    }
    boolean solid(float x,float z,float r){
        return solid(x,z,r,Float.NEGATIVE_INFINITY,false);
    }
    private boolean solid(float x,float z,float r,float y,boolean passPane){
        int cx=(int)Math.floor((x-originX)/CELL),cz=(int)Math.floor((z-originZ)/CELL);
        if(cx<0||cz<0||cx>=columns||cz>=rows)return false;
        ArrayList<Solid> nearby=cells.get(cz*columns+cx);
        for(int i=0;i<nearby.size();i++){
            Solid s=nearby.get(i);
            if(passPane&&s.foodCourtWall)continue;
            if(s==roofHayHull&&y>=RoofHaySite.ROOF_Y){
                if(y<RoofHaySite.EDGE_Y&&s.hit(x,z,r)){
                    for(float[] ring:s.rings)if(near(ring,x,z,r+.55f))return true;
                }
                continue;
            }
            if(Float.isInfinite(s.height)&&s.hit(x,z,r))return true;
        }
        return false;
    }
    boolean walkable(float x,float z){
        return inside(boundary,x,z)&&!near(boundary,x,z,WALK_RADIUS)&&!solid(x,z,WALK_RADIUS);
    }

    boolean interiorAt(float x,float z){
        return interior!=null&&interior.contains(x,z);
    }

    boolean blocksVehicle(float x,float z,float radius){
        return blocksVehicle(x,z,radius,null);
    }

    boolean blocksVehicle(float x,float z,float radius,Footprint footprint){
        return interior!=null&&interior.overlaps(x,z,radius)&&
                (footprint==null||interior.overlaps(footprint));
    }

    float floorNear(float x,float z,float referenceY){
        return floorBelow(x,z,referenceY+STEP_UP,WALK_RADIUS);
    }

    float floorBelow(float x,float z,float maxY){
        return floorBelow(x,z,maxY,0);
    }

    /** The radius applies to solid prop tops; decks and ramps use the centre. */
    float floorBelow(float x,float z,float maxY,float radius){
        if(roofHayHull!=null&&maxY>=RoofHaySite.ROOF_Y-CONTACT_SKIN&&roofHayHull.contains(x,z))
            return RoofHaySite.ROOF_Y;
        return interiorAt(x,z)?interior.floorBelow(x,z,maxY,radius):floor(x,z);
    }

    float ceilingAbove(float x,float z,float radius,float fromY){
        float windowTop=foodCourtGlass.ceilingAbove(x,z,radius,fromY);
        return interior==null?windowTop:Math.min(windowTop,interior.ceilingAbove(x,z,radius,fromY));
    }

    /** Adds finite indoor contacts against the occupied body interval. */
    boolean contactHeight(float x,float z,float radius,float maxFloor,float bottom,float top,Contact out){
        return contactHeightIgnoring(x,z,radius,maxFloor,bottom,top,out,null);
    }
    boolean contactHeight(float x,float z,float radius,float maxFloor,float bottom,float top,Contact out,boolean mounted){
        return contactHeight(x,z,radius,maxFloor,bottom,top,out,null,mounted);
    }
    boolean contactHeightIgnoring(float x,float z,float radius,float maxFloor,float bottom,float top,
                                  Contact out,Set<Solid> ignored){
        return contactHeight(x,z,radius,maxFloor,bottom,top,out,ignored,false);
    }
    private boolean contactHeight(float x,float z,float radius,float maxFloor,float bottom,float top,
                                  Contact out,Set<Solid> ignored,boolean mounted){
        boolean passPane=foodCourtGlass.permitsPass(x,z,radius,bottom,top);
        boolean legacy=contact(x,z,radius,maxFloor,bottom,passPane,out,ignored,null);
        if(interior==null)return legacy;
        float limit=mounted?interior.mountedFloorLimit(x,z,radius,bottom,maxFloor):maxFloor;
        return interior.contact(x,z,radius,limit,bottom+CONTACT_SKIN,top-CONTACT_SKIN,out,null,passPane)||legacy;
    }

    float mountedProbeY(float x,float z,float y,float probeX,float probeZ){
        return interior==null?y:interior.mountedProbeY(x,z,y,probeX,probeZ);
    }

    boolean vehicleContact(float x,float z,float radius,float maxFloor,float bottom,Contact out,
                           Footprint footprint){
        boolean legacy=contact(x,z,radius,maxFloor,bottom,false,out,null,footprint);
        return interior!=null&&interior.contact(x,z,radius,maxFloor,bottom+CONTACT_SKIN,
                bottom+Runner.STANDING_HEIGHT-CONTACT_SKIN,out,footprint)||legacy;
    }

    boolean solidAt(float x,float z,float radius,float y){
        boolean passPane=foodCourtGlass.permitsPass(x,z,radius,y,y);
        return solid(x,z,radius,y,passPane)||interior!=null&&interior.contact(x,z,radius,Float.NEGATIVE_INFINITY,
                y-CONTACT_SKIN,y+CONTACT_SKIN,null,null,passPane);
    }

    boolean walkable(float x,float z,float y){
        if(roofHayHull!=null&&Math.abs(y-RoofHaySite.ROOF_Y)<.18f&&roofHayHull.contains(x,z))
            return !contactHeight(x,z,WALK_RADIUS,y+STEP_UP,y,y+Runner.STANDING_HEIGHT,new Contact());
        if(!walkable(x,z))return false;
        boolean indoors=interiorAt(x,z);
        float support=indoors?floorNear(x,z,y):floor(x,z);
        if(indoors&&!(Math.abs(support-y)<=STEP_UP+CONTACT_SKIN))return false;
        return interior==null||!interior.contact(x,z,WALK_RADIUS,support+STEP_UP,
                support+CONTACT_SKIN,support+Runner.STANDING_HEIGHT,null);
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
