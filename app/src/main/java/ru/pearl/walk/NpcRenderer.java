package ru.pearl.walk;

import android.opengl.GLES30;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;

import static android.opengl.GLES20.*;

/** Two original articulated meshes in shared static buffers. One opaque draw per visible NPC. */
final class NpcRenderer {
    private static final int STRIDE = 20;
    private static final float HIP = .875f, KNEE = .485f, ANKLE = .112f;
    private static final float SHOULDER = 1.395f, ELBOW = 1.112f;
    private static final float TOE_REACH = .170f;
    private static final float PI = (float) Math.PI;
    private static final int TORSO = 0, LEFT_THIGH = 1, RIGHT_THIGH = 4, LEFT_ARM = 7, RIGHT_ARM = 9, HEAD = 11;
    private static final int COAT = 0, TROUSERS = 1, SKIN = 2, HAIR = 3, PAINT = 4, EYES = 5;
    private static final int WHITE = 0xffffff;

    private static final Style[] HUMANS = {
        new Style(0x3f728a, 0x364354, 0xb9856f, 0x322c27, 1.00f, 1.00f),
        new Style(0xa76c55, 0x373e46, 0xd6a78f, 0x5d4034, .95f, .91f),
        new Style(0x667c58, 0x494944, 0x815d4e, 0x302e2c, 1.04f, 1.02f),
        new Style(0x77657d, 0x3c4b55, 0xc39579, 0x3a2d2a, .98f, .92f),
        new Style(0xb09668, 0x52504c, 0xc6a597, 0x535251, 1.02f, 1.05f),
        new Style(0x68848a, 0x4b4648, 0x9a7264, 0x463933, .96f, .94f)
    };
    private static final Style[] ZOMBIES = {
        new Style(0x606a52, 0x51574b, 0x92afa0, 0x323e39, 1.00f, 1.00f),
        new Style(0x6e5c49, 0x474d55, 0x7c9793, 0x4a4938, 1.04f, .95f),
        new Style(0x495a63, 0x585b4b, 0x9eaaa0, 0x343c3b, .97f, 1.02f)
    };

    private static final class Style {
        final float[] palette = new float[12];
        final float height, width;

        Style(int coat, int trousers, int skin, int hair, float height, float width) {
            int[] colors = { coat, trousers, skin, hair };
            for (int i = 0; i < colors.length; i++) {
                palette[3 * i] = (colors[i] >> 16 & 255) / 255f;
                palette[3 * i + 1] = (colors[i] >> 8 & 255) / 255f;
                palette[3 * i + 2] = (colors[i] & 255) / 255f;
            }
            this.height = height;
            this.width = width;
        }
    }

    private final int[] buffers = new int[2], vao = new int[1];
    private final float[] pose = new float[32];
    private int program, matrix, poseUniform, paletteUniform, lightingUniform, sunUniform, eyeUniform;
    private int humanIndices, zombieIndices;

    /** Recreates handles in the current context, including after GLSurfaceView context loss. */
    void load(Scene scene, boolean useVao) {
        program = buffers[0] = buffers[1] = vao[0] = 0;
        try {
            MeshData mesh = new MeshData();
            humanIndices = mesh.humanIndices;
            zombieIndices = mesh.zombieIndices;
            program = scene.link(VERTEX, FRAGMENT);
            matrix = glGetUniformLocation(program, "uVP");
            poseUniform = glGetUniformLocation(program, "uPose[0]");
            paletteUniform = glGetUniformLocation(program, "uPalette[0]");
            lightingUniform = glGetUniformLocation(program, "uLighting");
            sunUniform = glGetUniformLocation(program, "uSun");
            eyeUniform = glGetUniformLocation(program, "uEye");
            glGenBuffers(2, buffers, 0);
            if (useVao) {
                GLES30.glGenVertexArrays(1, vao, 0);
                GLES30.glBindVertexArray(vao[0]);
            }
            bindBuffers();
            glBufferData(GL_ARRAY_BUFFER, mesh.vertices.remaining(), mesh.vertices, GL_STATIC_DRAW);
            glBufferData(GL_ELEMENT_ARRAY_BUFFER, mesh.indices.remaining(), mesh.indices, GL_STATIC_DRAW);
            if (useVao) {
                attributes();
                GLES30.glBindVertexArray(0);
            } else glBindBuffer(GL_ELEMENT_ARRAY_BUFFER, 0);
            glBindBuffer(GL_ARRAY_BUFFER, 0);
        } catch (RuntimeException failure) {
            release();
            throw failure;
        }
    }

