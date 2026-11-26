package ru.pearl.walk;

import android.content.Context;
import android.opengl.GLES20;
import java.io.*;
import java.nio.*;

final class Mesh {
    int vbo,indexBuffer,count;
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
    void draw(int p,int uv,int color){
        GLES20.glBindBuffer(GLES20.GL_ARRAY_BUFFER,vbo);
        GLES20.glBindBuffer(GLES20.GL_ELEMENT_ARRAY_BUFFER,indexBuffer);
        GLES20.glVertexAttribPointer(p,3,GLES20.GL_FLOAT,false,24,0);
        GLES20.glVertexAttribPointer(uv,2,GLES20.GL_FLOAT,false,24,12);
        GLES20.glVertexAttribPointer(color,4,GLES20.GL_UNSIGNED_BYTE,true,24,20);
        GLES20.glDrawElements(GLES20.GL_TRIANGLES,count,GLES20.GL_UNSIGNED_SHORT,0);
    }
}
