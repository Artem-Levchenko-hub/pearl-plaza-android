package ru.pearl.walk;

import android.opengl.GLES30;
import java.io.DataInputStream;
import java.io.FileNotFoundException;
import java.io.IOException;
import java.io.InputStream;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;

import static android.opengl.GLES20.*;

/** The park sequence's one dog, in its own skinning bank and OpenGL resources. */
final class MarkDogRenderer {
    private static final String ASSET = "mark-dog.bin";
    private static final int STRIDE = 36, TEXTURE_UNIT = 2;
    private static final int IDLE = 0, WALK = 1, RUN = 2, LEAP = 3, GAME_CLIPS = 4;
    private static final float CARRY_PIVOT_Y = .67f;
    private static final String[] ATTRIBUTES = {"aPos", "aNormal", "aUv", "aJoints", "aColor", "aWeights"};
    private static final int[] SIZES = {3, 3, 2, 4, 4, 4};
    private static final int[] TYPES = {GL_FLOAT, GL_BYTE, GL_FLOAT, GL_UNSIGNED_BYTE, GL_UNSIGNED_BYTE, GL_UNSIGNED_BYTE};
    private static final boolean[] NORMALIZED = {false, true, false, false, true, true};
    private static final int[] OFFSETS = {0, 12, 16, 28, 24, 32};

    private final int[] buffers = new int[2], vao = new int[1], attributes = new int[ATTRIBUTES.length];
    private int program, texture, count, rows;
    private int vp, at, yaw, scale, bones, sun, eye, light;
    private Clip[] clips;
    private float[] pose, walk, run;

    boolean available() { return program != 0; }

    void load(Scene scene, boolean useVao, int bodyTexture) throws Exception {
        program = texture = buffers[0] = buffers[1] = vao[0] = 0;
        clips = null;
        pose = walk = run = null;
        InputStream stream;
        try {
            stream = scene.context.getAssets().open(ASSET);
        } catch (FileNotFoundException assetMissing) {
            return;
        }
        try {
            Bank bank = Bank.read(stream);
            clips = bank.clips;
            rows = bank.boneCount * 3;
            count = bank.indices.remaining() / Short.BYTES;
            pose = new float[rows * 4];
            walk = new float[pose.length];
            run = new float[pose.length];
            program = scene.link("#define MARK_BONE_ROWS " + rows + "\n" + World.text(scene.context, "mark-dog.vert"),
                                 World.text(scene.context, "mark-dog.frag"));
            for (int i = 0; i < attributes.length; i++) attributes[i] = glGetAttribLocation(program, ATTRIBUTES[i]);
            vp = glGetUniformLocation(program, "uVP");
            at = glGetUniformLocation(program, "uAt");
            yaw = glGetUniformLocation(program, "uYaw");
            scale = glGetUniformLocation(program, "uScale");
            bones = glGetUniformLocation(program, "uBones[0]");
            sun = glGetUniformLocation(program, "uSun");
            eye = glGetUniformLocation(program, "uEye");
            light = glGetUniformLocation(program, "uLight");
            glGenBuffers(2, buffers, 0);
            if (useVao) {
                GLES30.glGenVertexArrays(1, vao, 0);
                GLES30.glBindVertexArray(vao[0]);
            }
            bindBuffers();
            glBufferData(GL_ARRAY_BUFFER, bank.vertices.remaining(), bank.vertices, GL_STATIC_DRAW);
            glBufferData(GL_ELEMENT_ARRAY_BUFFER, bank.indices.remaining(), bank.indices, GL_STATIC_DRAW);
            if (useVao) {
                bindAttributes();
                GLES30.glBindVertexArray(0);
            }
            glBindBuffer(GL_ARRAY_BUFFER, 0);
            glBindBuffer(GL_ELEMENT_ARRAY_BUFFER, 0);
            try {
                texture = scene.texture("mark-dog.webp", TEXTURE_UNIT, false);
            } finally {
                glActiveTexture(GL_TEXTURE0 + TEXTURE_UNIT);
                glBindTexture(GL_TEXTURE_2D, bodyTexture);
            }
            glUseProgram(program);
            glUniform1i(glGetUniformLocation(program, "uDogAtlas"), TEXTURE_UNIT);
        } catch (Exception failure) {
            release();
            throw failure;
        }
    }

    void release() {
        if (vao[0] != 0) GLES30.glDeleteVertexArrays(1, vao, 0);
        if (buffers[0] != 0 || buffers[1] != 0) glDeleteBuffers(2, buffers, 0);
        if (texture != 0) glDeleteTextures(1, new int[]{texture}, 0);
        if (program != 0) glDeleteProgram(program);
        program = texture = buffers[0] = buffers[1] = vao[0] = 0;
        clips = null;
        pose = walk = run = null;
    }

    void draw(Scene scene, NpcSystem.Actor actor, float eyeX, float eyeY, float eyeZ,
              float[] lighting, int bodyTexture) {
        if (!available()) return;
        updatePose(actor);
        drawPose(scene, actor.x, actor.y, actor.z, actor.heading, actor.storyDogScale,
                 eyeX, eyeY, eyeZ, lighting, bodyTexture);
    }

