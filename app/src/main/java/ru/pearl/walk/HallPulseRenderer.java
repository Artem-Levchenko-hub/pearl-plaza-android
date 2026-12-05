package ru.pearl.walk;

import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.FloatBuffer;
import static android.opengl.GLES20.*;

/** Small ground ring at the point where a hallway attack takes effect. */
final class HallPulseRenderer {
    private static final int SEGMENTS = 36, COUNT = 2 * (SEGMENTS + 1);
    private static final String VERTEX =
            "attribute vec3 aRing;uniform mat4 uVP;uniform vec4 uPulse;varying mediump float vEdge;"
            + "void main(){vEdge=aRing.z;vec3 p=uPulse.xyz+vec3(aRing.x,0.,aRing.y)*uPulse.w;"
            + "gl_Position=uVP*vec4(p,1.);}";
    private static final String FRAGMENT =
            "precision mediump float;uniform vec4 uColor;varying mediump float vEdge;"
            + "void main(){float band=smoothstep(0.,.26,vEdge)*(1.-smoothstep(.58,1.,vEdge));"
            + "gl_FragColor=vec4(uColor.rgb,uColor.a*band);}";

    private int program, buffer, ring, vp, pulse, color;

    void load(HeroItemRenderer.ProgramLinker linker) {
        program = linker.link(VERTEX, FRAGMENT);
        ring = glGetAttribLocation(program, "aRing");
        vp = glGetUniformLocation(program, "uVP");
        pulse = glGetUniformLocation(program, "uPulse");
        color = glGetUniformLocation(program, "uColor");
        FloatBuffer mesh = ByteBuffer.allocateDirect(COUNT * 3 * Float.BYTES)
                .order(ByteOrder.nativeOrder()).asFloatBuffer();
        for (int i = 0; i <= SEGMENTS; i++) {
            double angle = (2 * Math.PI / SEGMENTS) * i;
            float x = (float) Math.cos(angle), z = (float) Math.sin(angle);
            mesh.put(x).put(z).put(1f);
            mesh.put(.81f * x).put(.81f * z).put(0f);
        }
        mesh.flip();
        int[] handle = new int[1];
        glGenBuffers(1, handle, 0);
        buffer = handle[0];
        glBindBuffer(GL_ARRAY_BUFFER, buffer);
        glBufferData(GL_ARRAY_BUFFER, mesh.remaining() * Float.BYTES, mesh, GL_STATIC_DRAW);
        glBindBuffer(GL_ARRAY_BUFFER, 0);
    }

    void draw(float[] viewProjection, HallMoves moves) {
        float radius = moves.waveRadius();
        if (program == 0 || radius <= 0f) return;
        glUseProgram(program);
        glUniformMatrix4fv(vp, 1, false, viewProjection, 0);
        glUniform4f(pulse, moves.impactX, moves.impactY, moves.impactZ, radius);
        float alpha = moves.waveAlpha();
        if (moves.resonanceWave()) glUniform4f(color, .39f, .91f, 1f, .90f * alpha);
        else glUniform4f(color, 1f, .71f, .32f, .78f * alpha);
        glBindBuffer(GL_ARRAY_BUFFER, buffer);
        glEnableVertexAttribArray(ring);
        glVertexAttribPointer(ring, 3, GL_FLOAT, false, 0, 0);
        glEnable(GL_BLEND);
        glBlendFunc(GL_SRC_ALPHA, GL_ONE_MINUS_SRC_ALPHA);
        glDepthMask(false);
        glDrawArrays(GL_TRIANGLE_STRIP, 0, COUNT);
        glDepthMask(true);
        glDisable(GL_BLEND);
        glDisableVertexAttribArray(ring);
        glBindBuffer(GL_ARRAY_BUFFER, 0);
    }
}
