package ru.pearl.walk;

import android.content.Context;
import android.opengl.GLES20;
import android.opengl.GLES30;
import java.io.*;
import java.nio.*;
import java.util.ArrayList;
import java.util.Collections;

final class Mesh {
    int vbo,indexBuffer,count;
    MeshVisibility visibility;
    private BreakableRange[] breakableRanges;
    private int vertexArray;
    float minX,minY,minZ,maxX,maxY,maxZ;
    static Mesh[] load(Context c,String name)throws IOException{
        String packed=name.substring(0,name.lastIndexOf('.'))+".pmesh";
        try(DataInputStream in=new DataInputStream(new BufferedInputStream(c.getAssets().open(packed)))){
            if(in.readInt()!=0x504d4931)throw new IOException("Invalid indexed mesh "+packed);
            int batches=Integer.reverseBytes(in.readInt());
            Mesh[] meshes=new Mesh[batches];
            byte[] transfer=new byte[65536];
            // Upload through a single staging buffer, capped independently of city size.
            ByteBuffer scratch=ByteBuffer.allocateDirect(65536).order(ByteOrder.nativeOrder());
            int[] id=new int[1];
            for(int i=0;i<batches;i++){
                Mesh m=meshes[i]=new Mesh();
                m.minX=readFloat(in);m.minY=readFloat(in);m.minZ=readFloat(in);
                m.maxX=readFloat(in);m.maxY=readFloat(in);m.maxZ=readFloat(in);
                int vertices=Integer.reverseBytes(in.readInt());
                m.count=Integer.reverseBytes(in.readInt());
                if(vertices<1||vertices>65535||m.count<3||m.count%3!=0)
                    throw new IOException("Invalid mesh counts "+packed);
                m.vbo=upload(in,GLES20.GL_ARRAY_BUFFER,vertices*24,id,transfer,scratch);
                m.indexBuffer=upload(in,GLES20.GL_ELEMENT_ARRAY_BUFFER,m.count*2,id,transfer,scratch);
            }
            return meshes;
        }
    }
    private static int upload(DataInputStream in,int target,int size,int[] id,byte[] transfer,ByteBuffer scratch)throws IOException{
        GLES20.glGenBuffers(1,id,0);
        GLES20.glBindBuffer(target,id[0]);
        GLES20.glBufferData(target,size,null,GLES20.GL_STATIC_DRAW);
        for(int offset=0;offset<size;){
            int n=Math.min(transfer.length,size-offset);
            in.readFully(transfer,0,n);scratch.clear();scratch.put(transfer,0,n);scratch.flip();
            GLES20.glBufferSubData(target,offset,n,scratch);offset+=n;
        }
        return id[0];
    }
    static float readFloat(DataInputStream in)throws IOException{
        return Float.intBitsToFloat(Integer.reverseBytes(in.readInt()));
    }

    private static final class BreakableRange {
        final World.Breakable owner;
        final int start,end;

        BreakableRange(World.Breakable owner,int start,int end){
            this.owner=owner;this.start=start;this.end=end;
        }
    }

    /** Resolve baked index ranges against the packed buffers, including a packer's split batch. */
    static void bindBreakables(Mesh[] meshes,World world)throws IOException{
        if(world.breakables.length==0)return;
        ArrayList<BreakableRange> ranges=new ArrayList<>();
        for(World.Breakable item:world.breakables){
            for(int i=0;i<item.meshRanges.length;i+=2)
                ranges.add(new BreakableRange(item,item.meshRanges[i],item.meshRanges[i+1]));
        }
        Collections.sort(ranges,(a,b)->Integer.compare(a.start,b.start));
        int previous=0;
        for(BreakableRange range:ranges){
            if(range.start<previous)throw new IOException("Overlapping breakable mesh spans");
            previous=range.end;
        }
        int offset=0,next=0;
        for(Mesh mesh:meshes){
            int end=offset+mesh.count;
            if(next<ranges.size()&&ranges.get(next).start<end){
                ArrayList<BreakableRange> local=new ArrayList<>();
                while(next<ranges.size()){
                    BreakableRange range=ranges.get(next);
                    if(range.start>=end)break;
                    local.add(new BreakableRange(range.owner,Math.max(0,range.start-offset),Math.min(mesh.count,range.end-offset)));
                    if(range.end>end)break;
                    next++;
                }
                mesh.breakableRanges=local.toArray(new BreakableRange[0]);
            }
            offset=end;
        }
        if(next!=ranges.size())throw new IOException("Breakable meshes do not match the world index buffer");
    }