    /** Call only on the owning GL context if the renderer is discarded before context loss. */
    void release() {
        if (vao[0] != 0) GLES30.glDeleteVertexArrays(1, vao, 0);
        if (buffers[0] != 0 || buffers[1] != 0) glDeleteBuffers(2, buffers, 0);
        if (program != 0) glDeleteProgram(program);
        program = buffers[0] = buffers[1] = vao[0] = 0;
    }

    private void bindBuffers() {
        glBindBuffer(GL_ARRAY_BUFFER, buffers[0]);
        glBindBuffer(GL_ELEMENT_ARRAY_BUFFER, buffers[1]);
    }

    private static void attributes() {
        glEnableVertexAttribArray(0);
        glEnableVertexAttribArray(1);
        glEnableVertexAttribArray(2);
        glVertexAttribPointer(0, 3, GL_FLOAT, false, STRIDE, 0);
        glVertexAttribPointer(1, 4, GL_BYTE, true, STRIDE, 12);
        glVertexAttribPointer(2, 4, GL_UNSIGNED_BYTE, true, STRIDE, 16);
    }

    /** lighting is DayCycle's [night, twilight, sunX, sunZ]. */
    void draw(Scene scene, NpcSystem npcs, float eyeX, float eyeY, float eyeZ, float[] lighting) {
        if (program == 0) return;
        int lightingZone = -1;
        for (int slot = 0; slot < NpcSystem.CAPACITY; slot++) {
            NpcSystem.Actor a = npcs.actorAt(slot);
            if (a == null || !visible(a, scene.planes, eyeX, eyeZ)) continue;
            if (lightingZone < 0) {
                glUseProgram(program);
                glUniformMatrix4fv(matrix, 1, false, scene.vp, 0);
                glUniform3f(sunUniform, lighting[2], .92f, lighting[3]);
                glUniform3f(eyeUniform, eyeX, eyeY, eyeZ);
                if (vao[0] != 0) GLES30.glBindVertexArray(vao[0]);
                else {
                    bindBuffers();
                    attributes();
                }
            }
            boolean indoors = scene.world.interiorAt(a.x, a.z);
            int zone = indoors ? 1 : 0;
            if (zone != lightingZone) {
                float night = lighting[0], twilight = lighting[1];
                if (indoors) {
                    glUniform3f(lightingUniform, .99f - .03f * night, .95f - .06f * night, .88f - .11f * night);
                } else {
                    glUniform3f(lightingUniform, (1f - .69f * night) * (1f + .16f * twilight),
                               (1f - .62f * night) * (1f - .08f * twilight),
                               (1f - .46f * night) * (1f - .17f * twilight));
                }
                lightingZone = zone;
            }
            boolean zombie = a.kind == NpcSystem.Kind.ZOMBIE;
            Style[] styles = zombie ? ZOMBIES : HUMANS;
            int index = a.appearance % styles.length;
            Style style = styles[index < 0 ? index + styles.length : index];
            setPose(a, zombie, style.height, style.width);
            glUniform4fv(poseUniform, 8, pose, 0);
            glUniform3fv(paletteUniform, 4, style.palette, 0);
            glDrawElements(GL_TRIANGLES, zombie ? zombieIndices : humanIndices, GL_UNSIGNED_SHORT,
                           zombie ? humanIndices * 2 : 0);
        }
        if (lightingZone < 0) return;
        if (vao[0] != 0) GLES30.glBindVertexArray(0);
        else {
            glDisableVertexAttribArray(0);
            glDisableVertexAttribArray(1);
            glDisableVertexAttribArray(2);
            glBindBuffer(GL_ARRAY_BUFFER, 0);
            glBindBuffer(GL_ELEMENT_ARRAY_BUFFER, 0);
        }
    }

