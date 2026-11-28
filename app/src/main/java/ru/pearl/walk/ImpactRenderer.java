package ru.pearl.walk;

import android.opengl.GLES30;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.FloatBuffer;
import static android.opengl.GLES20.*;

/** Draws the nearby fragments as a single batch of opaque 3D pieces. */
final class ImpactRenderer {
    private static final String VERTEX =
            "attribute vec3 aPos,aColor;uniform mat4 uVP;uniform vec3 uEye;uniform float uLight;"
                    + "varying lowp vec3 vColor;void main(){gl_Position=uVP*vec4(aPos,1.);"
                    + "float fog=smoothstep(19.,72.,length(aPos-uEye));"
                    + "vColor=mix(aColor*uLight,vec3(.65,.73,.75)*uLight,fog);}";
    private static final String FRAGMENT = "precision mediump float;varying lowp vec3 vColor;"
            + "void main(){gl_FragColor=vec4(vColor,1.);}";
    private static final float[] CORNERS = {-.76f,-.44f,-.33f, .71f,-.39f,-.48f,
            .30f,-.45f,.71f, -.16f,.81f,.11f};
    private static final int[] TRIANGLES = {0,1,2, 0,3,1, 1,3,2, 2,3,0};
    private static final float[] FACE_LIGHT = {.59f,.81f,.94f,1.05f};
    private static final int STRIDE = 6 * Float.BYTES;

    private final FloatBuffer vertices;
    private final float[] corners = new float[CORNERS.length];
    private int program, vp, eye, light, buffer, array;

    ImpactRenderer(int capacity) {
        vertices = ByteBuffer.allocateDirect(capacity * TRIANGLES.length * STRIDE)
                .order(ByteOrder.nativeOrder()).asFloatBuffer();
    }

    void load(Scene scene, boolean useVao) {
        program = scene.link(VERTEX, FRAGMENT);
        vp = glGetUniformLocation(program, "uVP");
        eye = glGetUniformLocation(program, "uEye");
        light = glGetUniformLocation(program, "uLight");
        int[] id = new int[1];
        glGenBuffers(1, id, 0);
        buffer = id[0];
        array = 0;
        if (useVao) {
            GLES30.glGenVertexArrays(1, id, 0);
            array = id[0];
            GLES30.glBindVertexArray(array);
            glBindBuffer(GL_ARRAY_BUFFER, buffer);
            attributes();
            GLES30.glBindVertexArray(0);
            glBindBuffer(GL_ARRAY_BUFFER, 0);
        }
    }

    void draw(Scene scene, ImpactEffects impact, float eyeX, float eyeY, float eyeZ, float daylight) {
        if (!impact.hasPieces()) return;
        vertices.clear();
        for (ImpactEffects.Piece piece : impact.pieces) {
            if (piece.life <= 0f) continue;
            float dx = piece.x - eyeX, dy = piece.y - eyeY, dz = piece.z - eyeZ;
            if (dx * dx + dy * dy + dz * dz > 63f * 63f) continue;
            append(piece);
        }
        int count = vertices.position() / 6;
        if (count == 0) return;
        vertices.flip();
        glUseProgram(program);
        glUniformMatrix4fv(vp, 1, false, scene.vp, 0);
        glUniform3f(eye, eyeX, eyeY, eyeZ);
        glUniform1f(light, daylight);
        glBindBuffer(GL_ARRAY_BUFFER, buffer);
        glBufferData(GL_ARRAY_BUFFER, vertices.remaining() * Float.BYTES, vertices, GL_STREAM_DRAW);
        if (array != 0) GLES30.glBindVertexArray(array);
        else attributes();
        glDrawArrays(GL_TRIANGLES, 0, count);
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
        glVertexAttribPointer(2, 3, GL_FLOAT, false, STRIDE, 3 * Float.BYTES);
    }

    private void append(ImpactEffects.Piece piece) {
        float c = (float) Math.cos(piece.angle), s = (float) Math.sin(piece.angle);
        float pitch = piece.angle * .73f + piece.radius * 42f;
        float leanCos = (float) Math.cos(pitch), leanSin = (float) Math.sin(pitch);
        float size = piece.radius;
        for (int i = 0; i < CORNERS.length; i += 3) {
            float x = CORNERS[i];
            float y = CORNERS[i + 1] * leanCos - CORNERS[i + 2] * leanSin;
            float z = CORNERS[i + 1] * leanSin + CORNERS[i + 2] * leanCos;
            corners[i] = piece.x + (x * c - z * s) * size;
            corners[i + 1] = piece.y + y * size;
            corners[i + 2] = piece.z + (x * s + z * c) * size;
        }
        float red = piece.metal ? .43f : .69f;
        float green = piece.metal ? .46f : .61f;
        float blue = piece.metal ? .49f : .53f;
        for (int i = 0; i < TRIANGLES.length; i++) {
            int offset = TRIANGLES[i] * 3;
            float shade = FACE_LIGHT[i / 3];
            vertices.put(corners[offset]).put(corners[offset + 1]).put(corners[offset + 2]);
            vertices.put(red * shade).put(green * shade).put(blue * shade);
        }
    }
}
