package ru.pearl.walk;

import android.opengl.GLES30;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.FloatBuffer;
import static android.opengl.GLES20.*;

/** Draws the fire in one depth-tested, translucent pass. */
final class BladeTrailRenderer {
    private static final int STRIDE = BladeTrail.FLOATS_PER_VERTEX * Float.BYTES;
    private static final String VERTEX =
            "attribute vec3 aPos; attribute vec2 aRibbon; uniform mat4 uVP;\n"
          + "varying mediump vec2 vRibbon;\n"
          + "void main(){vRibbon=aRibbon; gl_Position=uVP*vec4(aPos,1.);}";
    private static final String FRAGMENT =
            "precision mediump float; varying mediump vec2 vRibbon;\n"
          + "void main(){\n"
          + "    float width=vRibbon.x, life=vRibbon.y;\n"
          + "    float waviness=sin(31.*life+width*17.)*.039+sin(64.*life-width*23.)*.021;\n"
          + "    float across=width+waviness*(1.-.7*life);\n"
          + "    float fire=smoothstep(.07,.32,across)*(1.-smoothstep(.79,.99,across));\n"
          + "    float filaments=.67+.33*sin(width*49.-life*27.+1.9*sin(life*34.));\n"
          + "    float core=1.-smoothstep(.052,.29,abs(across-(.61+.055*life)));\n"
          + "    vec3 ember=mix(vec3(.88,.16,.018),vec3(1.,.46,.052),filaments);\n"
          + "    vec3 tint=mix(ember,vec3(1.,.94,.56),core*(.52+.47*life));\n"
          + "    float alpha=fire*(.65+.35*core)*pow(max(0.,life),.83);\n"
          + "    gl_FragColor=vec4(tint*alpha,alpha);\n"
          + "}";

    private final FloatBuffer vertices = ByteBuffer.allocateDirect(BladeTrail.MAX_VERTICES * STRIDE)
            .order(ByteOrder.nativeOrder()).asFloatBuffer();
    private int program, vpUniform, buffer, array, position, ribbon;

    void load(boolean useVao, HeroItemRenderer.ProgramLinker linker) {
        program = linker.link(VERTEX, FRAGMENT);
        position = glGetAttribLocation(program, "aPos");
        ribbon = glGetAttribLocation(program, "aRibbon");
        vpUniform = glGetUniformLocation(program, "uVP");
        int[] handle = new int[1];
        glGenBuffers(1, handle, 0);
        buffer = handle[0];
        array = 0;
        if (useVao) {
            GLES30.glGenVertexArrays(1, handle, 0);
            array = handle[0];
            GLES30.glBindVertexArray(array);
            glBindBuffer(GL_ARRAY_BUFFER, buffer);
            attributes();
            GLES30.glBindVertexArray(0);
            glBindBuffer(GL_ARRAY_BUFFER, 0);
        }
    }

    void draw(float[] vp, BladeTrail trail) {
        if (trail.empty()) return;
        vertices.clear();
        trail.writeVertices(vertices);
        int count = vertices.position() / BladeTrail.FLOATS_PER_VERTEX;
        if (count == 0) return;
        vertices.flip();
        glUseProgram(program);
        glUniformMatrix4fv(vpUniform, 1, false, vp, 0);
        glBindBuffer(GL_ARRAY_BUFFER, buffer);
        glBufferData(GL_ARRAY_BUFFER, vertices.remaining() * Float.BYTES, vertices, GL_STREAM_DRAW);
        if (array != 0) GLES30.glBindVertexArray(array);
        else attributes();
        glEnable(GL_BLEND);
        glBlendFunc(GL_ONE, GL_ONE_MINUS_SRC_ALPHA);
        glDepthMask(false);
        glDrawArrays(GL_TRIANGLES, 0, count);
        glDepthMask(true);
        glDisable(GL_BLEND);
        glBlendFunc(GL_SRC_ALPHA, GL_ONE_MINUS_SRC_ALPHA);
        if (array != 0) GLES30.glBindVertexArray(0);
        else {
            glDisableVertexAttribArray(position);
            glDisableVertexAttribArray(ribbon);
        }
        glBindBuffer(GL_ARRAY_BUFFER, 0);
    }

    private void attributes() {
        glEnableVertexAttribArray(position);
        glVertexAttribPointer(position, 3, GL_FLOAT, false, STRIDE, 0);
        glEnableVertexAttribArray(ribbon);
        glVertexAttribPointer(ribbon, 2, GL_FLOAT, false, STRIDE, 3 * Float.BYTES);
    }
}