    void drawStory(Scene scene, int clip, float[] sample, float eyeX, float eyeY, float eyeZ,
                   float[] lighting, int bodyTexture) {
        if (!available()) return;
        float seconds = sample[4], weight = sample[5];
        int availableClip = clip < clips.length ? clip : IDLE;
        Clip animation = clips[availableClip];
        boolean loop = availableClip != LEAP && availableClip != BirthdayStageData.DOG_BRACE;
        animation.sample(seconds / animation.duration, pose, loop);
        if (weight < 1f) {
            clips[IDLE].sample(seconds / clips[IDLE].duration, walk);
            for (int i = 0; i < pose.length; i++) pose[i] = walk[i] + weight * (pose[i] - walk[i]);
        }
        turnStoryHead(sample[6], sample[7]);
        drawPose(scene, sample[0], sample[1], sample[2], sample[3], 1f,
                 eyeX, eyeY, eyeZ, lighting, bodyTexture);
    }

    private void drawPose(Scene scene, float x, float y, float z, float heading, float size,
                          float eyeX, float eyeY, float eyeZ, float[] lighting, int bodyTexture) {
        glUseProgram(program);
        glUniformMatrix4fv(vp, 1, false, scene.vp, 0);
        glUniform3f(at, x, y, z);
        glUniform2f(yaw, (float) Math.cos(heading), (float) Math.sin(heading));
        glUniform1f(scale, size);
        glUniform3f(sun, lighting[2], .92f, lighting[3]);
        glUniform3f(eye, eyeX, eyeY, eyeZ);
        float night = lighting[0], dusk = lighting[1];
        glUniform3f(light, .98f - .55f * night + .07f * dusk,
                    .99f - .48f * night - .05f * dusk, 1f - .35f * night - .10f * dusk);
        glUniform4fv(bones, rows, pose, 0);
        glActiveTexture(GL_TEXTURE0 + TEXTURE_UNIT);
        glBindTexture(GL_TEXTURE_2D, texture);
        if (vao[0] != 0) GLES30.glBindVertexArray(vao[0]);
        else {
            bindBuffers();
            bindAttributes();
        }
        glDrawElements(GL_TRIANGLES, count, GL_UNSIGNED_SHORT, 0);
        if (vao[0] != 0) GLES30.glBindVertexArray(0);
        else {
            for (int attribute : attributes) glDisableVertexAttribArray(attribute);
            glBindBuffer(GL_ARRAY_BUFFER, 0);
            glBindBuffer(GL_ELEMENT_ARRAY_BUFFER, 0);
        }
        glBindTexture(GL_TEXTURE_2D, bodyTexture);
    }

    private void turnStoryHead(float yaw, float pitch) {
        float cosYaw = (float) Math.cos(yaw), sinYaw = (float) Math.sin(yaw);
        float cosPitch = (float) Math.cos(pitch), sinPitch = (float) Math.sin(pitch);
        // The baked human head is the last bone. Rotate around its rest pivot.
        for (int i = (rows - 3) * 4; i < rows * 4; i += 4) {
            float x = pose[i], y = pose[i + 1], z = pose[i + 2];
            float forward = -x * sinYaw + z * cosYaw;
            pose[i] = x * cosYaw + z * sinYaw;
            pose[i + 1] = y * cosPitch + forward * sinPitch;
            pose[i + 2] = -y * sinPitch + forward * cosPitch;
            pose[i + 3] += .925f * (y - pose[i + 1]) - .615f * (z - pose[i + 2]);
        }
    }

    private void updatePose(NpcSystem.Actor actor) {
        Clip idle = clips[IDLE];
        idle.sample(actor.elapsed / idle.duration, pose);
        if (actor.swing > 0f) {
            clips[WALK].sample(actor.phase, walk);
            clips[RUN].sample(actor.phase, run);
            for (int i = 0; i < pose.length; i++) {
                float movement = walk[i] + actor.running * (run[i] - walk[i]);
                pose[i] += actor.swing * (movement - pose[i]);
            }
        }
        if (actor.storyDogAir > 0f) {
            // The lift frame of the lunge already has the forelegs tucked.
            clips[LEAP].sample(.27f, run);
            for (int i = 0; i < pose.length; i++) pose[i] += actor.storyDogAir * (run[i] - pose[i]);
        }
        if (actor.storyDogCarry > 0f) {
            float sway = (float) Math.sin(actor.elapsed * Math.PI);
            idle.sample(actor.elapsed / idle.duration, walk);
            clips[WALK].sample(.30f + .12f * sway, run);
            for (int i = 0; i < pose.length; i++) {
                float dangle = walk[i] + .36f * (run[i] - walk[i]);
                pose[i] += actor.storyDogCarry * (dangle - pose[i]);
            }
            tiltCarryPose((.52f + .052f * sway) * actor.storyDogCarry,
                    (.16f - .042f * sway) * actor.storyDogCarry);
        }
    }

