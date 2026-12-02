package ru.pearl.walk;

import android.opengl.GLES30;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.FloatBuffer;
import java.util.Random;

import static android.opengl.GLES20.*;

/** Window reveal, intact glazing and a brief spray of falling glass. */
final class FoodCourtWindowRenderer {
    private static final String VERTEX =
            "attribute vec3 aPos;attribute vec4 aColor;uniform mat4 uVP;uniform float uLight;"
                    + "varying lowp vec4 vColor;void main(){gl_Position=uVP*vec4(aPos,1.);"
                    + "vColor=vec4(aColor.rgb*uLight,aColor.a);}";
    private static final String FRAGMENT = "precision mediump float;varying lowp vec4 vColor;"
            + "void main(){gl_FragColor=vColor;}";

    private static final float SILL = FoodCourtWindow.BOTTOM_Y;
    private static final int SHARD_COUNT = 36;
    private static final int COMPONENTS = 7;
    private static final int STRIDE = COMPONENTS * Float.BYTES;
    private static final int VERTEX_CAPACITY = 30 * (8 * 6 + Math.max(4 * 6, SHARD_COUNT * 3));
    private static final float[] JAMBS = {.41f, .46f, .47f, 1f};
    private static final float[] LINTEL = {.27f, .32f, .34f, 1f};
    private static final float[] LEDGE = {.60f, .65f, .64f, 1f};
    private static final float[] PANE_BOTTOM = {.25f, .52f, .64f, .28f};
    private static final float[] PANE_TOP = {.57f, .77f, .85f, .41f};
    private static final float[] REFLECTION = {.77f, .913f, .96f, .16f};

    private final FloatBuffer geometry = ByteBuffer.allocateDirect(VERTEX_CAPACITY * STRIDE)
            .order(ByteOrder.nativeOrder()).asFloatBuffer();
    private final Shard[] shards = makeShards();
    private int program, vp, light, buffer, array;

    void load(Scene scene, boolean useVao) {
        program = scene.link(VERTEX, FRAGMENT);
        vp = glGetUniformLocation(program, "uVP");
        light = glGetUniformLocation(program, "uLight");
        int[] ids = new int[1];
        glGenBuffers(1, ids, 0);
        buffer = ids[0];
        array = 0;
        if (useVao) {
            GLES30.glGenVertexArrays(1, ids, 0);
            array = ids[0];
            GLES30.glBindVertexArray(array);
            glBindBuffer(GL_ARRAY_BUFFER, buffer);
            attributes();
            GLES30.glBindVertexArray(0);
            glBindBuffer(GL_ARRAY_BUFFER, 0);
        }
    }

    void draw(Scene scene,FoodCourtGlass glass,float eyeX,float eyeY,float eyeZ,float daylight) {
        float dx=eyeX-FoodCourtGlass.MASK_X,dy=eyeY-FoodCourtWindow.FLOOR_Y,dz=eyeZ-FoodCourtGlass.MASK_Z;
        if(dx*dx+dy*dy+dz*dz>66f*66f||!Mesh.visible(scene.planes,-73f,8.7f,371.5f,-37f,13.35f,380.5f))return;

        geometry.clear();
        for(FoodCourtWindow pane:glass.panes){
            jamb(pane,pane.left);
            jamb(pane,pane.right);
            reveal(pane,pane.left,pane.center,false);
            reveal(pane,pane.center,pane.right,false);
            reveal(pane,pane.left,pane.center,true);
            reveal(pane,pane.center,pane.right,true);
        }
        int frameCount=geometry.position()/COMPONENTS;
        for(FoodCourtWindow pane:glass.panes){
            if(!pane.broken()){
                glazing(pane,pane.left,pane.center);
                glazing(pane,pane.center,pane.right);
            }else if(pane.shatterAge()<FoodCourtWindow.SHATTER_SECONDS)appendShards(pane,pane.shatterAge());
        }
        int count = geometry.position() / COMPONENTS;
        geometry.flip();

        glUseProgram(program);
        glUniformMatrix4fv(vp, 1, false, scene.vp, 0);
        glUniform1f(light, daylight);
        glBindBuffer(GL_ARRAY_BUFFER, buffer);
        glBufferData(GL_ARRAY_BUFFER, geometry.remaining() * Float.BYTES, geometry, GL_STREAM_DRAW);
        if (array != 0) GLES30.glBindVertexArray(array);
        else attributes();

        glDrawArrays(GL_TRIANGLES, 0, frameCount);
        if (count > frameCount) {
            glEnable(GL_BLEND);
            glBlendFunc(GL_SRC_ALPHA, GL_ONE_MINUS_SRC_ALPHA);
            glDepthMask(false);
            glDrawArrays(GL_TRIANGLES, frameCount, count - frameCount);
            glDepthMask(true);
            glDisable(GL_BLEND);
        }

        if (array != 0) GLES30.glBindVertexArray(0);
        else {
            glDisableVertexAttribArray(0);
            glDisableVertexAttribArray(2);
        }
        glBindBuffer(GL_ARRAY_BUFFER, 0);
    }