    private static boolean visible(NpcSystem.Actor a, float[] planes, float eyeX, float eyeZ) {
        float dx = a.x - eyeX, dz = a.z - eyeZ;
        if (dx * dx + dz * dz > 64f * 64f) return false;
        float radius = a.fall > 0f ? 2.1f : a.attackPose == 0f ? .79f : 1.08f;
        for (int i = 0; i < 24; i += 4) {
            float x = planes[i], y = planes[i + 1], z = planes[i + 2];
            float center = x * a.x + y * (a.y + .90f) + z * a.z + planes[i + 3];
            if (center + radius * (Math.abs(x) + Math.abs(z)) + 1.07f * Math.abs(y) < 0f) return false;
        }
        return true;
    }

    private void setPose(NpcSystem.Actor a, boolean zombie, float height, float width) {
        float swing = a.swing * (1f - a.fall);
        float wave = (float) Math.cos(a.phase * 2f * PI);
        float bob = (float) Math.cos(a.phase * 4f * PI);
        float run = a.running;
        float drawBack = Math.max(0f, -a.attackPose);
        float extension = Math.max(0f, a.attackPose);
        float drop = swing * (.061f + (.011f + .016f * run) * bob) + .27f * a.kneel
                + .09f * drawBack + .05f * extension;
        pose[0] = a.x;
        pose[1] = a.y;
        pose[2] = a.z;
        pose[3] = (float) Math.cos(a.heading);
        pose[4] = (float) Math.sin(a.heading);
        pose[5] = drop;
        float breathing = .018f * (float) Math.sin(a.elapsed * .6f * PI);
        float lean = zombie ? -.12f - .17f * a.aggression + .36f * a.recoil - .20f * drawBack + .51f * extension
                : -.02f - .045f * swing - .13f * run + .23f * a.startle - .08f * a.guard;
        rotation(6, (lean + breathing) * (1f - a.fall));
        float stance = zombie ? .52f : .55f - .075f * run;
        // NpcSystem advances the phase by actual travel divided by this cycle length.
        float cycleDistance = zombie ? 1.18f + .15f * (a.appearance & 3) : 1.19f + .45f * run;
        float halfTravel = .5f * stance * cycleDistance / width;
        // Keep the shoe inside the forward clearance probed by NpcSystem.
        float clearReach = (zombie ? .455f : .55f) / width - TOE_REACH;
        float fullReach = Math.min(.285f + .095f * run, clearReach);
        float envelope = (.115f + a.stepClearance * (fullReach - .115f)) * swing;
        float vertical = HIP - drop - ANKLE;
        float length = HIP - ANKLE;
        float legReach = (float) Math.sqrt(Math.max(0f, length * length - vertical * vertical));
        float reach = Math.min(halfTravel, Math.min(envelope, legReach));
        leg(8, a.phase, stance, drop, halfTravel, reach, swing * (zombie ? .090f : .116f + .09f * run));
        leg(12, a.phase < .5f ? a.phase + .5f : a.phase - .5f, stance, drop, halfTravel, reach,
                swing * (zombie ? .14f : .116f + .09f * run));

        float armSwing = wave * swing * (zombie ? .18f : .43f + .14f * run);
        float left = zombie ? .31f + a.aggression * 1.08f - armSwing : -.04f - armSwing + .48f * a.startle;
        float right = zombie ? .45f + a.aggression * .79f + armSwing : -.04f + armSwing + .61f * a.startle;
        float elbow = zombie ? .27f + a.recoil * .35f + .31f * drawBack - .19f * extension
                : .18f + .53f * a.guard;
        left += -.74f * drawBack + .10f * extension;
        right += -1.56f * drawBack + .31f * extension;
        rotation(16, left);
        rotation(18, left + elbow + Math.max(0f, left * .14f));
        rotation(20, right);
        rotation(22, right + elbow + Math.max(0f, right * .14f));
        pose[24] = a.impactX;
        pose[25] = a.impactZ;
        rotation(26, a.fall * NpcSystem.FALL_ANGLE);
        pose[28] = width;
        pose[29] = height;
        rotation(30, a.lookYaw);
    }

