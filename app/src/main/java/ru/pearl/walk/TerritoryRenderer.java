package ru.pearl.walk;

import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.Typeface;
import android.opengl.GLES30;
import android.opengl.GLUtils;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.FloatBuffer;
import static android.opengl.GLES20.*;

/** One quad shared by the physical signs and the paint pickups. */
final class TerritoryRenderer {
    private static final String VERTEX =
            "attribute vec2 aPos; uniform mat4 uVP; uniform vec3 uPoint; uniform vec4 uShape; varying mediump vec2 vUV;\n" +
            "void main(){ vUV=vec2(aPos.x+.5,1.-aPos.y); vec3 p=uPoint;" +
            "p.xz+=uShape.xy*aPos.x*uShape.z; p.y+=aPos.y*uShape.w; gl_Position=uVP*vec4(p,1.); }";
    private static final String FRAGMENT =
            "precision mediump float; uniform sampler2D uBefore,uAfter; uniform float uWipe,uLight; varying mediump vec2 vUV;\n" +
            "void main(){ vec4 c; if(vUV.x<uWipe) c=texture2D(uAfter,vUV); else c=texture2D(uBefore,vUV);" +
            "if(c.a<.45) discard; gl_FragColor=vec4(c.rgb*uLight,1.); }";

    private final int[] source = new int[TerritorySystem.count()];
    private final float[] signHeight = new float[TerritorySystem.count()];
    private final float[] canHeight = new float[TerritorySystem.count()];
    private int program, position, vp, point, shape, wipe, light, quad, array, painted, can;
    private int groundTexture, signTexture;

    void load(Scene scene, boolean useVao, int groundTexture, int signTexture) {
        this.groundTexture = groundTexture;
        this.signTexture = signTexture;
        program = scene.link(VERTEX, FRAGMENT);
        position = glGetAttribLocation(program, "aPos");
        vp = glGetUniformLocation(program, "uVP");
        point = glGetUniformLocation(program, "uPoint");
        shape = glGetUniformLocation(program, "uShape");
        wipe = glGetUniformLocation(program, "uWipe");
        light = glGetUniformLocation(program, "uLight");
        glUseProgram(program);
        glUniform1i(glGetUniformLocation(program, "uBefore"), 0);
        glUniform1i(glGetUniformLocation(program, "uAfter"), 1);
        int[] id = new int[1];
        glGenBuffers(1, id, 0);
        quad = id[0];
        FloatBuffer vertices = ByteBuffer.allocateDirect(8 * Float.BYTES).order(ByteOrder.nativeOrder()).asFloatBuffer();
        vertices.put(new float[] { -.5f, 0f, .5f, 0f, -.5f, 1f, .5f, 1f }).flip();
        glBindBuffer(GL_ARRAY_BUFFER, quad);
        glBufferData(GL_ARRAY_BUFFER, 8 * Float.BYTES, vertices, GL_STATIC_DRAW);
        array = 0;
        if (useVao) {
            GLES30.glGenVertexArrays(1, id, 0);
            array = id[0];
            GLES30.glBindVertexArray(array);
            attributes();
            GLES30.glBindVertexArray(0);
        }
        glBindBuffer(GL_ARRAY_BUFFER, 0);
        glActiveTexture(GL_TEXTURE0);
        for (int i = 0; i < source.length; i++) {
            TerritorySystem.Site site = TerritorySystem.site(i);
            source[i] = texture(sign(site.name, site.color));
            signHeight[i] = scene.world.floorNear(site.x, site.z, 0f);
            canHeight[i] = scene.world.floorNear(site.paintX, site.paintZ, 0f);
        }
        painted = texture(sign(TerritorySystem.CAPTURED_NAME, TerritorySystem.CAPTURED_COLOR));
        can = texture(paintCan());
        glBindTexture(GL_TEXTURE_2D, groundTexture);
    }

    void draw(Scene scene, TerritorySystem state, float eyeX, float eyeZ, float daylight, int painting) {
        int nearby = TerritorySystem.nearest(eyeX, eyeZ, 57f);
        if (nearby < 0) return;
        TerritorySystem.Site site = TerritorySystem.site(nearby);
        TerritorySystem.Stage stage = state.stage(nearby);
        boolean visibleSign = visible(scene.planes, site.x, signHeight[nearby] + .9f, site.z, 1.4f);
        boolean visibleCan = stage == TerritorySystem.Stage.PAINT_HIDDEN &&
                visible(scene.planes, site.paintX, canHeight[nearby] + .16f, site.paintZ, .23f);
        if (!visibleSign && !visibleCan && painting != nearby) return;
        glUseProgram(program);
        glUniformMatrix4fv(vp, 1, false, scene.vp, 0);
        glUniform1f(light, Math.max(.42f, daylight));
        if (array != 0) GLES30.glBindVertexArray(array);
        else attributes();
        float cover = stage == TerritorySystem.Stage.CAPTURED ? 1f : state.paintFraction(nearby);
        if (visibleSign) drawQuad(site.x, signHeight[nearby], site.z, eyeZ >= site.z ? 1f : -1f, 0f, 2.35f, 1.92f,
                source[nearby], painted, cover);
        if (visibleCan) {
            drawCan(site.paintX, canHeight[nearby] + .03f, site.paintZ, eyeX, eyeZ);
        } else if (painting == nearby) {
            float facing = scene.runner.heading;
            float x = scene.runner.x + .53f * (float) Math.sin(facing) + .25f * (float) Math.cos(facing);
            float z = scene.runner.z - .53f * (float) Math.cos(facing) + .25f * (float) Math.sin(facing);
            float y = scene.runner.y + 1.13f + .10f * (float) Math.sin(cover * 14f);
            drawCan(x, y, z, eyeX, eyeZ);
        }
        if (array != 0) GLES30.glBindVertexArray(0);
        else glDisableVertexAttribArray(position);
        glBindBuffer(GL_ARRAY_BUFFER, 0);
        glActiveTexture(GL_TEXTURE0);
        glBindTexture(GL_TEXTURE_2D, groundTexture);
        glActiveTexture(GL_TEXTURE1);
        glBindTexture(GL_TEXTURE_2D, signTexture);
        glActiveTexture(GL_TEXTURE2);
    }

