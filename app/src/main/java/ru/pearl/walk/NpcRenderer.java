package ru.pearl.walk;

import android.opengl.GLES30;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;

import static android.opengl.GLES20.*;

/** Original articulated meshes in shared static buffers. One opaque draw per visible NPC. */
final class NpcRenderer {
    private static final int STRIDE = 20;
    private static final float HIP = .875f, KNEE = .485f, ANKLE = .112f;
    private static final float SHOULDER = 1.395f, ELBOW = 1.112f;
    private static final float TOE_REACH = .170f;
    private static final float PI = (float) Math.PI;
    private static final int TORSO = 0, LEFT_THIGH = 1, RIGHT_THIGH = 4, LEFT_ARM = 7, RIGHT_ARM = 9, HEAD = 11;
    private static final int COAT = 0, TROUSERS = 1, SKIN = 2, HAIR = 3, PAINT = 4;
    private static final int WHITE = 0xffffff;
    private static final Style GRISHA = new Style(0x202124, 0x353b46, 0xc78f76, 0x231e1d, 1f, 1f);

    private enum Model { HUMAN, RIVAL, GRISHA }

    private static final Style[] HUMANS = {
        new Style(0x3f728a, 0x364354, 0xb9856f, 0x322c27, 1.00f, 1.00f),
        new Style(0xa76c55, 0x373e46, 0xd6a78f, 0x5d4034, .95f, .91f),
        new Style(0x667c58, 0x494944, 0x815d4e, 0x302e2c, 1.04f, 1.02f),
        new Style(0x77657d, 0x3c4b55, 0xc39579, 0x3a2d2a, .98f, .92f),
        new Style(0xb09668, 0x52504c, 0xc6a597, 0x535251, 1.02f, 1.05f),
        new Style(0x68848a, 0x4b4648, 0x9a7264, 0x463933, .96f, .94f)
    };
    private static final Style[] COURIERS = {
        new Style(0x598b59, 0x414c48, 0xbd896d, 0x383d3e, 1.00f, 1.00f),
        new Style(0x46754c, 0x414744, 0x8f624f, 0x333b40, .97f, .97f),
        new Style(0x639360, 0x45514b, 0xd8ab90, 0x465144, 1.04f, 1.05f),
        new Style(0xbc537a, 0x3d3f4b, 0xc89477, 0x4a4147, 1.00f, 1.00f),
        new Style(0xa44067, 0x494650, 0xb48271, 0x5c4a51, 1.05f, .96f),
        new Style(0xd36b8b, 0x443941, 0xd3a085, 0x4d3943, .95f, 1.02f),
        new Style(0x4884be, 0x313e50, 0xcf9f83, 0x3d4855, 1.00f, 1.00f),
        new Style(0x4677ad, 0x394752, 0xa36d58, 0x333b4b, 1.02f, 1.05f),
        new Style(0x5795c7, 0x414b59, 0xc28f77, 0x45505a, .98f, .97f)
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
    private final float[] grips = new float[32];
    private int program, matrix, poseUniform, paletteUniform, lightingUniform, sunUniform, eyeUniform;
    private int humanIndices, rivalIndices, grishaIndices;

    /** Recreates handles in the current context, including after GLSurfaceView context loss. */
    void load(Scene scene, boolean useVao) {
        program = buffers[0] = buffers[1] = vao[0] = 0;
        try {
            MeshData mesh = new MeshData();
            humanIndices = mesh.humanIndices;
            rivalIndices = mesh.rivalIndices;
            grishaIndices = mesh.grishaIndices;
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
            boolean rival = a.kind == NpcSystem.Kind.RIVAL;
            boolean grisha = a.kind == NpcSystem.Kind.STORY && a.appearance == NpcSystem.GRISHA_APPEARANCE;
            Style[] styles = rival ? COURIERS : HUMANS;
            int index = a.appearance % styles.length;
            Style style = grisha ? GRISHA : styles[index < 0 ? index + styles.length : index];
            setPose(a, rival, style.height, style.width);
            RideSystem.Vehicle bicycle = scene.couriers.bicycleFor(a);
            if (bicycle != null) setBicyclePose(bicycle, scene.world, style);
            glUniform4fv(poseUniform, 8, pose, 0);
            glUniform3fv(paletteUniform, 4, style.palette, 0);
            int first = grisha ? humanIndices + rivalIndices : rival ? humanIndices : 0;
            int count = grisha ? grishaIndices : rival ? rivalIndices : humanIndices;
            glDrawElements(GL_TRIANGLES, count, GL_UNSIGNED_SHORT, first * Short.BYTES);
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

    private void setPose(NpcSystem.Actor a, boolean rival, float height, float width) {
        float swing = a.swing * (1f - a.fall);
        float wave = (float) Math.cos(a.phase * 2f * PI);
        float bob = (float) Math.cos(a.phase * 4f * PI);
        float run = a.running;
        float drawBack = Math.max(0f, -a.attackPose);
        float extension = Math.max(0f, a.attackPose);
        boolean story = a.kind == NpcSystem.Kind.STORY;
        float dance = story ? a.storyDance * (1f - a.fall) : 0f;
        float crouch = story ? a.storyCrouch * (1f - a.fall) : 0f;
        boolean gesturing = dance > 0f || crouch > 0f;
        float beat = dance > 0f ? (float) Math.sin(a.elapsed * 3.2f * PI) : 0f;
        float rock = dance * beat;
        float drop = swing * (.061f + (.011f + .016f * run) * bob) + .27f * a.kneel
                + .09f * drawBack + .05f * extension;
        if (gesturing) drop += .068f * rock * beat + .24f * crouch;
        pose[0] = a.x;
        pose[1] = a.y;
        pose[2] = a.z;
        pose[3] = (float) Math.cos(a.heading);
        pose[4] = (float) Math.sin(a.heading);
        pose[5] = drop;
        float breathing = .018f * (float) Math.sin(a.elapsed * .6f * PI);
        float lean = rival ? -.05f - .16f * run - .07f * a.aggression + .36f * a.recoil - .20f * drawBack + .45f * extension
                : -.02f - .045f * swing - .13f * run + .23f * a.startle - .08f * a.guard;
        if (gesturing) lean += .12f * rock - .36f * crouch;
        rotation(6, (lean + breathing) * (1f - a.fall));
        float stance = .55f - .075f * run;
        // NpcSystem advances the phase by actual travel divided by this cycle length.
        float cycleDistance = rival ? 1.18f + .15f * (a.appearance & 3) + .32f * run : 1.19f + .45f * run;
        float halfTravel = .5f * stance * cycleDistance / width;
        // Keep the shoe inside the forward clearance probed by NpcSystem.
        float clearReach = (rival ? .455f : .55f) / width - TOE_REACH;
        float fullReach = Math.min(.285f + .095f * run, clearReach);
        float envelope = (.115f + a.stepClearance * (fullReach - .115f)) * swing;
        float vertical = HIP - drop - ANKLE;
        float length = HIP - ANKLE;
        float legReach = (float) Math.sqrt(Math.max(0f, length * length - vertical * vertical));
        float reach = Math.min(halfTravel, Math.min(envelope, legReach));
        leg(8, a.phase, stance, drop, halfTravel, reach, swing * (.116f + .09f * run));
        leg(12, a.phase < .5f ? a.phase + .5f : a.phase - .5f, stance, drop, halfTravel, reach,
                swing * (.116f + .09f * run));

        float armSwing = wave * swing * (.43f + .14f * run);
        float left = rival ? .05f + a.aggression * .36f - armSwing : -.04f - armSwing + .48f * a.startle;
        float right = rival ? .08f + a.aggression * .29f + armSwing : -.04f + armSwing + .61f * a.startle;
        float elbow = rival ? .27f + a.recoil * .35f + .31f * drawBack - .19f * extension
                : .18f + .53f * a.guard;
        if (gesturing) {
            float raise = .52f * dance + .23f * crouch;
            left += raise - .62f * rock;
            right += raise + .62f * rock;
            elbow += .42f * dance + .32f * crouch;
        }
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
        rotation(30, gesturing ? a.lookYaw + .13f * rock : a.lookYaw);
    }

    private void setBicyclePose(RideSystem.Vehicle bicycle, World world, Style style) {
        BikeRig.pose(bicycle, world, grips);
        float seat = grips[9] + .90f;
        float rear = grips[10];
        pose[0] -= rear * pose[4];
        pose[2] += rear * pose[3];
        pose[5] = HIP - seat / style.height;
        float lean = grips[12];
        rotation(6, lean);
        float c = pose[6], s = pose[7];
        for (int side = 0; side < 2; side++) {
            int foot = (1 - side) * 4, hand = 16 + foot;
            float footY = (seat - grips[foot + 1] - .033f) / style.height;
            solveLimb(8 + side * 4, -(grips[foot + 2] - rear) / style.width, footY, HIP - KNEE, KNEE - ANKLE, 1f);
            float handleY = (grips[hand + 1] - seat) / style.height, handleZ = (grips[hand + 2] - rear) / style.width;
            float forward = s * handleY - c * handleZ;
            float down = SHOULDER - HIP - c * handleY - s * handleZ;
            solveLimb(16 + side * 4, forward, down, SHOULDER - ELBOW, .271f, -1f);
        }
        rotation(30, 0f);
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
        solveLimb(at, forward, HIP - drop - ankleY, HIP - KNEE, KNEE - ANKLE, 1f);
    }

    private void solveLimb(int at, float forward, float vertical, float upper, float lower, float bend) {
        float distance = Math.max(.001f, Math.min((float) Math.hypot(forward, vertical), upper + lower));
        float axis = (float) Math.atan2(forward, vertical);
        rotation(at, axis + bend * angleBetween(upper, distance, lower));
        rotation(at + 2, axis - bend * angleBetween(lower, distance, upper));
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
        // The auricle outline is mirrored so both sides deform with the head.
        private static final float[] EAR_OUTLINE = {
                -.036f,.032f,0f, -.026f,.050f,.004f, -.003f,.062f,.010f,
                .025f,.055f,.014f, .043f,.036f,.020f, .046f,.007f,.020f,
                .034f,-.025f,.016f, .013f,-.048f,.010f, -.012f,-.056f,.003f,
                -.040f,-.034f,-.003f
        };
        private static final int GLASSES = 0x25262d;
        final ByteBuffer vertices = ByteBuffer.allocateDirect(81_920).order(ByteOrder.nativeOrder());
        final ByteBuffer indices = ByteBuffer.allocateDirect(26_624).order(ByteOrder.nativeOrder());
        final int humanIndices, rivalIndices, grishaIndices;

        MeshData() {
            person(Model.HUMAN);
            humanIndices = indices.position() / 2;
            person(Model.RIVAL);
            rivalIndices = indices.position() / 2 - humanIndices;
            person(Model.GRISHA);
            grishaIndices = indices.position() / 2 - humanIndices - rivalIndices;
            vertices.flip();
            indices.flip();
        }

        private void person(Model model) {
            boolean rival = model == Model.RIVAL;
            boolean grisha = model == Model.GRISHA;
            profile(TORSO, TROUSERS, WHITE, 8, 0f,
                    .79f,.007f,.116f,.064f, .86f,.01f,.158f,.085f, .98f,.005f,.137f,.09f);
            profile(TORSO, COAT, WHITE, 10, 0f,
                    .9f,.004f,.165f,.111f, 1.02f,.007f,.159f,.105f, 1.20f,-.008f,.176f,.114f,
                    1.37f,-.004f,.196f,.108f, 1.439f,.004f,.147f,.074f, 1.46f,.005f,.082f,.062f);
            if (!grisha) profile(TORSO, COAT, 0xc4cbd0, 8, 0f,
                    1.422f,.003f,.082f,.067f, 1.474f,.003f,.066f,.062f);
            profile(TORSO, SKIN, WHITE, 6, 0f,
                    1.449f,0f,.052f,.046f, 1.531f,-.01f,.052f,.052f);
            if (rival) {
                profile(TORSO, COAT, 0xe0e4e7, 8, 0f,
                        1.02f,.197f,.157f,.098f, 1.05f,.204f,.181f,.115f, 1.30f,.206f,.181f,.115f,
                        1.35f,.196f,.170f,.103f);
                strip(TORSO, PAINT, 0xe8ddd0, -.14f,1.22f,.309f,.14f,1.22f,.309f,.018f);
                for (int side = -1; side <= 1; side += 2)
                    strip(TORSO, PAINT, 0x454951, side*.143f,1.373f,-.06f,side*.129f,1.059f,-.086f,.030f);
            }
            if (!grisha) {
                int zipper = 0x95a2a3;
                strip(TORSO, PAINT, zipper, 0f,.931f,-.101f,0f,1.02f,-.096f,.005f);
                strip(TORSO, PAINT, zipper, 0f,1.02f,-.096f,0f,1.2f,-.120f,.005f);
                strip(TORSO, PAINT, zipper, 0f,1.2f,-.120f,0f,1.37f,-.110f,.005f);
                strip(TORSO, PAINT, zipper, 0f,1.37f,-.110f,0f,1.436f,-.073f,.005f);
            }
            for (int side = -1; side <= 1; side += 2) {
                if (!grisha) strip(TORSO, COAT, 0xc4cad1, side*.052f,1.122f,-.117f,side*.122f,1.075f,-.084f,.011f);
                int thigh = side < 0 ? LEFT_THIGH : RIGHT_THIGH;
                int arm = side < 0 ? LEFT_ARM : RIGHT_ARM;
                float x = side * .089f, ax = side * (grisha ? .183f : .196f);
                profile(thigh, TROUSERS, WHITE, 6, x,
                        .447f,-.002f,.056f,.051f, .57f,.005f,.067f,.063f, .73f,.012f,.083f,.073f,
                        .897f,.008f,.079f,.079f);
                profile(thigh+1, TROUSERS, 0xe8eaf0, 6, x,
                        .099f,0f,.041f,.042f, .24f,.004f,.049f,.051f, .40f,.005f,.059f,.059f, .522f,-.004f,.055f,.053f);
                profile(thigh+2, PAINT, 0x353a3e, 6, x,
                        .009f,-.039f,.066f,.128f, .044f,-.040f,.068f,.13f,
                        .087f,-.041f,.064f,.116f, .126f,-.012f,.051f,.07f);
                profile(thigh+2, PAINT, 0x778187, 6, x,
                        .010f,-.039f,.067f,.129f, .025f,-.039f,.069f,.132f);

                if (grisha) {
                    profile(arm, COAT, WHITE, 6, ax,
                            1.255f,0f,.061f,.061f, 1.348f,.005f,.072f,.071f, 1.422f,.003f,.049f,.053f);
                    profile(arm, SKIN, WHITE, 6, ax,
                            1.079f,0f,.047f,.049f, 1.282f,.003f,.054f,.053f);
                    profile(arm+1, SKIN, WHITE, 6, ax,
                            .914f,0f,.033f,.034f, 1.041f,.004f,.044f,.046f, 1.152f,.001f,.049f,.051f);
                } else {
                    profile(arm, COAT, WHITE, 6, ax,
                            1.079f,0f,.049f,.049f, 1.205f,0f,.062f,.061f,
                            1.348f,.005f,.073f,.073f, 1.415f,.006f,.064f,.062f);
                    profile(arm+1, COAT, WHITE, 6, ax,
                            .914f,0f,.035f,.036f, 1.041f,.004f,.046f,.049f, 1.152f,.001f,.05f,.052f);
                    profile(arm+1, COAT, 0xafb6bd, 6, ax,
                            .91f,0f,.037f,.04f, .946f,0f,.038f,.042f);
                }
                profile(arm+1, SKIN, WHITE, 6, ax,
                        .803f,-.007f,.022f,.026f, .835f,-.007f,.037f,.029f,
                        .886f,-.002f,.036f,.029f, .924f,0f,.029f,.027f);
            }

            profile(HEAD, SKIN, WHITE, 12, 0f,
                    1.488f,-.020f,.034f,.042f, 1.534f,-.013f,.066f,.074f,
                    1.576f,-.017f,.087f,.076f, 1.635f,-.007f,.093f,.089f,
                    1.692f, .002f,.087f,.089f, 1.746f,.011f,.055f,.064f, 1.765f,.01f,.021f,.023f);
            if (grisha) profile(HEAD, HAIR, WHITE, 12, 0f,
                    1.658f,-.004f,.093f,.092f, 1.700f,.008f,.094f,.097f,
                    1.748f,.012f,.066f,.074f, 1.775f,.008f,.023f,.027f);
            else profile(HEAD, HAIR, WHITE, 12, 0f,
                    1.647f,.016f,.094f,.090f, 1.696f,.016f,.094f,.108f,
                    1.748f,.016f,.067f,.073f, 1.778f,.013f,.021f,.023f);
            if (rival) profile(HEAD, COAT, 0xe5e8f0, 12, 0f,
                    1.686f,.012f,.103f,.110f, 1.711f,.015f,.109f,.114f, 1.765f,.019f,.082f,.094f,
                    1.806f,.019f,.031f,.049f);
            profile(HEAD, SKIN, 0xedddd3, 5, 0f,
                    1.554f,-.091f,.012f,.011f, 1.577f,-.100f,.018f,.021f, 1.616f,-.091f,.010f,.013f);
            strip(HEAD, PAINT, 0x855c52, -.023f,1.543f,-.0895f,.022f,1.544f,-.0895f,.007f);
            for (int side = -1; side <= 1; side += 2) {
                if (grisha) ear(side);
                else profile(HEAD, SKIN, 0xe6dbd2, 5, side*.086f,
                        1.57f,-.002f,.008f,.018f, 1.599f,.003f,.018f,.023f, 1.632f,.002f,.013f,.018f);
                float x = side * .038f;
                profile(HEAD, PAINT, 0x554941, 4, x,
                        1.604f,-.087f,.010f,.006f, 1.614f,-.092f,.018f,.008f, 1.622f,-.087f,.013f,.004f);
                strip(HEAD, HAIR, 0xa9a6a0,
                        x-.018f,1.631f,-.092f,x+.018f,1.635f,-.090f,.008f);
                if (grisha) lensFrame(side);
            }
            if (grisha) strip(HEAD, PAINT, GLASSES, -.011f,1.620f,-.109f,.011f,1.620f,-.109f,.0035f);
        }

        private void ear(int side) {
            int base = vertexCount(), sides = EAR_OUTLINE.length / 3;
            float[] radii = {1f, .76f, .44f};
            float[] depth = {0f, -.012f, .005f};
            float[] slope = {13f, 5f, -10f};
            int[] color = {0xf2d7cb, 0xffe7db, 0xcb9c92};
            for (int ring = 0; ring < radii.length; ring++) {
                for (int s = 0; s < sides; s++) {
                    int at = (side > 0 ? s : sides - 1 - s) * 3;
                    float x = EAR_OUTLINE[at], y = EAR_OUTLINE[at+1], z = EAR_OUTLINE[at+2];
                    float nx = side * x * slope[ring], ny = y * slope[ring];
                    float scale = 1f / (float) Math.sqrt(nx * nx + ny * ny + 1f);
                    vertex(side * (.123f + x * radii[ring]), 1.612f + y * radii[ring], z + depth[ring],
                           nx * scale, ny * scale, -scale, HEAD, SKIN, color[ring]);
                }
            }
            int concha = vertexCount();
            vertex(side*.117f, 1.609f,.015f, 0f,0f,-1f, HEAD, SKIN, 0xb78c83);
            int back = vertexCount();
            vertex(side*.112f, 1.613f,.041f, side*.36f,0f,.93f, HEAD, SKIN, 0xf0d0bd);
            for (int s = 0; s < sides; s++) {
                int next = (s + 1) % sides;
                for (int ring = 0; ring < radii.length - 1; ring++) {
                    int outer = base + ring * sides, inner = outer + sides;
                    triangle(outer+s, outer+next, inner+next);
                    triangle(outer+s, inner+next, inner+s);
                }
                int inner = base + (radii.length - 1) * sides;
                triangle(inner+s, inner+next, concha);
                triangle(base+next, base+s, back);
            }
        }

        private void lensFrame(int side) {
            int base = vertexCount(), sides = 12;
            float[] radius = {.033f, .0294f, .0314f};
            float[] depth = {0f, -.001f, .003f};
            float[] normalRadius = {.43f, -.43f, 0f};
            float[] normalZ = {-.90f, -.90f, 1f};
            for (int s = 0; s < sides; s++) {
                double angle = 2.0 * Math.PI * s / sides;
                float c = (float) Math.cos(angle), sin = (float) Math.sin(angle);
                for (int r = 0; r < radius.length; r++) {
                    float x = side*.040f + radius[r] * c;
                    vertex(x, 1.612f + radius[r] * sin, -.112f + .30f * Math.abs(x) + depth[r],
                           normalRadius[r] * c, normalRadius[r] * sin, normalZ[r], HEAD, PAINT, GLASSES);
                }
            }
            for (int s = 0; s < sides; s++) {
                int a = base + s * radius.length, b = base + (s + 1) % sides * radius.length;
                for (int r = 0; r < radius.length; r++) {
                    int next = (r + 1) % radius.length;
                    triangle(a+r, a+next, b+next);
                    triangle(a+r, b+next, b+r);
                }
            }

            int temple = vertexCount();
            vertex(side*.071f,1.621f,-.091f, side*.94f,0f,-.34f, HEAD, PAINT, GLASSES);
            vertex(side*.071f,1.617f,-.091f, side*.94f,0f,-.34f, HEAD, PAINT, GLASSES);
            vertex(side*.104f,1.602f,.011f, side*.94f,0f,-.34f, HEAD, PAINT, GLASSES);
            vertex(side*.104f,1.606f,.011f, side*.94f,0f,-.34f, HEAD, PAINT, GLASSES);
            if (side > 0) {
                triangle(temple, temple+2, temple+1);
                triangle(temple, temple+3, temple+2);
            } else {
                triangle(temple, temple+1, temple+2);
                triangle(temple, temple+2, temple+3);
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
            "  gl_Position=uVP*vec4(world,1.);\n" +
            "}\n";
    private static final String FRAGMENT =
            "precision mediump float;varying lowp vec3 vPaint;void main(){gl_FragColor=vec4(vPaint,1.);}";
}