    private void rotation(int at, float angle) {
        pose[at] = (float) Math.cos(angle);
        pose[at + 1] = (float) Math.sin(angle);
    }

    private void leg(int at, float phase, float stance, float drop, float halfTravel, float reach, float lift) {
        float ankleY = ANKLE;
        float forward;
        if (phase < stance) {
            forward = plantedForward(1f - 2f * phase / stance, halfTravel, reach);
        } else {
            float t = (phase - stance) / (1f - stance);
            forward = reach * (-1f + 2f * t * t * (3f - 2f * t));
            ankleY += lift * (float) Math.sin(PI * t);
        }
        float vertical = HIP - drop - ankleY;
        float thigh = HIP - KNEE, shin = KNEE - ANKLE;
        float distance = Math.min((float) Math.hypot(forward, vertical), thigh + shin);
        float axis = (float) Math.atan2(forward, vertical);
        float thighBend = angleBetween(thigh, distance, shin);
        float shinBend = angleBetween(shin, distance, thigh);
        rotation(at, axis + thighBend);
        rotation(at + 2, axis - shinBend);
    }

    private static float plantedForward(float position, float halfTravel, float reach) {
        // Match ground travel around midstance. Leave the original stroke at both ends.
        float taper = Math.max(0f, Math.min(1f, (.68f - Math.abs(position)) / .28f));
        float limit = .14f * reach;
        float correction = Math.max(-limit, Math.min(limit, position * (halfTravel - reach)));
        return position * reach + correction * taper * taper * (3f - 2f * taper);
    }

    private static float angleBetween(float a, float b, float opposite) {
        float cosine = (a * a + b * b - opposite * opposite) / (2f * a * b);
        return (float) Math.acos(Math.max(-1f, Math.min(1f, cosine)));
    }

    private static final class MeshData {
        final ByteBuffer vertices = ByteBuffer.allocateDirect(81_920).order(ByteOrder.nativeOrder());
        final ByteBuffer indices = ByteBuffer.allocateDirect(24_576).order(ByteOrder.nativeOrder());
        final int humanIndices, zombieIndices;

        MeshData() {
            person(false);
            humanIndices = indices.position() / 2;
            person(true);
            zombieIndices = indices.position() / 2 - humanIndices;
            vertices.flip();
            indices.flip();
        }

