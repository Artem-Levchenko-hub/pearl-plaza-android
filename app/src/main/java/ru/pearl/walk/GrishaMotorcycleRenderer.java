package ru.pearl.walk;

import android.opengl.GLES30;
import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.FloatBuffer;

import static android.opengl.GLES20.*;

/** Both motorcycle models share instanced chassis and ambient-rider batches on GLES3. */
final class GrishaMotorcycleRenderer {
    private static final int MODELS = 2, GROUPS = MODELS * 2, FLOATS = 15;
    private static final int INSTANCE_STRIDE = FLOATS * Float.BYTES;
    private static final float RANGE = 112f;
    private final int[] buffers = new int[MODELS * 2 + 1], arrays = new int[MODELS];
    private final int[] shadow = new int[MODELS], body = new int[MODELS], rider = new int[MODELS];
    private final int[] first = new int[GROUPS], counts = new int[GROUPS];
    private int program, vp, day, eye, style, origin, movement, finish, surface;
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
        surface = glGetAttribLocation(program, "aSurface");
        glUseProgram(program);
        glUniform3f(glGetUniformLocation(program, "uBearing"), MotorcycleRig.BEARING_Y,
                MotorcycleRig.BEARING_Z, MotorcycleRig.RAKE);
        glUniform4f(glGetUniformLocation(program, "uWheels"), GrishaMotorcycles.FRONT_RADIUS,
                GrishaMotorcycles.FRONT_AXLE, GrishaMotorcycles.REAR_RADIUS, GrishaMotorcycles.REAR_AXLE);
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
                GLES30.glVertexAttribDivisor(surface, 1);
                glEnableVertexAttribArray(origin);
                glEnableVertexAttribArray(movement);
                glEnableVertexAttribArray(finish);
                glEnableVertexAttribArray(surface);
            }
        }
        if (instanced) GLES30.glBindVertexArray(0);
        glBindBuffer(GL_ARRAY_BUFFER, 0);
        glBindBuffer(GL_ELEMENT_ARRAY_BUFFER, 0);
    }

    void draw(Scene scene, GrishaMotorcycles motorcycles, float eyeX, float eyeY, float eyeZ, float[] lighting) {
        if (program == 0) return;

        RideSystem.Vehicle[] fleet = scene.rides.motorcycles;
        int capacity = (fleet.length + motorcycles.traffic.length) * FLOATS;
        if (staging == null || staging.capacity() < capacity)
            staging = ByteBuffer.allocateDirect(capacity * Float.BYTES).order(ByteOrder.nativeOrder()).asFloatBuffer();
        staging.clear();
        for (int group = 0; group < GROUPS; group++) {
            int model = group / 2;
            first[group] = staging.position() / FLOATS;
            if (group % 2 == 0) {
                for (RideSystem.Vehicle bike : fleet) {
                    boolean sport = bike.model == RideSystem.Model.SPORT_MOTORCYCLE;
                    if (!bike.placed || sport != (model == 1) ||
                            !visible(bike.x, bike.y, bike.z, 1.43f, scene.planes, eyeX, eyeZ)) continue;
                    boolean active = bike == scene.rides.active, onStand = !active && bike.groundSpeed() < .15f;
                    float lean = active ? MotorcycleRig.roll(bike) : onStand
                            ? .115f + .010f * (bike.id & 3) : bike.lean + bike.crossfall;
                    float steer = onStand ? -.15f - .027f * (bike.id & 3) : bike.steer;
                    put(bike.x, bike.y, bike.z, bike.heading, bike.spin, bike.rearSpin, lean, steer,
                            bike.paint, onStand ? 0f : 1f, bike.grade, bike.pitch, bike.brakeLight);
                }
                for (GrishaMotorcycles.Bike traffic : motorcycles.traffic) {
                    RideSystem.Vehicle bike = traffic.vehicle;
                    if (bike == null || !bike.placed || traffic.mounted() || traffic.variant != model ||
                            !visible(bike.x, bike.y, bike.z, 1.43f, scene.planes, eyeX, eyeZ)) continue;
                    put(bike.x, bike.y, bike.z, bike.heading, bike.spin, bike.rearSpin, bike.lean, bike.steer,
                            bike.paint, bike.drifting() ? 1f : 0f, bike.grade, bike.pitch, bike.brakeLight);
                }
            } else {
                for (GrishaMotorcycles.Bike bike : motorcycles.traffic) {
                    if (!bike.mounted() || bike.variant != model ||
                            !visible(bike.x, bike.y, bike.z, 1.84f, scene.planes, eyeX, eyeZ)) continue;
                    put(bike.x, bike.y, bike.z, bike.heading, bike.spin, bike.rearSpin, bike.lean, bike.steer,
                            bike.paint, 1f + bike.jacket, 0f, 0f, 0f);
                }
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
            glDisableVertexAttribArray(surface);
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
                glVertexAttribPointer(surface, 3, GL_FLOAT, false, INSTANCE_STRIDE, offset + 12 * Float.BYTES);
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

    private void put(float x, float y, float z, float heading, float spin, float rearSpin,
                     float lean, float steer, int paint, float running, float grade, float pitch, float brakeLight) {
        staging.put(x).put(y).put(z).put(heading).put(spin).put(rearSpin).put(lean).put(steer)
                .put(((paint >> 16) & 255) / 255f).put(((paint >> 8) & 255) / 255f).put((paint & 255) / 255f)
                .put(running).put(grade).put(pitch).put(brakeLight);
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
            glVertexAttrib3f(surface, staging.get(index + 12), staging.get(index + 13), staging.get(index + 14));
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

    private static boolean visible(float x, float y, float z, float height, float[] planes, float eyeX, float eyeZ) {
        float dx = x - eyeX, dz = z - eyeZ;
        return dx * dx + dz * dz <= RANGE * RANGE && Mesh.visible(planes,
                x - 1.35f, y - .32f, z - 1.35f, x + 1.35f, y + height, z + 1.35f);
    }
}
