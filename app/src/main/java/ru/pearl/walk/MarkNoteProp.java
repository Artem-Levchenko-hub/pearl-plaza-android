package ru.pearl.walk;

import android.opengl.GLES30;
import android.opengl.Matrix;

import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.FloatBuffer;

import static android.opengl.GLES20.*;

/** A folded note travels from Mark's harness to Denis's outstretched palm. */
final class MarkNoteProp {
    private static final int STRIDE = 6 * Float.BYTES;
    private static final String VERTEX =
            "attribute vec3 aPos,aColor;uniform mat4 uMVP;uniform float uDay;varying mediump vec3 vColor;" +
            "void main(){vColor=aColor*uDay;gl_Position=uMVP*vec4(aPos,1.);}";
    private static final String FRAGMENT =
            "precision mediump float;varying mediump vec3 vColor;" +
            "void main(){gl_FragColor=vec4(vColor,1.);}";

    private final float[] model = new float[16], mvp = new float[16];
    private int program, buffer, vao, position, color, matrix, day, count;
    private boolean posed;

    void load(boolean vertexArrays, HeroItemRenderer.ProgramLinker linker) {
        program = linker.link(VERTEX, FRAGMENT);
        position = glGetAttribLocation(program, "aPos");
        color = glGetAttribLocation(program, "aColor");
        matrix = glGetUniformLocation(program, "uMVP");
        day = glGetUniformLocation(program, "uDay");
        FloatBuffer vertices = ByteBuffer.allocateDirect(24 * STRIDE)
                .order(ByteOrder.nativeOrder()).asFloatBuffer();
        panel(vertices, -.132f, -.001f, -.007f, .015f, -.067f, .062f, 0xf8e5b3);
        panel(vertices, -.001f, .133f, .015f, -.010f, -.067f, .062f, 0xe8ca91);
        panel(vertices, -.109f, -.022f, .004f, .019f, .016f, .022f, 0x7e6a49);
        panel(vertices, -.074f, -.023f, .011f, .019f, -.010f, -.005f, 0x7e6a49);
        vertices.flip();
        count = vertices.remaining() / 6;
        int[] handle = new int[1];
        glGenBuffers(1, handle, 0);
        buffer = handle[0];
        glBindBuffer(GL_ARRAY_BUFFER, buffer);
        glBufferData(GL_ARRAY_BUFFER, vertices.remaining() * Float.BYTES, vertices, GL_STATIC_DRAW);
        vao = 0;
        if (vertexArrays) {
            GLES30.glGenVertexArrays(1, handle, 0);
            vao = handle[0];
            GLES30.glBindVertexArray(vao);
            attributes();
            GLES30.glBindVertexArray(0);
        }
        glBindBuffer(GL_ARRAY_BUFFER, 0);
    }

    static boolean visible(LiveCutscene live) {
        return live != null && live.shot == LiveCutscene.Shot.MARK_BOND
                && !live.finishedForSave() && live.seconds() >= 5.70f;
    }

    void pose(LiveCutscene live, NpcSystem.Actor mark, Runner denis, float[] rig, float[] hands) {
        posed = mark != null && visible(live);
        if (!posed) return;
        float t = live.seconds();
        float reach = smooth(t, 7.21f, 7.77f), transfer = smooth(t, 7.74f, 8.36f);
        rig[9] -= .09f * reach;
        rig[12] -= .13f * reach;
        rig[29] += .18f * reach;
        float swingBack = smooth(t, 8.38f, 8.92f);
        float handX = .17f + .022f * swingBack, handY = 1.126f + .064f * swingBack;
        float handZ = -.49f + .13f * swingBack;
        hands[0] = handX;
        hands[1] = handY;
        hands[2] = handZ;
        hands[3] = reach;

        float dc = (float) Math.cos(denis.heading), ds = (float) Math.sin(denis.heading);
        float mc = (float) Math.cos(mark.heading), ms = (float) Math.sin(mark.heading);
        float nearSide = Math.copySign(1f, (denis.x - mark.x) * mc + (denis.z - mark.z) * ms);
        float size = mark.storyDogScale;
        float harnessX = .167f * nearSide * size, harnessZ = -.460f * size;
        float fromX = mark.x + mc * harnessX - ms * harnessZ;
        float fromZ = mark.z + ms * harnessX + mc * harnessZ;
        float reveal = smooth(t, 5.70f, 6.02f);
        float fromY = mark.y + (.774f + .067f * reveal) * size;
        float toX = denis.x + dc * handX - ds * (handZ - .019f);
        float toZ = denis.z + ds * handX + dc * (handZ - .019f);
        float toY = denis.y + handY + .026f;
        float heading = mark.heading + nearSide * 1.20f;
        float delta = (float) Math.IEEEremainder(denis.heading + .72f - heading, 2 * Math.PI);
        Matrix.setIdentityM(model, 0);
        Matrix.translateM(model, 0, mix(fromX, toX, transfer),
                mix(fromY, toY, transfer) + .065f * (float) Math.sin(transfer * Math.PI),
                mix(fromZ, toZ, transfer));
        Matrix.rotateM(model, 0, (float) Math.toDegrees(-heading - delta * transfer), 0f, 1f, 0f);
        Matrix.rotateM(model, 0, -12f - 27f * swingBack, 1f, 0f, 0f);
        Matrix.rotateM(model, 0, -8f + 16f * transfer, 0f, 0f, 1f);
        float scale = mix(.45f, 1f, reveal);
        Matrix.scaleM(model, 0, scale, scale, scale);
    }

    void draw(float[] vp, float[] lighting) {
        if (!posed || program == 0) return;
        Matrix.multiplyMM(mvp, 0, vp, 0, model, 0);
        glUseProgram(program);
        glUniformMatrix4fv(matrix, 1, false, mvp, 0);
        glUniform1f(day, Math.max(.56f, 1f - .52f * lighting[0]));
        if (vao != 0) GLES30.glBindVertexArray(vao);
        else attributes();
        glDrawArrays(GL_TRIANGLES, 0, count);
        if (vao != 0) GLES30.glBindVertexArray(0);
        else {
            glDisableVertexAttribArray(position);
            glDisableVertexAttribArray(color);
        }
        glBindBuffer(GL_ARRAY_BUFFER, 0);
    }

    private void attributes() {
        glBindBuffer(GL_ARRAY_BUFFER, buffer);
        glEnableVertexAttribArray(position);
        glEnableVertexAttribArray(color);
        glVertexAttribPointer(position, 3, GL_FLOAT, false, STRIDE, 0);
        glVertexAttribPointer(color, 3, GL_FLOAT, false, STRIDE, 3 * Float.BYTES);
    }

    private static void panel(FloatBuffer out, float x0, float x1, float z0, float z1,
                              float low, float high, int rgb) {
        point(out, x0, low, z0, rgb);
        point(out, x1, low, z1, rgb);
        point(out, x1, high, z1, rgb);
        point(out, x0, low, z0, rgb);
        point(out, x1, high, z1, rgb);
        point(out, x0, high, z0, rgb);
    }

    private static void point(FloatBuffer out, float x, float y, float z, int rgb) {
        out.put(x).put(y).put(z).put((rgb >> 16) / 255f).put((rgb >> 8 & 255) / 255f).put((rgb & 255) / 255f);
    }

    private static float smooth(float t, float start, float end) {
        float u = Math.max(0f, Math.min(1f, (t - start) / (end - start)));
        return u * u * (3f - 2f * u);
    }

    private static float mix(float from, float to, float amount) {
        return from + (to - from) * amount;
    }
}
