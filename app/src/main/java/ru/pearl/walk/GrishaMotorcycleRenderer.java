package ru.pearl.walk;

import android.opengl.GLES30;
import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.FloatBuffer;

import static android.opengl.GLES20.*;

/** Two shared meshes drawn in instanced parked and ridden batches on GLES3. */
final class GrishaMotorcycleRenderer {
    private static final int MODELS = 2, GROUPS = MODELS * 2, FLOATS = 12;
    private static final int INSTANCE_STRIDE = FLOATS * Float.BYTES;
    private static final float RANGE = 112f;
    private final int[] buffers = new int[MODELS * 2 + 1], arrays = new int[MODELS];
    private final int[] shadow = new int[MODELS], body = new int[MODELS], rider = new int[MODELS];
    private final int[] first = new int[GROUPS], counts = new int[GROUPS];
    private int program, vp, day, eye, style, origin, movement, finish;
    private boolean instanced;
    private FloatBuffer staging;

    void load(Scene scene, boolean useVao) throws IOException {
        instanced = useVao;
        program = scene.link(World.text(scene.context, "grisha-motorcycle.vert"),
                World.text(scene.context, "grisha-motorcycle.frag"));
        vp = glGetUniformLocation(program, "uVP");
        day = glGetUniformLocation(program, "uDay");
        eye = glGetUniformLocation(program, "uEye");
        style = glGetUniformLocation(program, "uSport");
        origin = glGetAttribLocation(program, "aOrigin");
        movement = glGetAttribLocation(program, "aMovement");
        finish = glGetAttribLocation(program, "aFinish");
        glGenBuffers(instanced ? buffers.length : buffers.length - 1, buffers, 0);
        if (instanced) GLES30.glGenVertexArrays(MODELS, arrays, 0);
        for (int model = 0; model < MODELS; model++) {
            GrishaMotorcycleMesh mesh = GrishaMotorcycleMesh.build(model == 1);
            shadow[model] = mesh.shadowIndices;
            body[model] = mesh.bodyIndices;
            rider[model] = mesh.riderIndices;
            if (instanced) GLES30.glBindVertexArray(arrays[model]);
            glBindBuffer(GL_ARRAY_BUFFER, buffers[model * 2]);
            glBufferData(GL_ARRAY_BUFFER, mesh.vertices.remaining(), mesh.vertices, GL_STATIC_DRAW);
            glBindBuffer(GL_ELEMENT_ARRAY_BUFFER, buffers[model * 2 + 1]);
            glBufferData(GL_ELEMENT_ARRAY_BUFFER, mesh.indices.remaining() * Short.BYTES, mesh.indices, GL_STATIC_DRAW);
            if (instanced) {
                meshAttributes();
                GLES30.glVertexAttribDivisor(origin, 1);
                GLES30.glVertexAttribDivisor(movement, 1);
                GLES30.glVertexAttribDivisor(finish, 1);
                glEnableVertexAttribArray(origin);
                glEnableVertexAttribArray(movement);
                glEnableVertexAttribArray(finish);
            }
        }
        if (instanced) GLES30.glBindVertexArray(0);
        glBindBuffer(GL_ARRAY_BUFFER, 0);
        glBindBuffer(GL_ELEMENT_ARRAY_BUFFER, 0);
    }