    void prepareVertexArray(int p,int uv,int color){
        // Attribute locations are shared by the actor and environment programs.
        // Recreated Mesh instances own new handles after EGL context loss.
        if(vertexArray!=0)return;
        int[] id=new int[1];
        GLES30.glGenVertexArrays(1,id,0);vertexArray=id[0];
        GLES30.glBindVertexArray(vertexArray);
        GLES20.glBindBuffer(GLES20.GL_ARRAY_BUFFER,vbo);
        GLES20.glBindBuffer(GLES20.GL_ELEMENT_ARRAY_BUFFER,indexBuffer);
        GLES20.glVertexAttribPointer(p,3,GLES20.GL_FLOAT,false,24,0);
        GLES20.glVertexAttribPointer(uv,2,GLES20.GL_FLOAT,false,24,12);
        GLES20.glVertexAttribPointer(color,4,GLES20.GL_UNSIGNED_BYTE,true,24,20);
        GLES20.glEnableVertexAttribArray(p);GLES20.glEnableVertexAttribArray(uv);GLES20.glEnableVertexAttribArray(color);
        GLES30.glBindVertexArray(0);
    }
    void draw(int p,int uv,int color){
        bind(p,uv,color);
        drawRange(0,count);
    }
    boolean visible(float[] planes){
        return visible(planes,minX,minY,minZ,maxX,maxY,maxZ);
    }
    static boolean visible(float[] planes,float minX,float minY,float minZ,float maxX,float maxY,float maxZ){
        for(int i=0;i<24;i+=4){
            float a=planes[i],c=planes[i+1],e=planes[i+2];
            if(a*(a>=0?maxX:minX)+c*(c>=0?maxY:minY)+e*(e>=0?maxZ:minZ)+planes[i+3]<0)return false;
        }
        return true;
    }
    void drawVisible(int p,int uv,int color,float[] planes){
        if(visibility==null){draw(p,uv,color);return;}
        int runs=visibility.collect(planes);
        if(runs==0)return;
        // Preserve triangle order, binding the immutable layout once for all runs.
        bind(p,uv,color);
        for(int i=0;i<runs;i++)
            drawRange(visibility.starts[i],visibility.starts[i]+visibility.counts[i]);
    }

    private void drawRange(int start,int end){
        if(breakableRanges!=null)for(BreakableRange range:breakableRanges){
            if(range.start>=end)break;
            if(range.end<=start||!range.owner.broken)continue;
            if(range.start>start)GLES20.glDrawElements(GLES20.GL_TRIANGLES,range.start-start,GLES20.GL_UNSIGNED_SHORT,start*2);
            start=range.end;
            if(start>=end)return;
        }
        GLES20.glDrawElements(GLES20.GL_TRIANGLES,end-start,GLES20.GL_UNSIGNED_SHORT,start*2);
    }
    private void bind(int p,int uv,int color){
        if(vertexArray!=0){
            GLES30.glBindVertexArray(vertexArray);
            return;
        }
        GLES20.glBindBuffer(GLES20.GL_ARRAY_BUFFER,vbo);
        GLES20.glBindBuffer(GLES20.GL_ELEMENT_ARRAY_BUFFER,indexBuffer);
        GLES20.glVertexAttribPointer(p,3,GLES20.GL_FLOAT,false,24,0);
        GLES20.glVertexAttribPointer(uv,2,GLES20.GL_FLOAT,false,24,12);
        GLES20.glVertexAttribPointer(color,4,GLES20.GL_UNSIGNED_BYTE,true,24,20);
    }
}