    private void attributes() {
        glBindBuffer(GL_ARRAY_BUFFER, quad);
        glEnableVertexAttribArray(position);
        glVertexAttribPointer(position, 2, GL_FLOAT, false, 8, 0);
    }

    private static boolean visible(float[] planes, float x, float y, float z, float radius) {
        for (int i = 0; i < planes.length; i += 4) {
            float nx = planes[i], ny = planes[i + 1], nz = planes[i + 2];
            float extent = radius * (Math.abs(nx) + Math.abs(ny) + Math.abs(nz));
            if (nx * x + ny * y + nz * z + planes[i + 3] < -extent) return false;
        }
        return true;
    }

    private void drawCan(float x, float y, float z, float eyeX, float eyeZ) {
        float angle = (float) Math.atan2(eyeX - x, eyeZ - z);
        drawQuad(x, y, z, (float) Math.cos(angle), -(float) Math.sin(angle), .15f, .29f, can, can, 0f);
    }

    private void drawQuad(float x, float y, float z, float rightX, float rightZ, float width, float height,
                          int first, int second, float fraction) {
        glUniform3f(point, x, y, z);
        glUniform4f(shape, rightX, rightZ, width, height);
        glUniform1f(wipe, fraction);
        glActiveTexture(GL_TEXTURE0);
        glBindTexture(GL_TEXTURE_2D, first);
        glActiveTexture(GL_TEXTURE1);
        glBindTexture(GL_TEXTURE_2D, second);
        glDrawArrays(GL_TRIANGLE_STRIP, 0, 4);
    }

    private static int texture(Bitmap bitmap) {
        int[] id = new int[1];
        glGenTextures(1, id, 0);
        glBindTexture(GL_TEXTURE_2D, id[0]);
        glTexParameteri(GL_TEXTURE_2D, GL_TEXTURE_MIN_FILTER, GL_LINEAR);
        glTexParameteri(GL_TEXTURE_2D, GL_TEXTURE_MAG_FILTER, GL_LINEAR);
        glTexParameteri(GL_TEXTURE_2D, GL_TEXTURE_WRAP_S, GL_CLAMP_TO_EDGE);
        glTexParameteri(GL_TEXTURE_2D, GL_TEXTURE_WRAP_T, GL_CLAMP_TO_EDGE);
        GLUtils.texImage2D(GL_TEXTURE_2D, 0, bitmap, 0);
        bitmap.recycle();
        return id[0];
    }

    private static Bitmap sign(String label, int color) {
        Bitmap bitmap = Bitmap.createBitmap(256, 192, Bitmap.Config.ARGB_8888);
        Canvas canvas = new Canvas(bitmap);
        Paint brush = new Paint(Paint.ANTI_ALIAS_FLAG);
        brush.setColor(0xff545e62);
        canvas.drawRoundRect(32, 72, 42, 192, 2, 2, brush);
        canvas.drawRoundRect(214, 72, 224, 192, 2, 2, brush);
        brush.setColor(0xffeff1e9);
        canvas.drawRoundRect(2, 2, 254, 105, 9, 9, brush);
        brush.setColor(color);
        canvas.drawRoundRect(6, 6, 250, 101, 6, 6, brush);
        brush.setColor(0xfffcfaf0);
        brush.setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL));
        brush.setTextAlign(Paint.Align.CENTER);
        brush.setTextSize(31f);
        canvas.drawText(label, 128, 64, brush);
        return bitmap;
    }

    private static Bitmap paintCan() {
        Bitmap bitmap = Bitmap.createBitmap(48, 80, Bitmap.Config.ARGB_8888);
        Canvas canvas = new Canvas(bitmap);
        Paint brush = new Paint(Paint.ANTI_ALIAS_FLAG);
        brush.setColor(0xff323e43);
        canvas.drawRoundRect(10, 2, 38, 25, 5, 5, brush);
        brush.setColor(0xffc1c4bf);
        canvas.drawRoundRect(5, 18, 43, 80, 6, 6, brush);
        brush.setColor(TerritorySystem.CAPTURED_COLOR);
        canvas.drawRect(5, 30, 43, 65, brush);
        brush.setColor(0xffe9e5db);
        canvas.drawRect(12, 21, 16, 74, brush);
        return bitmap;
    }
}
