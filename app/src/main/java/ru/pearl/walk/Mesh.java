package ru.pearl.walk;

import android.content.Context;
import android.opengl.GLES20;
import java.io.*;
import java.nio.*;

final class Mesh {
    int vbo,count;
    float minX,minY,minZ,maxX,maxY,maxZ;
    static Mesh[] load(Context c,String name)throws IOException{
        try(DataInputStream in=new DataInputStream(new BufferedInputStream(c.getAssets().open(name)))){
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
                m.count=Integer.reverseBytes(in.readInt());
                GLES20.glGenBuffers(1,id,0);m.vbo=id[0];
                GLES20.glBindBuffer(GLES20.GL_ARRAY_BUFFER,m.vbo);
                int size=m.count*24;
                GLES20.glBufferData(GLES20.GL_ARRAY_BUFFER,size,null,GLES20.GL_STATIC_DRAW);
                for(int offset=0;offset<size;){
                    int n=Math.min(transfer.length,size-offset);
                    in.readFully(transfer,0,n);scratch.clear();scratch.put(transfer,0,n);scratch.flip();
                    GLES20.glBufferSubData(GLES20.GL_ARRAY_BUFFER,offset,n,scratch);offset+=n;
                }
            }
            return meshes;
        }
    }
    static float readFloat(DataInputStream in)throws IOException{
        return Float.intBitsToFloat(Integer.reverseBytes(in.readInt()));
    }
    void draw(int p,int uv,int color){
        GLES20.glBindBuffer(GLES20.GL_ARRAY_BUFFER,vbo);
        GLES20.glVertexAttribPointer(p,3,GLES20.GL_FLOAT,false,24,0);
        GLES20.glVertexAttribPointer(uv,2,GLES20.GL_FLOAT,false,24,12);
        GLES20.glVertexAttribPointer(color,4,GLES20.GL_UNSIGNED_BYTE,true,24,20);
        GLES20.glDrawArrays(GLES20.GL_TRIANGLES,0,count);
    }
}