    void draw(Scene scene, GrishaMotorcycles motorcycles, float eyeX, float eyeY, float eyeZ, float[] lighting) {
        if (program == 0 || eyeX < -622f - RANGE || eyeX > -478f + RANGE
                || eyeZ < 231f - RANGE || eyeZ > 361f + RANGE) return;

        int capacity = (motorcycles.parked.length + motorcycles.traffic.length) * FLOATS;
        if (staging == null || staging.capacity() < capacity)
            staging = ByteBuffer.allocateDirect(capacity * Float.BYTES).order(ByteOrder.nativeOrder()).asFloatBuffer();
        staging.clear();
        for (int group = 0; group < GROUPS; group++) {
            GrishaMotorcycles.Bike[] fleet = group % 2 == 0 ? motorcycles.parked : motorcycles.traffic;
            first[group] = staging.position() / FLOATS;
            for (GrishaMotorcycles.Bike bike : fleet) {
                if (bike.variant != group / 2 || !visible(bike, scene.planes, eyeX, eyeZ)) continue;
                staging.put(bike.x).put(bike.y).put(bike.z).put(bike.heading)
                        .put(bike.spin).put(bike.rearSpin).put(bike.lean).put(bike.steer)
                        .put(((bike.paint >> 16) & 255) / 255f)
                        .put(((bike.paint >> 8) & 255) / 255f).put((bike.paint & 255) / 255f)
                        .put(bike.running ? 1f + bike.jacket : 0f);
            }
            counts[group] = staging.position() / FLOATS - first[group];
        }
        staging.flip();
        if (!staging.hasRemaining()) return;

        glUseProgram(program);
        glUniformMatrix4fv(vp, 1, false, scene.vp, 0);
        glUniform4fv(day, 1, lighting, 0);
        glUniform3f(eye, eyeX, eyeY, eyeZ);
        if (instanced) {
            glBindBuffer(GL_ARRAY_BUFFER, buffers[MODELS * 2]);
            glBufferData(GL_ARRAY_BUFFER, staging.remaining() * Float.BYTES, staging, GL_STREAM_DRAW);
        } else {
            glDisableVertexAttribArray(origin);
            glDisableVertexAttribArray(movement);
            glDisableVertexAttribArray(finish);
        }
        for (int group = 0; group < GROUPS; group++) {
            if (counts[group] == 0) continue;
            int model = group / 2;
            glUniform1f(style, model);
            if (instanced) {
                GLES30.glBindVertexArray(arrays[model]);
                int offset = first[group] * INSTANCE_STRIDE;
                glVertexAttribPointer(origin, 4, GL_FLOAT, false, INSTANCE_STRIDE, offset);
                glVertexAttribPointer(movement, 4, GL_FLOAT, false, INSTANCE_STRIDE, offset + 4 * Float.BYTES);
                glVertexAttribPointer(finish, 4, GL_FLOAT, false, INSTANCE_STRIDE, offset + 8 * Float.BYTES);
            } else {
                glBindBuffer(GL_ARRAY_BUFFER, buffers[model * 2]);
                glBindBuffer(GL_ELEMENT_ARRAY_BUFFER, buffers[model * 2 + 1]);
                meshAttributes();
            }
            glEnable(GL_BLEND);
            glBlendFunc(GL_SRC_ALPHA, GL_ONE_MINUS_SRC_ALPHA);
            glDepthMask(false);
            drawGroup(group, shadow[model], 0);
            glDepthMask(true);
            glDisable(GL_BLEND);
            int size = body[model] + (group % 2 == 1 ? rider[model] : 0);
            drawGroup(group, size, shadow[model] * Short.BYTES);
        }
        if (instanced) GLES30.glBindVertexArray(0);
        else {
            glDisableVertexAttribArray(0);
            glDisableVertexAttribArray(1);
            glDisableVertexAttribArray(2);
        }
        glBindBuffer(GL_ARRAY_BUFFER, 0);
        glBindBuffer(GL_ELEMENT_ARRAY_BUFFER, 0);
    }

    private void drawGroup(int group, int elements, int offset) {
        if (instanced) {
            GLES30.glDrawElementsInstanced(GL_TRIANGLES, elements, GL_UNSIGNED_SHORT, offset, counts[group]);
            return;
        }
        for (int i = 0; i < counts[group]; i++) {
            int index = (first[group] + i) * FLOATS;
            instance(origin, index);
            instance(movement, index + 4);
            instance(finish, index + 8);
            glDrawElements(GL_TRIANGLES, elements, GL_UNSIGNED_SHORT, offset);
        }
    }

    private void instance(int attribute, int at) {
        glVertexAttrib4f(attribute, staging.get(at), staging.get(at + 1), staging.get(at + 2), staging.get(at + 3));
    }

    private static void meshAttributes() {
        int stride = GrishaMotorcycleMesh.STRIDE;
        glVertexAttribPointer(0, 3, GL_FLOAT, false, stride, 0);
        glVertexAttribPointer(1, 4, GL_BYTE, true, stride, 12);
        glVertexAttribPointer(2, 4, GL_UNSIGNED_BYTE, true, stride, 16);
        glEnableVertexAttribArray(0);
        glEnableVertexAttribArray(1);
        glEnableVertexAttribArray(2);
    }

    private static boolean visible(GrishaMotorcycles.Bike bike, float[] planes, float eyeX, float eyeZ) {
        float dx = bike.x - eyeX, dz = bike.z - eyeZ;
        return dx * dx + dz * dz <= RANGE * RANGE && Mesh.visible(planes,
                bike.x - 1.24f, bike.y - .04f, bike.z - 1.24f,
                bike.x + 1.24f, bike.y + (bike.running ? 1.84f : 1.20f), bike.z + 1.24f);
    }
}
