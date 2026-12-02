package ru.pearl.walk;

import android.opengl.GLES30;
import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.FloatBuffer;
import static android.opengl.GLES20.*;

/** A lit room seen through one of the baked police station's windows. */
final class PolicePartyWindowRenderer {
    private static final float PANE_X = PoliceWindow.X + .020f;
    private static final float HALF_WIDTH = .933f, HALF_HEIGHT = .849f;
    private static final float WALL_SLOPE = .01138f, DRAW_RANGE = 38f;
    private static final long CYCLE_NANOS = 8_000_000_000L;
    private static final String VERTEX =
            "attribute vec2 aPos; uniform mat4 uVP; uniform vec4 uWindow;"
            + "varying mediump vec2 vPane;"
            + "void main() {"
            + "    vPane = aPos;"
            + "    vec3 world = uWindow.xyz + vec3(uWindow.w * aPos.x, aPos.y, -aPos.x);"
            + "    gl_Position = uVP * vec4(world, 1.);"
            + "}";

    private int program, position, matrix, eye, phase, night, buffer, vertexArray;

    void load(Scene scene, boolean useVao) throws IOException {
        program = scene.link(VERTEX, World.text(scene.context, "police-party-window.frag"));
        position = glGetAttribLocation(program, "aPos");
        matrix = glGetUniformLocation(program, "uVP");
        eye = glGetUniformLocation(program, "uEye");
        phase = glGetUniformLocation(program, "uPhase");
        night = glGetUniformLocation(program, "uNight");
        glUseProgram(program);
        glUniform4f(glGetUniformLocation(program, "uWindow"), PANE_X, PoliceWindow.Y, PoliceWindow.Z, WALL_SLOPE);

        float[] corners = {-HALF_WIDTH, -HALF_HEIGHT, HALF_WIDTH, -HALF_HEIGHT,
                           -HALF_WIDTH,  HALF_HEIGHT, HALF_WIDTH,  HALF_HEIGHT};
        FloatBuffer mesh = ByteBuffer.allocateDirect(corners.length * Float.BYTES)
                .order(ByteOrder.nativeOrder()).asFloatBuffer();
        mesh.put(corners).flip();
        int[] handle = new int[1];
        glGenBuffers(1, handle, 0);
        buffer = handle[0];
        glBindBuffer(GL_ARRAY_BUFFER, buffer);
        glBufferData(GL_ARRAY_BUFFER, corners.length * Float.BYTES, mesh, GL_STATIC_DRAW);
        vertexArray = 0;
        if (useVao) {
            GLES30.glGenVertexArrays(1, handle, 0);
            vertexArray = handle[0];
            GLES30.glBindVertexArray(vertexArray);
            bindPosition();
            GLES30.glBindVertexArray(0);
        }
        glBindBuffer(GL_ARRAY_BUFFER, 0);
    }

    void draw(Scene scene, float eyeX, float eyeY, float eyeZ, float[] lighting, long now) {
        float dx = eyeX - PANE_X, dz = eyeZ - PoliceWindow.Z;
        float exteriorDepth = dx + WALL_SLOPE * dz;
        if (program == 0 || exteriorDepth <= .035f || dx * dx + dz * dz > DRAW_RANGE * DRAW_RANGE) return;
        float xSpan = HALF_WIDTH * WALL_SLOPE;
        if (!Mesh.visible(scene.planes, PANE_X - xSpan, PoliceWindow.Y - HALF_HEIGHT, PoliceWindow.Z - HALF_WIDTH,
                PANE_X + xSpan, PoliceWindow.Y + HALF_HEIGHT, PoliceWindow.Z + HALF_WIDTH)) return;

        glUseProgram(program);
        glUniformMatrix4fv(matrix, 1, false, scene.vp, 0);
        // Local X runs along the facade towards the viewer's right.
        glUniform3f(eye, WALL_SLOPE * dx - dz, eyeY - PoliceWindow.Y, exteriorDepth);
        glUniform1f(phase, (float) (2 * Math.PI * (now % CYCLE_NANOS) / CYCLE_NANOS));
        glUniform1f(night, lighting[0]);
        if (vertexArray != 0) {
            GLES30.glBindVertexArray(vertexArray);
        } else {
            glBindBuffer(GL_ARRAY_BUFFER, buffer);
            bindPosition();
        }
        glDrawArrays(GL_TRIANGLE_STRIP, 0, 4);
        if (vertexArray != 0) {
            GLES30.glBindVertexArray(0);
        } else {
            glDisableVertexAttribArray(position);
            glBindBuffer(GL_ARRAY_BUFFER, 0);
        }
    }

    private void bindPosition() {
        glEnableVertexAttribArray(position);
        glVertexAttribPointer(position, 2, GL_FLOAT, false, 0, 0);
    }
}