        private void person(boolean zombie) {
            profile(TORSO, TROUSERS, WHITE, 8, 0f,
                    .79f,.007f,.116f,.064f, .86f,.01f,.158f,.085f, .98f,.005f,.137f,.09f);
            profile(TORSO, COAT, WHITE, 10, 0f,
                    .9f,.004f,.165f,.111f, 1.02f,.007f,.159f,.105f, 1.20f,-.008f,.176f,.114f,
                    1.37f,-.004f,.196f,.108f, 1.439f,.004f,.147f,.074f, 1.46f,.005f,.082f,.062f);
            profile(TORSO, COAT, 0xc4cbd0, 8, 0f,
                    1.422f,.003f,.082f,.067f, 1.474f,.003f,.066f,.062f);
            profile(TORSO, SKIN, WHITE, 6, 0f,
                    1.449f,0f,.052f,.046f, 1.531f,-.01f,.052f,.052f);
            int zipper = zombie ? 0x9b8b65 : 0x95a2a3;
            strip(TORSO, PAINT, zipper, 0f,.931f,-.101f,0f,1.02f,-.096f,.005f);
            strip(TORSO, PAINT, zipper, 0f,1.02f,-.096f,0f,1.2f,-.120f,.005f);
            strip(TORSO, PAINT, zipper, 0f,1.2f,-.120f,0f,1.37f,-.110f,.005f);
            strip(TORSO, PAINT, zipper, 0f,1.37f,-.110f,0f,1.436f,-.073f,.005f);
            for (int side = -1; side <= 1; side += 2) {
                strip(TORSO, COAT, 0xc4cad1, side*.052f,1.122f,-.117f,side*.122f,1.075f,-.084f,.011f);
                int thigh = side < 0 ? LEFT_THIGH : RIGHT_THIGH;
                int arm = side < 0 ? LEFT_ARM : RIGHT_ARM;
                float x = side * .089f, ax = side * .196f;
                profile(thigh, TROUSERS, WHITE, 6, x,
                        .447f,-.002f,.056f,.051f, .57f,.005f,.067f,.063f, .73f,.012f,.083f,.073f,
                        .897f,.008f,.079f,.079f);
                profile(thigh+1, TROUSERS, 0xe8eaf0, 6, x,
                        .099f,0f,.041f,.042f, .24f,.004f,.049f,.051f, .40f,.005f,.059f,.059f, .522f,-.004f,.055f,.053f);
                profile(thigh+2, PAINT, 0x353a3e, 6, x,
                        .009f,-.039f,.066f,.128f, .044f,-.040f,.068f,.13f,
                        .087f,-.041f,.064f,.116f, .126f,-.012f,.051f,.07f);
                profile(thigh+2, PAINT, zombie ? 0x5b594f : 0x778187, 6, x,
                        .010f,-.039f,.067f,.129f, .025f,-.039f,.069f,.132f);

                profile(arm, COAT, WHITE, 6, ax,
                        1.079f,0f,.049f,.049f, 1.205f,0f,.062f,.061f,
                        1.348f,.005f,.073f,.073f, 1.415f,.006f,.064f,.062f);
                boolean torn = zombie && side < 0;
                profile(arm+1, torn ? SKIN : COAT, torn ? 0xd8e0dc : WHITE, 6, ax,
                        .914f,0f,.035f,.036f, 1.041f,.004f,.046f,.049f, 1.152f,.001f,.05f,.052f);
                if (!torn) profile(arm+1, COAT, 0xafb6bd, 6, ax,
                        .91f,0f,.037f,.04f, .946f,0f,.038f,.042f);
                profile(arm+1, SKIN, WHITE, 6, ax,
                        .803f,-.007f,.022f,.026f, .835f,-.007f,.037f,.029f,
                        .886f,-.002f,.036f,.029f, .924f,0f,.029f,.027f);
            }

            profile(HEAD, SKIN, WHITE, 12, 0f,
                    1.488f,-.020f,.034f,.042f, 1.534f,-.013f,.066f,.074f,
                    1.576f,-.017f,.087f,.076f, 1.635f,-.007f,.093f,.089f,
                    1.692f, .002f,.087f,.089f, 1.746f,.011f,.055f,.064f, 1.765f,.01f,.021f,.023f);
            profile(HEAD, HAIR, WHITE, 12, 0f,
                    zombie ? 1.665f : 1.647f,.016f,.094f,.090f, 1.696f,.016f,.094f,.108f,
                    1.748f,.016f,.067f,.073f, 1.778f,.013f,.021f,.023f);
            profile(HEAD, SKIN, 0xedddd3, 5, 0f,
                    1.554f,-.091f,.012f,.011f, 1.577f,-.100f,.018f,.021f, 1.616f,-.091f,.010f,.013f);
            strip(HEAD, PAINT, zombie ? 0x53625c : 0x855c52, -.023f,1.543f,-.0895f,.022f,1.544f,-.0895f,.007f);
            for (int side = -1; side <= 1; side += 2) {
                profile(HEAD, SKIN, 0xe6dbd2, 5, side*.086f,
                        1.57f,-.002f,.008f,.018f, 1.599f,.003f,.018f,.023f, 1.632f,.002f,.013f,.018f);
                float x = side * .038f;
                int eye = zombie ? 0x80c9aa : 0x554941;
                profile(HEAD, zombie ? EYES : PAINT, eye, 4, x,
                        1.604f,-.087f,.010f,.006f, 1.614f,-.092f,.018f,.008f, 1.622f,-.087f,.013f,.004f);
                strip(HEAD, zombie ? SKIN : HAIR, zombie ? 0x9ba4a0 : 0xa9a6a0,
                        x-.018f,1.631f,-.092f,x+.018f,1.635f,-.090f,.008f);
            }
        }