    private static void attributes() {
        glEnableVertexAttribArray(0);
        glVertexAttribPointer(0, 3, GL_FLOAT, false, STRIDE, 0);
        glEnableVertexAttribArray(2);
        glVertexAttribPointer(2, 4, GL_FLOAT, false, STRIDE, 3 * Float.BYTES);
    }

    private void jamb(FoodCourtWindow pane,float x){
        float near=pane.innerZ(x)+.006f,far=pane.outerZ(x),top=pane.head(x);
        vertex(x,SILL,near,JAMBS);vertex(x,SILL,far,JAMBS);vertex(x,top,far,JAMBS);
        vertex(x,SILL,near,JAMBS);vertex(x,top,far,JAMBS);vertex(x,top,near,JAMBS);
    }

    private void reveal(FoodCourtWindow pane,float left,float right,boolean head){
        float yl=head?pane.head(left):SILL,yr=head?pane.head(right):SILL;
        float leftNear=pane.innerZ(left)+.006f,rightNear=pane.innerZ(right)+.006f;
        float leftFar=pane.outerZ(left),rightFar=pane.outerZ(right);
        float[] tone=head?LINTEL:LEDGE;
        vertex(left,yl,leftNear,tone);vertex(left,yl,leftFar,tone);vertex(right,yr,rightFar,tone);
        vertex(left,yl,leftNear,tone);vertex(right,yr,rightFar,tone);vertex(right,yr,rightNear,tone);
    }

    private void glazing(FoodCourtWindow pane,float left,float right){
        float yl=pane.head(left),yr=pane.head(right);
        quad(pane,left,right,SILL,SILL,yl,yr,PANE_BOTTOM,PANE_TOP);
        quad(pane,left,right,SILL+(yl-SILL)*.25f,SILL+(yr-SILL)*.55f,
                SILL+(yl-SILL)*.31f,SILL+(yr-SILL)*.61f,REFLECTION,REFLECTION);
    }

    private void quad(FoodCourtWindow pane,float left,float right,float leftLow,float rightLow,
                      float leftHigh,float rightHigh,float[] low,float[] high){
        float leftZ=pane.paneZ(left),rightZ=pane.paneZ(right);
        vertex(left,leftLow,leftZ,low);vertex(right,rightLow,rightZ,low);vertex(right,rightHigh,rightZ,high);
        vertex(left,leftLow,leftZ,low);vertex(right,rightHigh,rightZ,high);vertex(left,leftHigh,leftZ,high);
    }

    private void appendShards(FoodCourtWindow pane,float time){
        float fade=Math.min(1f,(FoodCourtWindow.SHATTER_SECONDS-time)*3f);
        for(Shard shard:shards){
            float source=pane.left+(pane.right-pane.left)*shard.x;
            float x=source+(shard.vx+pane.normalX(source)*.92f)*time;
            float y=SILL+(pane.head(source)-SILL)*shard.y+shard.vy*time-4.9f*time*time;
            float z=pane.paneZ(source)+shard.vz*time;
            float angle=shard.rotation+shard.spin*time;
            float turn=(float)Math.cos(angle),roll=(float)Math.sin(angle);
            float lean=(float)Math.cos(angle*.73f),flip=(float)Math.sin(angle*.73f);
            float gleam=.72f+.26f*Math.abs(lean);
            shardCorner(x,y,z,-.86f*shard.size,-.39f*shard.size,turn,roll,lean,flip,gleam,fade);
            shardCorner(x,y,z,.84f*shard.size,-.64f*shard.size,turn,roll,lean,flip,gleam,fade);
            shardCorner(x,y,z,.23f*shard.size,.91f*shard.size,turn,roll,lean,flip,1f,fade);
        }
    }

    private void shardCorner(float x, float y, float z, float u, float v, float turn, float roll,
                             float lean, float flip, float gleam, float fade) {
        float side = u * turn - v * roll;
        geometry.put(x + side * lean).put(y + u * roll + v * turn).put(z + side * flip)
                .put(.62f * gleam).put(.85f * gleam).put(.92f * gleam).put(.82f * fade);
    }

    private void vertex(float x, float y, float z, float[] color) {
        geometry.put(x).put(y).put(z).put(color);
    }

    private static Shard[] makeShards() {
        Random random = new Random(61483);
        Shard[] result = new Shard[SHARD_COUNT];
        for (int i = 0; i < result.length; i++) {
            float x = random.nextFloat();
            float y = random.nextFloat();
            float vx = (x - .5f) * 2.9f + random.nextFloat() * 1.7f - .85f;
            float vy = (y - .5f) * 2.1f + random.nextFloat() * 2.2f;
            float vz = -.85f - random.nextFloat() * 4f;
            float size = .037f + .123f * random.nextFloat();
            result[i] = new Shard(x, y, vx, vy, vz, size, random.nextFloat() * 6.28f,
                    (random.nextFloat() - .5f) * 26f);
        }
        return result;
    }

    private static final class Shard {
        final float x, y, vx, vy, vz, size, rotation, spin;

        Shard(float x, float y, float vx, float vy, float vz, float size, float rotation, float spin) {
            this.x = x;
            this.y = y;
            this.vx = vx;
            this.vy = vy;
            this.vz = vz;
            this.size = size;
            this.rotation = rotation;
            this.spin = spin;
        }
    }
}