    private void tiltCarryPose(float roll, float pitch) {
        float cr = (float) Math.cos(roll), sr = (float) Math.sin(roll);
        float cp = (float) Math.cos(pitch), sp = (float) Math.sin(pitch);
        // Rotate the skinned dog around his ribs, including each bone's translation.
        for (int bone = 0; bone < pose.length; bone += 12) {
            pose[bone + 7] -= CARRY_PIVOT_Y;
            for (int i = bone; i < bone + 4; i++) {
                float x = pose[i], y = pose[i + 4], z = pose[i + 8];
                float pitchedY = cp * y - sp * z;
                pose[i] = cr * x - sr * pitchedY;
                pose[i + 4] = sr * x + cr * pitchedY;
                pose[i + 8] = sp * y + cp * z;
            }
            pose[bone + 7] += CARRY_PIVOT_Y;
        }
    }

    private void bindBuffers() {
        glBindBuffer(GL_ARRAY_BUFFER, buffers[0]);
        glBindBuffer(GL_ELEMENT_ARRAY_BUFFER, buffers[1]);
    }

    private void bindAttributes() {
        for (int i = 0; i < attributes.length; i++) {
            glEnableVertexAttribArray(attributes[i]);
            glVertexAttribPointer(attributes[i], SIZES[i], TYPES[i], NORMALIZED[i], STRIDE, OFFSETS[i]);
        }
    }

    static final class Clip {
        final float duration;
        final int frames;
        final float[] transforms;

        Clip(float duration, int frames, float[] transforms) {
            this.duration = duration;
            this.frames = frames;
            this.transforms = transforms;
        }

        void sample(float cycle, float[] output) {
            sample(cycle, output, true);
        }

        private void sample(float cycle, float[] output, boolean loop) {
            float phase = loop ? cycle - (float) Math.floor(cycle) : Math.max(0f, Math.min(1f, cycle));
            float frame = phase * (frames - 1);
            int before = Math.min(frames - 2, (int) frame);
            float blend = frame - before;
            int first = before * output.length, after = first + output.length;
            for (int i = 0; i < output.length; i++) {
                float start = transforms[first + i];
                output[i] = start + blend * (transforms[after + i] - start);
            }
        }
    }

    static final class Bank {
        final ByteBuffer vertices, indices;
        final Clip[] clips;
        final int boneCount;

        Bank(ByteBuffer vertices, ByteBuffer indices, int boneCount, Clip[] clips) {
            this.vertices = vertices;
            this.indices = indices;
            this.boneCount = boneCount;
            this.clips = clips;
        }

        static Bank read(InputStream stream) throws IOException {
            try (DataInputStream input = new DataInputStream(stream)) {
                if (input.readInt() != 0x4d444731) throw new IOException("Invalid Mark Dog mesh magic");
                int vertices = littleInt(input), indices = littleInt(input);
                int bodyVertices = littleInt(input), bodyIndices = littleInt(input);
                int bones = littleInt(input), count = littleInt(input);
                if (vertices <= 0 || vertices > 65535 || indices <= 0 || indices > 95000 || indices % 3 != 0
                        || bodyVertices <= 0 || bodyVertices >= vertices || bodyIndices <= 0 || bodyIndices >= indices
                        || bones <= 0 || bones > 40 || count < GAME_CLIPS || count > BirthdayStageData.DOG_BRACE + 1)
                    throw new IOException("Invalid Mark Dog mesh counts");
                ByteBuffer vertexBuffer = readDirect(input, vertices * STRIDE);
                ByteBuffer indexBuffer = readDirect(input, indices * Short.BYTES);
                for (int i = 0; i < indices; i++) {
                    if ((indexBuffer.getShort(i * Short.BYTES) & 65535) >= vertices)
                        throw new IOException("Invalid Mark Dog mesh index");
                }
                Clip[] clips = new Clip[count];
                for (int i = 0; i < count; i++) {
                    int frames = littleInt(input);
                    float duration = Float.intBitsToFloat(littleInt(input));
                    if (frames < 2 || frames > 241 || !(duration > 0f && duration <= 10f))
                        throw new IOException("Invalid Mark Dog clip sample count");
                    float[] keyframes = new float[frames * bones * 12];
                    for (int j = 0; j < keyframes.length; j++) {
                        float value = Float.intBitsToFloat(littleInt(input));
                        if (!Float.isFinite(value)) throw new IOException("Invalid Mark Dog clip transform");
                        keyframes[j] = value;
                    }
                    clips[i] = new Clip(duration, frames, keyframes);
                }
                if (input.read() != -1) throw new IOException("Unexpected bytes in Mark Dog bank");
                return new Bank(vertexBuffer, indexBuffer, bones, clips);
            }
        }

        private static int littleInt(DataInputStream input) throws IOException {
            return Integer.reverseBytes(input.readInt());
        }

        private static ByteBuffer readDirect(DataInputStream input, int length) throws IOException {
            byte[] bytes = new byte[length];
            input.readFully(bytes);
            ByteBuffer buffer = ByteBuffer.allocateDirect(length).order(ByteOrder.LITTLE_ENDIAN);
            buffer.put(bytes).flip();
            return buffer;
        }
    }
}