        /** Rings list their y, center z, x radius and z radius from sole to crown. */
        private void profile(int part, int material, int color, int sides, float centerX, float... rings) {
            int count = rings.length / 4;
            int base = vertexCount();
            for (int r = 0; r < count; r++) {
                int k = r * 4, below = Math.max(0, k - 4), above = Math.min(rings.length - 4, k + 4);
                float dy = rings[above] - rings[below];
                for (int s = 0; s < sides; s++) {
                    double angle = 2.0 * Math.PI * s / sides;
                    float c = (float) Math.cos(angle), sin = (float) Math.sin(angle);
                    float nx = rings[k+3] * c, nz = rings[k+2] * sin;
                    float ny = -(nx * (rings[above+2] - rings[below+2]) * c
                            + nz * (rings[above+1] - rings[below+1] + (rings[above+3] - rings[below+3]) * sin)) / dy;
                    float scale = 1f / (float) Math.sqrt(nx * nx + ny * ny + nz * nz);
                    vertex(centerX + rings[k+2] * c, rings[k], rings[k+1] + rings[k+3] * sin,
                           nx * scale, ny * scale, nz * scale, part, material, color);
                }
            }
            for (int r = 0; r < count - 1; r++) {
                int lower = base + r * sides, upper = lower + sides;
                for (int s = 0; s < sides; s++) {
                    int next = (s + 1) % sides;
                    triangle(lower + s, upper + s, upper + next);
                    triangle(lower + s, upper + next, lower + next);
                }
            }
            cap(base, sides, centerX, rings[0], rings[1], -1f, part, material, color);
            int last = (count - 1) * 4;
            cap(base + (count - 1) * sides, sides, centerX, rings[last], rings[last+1], 1f, part, material, color);
        }

        private void strip(int part, int material, int color, float x, float y, float z,
                           float tx, float ty, float tz, float width) {
            float scale = width * .5f / (float) Math.hypot(tx - x, ty - y);
            float rx = (ty - y) * scale, ry = (x - tx) * scale;
            int base = vertexCount();
            vertex(x-rx, y-ry, z, 0f,0f,-1f, part, material, color);
            vertex(tx-rx,ty-ry,tz, 0f,0f,-1f, part, material, color);
            vertex(tx+rx,ty+ry,tz, 0f,0f,-1f, part, material, color);
            vertex(x+rx, y+ry, z, 0f,0f,-1f, part, material, color);
            triangle(base, base + 1, base + 2);
            triangle(base, base + 2, base + 3);
        }

        private void cap(int ring, int sides, float x, float y, float z, float up, int part, int material, int color) {
            int center = vertexCount();
            vertex(x, y, z, 0f, up, 0f, part, material, color);
            for (int s = 0; s < sides; s++) {
                int at = (ring + s) * STRIDE;
                vertex(vertices.getFloat(at), y, vertices.getFloat(at + 8), 0f, up, 0f, part, material, color);
                int edge = center + 1 + s, next = center + 1 + (s + 1) % sides;
                if (up > 0f) triangle(center, next, edge);
                else triangle(center, edge, next);
            }
        }

        private int vertexCount() { return vertices.position() / STRIDE; }

        private void triangle(int a, int b, int c) {
            indices.putShort((short) a).putShort((short) b).putShort((short) c);
        }

        private void vertex(float x, float y, float z, float nx, float ny, float nz, int part, int material, int color) {
            vertices.putFloat(x).putFloat(y).putFloat(z);
            vertices.put((byte) Math.round(nx * 127f)).put((byte) Math.round(ny * 127f))
                    .put((byte) Math.round(nz * 127f)).put((byte) part);
            vertices.put((byte) (color >> 16)).put((byte) (color >> 8)).put((byte) color).put((byte) material);
        }
    }

    private static final String VERTEX =
            "attribute vec3 aPos;attribute vec4 aUv,aColor;\n" +
            "uniform mat4 uVP;uniform vec4 uPose[8];uniform vec3 uPalette[4],uLighting,uSun,uEye;\n" +
            "varying lowp vec3 vPaint;\n" +
            "const float hip=" + HIP + ",knee=" + KNEE + ",ankle=" + ANKLE +
            ",shoulder=" + SHOULDER + ",elbow=" + ELBOW + ";\n" +
            "vec2 rot(vec2 v,vec2 r){return vec2(r.x*v.x-r.y*v.y,r.y*v.x+r.x*v.y);}\n" +
            "void main(){\n" +
            "  vec3 p=aPos,n=aUv.xyz;float part=floor(aUv.w*127.+.5);\n" +
            "  vec2 loweredHip=vec2(hip-uPose[1].y,0.);\n" +
            "  if(part>=1.&&part<=6.){\n" +
            "    vec4 legs=part<=3.?uPose[2]:uPose[3];\n" +
            "    float section=part<=3.?part:part-3.;\n" +
            "    vec2 kneecap=loweredHip+rot(vec2(knee-hip,0.),legs.xy);\n" +
            "    if(section==1.){p.yz=loweredHip+rot(p.yz-vec2(hip,0.),legs.xy);n.yz=rot(n.yz,legs.xy);}\n" +
            "    else if(section==2.){p.yz=kneecap+rot(p.yz-vec2(knee,0.),legs.zw);n.yz=rot(n.yz,legs.zw);}\n" +
            "    else p.yz+=kneecap+rot(vec2(ankle-knee,0.),legs.zw)-vec2(ankle,0.);\n" +
            "  }else{\n" +
            "    if(part==11.){\n" +
            "      vec2 neck=vec2(0.,-.014);p.xz=neck+rot(p.xz-neck,uPose[7].zw);n.xz=rot(n.xz,uPose[7].zw);\n" +
            "    }else if(part>=7.){\n" +
            "      vec4 arms=part<=8.?uPose[4]:uPose[5];\n" +
            "      if(part==7.||part==9.){p.yz=vec2(shoulder,0.)+rot(p.yz-vec2(shoulder,0.),arms.xy);n.yz=rot(n.yz,arms.xy);}\n" +
            "      else{p.yz=vec2(shoulder,0.)+rot(vec2(elbow-shoulder,0.),arms.xy)+rot(p.yz-vec2(elbow,0.),arms.zw);n.yz=rot(n.yz,arms.zw);}\n" +
            "    }\n" +
            "    p.yz=loweredHip+rot(p.yz-vec2(hip,0.),uPose[1].zw);n.yz=rot(n.yz,uPose[1].zw);\n" +
            "  }\n" +
            "  vec3 scale=uPose[7].xyx;p*=scale;n/=scale;\n" +
            "  vec2 yaw=vec2(uPose[0].w,uPose[1].x);p.xz=rot(p.xz,yaw);n.xz=rot(n.xz,yaw);\n" +
            "  vec2 away=uPose[6].xy,r=uPose[6].zw;float depth=dot(p.xz,away),normalDepth=dot(n.xz,away);\n" +
            "  p.xz+=away*(p.y*r.y+depth*(r.x-1.));p.y=r.x*p.y-r.y*depth+.19*r.y;\n" +
            "  n.xz+=away*(n.y*r.y+normalDepth*(r.x-1.));n.y=r.x*n.y-r.y*normalDepth;\n" +
            "  vec3 world=p+uPose[0].xyz;n=normalize(n);\n" +
            "  float material=floor(aColor.a*255.+.5);vec3 color=aColor.rgb;\n" +
            "  if(material==0.)color*=uPalette[0];else if(material==1.)color*=uPalette[1];\n" +
            "  else if(material==2.)color*=uPalette[2];else if(material==3.)color*=uPalette[3];\n" +
            "  vec3 sun=normalize(uSun);\n" +
            "  float light=.63+.35*max(dot(n,sun),0.)+.10*max(n.y,0.);\n" +
            "  vec3 h=normalize(sun+normalize(uEye-world));\n" +
            "  float sheen=.052*pow(max(dot(n,h),0.),14.);\n" +
            "  vPaint=clamp((color*light+sheen)*uLighting,0.,1.);\n" +
            "  if(material==5.)vPaint=max(vPaint,color*.83);\n" +
            "  gl_Position=uVP*vec4(world,1.);\n" +
            "}\n";
    private static final String FRAGMENT =
            "precision mediump float;varying lowp vec3 vPaint;void main(){gl_FragColor=vec4(vPaint,1.);}";
}
