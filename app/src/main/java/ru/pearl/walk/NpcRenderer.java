package ru.pearl.walk;

import android.opengl.GLES30;
import android.util.Log;
import java.io.DataInputStream;
import java.io.FileNotFoundException;
import java.io.IOException;
import java.io.InputStream;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;

import static android.opengl.GLES20.*;

/** Original articulated meshes in shared static buffers, with a separate pass for nearby lenses. */
final class NpcRenderer {
    private static final int STRIDE = 20;
    private static final float HIP = .875f, KNEE = .485f, ANKLE = .112f;
    private static final float SHOULDER = 1.395f, ELBOW = 1.112f;
    private static final float RIGHT_PALM_X = .196f, PALM_Y = .850f, PALM_Z = .018f;
    private static final float TOE_REACH = .170f;
    private static final float PI = (float) Math.PI;
    private static final int TORSO = 0, LEFT_THIGH = 1, RIGHT_THIGH = 4, LEFT_ARM = 7, RIGHT_ARM = 9, HEAD = 11;
    private static final int COAT = 0, TROUSERS = 1, SKIN = 2, HAIR = 3, PAINT = 4, PORTRAIT = 5, GLASS = 6;
    private static final int PORTRAIT_UNIT = 2;
    private static final String PORTRAIT_HEAD = "grisha-head.bin";
    private static final String PORTRAIT_BODY = "grisha-body.bin";
    private static final String ARTEM_HEAD = "artem-head.bin";
    private static final String ARTEM_ATLAS = "artem-portrait.webp";
    private static final String SERYOGA_ACTOR = "seryoga-actor.bin";
    private static final String SERYOGA_THIMBLE = "seryoga-thimble.bin";
    private static final float SERYOGA_SCALE = .159f, SERYOGA_SOLE = .009f;
    private static final String PEDESTRIANS = "pedestrians.bin";
    private static final float PEDESTRIAN_DETAIL_DISTANCE_SQUARED = 30f * 30f;
    private static final float FACE_DETAIL_DISTANCE_SQUARED = 10f * 10f;
    private static final float RESIDENT_DETAIL_DISTANCE_SQUARED = 13f * 13f;
    private static final float STOCK_MOUTH_HEIGHT = 1.543f;
    // Lip seams in the same order as the baked pedestrian mesh bank.
    private static final float[] PEDESTRIAN_MOUTH_HEIGHTS = {1.580f, 1.547f, 1.592f, 1.559f, 1.575f, 1.548f};
    private static final float GLASS_DISTANCE_SQUARED = 100f;
    private static final int WHITE = 0xffffff;
    private static final int[] SPECTATOR_FACES = {0, 2, 8, 4, 10};
    private static final Style PEDESTRIAN_STYLE = new Style(WHITE, WHITE, WHITE, WHITE, 1f, 1f);
    private static final Style[] SPECTATORS = {
            PEDESTRIAN_STYLE, new Style(WHITE, WHITE, WHITE, WHITE, .99f, 1.02f),
            PEDESTRIAN_STYLE, new Style(WHITE, WHITE, WHITE, WHITE, 1.07f, .98f),
            new Style(WHITE, WHITE, WHITE, WHITE, .94f, .96f),
            new Style(WHITE, WHITE, WHITE, WHITE, 1.03f, .97f)
    };
    private static final Style GRISHA = new Style(0x202124, 0x353b46, 0xd3a991, 0x231e1d, 1f, 1f);
    private static final Style ARTEM = new Style(0x5d7d8a, 0x353b47, 0xc29c83, 0x403238, 1f, 1.19f);
    private static final Style SERYOGA = new Style(0xd3c7d6, 0x343238, 0xca9d85, 0x422c24, .98f, .95f);
    private static final Style CLINIC_NURSE = new Style(0xe2ece8, 0x487a84, 0xc49879, 0x3c2c26, .99f, .90f);
    private static final Style NIKA_RUN = new Style(0x227f77, 0x1d343a, 0xc69e80, 0x362725, 1f, 1f);
    private static final Style PASHA_RUN = new Style(0xb34d36, 0x2f383f, 0xb9856f, 0x322c27, 1f, 1f);
    private static final Style TIKHON_RUN = new Style(0x496db0, 0x243247, 0xc69d81, 0x322b27, 1f, 1f);
    private static final Style[] TRAFFIC_RIDERS = {
            new Style(0x3b4b58, 0x3c4654, 0x49515a, 0x343941, 1f, 1f),
            new Style(0x744f3d, 0x3c4654, 0x49515a, 0x343941, 1f, 1f)
    };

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

    private final MarkDogRenderer markDog = new MarkDogRenderer();
    private final int[] buffers = new int[2], vao = new int[1];
    private final int[] clinicBuffers = new int[2], clinicVao = new int[1];
    private final int[] seryogaBuffers = new int[2], seryogaVao = new int[1];
    private final int[] activityBuffers = new int[2], activityVao = new int[1];
    private final int[] faceBuffers = new int[2], faceArrays = new int[NpcResidentFaces.COUNT];
    private final int[] faceStarts = new int[NpcResidentFaces.COUNT], faceVertexOffsets = new int[NpcResidentFaces.COUNT];
    private final int[] faceCounts = new int[NpcResidentFaces.COUNT];
    private final int[] residentBuffers = new int[2], residentArrays = new int[NpcResidentBodies.COUNT];
    private int[] residentVertexOffsets, residentIndexOffsets, residentCounts;
    private final float[] faceMouth = new float[NpcResidentFaces.COUNT];
    private final float[] faceSkin = new float[3 * NpcResidentFaces.COUNT];
    private final float[] pose = new float[32];
    private final float[] socialPose = new float[4]; // head pitch, active arm yaw, jaw opening, lip height
    private final float[] dailyFrame = new float[NpcDailyClips.CHANNELS];
    final DailyPropPose[] dailyProps = new DailyPropPose[NpcSystem.MAX_HUMANS];
    int dailyPropCount;
    final boolean[] dailyCoffeeTaken = new boolean[NpcDailySite.ALL.length];
    private NpcDailyClips dailyClips;
    private float dailyArmYaw, dailyGrip;
    private final float[] grips = new float[32];
    private final NpcTravelPose travelPose = new NpcTravelPose();
    private final ResidentSwim[] swims = new ResidentSwim[NpcSystem.CAPACITY];
    private final NpcWalkingPose[] walking = new NpcWalkingPose[NpcSystem.CAPACITY];
    private boolean residentPaddle, residentSwimmer;
    private final float[] hallExtra = new float[5];
    private final float[] ragdollPose = new float[NpcRagdoll.TRANSFORM_FLOATS];
    private final int[] glassSlots = new int[NpcSystem.CAPACITY];
    private int program, matrix, poseUniform, paletteUniform, lightingUniform, sunUniform, eyeUniform;
    private int socialPoseUniform, ragdollUniform, ragdollWeightUniform, markSeatUniform, wetnessUniform;
    private int feetUniform, stepTurningUniform, faceModeUniform, faceSkinUniform, jointBlend;
    private int seryogaIndices, thimbleIndices, seryogaFaceUniform, seryogaGripUniform;
    private int storyPoseUniform, storyHeadLiftUniform, grishaEarUniform;
    private int artemClothUniform, artemWorldId = -1;
    private ArtemMotion worldArtemMotion, storyArtemMotion;
    private LiveCutscene artemMotionClip;
    private int humanIndices, rivalIndices, grishaIndices, grishaGlassIndices, artemIndices;
    private int clinicNurseIndices;
    private int portraitTexture, artemTexture, bodyTexture, faceTexture, residentTexture;
    private int[] pedestrianStarts, pedestrianCounts;
    private int[] joggerStarts, joggerCounts;
    private int paddleFirst, paddleCount;
    private BirthdayStageData.Npc sleepingArtem;

    static final class DailyPropPose {
        boolean phone;
        float x, y, z, heading, tilt;
    }

    private static final class ResidentSwim {
        final SwimPose pose = new SwimPose();
        final WaterSystem session;
        final int id;
        float lastFrame;

        ResidentSwim(NpcSystem.Actor actor) {
            session = actor.residentWater;
            id = actor.id;
            lastFrame = actor.elapsed;
        }
    }

    /** Recreates handles in the current context, including after GLSurfaceView context loss. */
    void load(Scene scene, boolean useVao, int bodyTexture) throws Exception {
        program = buffers[0] = buffers[1] = vao[0] = portraitTexture = artemTexture = 0;
        clinicNurseIndices = clinicBuffers[0] = clinicBuffers[1] = clinicVao[0] = 0;
        seryogaIndices = thimbleIndices = seryogaBuffers[0] = seryogaBuffers[1] = seryogaVao[0] = 0;
        paddleCount = activityBuffers[0] = activityBuffers[1] = activityVao[0] = 0;
        faceTexture = faceBuffers[0] = faceBuffers[1] = 0;
        residentTexture = residentBuffers[0] = residentBuffers[1] = 0;
        java.util.Arrays.fill(faceArrays, 0);
        java.util.Arrays.fill(residentArrays, 0);
        this.bodyTexture = bodyTexture;
        if (sleepingArtem == null) sleepingArtem = readSleepingArtem(scene);
        loadArtemMotion(scene);
        if (dailyClips == null) {
            try {
                dailyClips = NpcDailyClips.read(scene.context.getAssets().open(NpcDailyClips.ASSET));
            } catch (IOException e) {
                Log.w("PearlWalk", "Daily resident animations unavailable", e);
            }
        }
        try {
            PortraitMesh head = PortraitMesh.read(scene.context.getAssets().open(PORTRAIT_HEAD), false);
            PortraitMesh artem = readOptional(scene, ARTEM_HEAD, false);
            MeshData mesh = new MeshData(head, readOptional(scene, PORTRAIT_BODY, true), artem, readPedestrians(scene));
            humanIndices = mesh.humanIndices;
            rivalIndices = mesh.rivalIndices;
            grishaIndices = mesh.grishaIndices;
            grishaGlassIndices = head.glassIndices;
            artemIndices = mesh.artemIndices;
            clinicNurseIndices = mesh.clinicIndices.remaining() / Short.BYTES;
            pedestrianStarts = mesh.pedestrianStarts;
            pedestrianCounts = mesh.pedestrianCounts;
            joggerStarts = mesh.joggerStarts;
            joggerCounts = mesh.joggerCounts;
            paddleFirst = mesh.paddleFirst;
            paddleCount = mesh.paddleCount;
            program = scene.link(VERTEX, FRAGMENT);
            jointBlend = glGetAttribLocation(program, "aJointBlend");
            if (jointBlend >= 0) glVertexAttrib2f(jointBlend, 0f, 0f);
            matrix = glGetUniformLocation(program, "uVP");
            poseUniform = glGetUniformLocation(program, "uPose[0]");
            socialPoseUniform = glGetUniformLocation(program, "uSocialPose");
            feetUniform = glGetUniformLocation(program, "uFeet");
            stepTurningUniform = glGetUniformLocation(program, "uStepTurning");
            faceModeUniform = glGetUniformLocation(program, "uFaceMode");
            faceSkinUniform = glGetUniformLocation(program, "uResidentSkin");
            ragdollUniform = glGetUniformLocation(program, "uFallParts[0]");
            ragdollWeightUniform = glGetUniformLocation(program, "uFallWeight");
            wetnessUniform = glGetUniformLocation(program, "uResidentWetness");
            markSeatUniform = glGetUniformLocation(program, "uMarkSeat");
            seryogaFaceUniform = glGetUniformLocation(program, "uSeryogaFace");
            seryogaGripUniform = glGetUniformLocation(program, "uSeryogaGrip");
            storyPoseUniform = glGetUniformLocation(program, "uStoryPose");
            storyHeadLiftUniform = glGetUniformLocation(program, "uStoryHeadLift");
            grishaEarUniform = glGetUniformLocation(program, "uGrishaEarAngle");
            artemClothUniform = glGetUniformLocation(program, "uArtemCloth");
            paletteUniform = glGetUniformLocation(program, "uPalette[0]");
            lightingUniform = glGetUniformLocation(program, "uLighting");
            sunUniform = glGetUniformLocation(program, "uSun");
            eyeUniform = glGetUniformLocation(program, "uEye");
            uploadMesh(useVao, buffers, vao, mesh.vertices, mesh.indices);
            uploadMesh(useVao, clinicBuffers, clinicVao, mesh.clinicVertices, mesh.clinicIndices);
            uploadMesh(useVao, activityBuffers, activityVao, mesh.activityVertices, mesh.activityIndices);
            try {
                portraitTexture = scene.texture("grisha-portrait.webp", PORTRAIT_UNIT, false);
                if (artem != null) artemTexture = scene.texture(ARTEM_ATLAS, PORTRAIT_UNIT, false);
            } finally {
                glActiveTexture(GL_TEXTURE0 + PORTRAIT_UNIT);
                glBindTexture(GL_TEXTURE_2D, bodyTexture);
            }
            glUseProgram(program);
            glUniform1i(glGetUniformLocation(program, "uPortrait"), PORTRAIT_UNIT);
            try {
                loadResidentFaces(scene, useVao);
            } catch (Exception modelFailure) {
                Log.w("PearlWalk", "Detailed resident faces could not be loaded", modelFailure);
            }
            try {
                if (faceTexture != 0) loadResidentBodies(scene, useVao);
            } catch (Exception modelFailure) {
                Log.w("PearlWalk", "Detailed resident bodies could not be loaded", modelFailure);
            }
            try {
                loadSeryoga(scene, useVao);
            } catch (IOException skinFailure) {
                Log.w("PearlWalk", "Seryoga’s miniature could not be loaded", skinFailure);
            }
            try {
                markDog.load(scene, useVao, bodyTexture);
            } catch (Exception dogSkinFailure) {
                Log.w("PearlWalk", "Mark’s park skin could not be loaded", dogSkinFailure);
            }
        } catch (Exception failure) {
            release();
            throw failure;
        }
    }

    private void loadResidentFaces(Scene scene, boolean useVao) throws Exception {
        NpcResidentFaces bank = NpcResidentFaces.read(scene.context.getAssets().open(NpcResidentFaces.MESH));
        try {
            faceTexture = scene.texture(NpcResidentFaces.ATLAS, PORTRAIT_UNIT, false);
        } finally {
            glBindTexture(GL_TEXTURE_2D, bodyTexture);
        }
        for (int i = 0; i < faceArrays.length; i++) {
            faceStarts[i] = bank.indexBytes[i];
            faceCounts[i] = bank.count[i];
            faceVertexOffsets[i] = bank.vertexBytes[i];
            faceMouth[i] = bank.mouth[i];
        }
        System.arraycopy(bank.skin, 0, faceSkin, 0, faceSkin.length);
        uploadDetailBank(useVao, faceBuffers, faceArrays, faceVertexOffsets, bank.vertices, bank.indices, false);
    }

    private void loadResidentBodies(Scene scene, boolean useVao) throws Exception {
        if (jointBlend < 0) throw new IOException("Resident joint attribute is unavailable");
        NpcResidentBodies bank = NpcResidentBodies.read(scene.context.getAssets().open(NpcResidentBodies.MESH));
        residentVertexOffsets = bank.vertexOffsets;
        residentIndexOffsets = bank.indexOffsets;
        residentCounts = bank.counts;
        uploadDetailBank(useVao, residentBuffers, residentArrays, residentVertexOffsets, bank.vertices, bank.indices, true);
        try {
            residentTexture = scene.texture(NpcResidentBodies.ATLAS, PORTRAIT_UNIT, false);
        } finally {
            glBindTexture(GL_TEXTURE_2D, bodyTexture);
        }
    }

    private void uploadDetailBank(boolean useVao, int[] handles, int[] arrays, int[] offsets, ByteBuffer vertices,
                                  ByteBuffer indices, boolean blended) {
        glGenBuffers(2, handles, 0);
        if (useVao) {
            GLES30.glGenVertexArrays(arrays.length, arrays, 0);
            GLES30.glBindVertexArray(arrays[0]);
        }
        bindBuffers(handles);
        glBufferData(GL_ARRAY_BUFFER, vertices.remaining(), vertices, GL_STATIC_DRAW);
        glBufferData(GL_ELEMENT_ARRAY_BUFFER, indices.remaining(), indices, GL_STATIC_DRAW);
        if (useVao) {
            for (int i = 0; i < arrays.length; i++) {
                GLES30.glBindVertexArray(arrays[i]);
                bindBuffers(handles);
                if (blended) residentAttributes(offsets[i]);
                else attributes(offsets[i]);
            }
        }
        if (useVao) GLES30.glBindVertexArray(0);
        else glBindBuffer(GL_ELEMENT_ARRAY_BUFFER, 0);
        glBindBuffer(GL_ARRAY_BUFFER, 0);
    }

    private void loadArtemMotion(Scene scene) {
        artemWorldId = -1;
        artemMotionClip = null;
        worldArtemMotion = storyArtemMotion = null;
        try {
            float[] response = ArtemMotion.readResponse(scene.context.getAssets().open(ArtemMotion.ASSET));
            worldArtemMotion = new ArtemMotion(response);
            storyArtemMotion = new ArtemMotion(response);
        } catch (IOException failure) {
            Log.w("PearlWalk", "Artem’s jacket motion could not be loaded", failure);
        }
    }

    private static BirthdayStageData.Npc readSleepingArtem(Scene scene) {
        // Use the actual opening pose to keep the world and the cutscene identical.
        try {
            InputStream input = scene.context.getAssets().open("story/artem_wakes.bin");
            BirthdayStageData.Frame opening = BirthdayStageData.read(input).sample(0f);
            for (int i = 0; i < opening.npcCount; i++) {
                if (opening.npcs[i].model == 2) return opening.npcs[i];
            }
            Log.w("PearlWalk", "Artem is missing from the opening of his wake scene");
        } catch (IOException failure) {
            Log.w("PearlWalk", "Artem’s sleeping pose could not be loaded", failure);
        }
        return null;
    }

    private void loadSeryoga(Scene scene, boolean useVao) throws IOException {
        PortraitMesh mesh = readOptional(scene, SERYOGA_ACTOR, false);
        if (mesh == null) return;
        PortraitMesh thimble = null;
        try {
            thimble = readOptional(scene, SERYOGA_THIMBLE, false);
        } catch (IOException propFailure) {
            Log.w("PearlWalk", "Seryoga’s thimble could not be loaded", propFailure);
        }
        int vertexBytes = mesh.vertexCount * STRIDE;
        int thimbleBytes = thimble == null ? 0 : thimble.vertexCount * STRIDE;
        thimbleIndices = thimble == null ? 0 : thimble.indexCount;
        ByteBuffer vertices = ByteBuffer.allocateDirect(vertexBytes + thimbleBytes);
        ByteBuffer indices = ByteBuffer.allocateDirect((mesh.indexCount + thimbleIndices) * Short.BYTES)
                .order(ByteOrder.LITTLE_ENDIAN);
        vertices.put(mesh.data.array(), 0, vertexBytes);
        indices.put(mesh.data.array(), vertexBytes, mesh.indexCount * Short.BYTES);
        if (thimble != null) {
            vertices.put(thimble.data.array(), 0, thimbleBytes);
            for (int at = thimbleBytes; at < thimble.data.limit(); at += Short.BYTES)
                indices.putShort((short)(mesh.vertexCount + (thimble.data.getShort(at) & 0xffff)));
        }
        vertices.flip();
        indices.flip();
        uploadMesh(useVao, seryogaBuffers, seryogaVao, vertices, indices);
        seryogaIndices = mesh.indexCount;
    }

    private static void uploadMesh(boolean useVao, int[] handles, int[] arrays, ByteBuffer vertices, ByteBuffer indices) {
        glGenBuffers(2, handles, 0);
        if (useVao) {
            GLES30.glGenVertexArrays(1, arrays, 0);
            GLES30.glBindVertexArray(arrays[0]);
        }
        bindBuffers(handles);
        glBufferData(GL_ARRAY_BUFFER, vertices.remaining(), vertices, GL_STATIC_DRAW);
        glBufferData(GL_ELEMENT_ARRAY_BUFFER, indices.remaining(), indices, GL_STATIC_DRAW);
        if (useVao) {
            attributes();
            GLES30.glBindVertexArray(0);
        } else glBindBuffer(GL_ELEMENT_ARRAY_BUFFER, 0);
        glBindBuffer(GL_ARRAY_BUFFER, 0);
    }

    private static PortraitMesh readOptional(Scene scene, String name, boolean body) throws IOException {
        InputStream source;
        try {
            source = scene.context.getAssets().open(name);
        } catch (FileNotFoundException missingOnOlderBuild) {
            return null;
        }
        return PortraitMesh.read(source, body, name);
    }

    private static PortraitMesh[] readPedestrians(Scene scene) throws IOException {
        InputStream source;
        try {
            source = scene.context.getAssets().open(PEDESTRIANS);
        } catch (FileNotFoundException missingOnOlderBuild) {
            return new PortraitMesh[0];
        }
        return PortraitMesh.readPedestrians(source);
    }

    /** Call only on the owning GL context if the renderer is discarded before context loss. */
    void release() {
        markDog.release();
        if (vao[0] != 0) GLES30.glDeleteVertexArrays(1, vao, 0);
        if (buffers[0] != 0 || buffers[1] != 0) glDeleteBuffers(2, buffers, 0);
        if (clinicVao[0] != 0) GLES30.glDeleteVertexArrays(1, clinicVao, 0);
        if (clinicBuffers[0] != 0 || clinicBuffers[1] != 0) glDeleteBuffers(2, clinicBuffers, 0);
        if (seryogaVao[0] != 0) GLES30.glDeleteVertexArrays(1, seryogaVao, 0);
        if (seryogaBuffers[0] != 0 || seryogaBuffers[1] != 0) glDeleteBuffers(2, seryogaBuffers, 0);
        if (activityVao[0] != 0) GLES30.glDeleteVertexArrays(1, activityVao, 0);
        if (activityBuffers[0] != 0 || activityBuffers[1] != 0) glDeleteBuffers(2, activityBuffers, 0);
        if (faceArrays[0] != 0) GLES30.glDeleteVertexArrays(faceArrays.length, faceArrays, 0);
        if (faceBuffers[0] != 0 || faceBuffers[1] != 0) glDeleteBuffers(2, faceBuffers, 0);
        if (residentArrays[0] != 0) GLES30.glDeleteVertexArrays(residentArrays.length, residentArrays, 0);
        if (residentBuffers[0] != 0 || residentBuffers[1] != 0) glDeleteBuffers(2, residentBuffers, 0);
        if (program != 0) glDeleteProgram(program);
        if (portraitTexture != 0) glDeleteTextures(1, new int[]{portraitTexture}, 0);
        if (artemTexture != 0) glDeleteTextures(1, new int[]{artemTexture}, 0);
        if (faceTexture != 0) glDeleteTextures(1, new int[]{faceTexture}, 0);
        if (residentTexture != 0) glDeleteTextures(1, new int[]{residentTexture}, 0);
        program = buffers[0] = buffers[1] = vao[0] = portraitTexture = artemTexture = bodyTexture = 0;
        clinicNurseIndices = clinicBuffers[0] = clinicBuffers[1] = clinicVao[0] = 0;
        seryogaIndices = thimbleIndices = seryogaBuffers[0] = seryogaBuffers[1] = seryogaVao[0] = 0;
        paddleCount = activityBuffers[0] = activityBuffers[1] = activityVao[0] = 0;
        faceTexture = faceBuffers[0] = faceBuffers[1] = 0;
        residentTexture = residentBuffers[0] = residentBuffers[1] = 0;
        java.util.Arrays.fill(faceArrays, 0);
        java.util.Arrays.fill(residentArrays, 0);
    }

    private static void bindBuffers(int[] handles) {
        glBindBuffer(GL_ARRAY_BUFFER, handles[0]);
        glBindBuffer(GL_ELEMENT_ARRAY_BUFFER, handles[1]);
    }

    private static void attributes() {
        attributes(0);
    }

    private static void attributes(int offset) {
        attributes(STRIDE, offset);
    }

    private static void attributes(int stride, int offset) {
        glEnableVertexAttribArray(0);
        glEnableVertexAttribArray(1);
        glEnableVertexAttribArray(2);
        glVertexAttribPointer(0, 3, GL_FLOAT, false, stride, offset);
        glVertexAttribPointer(1, 4, GL_BYTE, true, stride, offset + 12);
        glVertexAttribPointer(2, 4, GL_UNSIGNED_BYTE, true, stride, offset + 16);
    }

    private void residentAttributes(int offset) {
        attributes(NpcResidentBodies.STRIDE, offset);
        glEnableVertexAttribArray(jointBlend);
        glVertexAttribPointer(jointBlend, 2, GL_UNSIGNED_BYTE, true, NpcResidentBodies.STRIDE, offset + STRIDE);
    }

    private static void bindMesh(int array, int[] handles) {
        if (array != 0) GLES30.glBindVertexArray(array);
        else {
            bindBuffers(handles);
            attributes();
        }
    }

    private static void unbindMesh(int array) {
        if (array != 0) GLES30.glBindVertexArray(0);
        else {
            glDisableVertexAttribArray(0);
            glDisableVertexAttribArray(1);
            glDisableVertexAttribArray(2);
            glBindBuffer(GL_ARRAY_BUFFER, 0);
            glBindBuffer(GL_ELEMENT_ARRAY_BUFFER, 0);
        }
    }

    private static int faceProfile(NpcSystem.Actor actor, boolean nurse) {
        if (actor.kind == NpcSystem.Kind.HUMAN) return actor.dialoguePersona;
        if (actor.storySpectator >= 0)
            return SPECTATOR_FACES[actor.storySpectator];
        if (nurse) return NpcDialogue.Actor.TAMARA.ordinal();
        if (actor.kind == NpcSystem.Kind.STORY)
            return actor.appearance == BirthdayScenario.VLAD_APPEARANCE
                    ? NpcDialogue.Actor.SEVA.ordinal() : NpcDialogue.Actor.LEV.ordinal();
        return 1 + Math.floorMod(actor.appearance, 6) * 2;
    }

    private void drawResidentFace(int face, int array, int[] handles, int restoreTexture) {
        glUniform1f(faceModeUniform, 2f);
        if (faceArrays[face] != 0) GLES30.glBindVertexArray(faceArrays[face]);
        else {
            bindBuffers(faceBuffers);
            attributes(faceVertexOffsets[face]);
        }
        glActiveTexture(GL_TEXTURE0 + PORTRAIT_UNIT);
        glBindTexture(GL_TEXTURE_2D, faceTexture);
        glEnable(GL_BLEND);
        glBlendFunc(GL_SRC_ALPHA, GL_ONE_MINUS_SRC_ALPHA);
        glDrawElements(GL_TRIANGLES, faceCounts[face], GL_UNSIGNED_SHORT, faceStarts[face]);
        glDisable(GL_BLEND);
        glBindTexture(GL_TEXTURE_2D, restoreTexture);
        bindMesh(array, handles);
        glUniform1f(faceModeUniform, 0f);
    }

    private void prepareResidentBody(int face) {
        glUniform1f(faceModeUniform, 1f);
        glUniform3fv(faceSkinUniform, 1, faceSkin, face * 3);
    }

    private void drawResidentBody(int resident, int restoreArray, int[] restoreBuffers) {
        int array = residentArrays[resident];
        if (array != 0) GLES30.glBindVertexArray(array);
        else {
            bindBuffers(residentBuffers);
            residentAttributes(residentVertexOffsets[resident]);
        }
        glActiveTexture(GL_TEXTURE0 + PORTRAIT_UNIT);
        glBindTexture(GL_TEXTURE_2D, residentTexture);
        glDrawElements(GL_TRIANGLES, residentCounts[resident], GL_UNSIGNED_SHORT, residentIndexOffsets[resident]);
        if (array == 0) glDisableVertexAttribArray(jointBlend);
        glBindTexture(GL_TEXTURE_2D, bodyTexture);
        bindMesh(restoreArray, restoreBuffers);
    }

    /** lighting is DayCycle's [night, twilight, sunX, sunZ]. */
    void draw(Scene scene, NpcSystem npcs, float eyeX, float eyeY, float eyeZ, float[] lighting) {
        dailyPropCount = 0;
        java.util.Arrays.fill(dailyCoffeeTaken, false);
        if (program == 0) return;
        int lightingZone = -1, glassCount = 0;
        NpcSystem.Actor dog = null;
        NpcSystem.Actor vlad = scene.birthday.vladActor();
        for (int slot = 0; slot < NpcSystem.CAPACITY; slot++) {
            NpcSystem.Actor a = npcs.actorAt(slot);
            if (swims[slot] != null && (a == null || a.residentWater == null)) swims[slot] = null;
            if (a == null || a.storyAsleep && sleepingArtem == null || a.kind == NpcSystem.Kind.TRAFFIC && a.onBicycle) continue;
            boolean dogSkin = a.kind == NpcSystem.Kind.STORY
                    && a.storyDog && markDog.available();
            if (!visible(a, scene.planes, eyeX, eyeZ, dogSkin)) continue;
            if (dogSkin) {
                dog = a;
                continue;
            }
            if (lightingZone < 0) {
                glUseProgram(program);
                glUniformMatrix4fv(matrix, 1, false, scene.vp, 0);
                glUniform3f(sunUniform, lighting[2], .92f, lighting[3]);
                glUniform3f(eyeUniform, eyeX, eyeY, eyeZ);
                bindMesh(vao[0], buffers);
            }
            boolean indoors = scene.insideGrishaHall() || scene.world.interiorAt(a.x, a.z);
            int zone = indoors ? 1 : 0;
            if (zone != lightingZone) {
                uploadLighting(lighting, indoors);
                lightingZone = zone;
            }
            boolean rival = a.kind == NpcSystem.Kind.RIVAL;
            boolean grisha = a.kind == NpcSystem.Kind.STORY && a.appearance == NpcSystem.GRISHA_APPEARANCE;
            boolean artem = a.kind == NpcSystem.Kind.STORY && a.appearance == NpcSystem.ARTEM_APPEARANCE;
            boolean nurse = a.kind == NpcSystem.Kind.STORY && a.appearance == ClinicConversation.NURSE_APPEARANCE;
            boolean spectator = a.storySpectator >= 0;
            boolean jogger = a.residentJogger();
            int pedestrian = spectator ? VladCrowd.model(a.storySpectator)
                    : a.kind == NpcSystem.Kind.HUMAN ? a.pedestrianModel() : -1;
            float dx = a.x - eyeX, dz = a.z - eyeZ;
            boolean resident = a.kind == NpcSystem.Kind.HUMAN && residentTexture != 0;
            float detailRange = resident ? RESIDENT_DETAIL_DISTANCE_SQUARED : FACE_DETAIL_DISTANCE_SQUARED;
            int face = -1;
            if (faceTexture != 0) {
                if (a == vlad) face = NpcResidentFaces.VLAD;
                else if (!grisha && !artem && a.kind != NpcSystem.Kind.TRAFFIC && dx * dx + dz * dz <= detailRange)
                    face = faceProfile(a, nurse);
            }
            boolean fittedBody = face >= 0 && residentTexture != 0 && (resident || a == vlad);
            boolean detailedPedestrian = pedestrian >= 0 && pedestrian < pedestrianCounts.length
                    && (spectator || dx * dx + dz * dz <= PEDESTRIAN_DETAIL_DISTANCE_SQUARED);
            Style[] styles = rival ? COURIERS : HUMANS;
            int index = a.appearance % styles.length;
            Style style = grisha ? GRISHA : artem ? ARTEM : nurse ? CLINIC_NURSE : detailedPedestrian
                    ? (spectator ? SPECTATORS[a.storySpectator] : PEDESTRIAN_STYLE)
                    : styles[index < 0 ? index + styles.length : index];
            if (a.kind == NpcSystem.Kind.TRAFFIC) style = TRAFFIC_RIDERS[a.appearance];
            if (jogger) style = tracksuit(a.dialoguePersona);
            float seat = scene.birthday.mark.guestSeat(a);
            if (a.storyAsleep) {
                uploadStoryPose(sleepingArtem.model, sleepingArtem.pose, sleepingArtem.extra);
                glUniform3fv(paletteUniform, 4, sleepingArtem.palette, 0);
            } else {
                uploadPose(scene, a, rival, style, seat, slot);
                glUniform3fv(paletteUniform, 4, style.palette, 0);
                if (dailyGrip > .5f) captureDailyProp(a);
                if (dailyClips != null && dailyGrip > .5f
                        && (a.dailyClip == NpcDailyClip.COFFEE_SIP || a.dailyClip == NpcDailyClip.COFFEE_PICKUP)) {
                    for (int i = 0; i < NpcDailySite.ALL.length; i++) {
                        NpcDailySite site = NpcDailySite.ALL[i];
                        if (site.kind == NpcDailySite.Kind.COFFEE && Math.abs(a.x - site.x) < .45f
                                && Math.abs(a.z - site.z) < .45f) dailyCoffeeTaken[i] = true;
                    }
                }
            }
            int first = grisha ? humanIndices + rivalIndices : rival ? humanIndices : 0;
            int count = grisha ? grishaIndices - grishaGlassIndices : rival ? rivalIndices : humanIndices;
            int texture = grisha ? portraitTexture : 0;
            if (grisha && grishaGlassIndices > 0 && glassesNear(a, eyeX, eyeY, eyeZ)) {
                glassSlots[glassCount++] = slot;
            } else if (artem && artemIndices > 0) {
                first = humanIndices + rivalIndices + grishaIndices;
                count = artemIndices;
                texture = artemTexture;
            } else if (jogger) {
                int model = detailedPedestrian ? pedestrian + 1 : 0;
                first = joggerStarts[model];
                count = joggerCounts[model];
            } else if (detailedPedestrian) {
                first = pedestrianStarts[pedestrian];
                count = pedestrianCounts[pedestrian];
            }
            if (texture != 0) {
                glActiveTexture(GL_TEXTURE0 + PORTRAIT_UNIT);
                glBindTexture(GL_TEXTURE_2D, texture);
            }
            SeryogaStaging staging = scene.seryogaStaging;
            boolean isPasser = a.id == staging.passerId;
            boolean clinicSpeaker = scene.clinic.speaking(a.id);
            boolean social = !a.storyAsleep && (socialPose[0] != 0f || socialPose[1] != 0f || socialPose[2] > 0f);
            boolean artemCloth = artem && artemIndices > 0 && worldArtemMotion != null && !a.storyAsleep;
            boolean dailyArm = !a.storyAsleep && dailyArmYaw != 0f;
            boolean swimmer = !a.storyAsleep && residentSwimmer;
            boolean paddle = swimmer && residentPaddle;
            try {
                if (swimmer) glUniform2f(wetnessUniform, a.residentWater.clothingWet(), a.residentWater.hairWet());
                if (jogger) bindMesh(activityVao[0], activityBuffers);
                if (dailyArm) glUniform1f(seryogaGripUniform, dailyArmYaw);
                if (social) {
                    if (socialPose[2] > 0f)
                        socialPose[3] = face >= 0 ? faceMouth[face]
                                : detailedPedestrian ? PEDESTRIAN_MOUTH_HEIGHTS[pedestrian] : STOCK_MOUTH_HEIGHT;
                    glUniform4fv(socialPoseUniform, 1, socialPose, 0);
                }
                if (artemCloth) {
                    if (artemWorldId != a.id) {
                        worldArtemMotion.reset();
                        artemWorldId = a.id;
                    }
                    worldArtemMotion.sample(a.elapsed, 10f, pose, 0f);
                    glUniform2f(artemClothUniform, worldArtemMotion.left, worldArtemMotion.right);
                }
                if (seat > 0f) glUniform1f(markSeatUniform, seat);
                if (isPasser) glUniform2f(seryogaFaceUniform, staging.headPitch, 0f);
                else if (clinicSpeaker) glUniform2f(seryogaFaceUniform, scene.clinic.nod(), -scene.clinic.jaw());
                if (fittedBody) drawResidentBody(face, jogger ? activityVao[0] : vao[0], jogger ? activityBuffers : buffers);
                else {
                    if (face >= 0) prepareResidentBody(face);
                    glDrawElements(GL_TRIANGLES, count, GL_UNSIGNED_SHORT, first * Short.BYTES);
                }
                if (face >= 0)
                    drawResidentFace(face, jogger ? activityVao[0] : vao[0], jogger ? activityBuffers : buffers,
                            texture != 0 ? texture : bodyTexture);
                if (paddle) {
                    if (!jogger) bindMesh(activityVao[0], activityBuffers);
                    glUniform2f(wetnessUniform, 0f, 0f);
                    travelPose.paddle();
                    glUniform4fv(ragdollUniform, 3, travelPose.parts, 0);
                    glDrawElements(GL_TRIANGLES, paddleCount, GL_UNSIGNED_SHORT, paddleFirst * Short.BYTES);
                }
                if (nurse) {
                    bindMesh(clinicVao[0], clinicBuffers);
                    glDrawElements(GL_TRIANGLES, clinicNurseIndices, GL_UNSIGNED_SHORT, 0);
                    bindMesh(vao[0], buffers);
                }
            } finally {
                if (face >= 0) glUniform1f(faceModeUniform, 0f);
                if (jogger || paddle) bindMesh(vao[0], buffers);
                if (swimmer) glUniform2f(wetnessUniform, 0f, 0f);
                if (dailyArm) glUniform1f(seryogaGripUniform, 0f);
                if (social) glUniform4f(socialPoseUniform, 0f, 0f, 0f, 0f);
                if (artemCloth) glUniform2f(artemClothUniform, 0f, 0f);
                if (isPasser || clinicSpeaker) glUniform2f(seryogaFaceUniform, 0f, 0f);
                if (seat > 0f) glUniform1f(markSeatUniform, 0f);
                if (a.storyAsleep) resetStoryPose();
                if (texture != 0) glBindTexture(GL_TEXTURE_2D, bodyTexture);
            }
        }
        if (lightingZone >= 0) {
            if (glassCount != 0) drawGlasses(scene, npcs, lighting, glassCount);
            if (scene.insideGrishaHall()) {
                glUniform4f(storyPoseUniform, 0f, 0f, 0f, 0f);
                glUniform1f(seryogaGripUniform, 0f);
            }
            unbindMesh(vao[0]);
        }
        if (dog != null) markDog.draw(scene, dog, eyeX, eyeY, eyeZ, lighting, bodyTexture);
    }

    private static Style tracksuit(int persona) {
        switch (NpcDialogue.Actor.forIndex(persona)) {
            case NIKA: return NIKA_RUN;
            case PASHA: return PASHA_RUN;
            default: return TIKHON_RUN;
        }
    }

    /** Draw at the miniature's planted soles. Heading zero faces north (-Z). */
    void drawSeryoga(Scene scene, float eyeX, float eyeY, float eyeZ, float[] lighting,
                     float x, float y, float z, float heading, float sitting, float talking,
                     float startled, float time, float toast) {
        if (program == 0 || seryogaIndices == 0) return;
        float seated = unit(sitting), speech = unit(talking), flinch = unit(startled);
        float raised = seated * unit(toast);
        setSeryogaPose(x, y, z, heading, seated, speech, flinch, time, raised);
        float syllable = (float) Math.sin(time * 10.7f);
        float mouth = speech * (.12f + .88f * syllable * syllable) * (1f - .83f * raised);
        float nod = -.079f * seated + .17f * flinch - .021f * mouth - .14f * raised
                + .015f * (float) Math.sin(time * 2.22f);

        glUseProgram(program);
        clearWalking();
        glUniformMatrix4fv(matrix, 1, false, scene.vp, 0);
        glUniform3f(sunUniform, lighting[2], .92f, lighting[3]);
        glUniform3f(eyeUniform, eyeX, eyeY, eyeZ);
        uploadLighting(lighting, scene.world.interiorAt(x, z));
        glUniform4fv(poseUniform, 8, pose, 0);
        glUniform3fv(paletteUniform, 4, SERYOGA.palette, 0);
        glUniform1f(ragdollWeightUniform, 0f);
        glUniform2f(seryogaFaceUniform, nod, mouth);
        glUniform1f(seryogaGripUniform, -seated * .095f - .255f * raised);
        bindMesh(seryogaVao[0], seryogaBuffers);
        try {
            glDrawElements(GL_TRIANGLES, seryogaIndices, GL_UNSIGNED_SHORT, 0);
            if (seated > .02f && thimbleIndices != 0)
                glDrawElements(GL_TRIANGLES, thimbleIndices, GL_UNSIGNED_SHORT, seryogaIndices * Short.BYTES);
        } finally {
            glUniform2f(seryogaFaceUniform, 0f, 0f);
            glUniform1f(seryogaGripUniform, 0f);
            unbindMesh(seryogaVao[0]);
        }
    }

    private void setSeryogaPose(float x, float y, float z, float heading, float seated,
                                float speech, float flinch, float time, float raised) {
        float breath = (float) Math.sin(time * 2.22f);
        float gesture = speech * (.56f + .44f * (float) Math.sin(time * 4.6f));
        pose[0] = x;
        pose[2] = z;
        rotation(3, heading);
        float drop = seated * (.248f + .007f * breath) + .021f * flinch;
        pose[5] = drop;
        rotation(6, -.025f - .32f * seated + .17f * flinch + .014f * breath + .027f * gesture);

        rotation(8, 1.64f * seated);
        rotation(10, -1.20f * seated);
        rotation(12, 1.70f * seated);
        rotation(14, -1.11f * seated);
        rotation(16, .04f + .44f * seated + .16f * flinch + .08f * gesture);
        rotation(18, .16f + .65f * seated + .24f * flinch + .13f * gesture);
        rotation(20, .06f + .26f * seated + .18f * flinch + .11f * gesture + .62f * raised);
        rotation(22, .21f + 1.26f * seated + .24f * flinch + .13f * gesture + 1.53f * raised);
        pose[24] = pose[25] = 0f;
        rotation(26, 0f);
        pose[28] = SERYOGA_SCALE * SERYOGA.width;
        pose[29] = SERYOGA_SCALE * SERYOGA.height;
        rotation(30, -.050f * seated + .040f * (float) Math.sin(time * .94f)
                + .045f * speech * (float) Math.sin(time * 3.1f));

        // Pin the lower shoe to the supplied floor as the articulated knees bend.
        float left = (HIP - KNEE) * pose[8] + (KNEE - ANKLE) * pose[10];
        float right = (HIP - KNEE) * pose[12] + (KNEE - ANKLE) * pose[14];
        float sole = HIP - ANKLE + SERYOGA_SOLE - drop - Math.max(left, right);
        pose[1] = y - pose[29] * sole;
    }

    private static float unit(float value) {
        return Math.max(0f, Math.min(1f, value));
    }

    MarkDogRenderer storyDog() { return markDog; }

    /** Draw an authored pose using the same rig as the pedestrians and the scene's current light. */
    void drawStory(Scene scene, float eyeX, float eyeY, float eyeZ, float[] lighting, boolean indoors,
                   int model, float[] palette, float[] storyPose, float[] extra) {
        if (program == 0 || storyPose[28] <= 0f || storyPose[29] <= 0f) return;
        int first = 0, count = humanIndices, texture = 0, glasses = 0;
        int face = -1;
        switch (model) {
            case 0:
                face = NpcDialogue.Actor.SEVA.ordinal();
                break;
            case 1:
                first = humanIndices + rivalIndices;
                glasses = grishaGlassIndices;
                count = grishaIndices - glasses;
                texture = portraitTexture;
                break;
            case 2:
                if (artemIndices != 0) {
                    first = humanIndices + rivalIndices + grishaIndices;
                    count = artemIndices;
                    texture = artemTexture;
                }
                break;
            case 3:
                count = seryogaIndices;
                break;
            case BirthdayStageData.LIZA_MODEL:
                face = NpcResidentFaces.LIZA;
                break;
            case BirthdayStageData.VLAD_GUEST_MODEL:
                face = SPECTATOR_FACES[VladCrowd.GUEST];
                int pedestrian = VladCrowd.model(VladCrowd.GUEST);
                if (pedestrianCounts[pedestrian] > 0) {
                    first = pedestrianStarts[pedestrian];
                    count = pedestrianCounts[pedestrian];
                    palette = SPECTATORS[VladCrowd.GUEST].palette;
                }
                break;
            default:
                return;
        }
        if (count == 0) return;
        float dx = storyPose[0] - eyeX, dz = storyPose[2] - eyeZ;
        boolean liza = model == BirthdayStageData.LIZA_MODEL;
        if (faceTexture == 0 || !liza && dx * dx + dz * dz > FACE_DETAIL_DISTANCE_SQUARED) face = -1;
        int array = model == 3 ? seryogaVao[0] : vao[0];
        int[] handles = model == 3 ? seryogaBuffers : buffers;
        glUseProgram(program);
        glUniformMatrix4fv(matrix, 1, false, scene.vp, 0);
        glUniform3f(sunUniform, lighting[2], .92f, lighting[3]);
        glUniform3f(eyeUniform, eyeX, eyeY, eyeZ);
        uploadLighting(lighting, indoors);
        uploadStoryPose(model, storyPose, extra);
        glUniform3fv(paletteUniform, 4, palette, 0);
        if (texture != 0) {
            glActiveTexture(GL_TEXTURE0 + PORTRAIT_UNIT);
            glBindTexture(GL_TEXTURE_2D, texture);
        }
        bindMesh(array, handles);
        LiveCutscene live = scene.liveCutscene;
        boolean artemCloth = model == 2 && artemIndices > 0 && storyArtemMotion != null && live != null;
        boolean fisherman = model == 0 && live != null && live.shot == LiveCutscene.Shot.CANAL_FISHERMAN;
        float lizaJaw = liza && live != null && face >= 0 ? live.lizaJaw() : 0f;
        try {
            if (artemCloth) {
                if (artemMotionClip != live) {
                    storyArtemMotion.reset();
                    artemMotionClip = live;
                }
                storyArtemMotion.sample(live.seconds(), 0f, storyPose, extra[0]);
                glUniform2f(artemClothUniform, storyArtemMotion.left, storyArtemMotion.right);
            }
            if (fisherman) glUniform2f(seryogaFaceUniform, 0f, -CanalFisherman.mouth(live.seconds()));
            if (lizaJaw > 0f) glUniform4f(socialPoseUniform, 0f, 0f, lizaJaw, faceMouth[face]);
            if (liza && face >= 0 && residentTexture != 0) drawResidentBody(face, array, handles);
            else {
                if (face >= 0) prepareResidentBody(face);
                glDrawElements(GL_TRIANGLES, count, GL_UNSIGNED_SHORT, first * Short.BYTES);
            }
            if (face >= 0) drawResidentFace(face, array, handles, bodyTexture);
            if (glasses != 0) drawStoryGlasses(first + count, glasses);
        } finally {
            if (face >= 0) glUniform1f(faceModeUniform, 0f);
            if (artemCloth) glUniform2f(artemClothUniform, 0f, 0f);
            if (fisherman) glUniform2f(seryogaFaceUniform, 0f, 0f);
            if (lizaJaw > 0f) glUniform4f(socialPoseUniform, 0f, 0f, 0f, 0f);
            resetStoryPose();
            if (texture != 0) glBindTexture(GL_TEXTURE_2D, bodyTexture);
            unbindMesh(array);
        }
    }

    private void uploadStoryPose(int model, float[] storyPose, float[] extra) {
        clearWalking();
        glUniform4fv(poseUniform, 8, storyPose, 0);
        glUniform1f(ragdollWeightUniform, 0f);
        glUniform4f(storyPoseUniform, extra[0], extra[1], extra[2], extra[3] - 1f);
        glUniform1f(storyHeadLiftUniform, model == 1 ? 0f : extra[4]);
        glUniform1f(grishaEarUniform, model == 1 ? extra[4] : 0f);
    }

    private void resetStoryPose() {
        glUniform4f(storyPoseUniform, 0f, 0f, 0f, 0f);
        glUniform1f(storyHeadLiftUniform, 0f);
        glUniform1f(grishaEarUniform, 0f);
    }

    private static void drawStoryGlasses(int first, int count) {
        glEnable(GL_BLEND);
        glBlendFunc(GL_SRC_ALPHA, GL_ONE_MINUS_SRC_ALPHA);
        glDepthMask(false);
        try {
            glDrawElements(GL_TRIANGLES, count, GL_UNSIGNED_SHORT, first * Short.BYTES);
        } finally {
            glDepthMask(true);
            glDisable(GL_BLEND);
        }
    }

    private void uploadLighting(float[] lighting, boolean indoors) {
        float night = lighting[0], twilight = lighting[1];
        if (indoors) {
            glUniform3f(lightingUniform, .99f - .03f * night, .95f - .06f * night, .88f - .11f * night);
        } else {
            glUniform3f(lightingUniform, (1f - .69f * night) * (1f + .16f * twilight),
                       (1f - .62f * night) * (1f - .08f * twilight),
                       (1f - .46f * night) * (1f - .17f * twilight));
        }
    }

    private void uploadPose(Scene scene, NpcSystem.Actor actor, boolean rival, Style style, float markSeat, int slot) {
        residentPaddle = residentSwimmer = false;
        clearWalking();
        setPose(actor, rival, style.height, style.width);
        NpcRagdoll ragdoll = actor.ragdoll;
        if (actor.inResidentTransport() && !actor.reactingToImpact() && (ragdoll == null || !ragdoll.active())
                && residentTravel(scene, actor, style, slot)) return;
        if (scene.insideGrishaHall()) {
            scene.applyHallOpponentPose(actor, pose, hallExtra);
            glUniform4fv(storyPoseUniform, 1, hallExtra, 0);
            glUniform1f(seryogaGripUniform, hallExtra[4]);
        }
        RideSystem.Vehicle bicycle = scene.couriers.bicycleFor(actor);
        if (bicycle != null) setCourierRidePose(bicycle, scene.world, style);
        if (markSeat > 0f) setMarkSeat(style, markSeat);
        if (bicycle == null && markSeat <= 0f && !scene.insideGrishaHall()) settleSteps(scene, actor, style, slot);
        else if (walking[slot] != null) walking[slot].clear();
        SeryogaStaging staging = scene.seryogaStaging;
        if (actor.id == staging.passerId && staging.armWeight > 0f && !actor.reactingToImpact())
            reachSeryogaCigarette(staging);
        glUniform4fv(poseUniform, 8, pose, 0);
        float weight = ragdoll == null || bicycle != null ? 0f : ragdoll.weight();
        glUniform1f(ragdollWeightUniform, weight);
        if (weight > 0f) {
            ragdoll.writeTransforms(ragdollPose);
            glUniform4fv(ragdollUniform, ragdollPose.length / 4, ragdollPose, 0);
        }
    }

    private void clearWalking() {
        glUniform4f(feetUniform, 0f, 0f, 0f, 0f);
        glUniform3f(stepTurningUniform, 0f, 0f, 0f);
    }

    private void settleSteps(Scene scene, NpcSystem.Actor actor, Style style, int slot) {
        NpcWalkingPose step = walking[slot];
        float dx = actor.x - scene.runner.x, dz = actor.z - scene.runner.z;
        if (dx * dx + dz * dz > 18f * 18f || actor.speed <= .06f || actor.onBicycle || actor.outingPitch != 0f
                || actor.storyDance > 0f || actor.outingDance > 0f || actor.storyCrouch > 0f
                || actor.fall > 0f || actor.kneel > 0f || actor.reactingToImpact()
                || actor.attackPose != 0f || actor.socialBrace > 0f
                || actor.dailyClip != NpcDailyClip.NONE || Float.isFinite(actor.conversationPoseTime())
                || Float.isFinite(actor.mantlePoseTime()) || Float.isFinite(actor.descentPoseTime())) {
            if (step != null) step.clear();
            return;
        }
        if (step == null) walking[slot] = step = new NpcWalkingPose();
        step.sample(scene.world, actor, style.width, style.height, actor.running, actor.swing);
        solveLimb(8, step.forward[0], HIP - pose[5] - step.height[0], HIP - KNEE, KNEE - ANKLE, 1f);
        solveLimb(12, step.forward[1], HIP - pose[5] - step.height[1], HIP - KNEE, KNEE - ANKLE, 1f);
        glUniform4f(feetUniform, step.pitch[0], step.pitch[1], step.shift[0], step.shift[1]);
        float sway = .036f * actor.swing * (float) Math.sin(actor.phase * 2f * PI);
        glUniform3f(stepTurningUniform, step.twist[0], step.twist[1], sway);
    }

    private boolean residentTravel(Scene scene, NpcSystem.Actor actor, Style style, int slot) {
        if (actor.residentRide != null) {
            scene.rides.residentRiderPose(actor.residentRide, grips);
            travelPose.vehicle(actor.residentRide, grips, style.height, style.width);
        } else {
            WaterSystem water = actor.residentWater;
            Runner runner = actor.residentWaterRunner;
            if (water == null || runner == null) return false;
            ResidentSwim swim = swims[slot];
            if (swim == null || swim.session != water || swim.id != actor.id)
                swims[slot] = swim = new ResidentSwim(actor);
            float dt = Math.max(0f, Math.min(.10f, actor.elapsed - swim.lastFrame));
            swim.lastFrame = actor.elapsed;
            travelPose.water(water, runner, swim.pose, dt, pose, style.height, style.width);
            residentSwimmer = true;
            residentPaddle = water.riding() && swim.pose.seatedWeight() > .18f;
        }
        socialPose[0] = socialPose[1] = socialPose[2] = 0f;
        dailyArmYaw = dailyGrip = 0f;
        glUniform4fv(poseUniform, 8, pose, 0);
        glUniform1f(ragdollWeightUniform, 1f);
        glUniform4fv(ragdollUniform, travelPose.parts.length / 4, travelPose.parts, 0);
        return true;
    }

    private void reachSeryogaCigarette(SeryogaStaging staging) {
        // Invert the same yaw, scale and hip rotation as the NPC vertex shader.
        float z = (pose[3] * (staging.gripZ - pose[2]) - pose[4] * (staging.gripX - pose[0])) / pose[28];
        float y = (staging.gripY - pose[1]) / pose[29] - HIP + pose[5];
        float forward = pose[7] * y - pose[6] * z;
        float down = SHOULDER - HIP - (pose[6] * y + pose[7] * z);
        float upper = SHOULDER - ELBOW, palmY = ELBOW - .850f, palmZ = .018f;
        float lower = (float) Math.hypot(palmY, palmZ);
        float distance = Math.max(.001f, Math.min((float) Math.hypot(forward, down), upper + lower));
        float axis = (float) Math.atan2(forward, down);
        blendRotation(20, axis - angleBetween(upper, distance, lower), staging.armWeight);
        blendRotation(22, axis + angleBetween(lower, distance, upper) - (float) Math.atan2(palmZ, palmY),
                staging.armWeight);
    }

    private static boolean glassesNear(NpcSystem.Actor actor, float eyeX, float eyeY, float eyeZ) {
        float dx = actor.x - eyeX, dy = actor.y + 1.62f - eyeY, dz = actor.z - eyeZ;
        return dx * dx + dy * dy + dz * dz <= GLASS_DISTANCE_SQUARED;
    }

    private void drawGlasses(Scene scene, NpcSystem npcs, float[] lighting, int count) {
        int start = (humanIndices + rivalIndices + grishaIndices - grishaGlassIndices) * Short.BYTES;
        // Depth testing stays on. Draw through the clear lenses after every opaque NPC.
        glEnable(GL_BLEND);
        glBlendFunc(GL_SRC_ALPHA, GL_ONE_MINUS_SRC_ALPHA);
        glDepthMask(false);
        try {
            for (int i = 0; i < count; i++) {
                NpcSystem.Actor actor = npcs.actorAt(glassSlots[i]);
                uploadLighting(lighting, scene.world.interiorAt(actor.x, actor.z));
                float seat = scene.birthday.mark.guestSeat(actor);
                uploadPose(scene, actor, false, GRISHA, seat, glassSlots[i]);
                glUniform1f(markSeatUniform, seat);
                glDrawElements(GL_TRIANGLES, grishaGlassIndices, GL_UNSIGNED_SHORT, start);
            }
        } finally {
            glUniform1f(markSeatUniform, 0f);
            glDepthMask(true);
            glDisable(GL_BLEND);
        }
    }

    private static boolean visible(NpcSystem.Actor a, float[] planes, float eyeX, float eyeZ, boolean dog) {
        float dx = a.x - eyeX, dz = a.z - eyeZ;
        if (dx * dx + dz * dz > 64f * 64f) return false;
        boolean falling = a.fall > 0f || a.ragdoll != null && a.ragdoll.active();
        boolean reaching = a.gesture == NpcAgent.Gesture.POINT || a.gesture == NpcAgent.Gesture.WAVE
                || a.attackPose != 0f || a.dailyClip != NpcDailyClip.NONE;
        float vertical = a.dailyClip == NpcDailyClip.STRETCH ? 1.34f : 1.07f;
        float radius = dog ? 1.14f : falling || a.storyAsleep ? 2.1f : reaching ? 1.08f : .79f;
        if (a.residentWater != null) { radius = 1.8f; vertical = 1.55f; }
        else if (a.residentRide != null) radius = 1.34f;
        for (int i = 0; i < 24; i += 4) {
            float x = planes[i], y = planes[i + 1], z = planes[i + 2];
            float center = x * a.x + y * (a.y + .90f) + z * a.z + planes[i + 3];
            if (center + radius * (Math.abs(x) + Math.abs(z)) + vertical * Math.abs(y) < 0f) return false;
        }
        return true;
    }

    private void setPose(NpcSystem.Actor a, boolean rival, float height, float width) {
        socialPose[0] = socialPose[1] = socialPose[2] = socialPose[3] = 0f;
        dailyArmYaw = dailyGrip = 0f;
        float swing = a.swing * (1f - a.fall);
        float wave = (float) Math.cos(a.phase * 2f * PI);
        float bob = (float) Math.cos(a.phase * 4f * PI);
        float run = a.running;
        float drawBack = Math.max(0f, -a.attackPose);
        float extension = Math.max(0f, a.attackPose);
        float impactRecoil = a.reactingToImpact() ? a.recoil : 0f;
        boolean story = a.kind == NpcSystem.Kind.STORY;
        float dance = (story ? a.storyDance : a.outingDance) * (1f - a.fall);
        float crouch = story ? a.storyCrouch * (1f - a.fall) : 0f;
        boolean gesturing = dance > 0f || crouch > 0f;
        float beat = dance > 0f ? (float) Math.sin((story ? a.elapsed : a.dailyClipTime) * 3.2f * PI) : 0f;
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
        lean += .11f * impactRecoil;
        if (gesturing) lean += .12f * rock - .36f * crouch;
        float grab = a.storyGrapple * (1f - a.fall);
        lean -= .34f * grab;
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
        if (a.residentJogger()) {
            left += .13f * run;
            right += .13f * run;
            elbow += .80f * run;
        }
        if (gesturing) {
            float raise = .52f * dance + .23f * crouch;
            left += raise - .62f * rock;
            right += raise + .62f * rock;
            elbow += .42f * dance + .32f * crouch;
        }
        float cheer = a.storyCheer * (1f - a.fall);
        left += .68f * cheer;
        right += 1.02f * cheer;
        elbow += .62f * cheer;
        left += -.74f * drawBack + .10f * extension;
        right += -1.56f * drawBack + .31f * extension;
        left -= .47f * impactRecoil;
        right -= .61f * impactRecoil;
        left += (1.14f - left) * grab;
        right += (1.27f - right) * grab;
        elbow += (.52f - elbow) * grab;
        rotation(16, left);
        rotation(18, left + elbow + Math.max(0f, left * .14f));
        rotation(20, right);
        rotation(22, right + elbow + Math.max(0f, right * .14f));
        pose[24] = a.impactX;
        pose[25] = a.impactZ;
        rotation(26, a.fall * NpcSystem.FALL_ANGLE);
        if (a.outingPitch != 0f || a.outingLift != 0f) {
            pose[1] += a.outingLift;
            pose[24] = pose[4];
            pose[25] = -pose[3];
            rotation(26, -a.outingPitch);
        }
        pose[28] = width;
        pose[29] = height;
        rotation(30, gesturing ? a.lookYaw + .13f * rock : a.lookYaw);
        float jumpTime = a.conversationPoseTime();
        if (Float.isFinite(jumpTime)) conversationJumpPose(jumpTime);
        float mantleTime = a.mantlePoseTime();
        if (Float.isFinite(mantleTime)) mantlePose(mantleTime);
        float descentTime = a.descentPoseTime();
        if (Float.isFinite(descentTime)) descentPose(descentTime);
        if (a.livingHuman() && !a.onBicycle && !a.storyOnMark && !a.reactingToImpact()
                && a.fall == 0f && a.kneel == 0f && (a.ragdoll == null || !a.ragdoll.active())
                && !Float.isFinite(jumpTime) && !Float.isFinite(mantleTime) && !Float.isFinite(descentTime)) {
            if (dailyClips != null && a.dailyClip != NpcDailyClip.NONE) applyDailyPose(a);
            else if (a.gesture != NpcAgent.Gesture.NONE || a.socialListen > 0f || a.socialBrace > 0f || a.speechEnergy > 0f)
                applySocialPose(a);
        }
    }

    private void applyDailyPose(NpcSystem.Actor actor) {
        dailyClips.sample(actor.dailyClip, actor.dailyClipTime, dailyFrame);
        float root = dailyFrame[NpcDailyClips.ROOT_FORWARD] * pose[28];
        pose[0] += pose[4] * root;
        pose[2] -= pose[3] * root;
        pose[5] = dailyFrame[NpcDailyClips.HIP_DROP];
        rotation(6, dailyFrame[NpcDailyClips.TORSO_PITCH]);
        float standing = HIP - ANKLE - pose[5];
        solveLimb(8, dailyFrame[NpcDailyClips.LEFT_STEP], standing - dailyFrame[NpcDailyClips.LEFT_LIFT],
                HIP - KNEE, KNEE - ANKLE, 1f);
        solveLimb(12, dailyFrame[NpcDailyClips.RIGHT_STEP], standing - dailyFrame[NpcDailyClips.RIGHT_LIFT],
                HIP - KNEE, KNEE - ANKLE, 1f);
        rotation(16, dailyFrame[NpcDailyClips.LEFT_UPPER]);
        rotation(18, dailyFrame[NpcDailyClips.LEFT_FOREARM]);
        rotation(20, dailyFrame[NpcDailyClips.RIGHT_UPPER]);
        rotation(22, dailyFrame[NpcDailyClips.RIGHT_FOREARM]);
        rotation(30, dailyFrame[NpcDailyClips.HEAD_YAW]);
        socialPose[0] = dailyFrame[NpcDailyClips.HEAD_PITCH];
        dailyArmYaw = dailyFrame[NpcDailyClips.RIGHT_ARM_YAW];
        dailyGrip = dailyFrame[NpcDailyClips.PROP_GRIP];
    }

    private void captureDailyProp(NpcSystem.Actor actor) {
        // Follow the same shoulder, wrist, torso and heading transforms as the vertex shader.
        float upper = ELBOW - SHOULDER, lower = PALM_Y - ELBOW;
        float y = SHOULDER + upper * pose[20] + lower * pose[22] - PALM_Z * pose[23] - HIP;
        float armZ = upper * pose[21] + lower * pose[23] + PALM_Z * pose[22];
        float c = (float) Math.cos(dailyArmYaw), s = (float) Math.sin(dailyArmYaw);
        float handFromPivot = RIGHT_PALM_X - .194f;
        float armYawZ = armZ * c + handFromPivot * s;
        float x = (.194f + handFromPivot * c - armZ * s) * pose[28];
        float z = (armYawZ * pose[6] + y * pose[7]) * pose[28];
        float handY = (HIP - pose[5] + y * pose[6] - armYawZ * pose[7]) * pose[29];
        DailyPropPose prop = dailyProps[dailyPropCount];
        if (prop == null) dailyProps[dailyPropCount] = prop = new DailyPropPose();
        dailyPropCount++;
        prop.x = pose[0] + x * pose[3] - z * pose[4];
        prop.y = pose[1] + handY;
        prop.z = pose[2] + x * pose[4] + z * pose[3];
        prop.heading = actor.heading;
        prop.phone = actor.dailyClip == NpcDailyClip.PHONE;
        prop.tilt = dailyFrame[NpcDailyClips.PROP_TILT];
    }

    private void applySocialPose(NpcSystem.Actor actor) {
        socialPose[2] = unit(actor.speechEnergy);
        // Legs take over as soon as the resident begins to leave or retreat.
        float planted = 1f - easePose((actor.speed - .12f) / .52f);
        if (planted == 0f) return;
        float brace = unit(actor.socialBrace) * planted;
        float calm = 1f - brace;
        float attention = unit(actor.socialListen) * planted * calm;
        float speech = socialPose[2] * planted * calm;
        if (attention + speech > 0f) {
            float emphasis = speech * (float) Math.sin(.4f + actor.elapsed * 7.2f);
            offsetRotation(6, -.068f * attention - .041f * speech + .023f * emphasis);
            if (attention > 0f && actor.lookYaw != 0f) offsetRotation(30, -.72f * attention * actor.lookYaw);
            socialPose[0] = -.055f * attention - .026f * speech + .028f * emphasis;
        }
        if (brace > 0f) {
            float drop = .128f * brace;
            float standing = HIP - ANKLE - pose[5];
            pose[5] += drop;
            braceLeg(8, -.205f, standing, drop, brace);
            braceLeg(12, .175f, standing, drop, brace);
            offsetRotation(6, .16f * brace);
            blendRotation(16, .64f, brace);
            blendRotation(18, 2.54f, brace);
            blendRotation(20, .78f, brace);
            blendRotation(22, 2.45f, brace);
            socialPose[0] -= .13f * brace;
        }

        float phase = unit(actor.gesturePhase);
        float hold = easePose(phase / .23f) * (1f - easePose((phase - .70f) / .30f));
        float gesture = hold * planted * calm * calm;
        if (gesture == 0f) return;
        switch (actor.gesture) {
            case NOD:
                float dip = easePose((phase - .12f) / .22f) * (1f - easePose((phase - .44f) / .34f));
                socialPose[0] += (.11f - .45f * dip) * gesture;
                offsetRotation(6, -.038f * dip * gesture);
                break;
            case SHAKE_HEAD:
                offsetRotation(30, .45f * (float) Math.sin((phase - .10f) * 4f * PI) * gesture);
                socialPose[0] += .034f * gesture;
                break;
            case WAVE:
                float sway = (float) Math.sin(phase * 4f * PI);
                blendRotation(20, 1.20f + .075f * sway, gesture);
                blendRotation(22, 2.76f + .35f * sway, gesture);
                socialPose[1] = (.80f + .14f * sway) * gesture;
                break;
            case POINT:
                pointPose(actor, phase, gesture);
                break;
            default:
                break;
        }
    }

    private void braceLeg(int at, float target, float standing, float drop, float blend) {
        float thigh = HIP - KNEE, shin = KNEE - ANKLE;
        float forward = thigh * pose[at + 1] + shin * pose[at + 3];
        float down = thigh * pose[at] + shin * pose[at + 2];
        solveLimb(at, forward + (target - forward) * blend, down + (standing - down) * blend - drop,
                thigh, shin, 1f);
    }

    private void pointPose(NpcSystem.Actor actor, float phase, float blend) {
        float difference = actor.gestureYaw - actor.heading;
        float bearing = (float) Math.atan2(Math.sin(difference), Math.cos(difference));
        float shoulderTurn = Math.max(-1.13f, Math.min(1.13f, bearing));
        int arm = bearing < 0f ? 16 : 20;
        float raise = 1f - easePose((phase - .13f) / .23f);
        // Lead with a bent elbow, then hold the arm on the verified bearing.
        blendRotation(arm, 1.52f - .75f * raise, blend);
        blendRotation(arm + 2, 1.47f + .55f * raise, blend);
        offsetRotation(3, (bearing - shoulderTurn) * blend);
        offsetRotation(30, .36f * shoulderTurn * blend);
        socialPose[1] = shoulderTurn * blend;
    }

    private void mantlePose(float time) {
        float brace = easePose(time / .16f) * (1f - easePose((time - .34f) / .31f));
        float transfer = easePose((time - .20f) / .27f) * (1f - easePose((time - .65f) / .30f));
        float settle = easePose((time - .68f) / .16f) * (1f - easePose((time - .84f) / .16f));
        pose[5] += .20f * brace + .15f * transfer + .08f * settle;
        offsetRotation(6, -.68f * brace - .36f * transfer - .15f * settle);
        float vertical = HIP - ANKLE - pose[5];
        solveLimb(8, .07f * brace + .27f * transfer, vertical - .09f * transfer, HIP - KNEE, KNEE - ANKLE, 1f);
        solveLimb(12, -.07f * brace - .17f * transfer, vertical - .035f * transfer, HIP - KNEE, KNEE - ANKLE, 1f);
        offsetRotation(16, .50f * brace + .15f * transfer);
        offsetRotation(18, 1.02f * brace - .13f * transfer);
        offsetRotation(20, .46f * brace - .12f * transfer);
        offsetRotation(22, .96f * brace + .21f * transfer);
    }

    private void descentPose(float time) {
        conversationJumpPose(time);
        float air = time > 0f && time < 1f ? (float) Math.sin(PI * time) : 0f;
        offsetRotation(6, -.16f * air);
        offsetRotation(16, -.23f * air);
        offsetRotation(22, .13f * air);
    }

    private void conversationJumpPose(float time) {
        float load = time < 0f ? easePose(1f + time) : 1f - easePose(time / .22f);
        float air = time > 0f && time < 1f ? (float) Math.sin(PI * time) : 0f;
        float catchFloor = time > 1f ? (float) Math.sin(PI * (time - 1f)) : 0f;
        float flex = load + .56f * catchFloor;
        float drop = .16f * flex + .041f * air;
        pose[5] += drop;
        offsetRotation(6, -.29f * flex + .084f * air);
        float vertical = HIP - ANKLE - pose[5] - .074f * air * air;
        solveLimb(8, .035f * flex + .057f * air, vertical, HIP - KNEE, KNEE - ANKLE, 1f);
        solveLimb(12, -.030f * flex + .027f * air, vertical, HIP - KNEE, KNEE - ANKLE, 1f);
        float reach = -.46f * load + .94f * air + .27f * catchFloor;
        offsetRotation(16, .90f * reach);
        offsetRotation(18, .92f * reach + .26f * air + .16f * catchFloor);
        offsetRotation(20, reach);
        offsetRotation(22, reach + .31f * air + .19f * catchFloor);
    }

    private void offsetRotation(int at, float angle) {
        rotation(at, (float) Math.atan2(pose[at + 1], pose[at]) + angle);
    }

    private static float easePose(float t) {
        t = unit(t);
        return t * t * (3f - 2f * t);
    }

    private void setCourierRidePose(RideSystem.Vehicle vehicle, World world, Style style) {
        if (vehicle.kind == RideSystem.Kind.MOTORCYCLE) MotorcycleRig.pose(vehicle, world, grips);
        else if (vehicle.kind == RideSystem.Kind.SCOOTER) RideSystem.scooterPose(vehicle, world, grips);
        else BikeRig.pose(vehicle, world, grips);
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

    private void setMarkSeat(Style style, float blend) {
        pose[5] += (HIP - 1.20f / style.height - pose[5]) * blend;
        blendRotation(6, -.28f, blend);
        blendRotation(8, 1.03f, blend);
        blendRotation(10, -.42f, blend);
        blendRotation(12, .95f, blend);
        blendRotation(14, -.46f, blend);
        blendRotation(16, .65f, blend);
        blendRotation(18, 1.67f, blend);
        blendRotation(20, .73f, blend);
        blendRotation(22, 1.57f, blend);
        blendRotation(30, 0f, blend);
    }

    private void blendRotation(int at, float target, float weight) {
        float current = (float) Math.atan2(pose[at + 1], pose[at]);
        rotation(at, current + (target - current) * weight);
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

    private static final class PortraitMesh {
        private static final int MAX_VERTICES = 16_000, MAX_INDICES = 96_000;
        final ByteBuffer data;
        final int vertexCount, indexCount, glassIndices;

        private PortraitMesh(ByteBuffer data, int vertexCount, int indexCount, int glassIndices) {
            this.data = data;
            this.vertexCount = vertexCount;
            this.indexCount = indexCount;
            this.glassIndices = glassIndices;
        }

        static PortraitMesh read(InputStream source, boolean body) throws IOException {
            return read(source, body, body ? PORTRAIT_BODY : PORTRAIT_HEAD);
        }

        static PortraitMesh read(InputStream source, boolean body, String name) throws IOException {
            boolean thimble = SERYOGA_THIMBLE.equals(name);
            boolean wholeActor = thimble || SERYOGA_ACTOR.equals(name);
            int magic = thimble ? 0x54484d31 : wholeActor ? 0x53455231 : body ? 0x47524231 : 0x47525031;
            try (DataInputStream in = new DataInputStream(source)) {
                if (in.readInt() != magic) throw new IOException("Invalid magic in " + name);
                PortraitMesh mesh = readPayload(in, body, wholeActor, name);
                if (in.read() != -1) throw new IOException("Trailing data in " + name);
                return mesh;
            }
        }

        static PortraitMesh[] readPedestrians(InputStream source) throws IOException {
            try (DataInputStream in = new DataInputStream(source)) {
                if (in.readInt() != 0x4e504331 || in.readUnsignedByte() != NpcSystem.STREET_MODELS)
                    throw new IOException("Invalid NPC1 pedestrian mesh bank");
                PortraitMesh[] models = new PortraitMesh[NpcSystem.STREET_MODELS];
                for (int i = 0; i < models.length; i++) models[i] = readPayload(in, false, true, PEDESTRIANS);
                if (in.read() != -1) throw new IOException("Trailing pedestrian mesh data");
                return models;
            }
        }

        private static PortraitMesh readPayload(DataInputStream in, boolean body, boolean wholeActor, String name) throws IOException {
            boolean grishaHead = PORTRAIT_HEAD.equals(name);
            int vertices = Integer.reverseBytes(in.readInt());
            int indices = Integer.reverseBytes(in.readInt());
            if (vertices <= 0 || vertices > MAX_VERTICES
                    || indices <= 0 || indices > MAX_INDICES || indices % 3 != 0)
                throw new IOException("Invalid counts in " + name);
            int vertexBytes = vertices * STRIDE;
            byte[] payload = new byte[vertexBytes + indices * Short.BYTES];
            in.readFully(payload);
            ByteBuffer data = ByteBuffer.wrap(payload).order(ByteOrder.LITTLE_ENDIAN);
            for (int i = 0; i < vertexBytes; i += STRIDE) {
                int part = data.get(i + 15) & 255;
                int material = data.get(i + 19) & 255;
                boolean invalidPart = wholeActor ? part > HEAD : body ? part >= HEAD
                        : part != HEAD && !(grishaHead && part == HEAD + 1);
                if (!finite(data.getFloat(i)) || !finite(data.getFloat(i + 4)) || !finite(data.getFloat(i + 8))
                        || (data.get(i + 12) | data.get(i + 13) | data.get(i + 14)) == 0
                        || invalidPart || material > (wholeActor || body ? PAINT : GLASS))
                    throw new IOException("Invalid vertex " + i / STRIDE + " in " + name);
            }
            int glassIndices = 0;
            for (int i = vertexBytes; i < payload.length; i += 3 * Short.BYTES) {
                int a = data.getShort(i) & 0xffff;
                int b = data.getShort(i + 2) & 0xffff;
                int c = data.getShort(i + 4) & 0xffff;
                if (a >= vertices || b >= vertices || c >= vertices)
                    throw new IOException("Index outside " + name + " vertex range");
                int material = renderMaterial(data, a);
                if (renderMaterial(data, b) != material || renderMaterial(data, c) != material)
                    throw new IOException("Mixed rendering materials in " + name + " triangle");
                if (material == GLASS) glassIndices += 3;
                else if (glassIndices != 0)
                    throw new IOException("Lenses must form the final triangles in " + name);
            }
            if (name.equals(ARTEM_HEAD) && glassIndices != 0)
                throw new IOException("Unexpected lenses in " + name);
            return new PortraitMesh(data, vertices, indices, glassIndices);
        }

        private static boolean finite(float value) {
            return !Float.isNaN(value) && !Float.isInfinite(value);
        }

        private static int renderMaterial(ByteBuffer data, int vertex) {
            return Math.max(PAINT, data.get(vertex * STRIDE + 19));
        }
    }

    private static final class MeshData {
        private static final float[] ARTEM_CHEST_Y = {1.031f,1.094f,1.158f,1.216f,1.271f,
                1.315f,1.349f,1.380f,1.405f,1.435f};
        private static final float[] ARTEM_CHEST_LIFT = {0f,-.009f,-.011f,.002f,.014f,.021f,.021f,.017f,.008f,0f};
        private static final float[] ARTEM_CHEST_DEPTH = {0f,.044f,.114f,.182f,.222f,.205f,.169f,.117f,.054f,0f};
        final ByteBuffer vertices, indices, clinicVertices, clinicIndices, activityVertices, activityIndices;
        final int humanIndices, rivalIndices, grishaIndices, artemIndices;
        final int[] pedestrianStarts, pedestrianCounts;
        final int[] joggerStarts, joggerCounts;
        final int paddleFirst, paddleCount;
        private int indexBase;

        MeshData(PortraitMesh head, PortraitMesh body) {
            this(head, body, null);
        }

        MeshData(PortraitMesh head, PortraitMesh body, PortraitMesh artem) {
            this(head, body, artem, new PortraitMesh[0]);
        }

        MeshData(PortraitMesh head, PortraitMesh body, PortraitMesh artem, PortraitMesh[] pedestrians) {
            int bodyVertices = body == null ? 0 : body.vertexCount;
            int bodyIndices = body == null ? 0 : body.indexCount;
            int extraVertices = artem == null ? 0 : artem.vertexCount;
            int extraIndices = artem == null ? 0 : artem.indexCount;
            int joggerHeadVertices = 0, joggerHeadIndices = 0;
            for (PortraitMesh pedestrian : pedestrians) {
                extraVertices += pedestrian.vertexCount;
                extraIndices += pedestrian.indexCount;
                for (int i = 0; i < pedestrian.vertexCount; i++)
                    if (pedestrian.data.getFloat(i * STRIDE + 4) >= 1.43f) joggerHeadVertices++;
                joggerHeadIndices += pedestrian.indexCount;
            }
            // Artëm shares the original legs and hands, with a fitted jacket.
            int generatedVertexBytes = (artem == null ? 92_000 : 98_000) + 28_000 + joggerHeadVertices * STRIDE;
            int generatedIndexBytes = (artem == null ? 49_000 : 88_000) + 46_000 + joggerHeadIndices * Short.BYTES;
            vertices = ByteBuffer.allocateDirect(generatedVertexBytes + (head.vertexCount + bodyVertices + extraVertices) * STRIDE)
                    .order(ByteOrder.nativeOrder());
            indices = ByteBuffer.allocateDirect(generatedIndexBytes + (head.indexCount + bodyIndices + extraIndices) * Short.BYTES)
                    .order(ByteOrder.nativeOrder());
            person(Model.HUMAN);
            humanIndices = indices.position() / 2;
            person(Model.RIVAL);
            rivalIndices = indices.position() / 2 - humanIndices;
            if (body == null) person(Model.GRISHA);
            else appendMesh(body);
            appendMesh(head);
            grishaIndices = indices.position() / 2 - humanIndices - rivalIndices;
            int artemStart = indices.position();
            if (artem != null) {
                appendArtemClothes();
                appendMesh(artem);
            }
            artemIndices = (indices.position() - artemStart) / Short.BYTES;
            pedestrianStarts = new int[pedestrians.length];
            pedestrianCounts = new int[pedestrians.length];
            for (int i = 0; i < pedestrians.length; i++) {
                pedestrianStarts[i] = indices.position() / Short.BYTES;
                pedestrianCounts[i] = pedestrians[i].indexCount;
                appendMesh(pedestrians[i]);
            }
            if (vertexCount() > 65_536) throw new IllegalStateException("NPC mesh exceeds unsigned short index range");
            // Clinic accessories can share the human rig while using their own short indices.
            int clinicVertexStart = vertices.position(), clinicIndexStart = indices.position();
            indexBase = vertexCount();
            appendClinicNurse();
            int activityVertexStart = vertices.position(), activityIndexStart = indices.position();
            indexBase = vertexCount();
            joggerStarts = new int[pedestrians.length + 1];
            joggerCounts = new int[pedestrians.length + 1];
            appendTracksuit();
            int clothesEnd = indices.position();
            standardHead(false);
            joggerCounts[0] = (indices.position() - activityIndexStart) / Short.BYTES;
            for (int i = 0; i < pedestrians.length; i++) {
                int first = indices.position();
                joggerStarts[i + 1] = (first - activityIndexStart) / Short.BYTES;
                for (int at = activityIndexStart; at < clothesEnd; at += Short.BYTES)
                    indices.putShort(indices.getShort(at));
                appendJoggerHead(pedestrians[i]);
                joggerCounts[i + 1] = (indices.position() - first) / Short.BYTES;
            }
            paddleFirst = (indices.position() - activityIndexStart) / Short.BYTES;
            appendPaddle();
            paddleCount = (indices.position() - activityIndexStart) / Short.BYTES - paddleFirst;
            vertices.flip();
            indices.flip();
            activityVertices = splitTail(vertices, activityVertexStart);
            activityIndices = splitTail(indices, activityIndexStart);
            clinicVertices = splitTail(vertices, clinicVertexStart);
            clinicIndices = splitTail(indices, clinicIndexStart);
        }

        private static ByteBuffer splitTail(ByteBuffer buffer, int split) {
            ByteBuffer tail = buffer.duplicate();
            tail.position(split);
            buffer.limit(split);
            return tail.slice().order(buffer.order());
        }

        private void appendJoggerHead(PortraitMesh pedestrian) {
            ByteBuffer source = pedestrian.data;
            int[] mapping = new int[pedestrian.vertexCount];
            java.util.Arrays.fill(mapping, -1);
            for (int index = pedestrian.vertexCount * STRIDE; index < source.limit(); index += 6) {
                int a = source.getShort(index) & 0xffff, b = source.getShort(index + 2) & 0xffff;
                int c = source.getShort(index + 4) & 0xffff;
                if (source.get(a * STRIDE + 15) != HEAD && source.get(b * STRIDE + 15) != HEAD
                        && source.get(c * STRIDE + 15) != HEAD) continue;
                if (source.getFloat(a * STRIDE + 4) < 1.43f || source.getFloat(b * STRIDE + 4) < 1.43f
                        || source.getFloat(c * STRIDE + 4) < 1.43f) continue;
                triangle(joggerVertex(source, a, mapping), joggerVertex(source, b, mapping), joggerVertex(source, c, mapping));
            }
        }

        private int joggerVertex(ByteBuffer source, int original, int[] mapping) {
            if (mapping[original] >= 0) return mapping[original];
            int next = vertexCount(), offset = original * STRIDE;
            vertices.putFloat(source.getFloat(offset)).putFloat(source.getFloat(offset + 4))
                    .putFloat(source.getFloat(offset + 8));
            vertices.put(source.array(), offset + 12, STRIDE - 13);
            byte material = source.get(offset + 19);
            vertices.put(material == SKIN ? (byte) PAINT : material);
            return mapping[original] = next;
        }

        private void appendTracksuit() {
            final int seam = 0xded6bc, trim = 0x9caeaa;
            profile(TORSO, TROUSERS, WHITE, 12, 0f,
                    .817f,.007f,.117f,.069f, .863f,.007f,.146f,.087f, .973f,.007f,.140f,.092f);
            profile(TORSO, COAT, WHITE, 16, 0f,
                    .908f,.006f,.150f,.101f, .935f,.006f,.154f,.103f, 1.081f,.003f,.155f,.105f,
                    1.241f,.003f,.173f,.110f, 1.374f,.005f,.187f,.107f, 1.438f,.005f,.129f,.081f,
                    1.455f,.003f,.065f,.059f);
            profile(TORSO, COAT, 0xb2bdc0, 12, 0f,
                    1.423f,.004f,.071f,.061f, 1.465f,.004f,.069f,.058f, 1.479f,.004f,.059f,.052f);
            profile(TORSO, SKIN, WHITE, 10, 0f,
                    1.445f,.004f,.050f,.046f, 1.532f,-.010f,.049f,.054f);
            strip(TORSO, PAINT, 0xb1bbb7, 0f,.914f,-.100f, 0f,1.08f,-.104f,.007f);
            strip(TORSO, PAINT, 0xb1bbb7, 0f,1.08f,-.104f, 0f,1.38f,-.107f,.007f);
            strip(TORSO, PAINT, 0xb1bbb7, 0f,1.38f,-.107f, 0f,1.465f,-.061f,.007f);
            for (int side = -1; side <= 1; side += 2) {
                int thigh = side < 0 ? LEFT_THIGH : RIGHT_THIGH, arm = side < 0 ? LEFT_ARM : RIGHT_ARM;
                float x = side * .089f, shoulder = side * .196f;
                strip(TORSO, PAINT, seam, side * .022f, 1.333f,-.110f, side * .146f,1.387f,-.069f,.021f);
                strip(TORSO, PAINT, trim, side * .059f, 1.121f,-.104f, side * .120f,1.146f,-.081f,.012f);
                sportLimb(thigh, TROUSERS, seam, x, side,
                        .453f,0f,.051f,.051f, .573f,.007f,.058f,.057f, .727f,.013f,.075f,.071f, .890f,.009f,.078f,.079f);
                sportLimb(thigh + 1, TROUSERS, seam, x, side,
                        .108f,0f,.035f,.036f, .218f,.004f,.043f,.042f, .386f,.006f,.051f,.050f, .516f,0f,.055f,.050f);
                profile(thigh + 2, PAINT, 0x38484e, 10, x,
                        .009f,-.034f,.065f,.128f, .031f,-.033f,.064f,.131f, .065f,-.037f,.060f,.113f,
                        .113f,-.010f,.046f,.061f);
                profile(thigh + 2, PAINT, 0xdfdeda, 10, x,
                        .011f,-.034f,.066f,.129f, .027f,-.034f,.066f,.132f);
                sportLimb(arm, COAT, seam, shoulder, side,
                        1.081f,.002f,.048f,.047f, 1.205f,.004f,.052f,.054f,
                        1.343f,.005f,.060f,.061f, 1.422f,.006f,.055f,.053f);
                sportLimb(arm + 1, COAT, seam, shoulder, side,
                        .906f,.001f,.033f,.035f, 1.027f,.004f,.039f,.040f, 1.147f,.002f,.048f,.049f);
                profile(arm + 1, SKIN, WHITE, 8, shoulder,
                        .798f,-.006f,.021f,.023f, .843f,-.004f,.033f,.025f, .900f,0f,.030f,.025f, .919f,0f,.027f,.024f);
            }
        }

        private void sportLimb(int part, int baseMaterial, int panel, float center, int side, float... rings) {
            // A single fabric panel wraps the outer sleeve or leg and follows its rigid joint.
            profile(part, baseMaterial, WHITE, 12, center, rings);
            int first = vertexCount();
            for (int at = 0; at < rings.length; at += 4) {
                for (int edge = 0; edge < 2; edge++) {
                    float angle = (side < 0 ? PI : 0f) + (edge == 0 ? -.21f : .16f);
                    float c = (float) Math.cos(angle), s = (float) Math.sin(angle);
                    vertex(center + (rings[at + 2] + .002f) * c, rings[at],
                            rings[at + 1] + (rings[at + 3] + .002f) * s, c, 0f, s, part, PAINT, panel);
                }
                if (at > 0) {
                    int low = first + at / 2 - 2, high = low + 2;
                    triangle(low, high, high + 1);
                    triangle(low, high + 1, low + 1);
                }
            }
        }

        private void appendPaddle() {
            paddleTube(-.653f, .723f, .015f, 0x354248);
            paddleTube(-.655f, -.581f, .025f, 0x657579);
            float[] shape = {.612f,-.015f, .777f,-.065f, .936f,-.093f, 1.007f,-.071f, 1.035f,-.020f,
                    1.028f,.052f, .988f,.086f, .905f,.092f, .764f,.057f, .612f,.015f};
            int low = vertexCount(), size = shape.length / 2;
            for (int side = -1; side <= 1; side += 2) {
                for (int i = 0; i < size; i++)
                    vertex(shape[2*i], shape[2*i+1], side*.009f, 0f, 0f, side, TORSO, PAINT, 0x267e83);
                int first = side < 0 ? low : low + size;
                for (int i = 1; i < size - 1; i++) {
                    if (side > 0) triangle(first, first + i, first + i + 1);
                    else triangle(first, first + i + 1, first + i);
                }
            }
            for (int i = 0; i < size; i++) {
                int next = (i + 1) % size;
                triangle(low + i, low + next, low + size + next);
                triangle(low + i, low + size + next, low + size + i);
            }
        }

        private void paddleTube(float from, float to, float radius, int color) {
            int first = vertexCount(), sides = 8;
            for (int ring = 0; ring < 2; ring++) {
                for (int i = 0; i < sides; i++) {
                    float angle = 2f * PI * i / sides;
                    float c = (float) Math.cos(angle), s = (float) Math.sin(angle);
                    vertex(ring == 0 ? from : to, radius*c, radius*s, 0f,c,s, TORSO,PAINT,color);
                }
            }
            for (int i = 0; i < sides; i++) {
                int next = (i + 1) % sides;
                triangle(first + i, first + next, first + sides + next);
                triangle(first + i, first + sides + next, first + sides + i);
            }
        }

        private void appendClinicNurse() {
            profile(HEAD, HAIR, WHITE, 8, 0f,
                    1.633f,.116f,.018f,.013f, 1.685f,.128f,.044f,.040f, 1.729f,.110f,.014f,.013f);
            profile(HEAD, PAINT, 0xf1f5f2, 12, 0f,
                    1.710f,.012f,.090f,.099f, 1.720f,.012f,.097f,.108f,
                    1.812f,.010f,.111f,.114f, 1.824f,.010f,.108f,.111f);
            profile(HEAD, PAINT, 0x5d9598, 12, 0f,
                    1.721f,.012f,.099f,.110f, 1.732f,.012f,.101f,.112f);
            nurseCapCross(0f, -1f, .032f);
            // Conversation is usually seen in profile from the approach to the clinic.
            nurseCapCross(1f, 0f, .022f);
            nurseCapCross(-1f, 0f, .022f);
            strip(TORSO, PAINT, 0xf2f6ef, -.102f,1.309f,-.106f, -.053f,1.309f,-.114f,.034f);
            strip(TORSO, PAINT, 0x397d79, -.091f,1.309f,-.109f, -.064f,1.309f,-.114f,.005f);
            strip(TORSO, PAINT, 0x397d79, -.078f,1.320f,-.113f, -.078f,1.298f,-.113f,.005f);
        }

        private void nurseCapCross(float nx, float nz, float reach) {
            float bar = reach * .34f;
            nurseCapStripe(nx, nz, -reach, reach, -bar, bar);
            nurseCapStripe(nx, nz, -bar, bar, bar, reach);
            nurseCapStripe(nx, nz, -bar, bar, -reach, -bar);
        }

        private void nurseCapStripe(float nx, float nz, float left, float right, float low, float high) {
            float y = 1.775f, z = .011f;
            // Match the taper of the cap so the ink rests on the fabric.
            float lowX = nx * (.107f + .15f * low), highX = nx * (.107f + .15f * high);
            float lowZ = z + nz * (.113f + .065f * low), highZ = z + nz * (.113f + .065f * high);
            int base = vertexCount(), ink = 0x17616a;
            vertex(lowX - nz*left, y + low, lowZ + nx*left, nx,0f,nz, HEAD,PAINT,ink);
            vertex(highX - nz*left, y + high, highZ + nx*left, nx,0f,nz, HEAD,PAINT,ink);
            vertex(highX - nz*right, y + high, highZ + nx*right, nx,0f,nz, HEAD,PAINT,ink);
            vertex(lowX - nz*right, y + low, lowZ + nx*right, nx,0f,nz, HEAD,PAINT,ink);
            triangle(base, base + 1, base + 2);
            triangle(base, base + 2, base + 3);
        }

        private void appendArtemClothes() {
            for (int at = 0; at < humanIndices * Short.BYTES; at += 3 * Short.BYTES) {
                int vertex = (indices.getShort(at) & 0xffff) * STRIDE;
                int part = vertices.get(vertex + 15), material = vertices.get(vertex + 19);
                boolean trousers = part >= LEFT_THIGH && part < LEFT_ARM || part == TORSO && material == TROUSERS;
                boolean hands = (part == LEFT_ARM + 1 || part == RIGHT_ARM + 1) && material == SKIN;
                if (!trousers && !hands) continue;
                indices.putShort(indices.getShort(at)).putShort(indices.getShort(at + 2))
                       .putShort(indices.getShort(at + 4));
            }
            jacket();
        }

        private void jacket() {
            int start = vertexCount();
            float[] torso = {
                .904f,.004f,.151f,.091f, .923f,.003f,.157f,.093f, .951f,.005f,.159f,.093f,
                1.003f,.007f,.151f,.086f, 1.063f,.006f,.151f,.093f, 1.128f,.002f,.160f,.102f,
                1.180f,.001f,.167f,.104f, 1.248f,.001f,.181f,.105f, 1.311f,.005f,.189f,.101f,
                1.365f,.006f,.193f,.094f, 1.404f,.004f,.175f,.087f, 1.432f,.004f,.132f,.073f,
                1.450f,.004f,.077f,.061f
            };
            float[] fitted = refineJacketProfile(torso);
            profile(TORSO, COAT, WHITE, 32, 0f, fitted);
            profile(TORSO, COAT, 0xa5b3bb, 32, 0f,
                    .898f,.004f,.148f,.089f, .907f,.004f,.153f,.093f,
                    .925f,.003f,.158f,.095f, .941f,.004f,.159f,.094f);
            profile(TORSO, COAT, 0xb8c4c9, 32, 0f,
                    1.443f,.005f,.081f,.063f, 1.451f,.005f,.075f,.063f,
                    1.461f,.006f,.066f,.060f, 1.469f,.007f,.061f,.056f);

            // Align the zipper with the torso rings so it follows the bend over the chest.
            float[] centre = new float[fitted.length / 2 - 2];
            centre[1] = .941f;
            for (int offset = 8; offset < fitted.length - 4; offset += 4)
                centre[offset / 2 - 1] = fitted[offset];
            centre[centre.length - 1] = 1.449f;
            jacketSeam(torso, COAT, 0xb3c0c7, .013f, .0018f, centre);
            jacketSeam(torso, PAINT, 0x354148, .0048f, .0028f, centre);
            jacketSeam(torso, PAINT, 0x7e8c91, .0064f, .0036f, .002f,1.415f, .0035f,1.435f);
            for (int side = -1; side <= 1; side += 2) {
                float[] pocket = {side*.081f,1.162f, side*.101f,1.133f, side*.119f,1.104f};
                jacketSeam(torso, COAT, 0xa7b6bf, .012f, .0014f, pocket);
                jacketSeam(torso, PAINT, 0x36474f, .0033f, .0023f, pocket);
                jacketSeam(torso, COAT, 0xaebcc5, .0036f, .0015f,
                           side*.017f,1.305f, side*.066f,1.306f, side*.111f,1.310f, side*.149f,1.319f);

                int arm = side < 0 ? LEFT_ARM : RIGHT_ARM;
                float axis = side * .196f;
                int sleeve = vertexCount();
                profile(arm, COAT, WHITE, 20, axis,
                        1.090f,.003f,.046f,.049f, 1.136f,.002f,.049f,.051f, 1.191f,.003f,.052f,.055f,
                        1.250f,.004f,.057f,.061f, 1.316f,.004f,.064f,.064f, 1.366f,.006f,.067f,.064f,
                        1.398f,.007f,.061f,.057f, 1.429f,.008f,.020f,.028f);
                fitSleeve(sleeve, side);
                profile(arm + 1, COAT, WHITE, 20, axis,
                        .913f,-.001f,.034f,.036f, .949f,.001f,.038f,.040f, .994f,.003f,.042f,.044f,
                        1.052f,.005f,.047f,.046f, 1.106f,.004f,.050f,.050f, 1.146f,.002f,.049f,.050f);
                profile(arm + 1, COAT, 0xb4c0c5, 20, axis,
                        .907f,-.001f,.033f,.034f, .915f,-.001f,.035f,.036f, .941f,.001f,.038f,.041f,
                        .948f,.001f,.037f,.040f);
            }
            shapeArtemTorso(start);
        }

        private static float[] refineJacketProfile(float[] original) {
            // Refine where the front curves most, within the shared unsigned-short mesh bank.
            float[] heights = {1.031f,1.094f,1.156f,1.217f,1.274f,1.341f,1.385f};
            float[] rings = new float[original.length + 4 * heights.length];
            int extra = 0, at = 0;
            for (int from = 0; from < original.length; from += 4) {
                System.arraycopy(original, from, rings, at, 4);
                at += 4;
                while (from + 4 < original.length && extra < heights.length && heights[extra] < original[from + 4]) {
                    float height = heights[extra++], t = (height - original[from]) / (original[from + 4] - original[from]);
                    rings[at++] = height;
                    for (int axis = 1; axis < 4; axis++)
                        rings[at++] = original[from + axis] + t * (original[from + axis + 4] - original[from + axis]);
                }
            }
            return rings;
        }

        private void shapeArtemTorso(int start) {
            float[] surface = new float[15];
            // Shape the sewn torso and its seams together. The sleeves keep their original rig.
            for (int at = start * STRIDE; at < vertices.position(); at += STRIDE) {
                float x = vertices.getFloat(at), y = vertices.getFloat(at + 4), z = vertices.getFloat(at + 8);
                if (vertices.get(at + 15) != TORSO || y <= 1.023f || y >= 1.443f || z >= -.007f) continue;
                float nx = vertices.get(at + 12), ny = vertices.get(at + 13), nz = vertices.get(at + 14);
                float normal = 1f / (float)Math.sqrt(nx * nx + ny * ny + nz * nz);
                nx *= normal; ny *= normal; nz *= normal;
                boolean fromSide = Math.abs(ny) > .82f;
                float tx = fromSide ? 0f : nz, ty = fromSide ? -nz : 0f, tz = fromSide ? ny : -nx;
                float tangent = .0008f / (float)Math.sqrt(tx * tx + ty * ty + tz * tz);
                tx *= tangent; ty *= tangent; tz *= tangent;
                float bx = ny * tz - nz * ty, by = nz * tx - nx * tz, bz = nx * ty - ny * tx;
                artemSurface(surface, 0, x, y, z);
                artemSurface(surface, 3, x + tx, y + ty, z + tz);
                artemSurface(surface, 6, x - tx, y - ty, z - tz);
                artemSurface(surface, 9, x + bx, y + by, z + bz);
                artemSurface(surface, 12, x - bx, y - by, z - bz);
                vertices.putFloat(at + 4, surface[1]);
                vertices.putFloat(at + 8, surface[2]);
                float ax = surface[3] - surface[6], ay = surface[4] - surface[7], az = surface[5] - surface[8];
                bx = surface[9] - surface[12]; by = surface[10] - surface[13]; bz = surface[11] - surface[14];
                nx = ay * bz - az * by; ny = az * bx - ax * bz; nz = ax * by - ay * bx;
                float magnitude = (float)Math.sqrt(nx * nx + ny * ny + nz * nz);
                if (magnitude > 1e-10f) {
                    float pack = 127f / magnitude;
                    vertices.put(at + 12, (byte)Math.round(nx * pack));
                    vertices.put(at + 13, (byte)Math.round(ny * pack));
                    vertices.put(at + 14, (byte)Math.round(nz * pack));
                }
            }
        }

        private static void artemSurface(float[] out, int at, float x, float y, float z) {
            // The contact anchors in artem_cloth.py use this same closed jacket surface.
            float front = smoothRange(-z, .007f, .070f);
            float right = (x - .073f) / .136f, left = (x + .073f * .947f) / .128f;
            right = (float)Math.exp(-right * right);
            left = .93f * (float)Math.exp(-left * left);
            float split = right - left;
            float bust = .92f * front * (.79f * (left + right) + .21f * (float)Math.sqrt(split * split + .0144f));
            float height = y + .008f * (2f * smoothRange(x, -.083f, .083f) - 1f);
            float rib = 1f - .83f * smoothRange(Math.abs(x), .150f, .187f);
            float cloth = front * smoothRange(y, 1.031f, 1.150f) * (1f - smoothRange(y, 1.379f, 1.435f));
            float fold = .0041f * cloth * (float)Math.sin(118f * (y + .28f * Math.abs(x)))
                    * smoothRange(Math.abs(x), .050f, .16f);
            out[at] = x;
            out[at + 1] = y + bust * chestContour(height, ARTEM_CHEST_LIFT) * rib;
            out[at + 2] = z - bust * chestContour(height, ARTEM_CHEST_DEPTH) * rib + fold;
        }

        private static float smoothRange(float x, float lo, float hi) {
            float t = unit((x - lo) / (hi - lo));
            return t * t * (3f - 2f * t);
        }

        private static float chestContour(float height, float[] values) {
            int i = 0;
            while (i < ARTEM_CHEST_Y.length - 2 && height > ARTEM_CHEST_Y[i + 1]) i++;
            float distance = ARTEM_CHEST_Y[i + 1] - ARTEM_CHEST_Y[i];
            float t = unit((height - ARTEM_CHEST_Y[i]) / distance);
            float h = t * t * (3f - 2f * t);
            return (1f - h) * values[i] + h * values[i + 1] + distance * t * (1f - t)
                    * ((1f - t) * chestTangent(i, values) - t * chestTangent(i + 1, values));
        }

        private static float chestTangent(int i, float[] values) {
            if (i == 0 || i == values.length - 1) return 0f;
            float before = (values[i] - values[i - 1]) / (ARTEM_CHEST_Y[i] - ARTEM_CHEST_Y[i - 1]);
            float after = (values[i + 1] - values[i]) / (ARTEM_CHEST_Y[i + 1] - ARTEM_CHEST_Y[i]);
            return before * after <= 0f ? 0f : 2f * before * after / (before + after);
        }

        private void fitSleeve(int start, int side) {
            // The shoulder cap blends into the torso while its vertices keep the arm joint.
            for (int at = start * STRIDE; at < vertices.position(); at += STRIDE) {
                float y = vertices.getFloat(at + 4);
                float t = Math.max(0f, Math.min(1f, (y - 1.378f) / .048f));
                if (t == 0f) continue;
                float shift = -.048f * side * t * t * (3f - 2f * t);
                float dxdy = -6f * side * t * (1f - t);
                vertices.putFloat(at, vertices.getFloat(at) + shift);
                float nx = vertices.get(at + 12), ny = vertices.get(at + 13) - dxdy * nx;
                float nz = vertices.get(at + 14);
                float scale = 127f / (float) Math.sqrt(nx * nx + ny * ny + nz * nz);
                vertices.put(at + 12, (byte) Math.round(nx * scale));
                vertices.put(at + 13, (byte) Math.round(ny * scale));
                vertices.put(at + 14, (byte) Math.round(nz * scale));
            }
        }

        private void jacketSeam(float[] fit, int material, int color, float width, float inset, float... line) {
            for (int n = 2; n < line.length; n += 2) {
                float ax = line[n - 2], ay = line[n - 1], bx = line[n], by = line[n + 1];
                int steps = Math.max(1, (int)Math.ceil(Math.hypot(bx - ax, by - ay) / .045f));
                float x = ax, y = ay;
                for (int step = 1; step <= steps; step++) {
                    float t = step / (float)steps;
                    float nextX = ax + t * (bx - ax), nextY = ay + t * (by - ay);
                    strip(TORSO, material, color, x, y, jacketFront(fit, x, y) - inset,
                          nextX, nextY, jacketFront(fit, nextX, nextY) - inset, width);
                    x = nextX; y = nextY;
                }
            }
        }

        private static float jacketFront(float[] fit, float x, float y) {
            int k = 0;
            while (k + 8 < fit.length && fit[k + 4] < y) k += 4;
            float t = (y - fit[k]) / (fit[k + 4] - fit[k]);
            float centre = fit[k + 1] + t * (fit[k + 5] - fit[k + 1]);
            float width = fit[k + 2] + t * (fit[k + 6] - fit[k + 2]);
            float depth = fit[k + 3] + t * (fit[k + 7] - fit[k + 3]);
            return centre - depth * (float) Math.sqrt(Math.max(0f, 1f - x * x / (width * width)));
        }

        private void appendMesh(PortraitMesh mesh) {
            int base = vertexCount(), end = mesh.vertexCount * STRIDE;
            if (base + mesh.vertexCount > 65_536)
                throw new IllegalStateException("NPC mesh exceeds unsigned short index range");
            for (int at = 0; at < end; at += STRIDE) {
                vertices.putFloat(mesh.data.getFloat(at)).putFloat(mesh.data.getFloat(at + 4))
                        .putFloat(mesh.data.getFloat(at + 8));
                vertices.put(mesh.data.array(), at + 12, STRIDE - 12);
            }
            for (int at = end; at < mesh.data.limit(); at += Short.BYTES)
                indices.putShort((short) (base + (mesh.data.getShort(at) & 0xffff)));
        }

        private void person(Model model) {
            boolean rival = model == Model.RIVAL;
            boolean grisha = model == Model.GRISHA;
            int limbSides = grisha ? 14 : 6;
            profile(TORSO, TROUSERS, WHITE, grisha ? 16 : 8, 0f,
                    .79f,.007f,.116f,.064f, .86f,.01f,.158f,.085f, .98f,.005f,.137f,.09f);
            if (grisha) {
                profile(TORSO, COAT, WHITE, 24, 0f,
                        .9f,.003f,.153f,.093f, .922f,.004f,.159f,.096f, 1.035f,.008f,.150f,.095f,
                        1.16f,.004f,.160f,.103f, 1.29f,-.002f,.175f,.108f, 1.365f,.001f,.179f,.101f,
                        1.410f,.002f,.162f,.087f, 1.437f,.007f,.123f,.076f, 1.459f,.006f,.073f,.065f);
                profile(TORSO, COAT, 0xd3d4d6, 24, 0f,
                        1.447f,.006f,.073f,.067f, 1.453f,.006f,.071f,.066f, 1.461f,.006f,.064f,.062f);
            } else {
                profile(TORSO, COAT, WHITE, 10, 0f,
                        .9f,.004f,.165f,.111f, 1.02f,.007f,.159f,.105f, 1.20f,-.008f,.176f,.114f,
                        1.37f,-.004f,.196f,.108f, 1.439f,.004f,.147f,.074f, 1.46f,.005f,.082f,.062f);
                profile(TORSO, COAT, 0xc4cbd0, 8, 0f,
                        1.422f,.003f,.082f,.067f, 1.474f,.003f,.066f,.062f);
                profile(TORSO, SKIN, WHITE, 6, 0f,
                        1.449f,0f,.052f,.046f, 1.531f,-.01f,.052f,.052f);
            }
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
                profile(thigh, TROUSERS, WHITE, limbSides, x,
                        .447f,-.002f,.056f,.051f, .57f,.005f,.067f,.063f, .73f,.012f,.083f,.073f,
                        .897f,.008f,.079f,.079f);
                profile(thigh+1, TROUSERS, 0xe8eaf0, limbSides, x,
                        .099f,0f,.041f,.042f, .24f,.004f,.049f,.051f, .40f,.005f,.059f,.059f, .522f,-.004f,.055f,.053f);
                profile(thigh+2, PAINT, 0x353a3e, limbSides, x,
                        .009f,-.039f,.066f,.128f, .044f,-.040f,.068f,.13f,
                        .087f,-.041f,.064f,.116f, .126f,-.012f,.051f,.07f);
                profile(thigh+2, PAINT, 0x778187, limbSides, x,
                        .010f,-.039f,.067f,.129f, .025f,-.039f,.069f,.132f);

                if (grisha) {
                    profile(arm, COAT, WHITE, limbSides, ax,
                            1.232f,0f,.055f,.056f, 1.243f,0f,.059f,.059f, 1.296f,.001f,.061f,.063f,
                            1.357f,.003f,.063f,.064f, 1.400f,.002f,.055f,.055f, 1.428f,.003f,.038f,.041f);
                    profile(arm, SKIN, WHITE, limbSides, ax,
                            1.079f,0f,.043f,.045f, 1.152f,0f,.047f,.047f,
                            1.213f,.001f,.049f,.051f, 1.260f,.003f,.051f,.051f);
                    profile(arm+1, SKIN, WHITE, limbSides, ax,
                            .914f,0f,.029f,.031f, .962f,.001f,.034f,.035f, 1.034f,.003f,.041f,.046f,
                            1.097f,.003f,.044f,.047f, 1.152f,.001f,.043f,.045f);
                } else {
                    profile(arm, COAT, WHITE, 6, ax,
                            1.079f,0f,.049f,.049f, 1.205f,0f,.062f,.061f,
                            1.348f,.005f,.073f,.073f, 1.415f,.006f,.064f,.062f);
                    profile(arm+1, COAT, WHITE, 6, ax,
                            .914f,0f,.035f,.036f, 1.041f,.004f,.046f,.049f, 1.152f,.001f,.05f,.052f);
                    profile(arm+1, COAT, 0xafb6bd, 6, ax,
                            .91f,0f,.037f,.04f, .946f,0f,.038f,.042f);
                }
                profile(arm+1, SKIN, WHITE, limbSides, ax,
                        .803f,-.007f,.022f,.026f, .835f,-.007f,.037f,.029f,
                        .886f,-.002f,.036f,.029f, .924f,0f,.029f,.027f);
            }

            if (!grisha) standardHead(rival);
        }

        private void standardHead(boolean rival) {
            profile(HEAD, SKIN, WHITE, 12, 0f,
                    1.488f,-.020f,.034f,.042f, 1.534f,-.013f,.066f,.074f,
                    1.576f,-.017f,.087f,.076f, 1.635f,-.007f,.093f,.089f,
                    1.692f, .002f,.087f,.089f, 1.746f,.011f,.055f,.064f, 1.765f,.01f,.021f,.023f);
            profile(HEAD, HAIR, WHITE, 12, 0f,
                    1.647f,.016f,.094f,.090f, 1.696f,.016f,.094f,.108f,
                    1.748f,.016f,.067f,.073f, 1.778f,.013f,.021f,.023f);
            if (rival) profile(HEAD, COAT, 0xe5e8f0, 12, 0f,
                    1.686f,.012f,.103f,.110f, 1.711f,.015f,.109f,.114f, 1.765f,.019f,.082f,.094f,
                    1.806f,.019f,.031f,.049f);
            profile(HEAD, SKIN, 0xedddd3, 5, 0f,
                    1.554f,-.091f,.012f,.011f, 1.577f,-.100f,.018f,.021f, 1.616f,-.091f,.010f,.013f);
            strip(HEAD, PAINT, 0x855c52, -.023f,1.543f,-.0895f,.022f,1.544f,-.0895f,.007f);
            for (int side = -1; side <= 1; side += 2) {
                profile(HEAD, SKIN, 0xe6dbd2, 5, side*.086f,
                        1.57f,-.002f,.008f,.018f, 1.599f,.003f,.018f,.023f, 1.632f,.002f,.013f,.018f);
                float x = side * .038f;
                profile(HEAD, PAINT, 0x554941, 4, x,
                        1.604f,-.087f,.010f,.006f, 1.614f,-.092f,.018f,.008f, 1.622f,-.087f,.013f,.004f);
                strip(HEAD, HAIR, 0xa9a6a0,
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
            indices.putShort((short)(a - indexBase)).putShort((short)(b - indexBase)).putShort((short)(c - indexBase));
        }

        private void vertex(float x, float y, float z, float nx, float ny, float nz, int part, int material, int color) {
            vertices.putFloat(x).putFloat(y).putFloat(z);
            vertices.put((byte) Math.round(nx * 127f)).put((byte) Math.round(ny * 127f))
                    .put((byte) Math.round(nz * 127f)).put((byte) part);
            vertices.put((byte) (color >> 16)).put((byte) (color >> 8)).put((byte) color).put((byte) material);
        }
    }

    private static final String PORTRAIT_VARYINGS =
            "#ifdef GL_FRAGMENT_PRECISION_HIGH\n" +
            "varying highp vec3 vPortraitUvKind;\n" +
            "#else\n" +
            "varying mediump vec3 vPortraitUvKind;\n" +
            "#endif\n" +
            "varying mediump vec3 vPortraitNormal,vPortraitView,vPortraitSun,vPortraitLighting;\n";

    private static final String VERTEX =
            "attribute vec3 aPos;attribute vec4 aUv,aColor;attribute vec2 aJointBlend;\n" +
            "uniform mat4 uVP;uniform vec4 uPose[8];uniform vec3 uPalette[4],uLighting,uSun,uEye;\n" +
            "uniform vec4 uSocialPose;\n" +
            "uniform vec2 uResidentWetness;\n" +
            "uniform vec2 uSeryogaFace;uniform float uSeryogaGrip;\n" +
            "uniform vec2 uArtemCloth;\n" +
            "uniform vec4 uStoryPose;uniform float uStoryHeadLift;\n" +
            "uniform float uGrishaEarAngle,uMarkSeat;\n" +
            "uniform vec4 uFallParts[36];uniform float uFallWeight;\n" +
            "uniform vec4 uFeet;uniform vec3 uStepTurning;\n" +
            "uniform float uFaceMode;uniform vec3 uResidentSkin;\n" +
            "varying lowp vec3 vPaint;\n" +
            PORTRAIT_VARYINGS +
            "const float hip=" + HIP + ",knee=" + KNEE + ",ankle=" + ANKLE +
            ",shoulder=" + SHOULDER + ",elbow=" + ELBOW + ";\n" +
            "vec2 rot(vec2 v,vec2 r){return vec2(r.x*v.x-r.y*v.y,r.y*v.x+r.x*v.y);}\n" +
            // Match the two editable shape keys in tools/artem_jacket_motion.py.
            "vec2 jacketRamp(float value,float lo,float hi){\n" +
            "  float t=clamp((value-lo)/(hi-lo),0.,1.);return vec2(t*t*(3.-2.*t),6.*t*(1.-t)/(hi-lo));\n" +
            "}\n" +
            "void moveJacket(inout vec3 p,inout vec3 n){\n" +
            "  vec2 front=jacketRamp(-p.z,.057,.151),base=jacketRamp(p.y,1.035,1.181);\n" +
            "  vec2 neck=jacketRamp(p.y,1.325,1.447),edge=jacketRamp(abs(p.x),.134,.184);\n" +
            "  vec2 split=jacketRamp(p.x,-.074,.074);\n" +
            "  float band=base.x*(1.-neck.x),rim=1.-edge.x;\n" +
            "  float panel=mix(uArtemCloth.x,uArtemCloth.y,split.x);\n" +
            "  vec3 slope=vec3(front.x*band*(rim*(uArtemCloth.y-uArtemCloth.x)*split.y\n" +
            "                     -sign(p.x)*edge.y*panel),\n" +
            "                  front.x*rim*(base.y*(1.-neck.x)-base.x*neck.y)*panel,\n" +
            "                  -front.y*band*rim*panel);\n" +
            "  vec3 axis=vec3(0.,1.,-.56);\n" +
            "  n-=slope*dot(n,axis)/max(.4,1.+dot(slope,axis));\n" +
            "  p+=axis*(front.x*band*rim*panel);\n" +
            "}\n" +
            "void jointPose(float part,inout vec3 p,inout vec3 n,inout vec3 mouth){\n" +
            "  if(part==0.&&(uArtemCloth.x!=0.||uArtemCloth.y!=0.))moveJacket(p,n);\n" +
            "  vec2 loweredHip=vec2(hip-uPose[1].y,0.);\n" +
            "  if(part>=1.&&part<=6.){\n" +
            "    p.x+=(part<=3.?-1.:1.)*.23*uMarkSeat*clamp((hip-p.y)*2.28,0.,1.);\n" +
            "    vec4 legs=part<=3.?uPose[2]:uPose[3];\n" +
            "    float section=part<=3.?part:part-3.;\n" +
            "    vec2 kneecap=loweredHip+rot(vec2(knee-hip,0.),legs.xy);\n" +
            "    if(section==1.){p.yz=loweredHip+rot(p.yz-vec2(hip,0.),legs.xy);n.yz=rot(n.yz,legs.xy);}\n" +
            "    else if(section==2.){p.yz=kneecap+rot(p.yz-vec2(knee,0.),legs.zw);n.yz=rot(n.yz,legs.zw);}\n" +
            "    else{\n" +
            "      bool left=part<=3.;float pitch=left?uFeet.x:uFeet.y,turn=left?uStepTurning.x:uStepTurning.y;\n" +
            "      vec2 roll=vec2(cos(pitch),sin(pitch)),yaw=vec2(cos(turn),sin(turn));\n" +
            "      vec2 joint=kneecap+rot(vec2(ankle-knee,0.),legs.zw);\n" +
            "      p.yz=joint+rot(p.yz-vec2(ankle,0.),roll);n.yz=rot(n.yz,roll);\n" +
            "      vec2 pivot=vec2(left?-.102:.102,joint.y);p.xz=pivot+rot(p.xz-pivot,yaw);\n" +
            "      n.xz=rot(n.xz,yaw);\n" +
            "    }\n" +
            "    float sideShift=part<=3.?uFeet.z:uFeet.w;\n" +
            "    p.x+=sideShift*(1.-smoothstep(ankle,hip,aPos.y));\n" +
            "  }else{\n" +
            "    if(part==11.||part==12.){\n" +
            "      if(part==12.&&uGrishaEarAngle!=0.){\n" +
            "        float side=sign(p.x);vec3 root=vec3(side*.071,1.597+.0011*side,.019);\n" +
            "        vec3 offset=p-root;float flex=smoothstep(.012,.082,length(offset));\n" +
            "        float sweep=uGrishaEarAngle*flex;\n" +
            "        vec2 hinge=vec2(cos(sweep),side*sin(sweep));\n" +
            "        p.xz=root.xz+rot(offset.xz,hinge);n.xz=rot(n.xz,hinge);\n" +
            "        float lift=.30*sweep;vec2 tilt=vec2(cos(lift),side*sin(lift));\n" +
            "        p.xy=root.xy+rot(p.xy-root.xy,tilt);n.xy=rot(n.xy,tilt);\n" +
            "      }\n" +
            // Ambient actors use the stock head, whose mouth sits higher than Seryoga's.
            "      if(uSeryogaFace.y!=0.){\n" +
            "        float y=p.y-(uSeryogaFace.y<0.?.018:0.);\n" +
            "        float jaw=smoothstep(1.486,1.523,y)*(1.-smoothstep(1.529,1.539,y));\n" +
            "        float lip=(1.-smoothstep(.015,.041,abs(p.x)))*smoothstep(.059,.088,-p.z);\n" +
            "        p.y-=.014*jaw*lip*abs(uSeryogaFace.y);\n" +
            "      }\n" +
            // Reuse the untextured face's free UV coordinates to shade between its modeled lips.
            "      if(uSocialPose.z>0.){\n" +
            "        float y=p.y-uSocialPose.w;\n" +
            "        float front=smoothstep(.059,.095,-p.z);\n" +
            "        float lip=(1.-smoothstep(.014,.042,abs(p.x)))*front;\n" +
            "        float lower=smoothstep(-.046,-.025,y)*(1.-smoothstep(-.012,.006,y));\n" +
            "        p.y-=.015*uSocialPose.z*lower*lip;\n" +
            "        p.z+=.004*uSocialPose.z*lower*lip;\n" +
            "        mouth=vec3(p.x,p.y-uSocialPose.w,-front*uSocialPose.z);\n" +
            "      }\n" +
            "      float headPitch=uSeryogaFace.x+uStoryPose.y+uSocialPose.x;\n" +
            "      if(headPitch!=0.){\n" +
            "        vec2 pivot=vec2(1.52,-.014),tilt=vec2(cos(headPitch),sin(headPitch));\n" +
            "        p.yz=pivot+rot(p.yz-pivot,tilt);n.yz=rot(n.yz,tilt);\n" +
            "      }\n" +
            "      p.z-=uStoryHeadLift*smoothstep(1.462,1.531,p.y);\n" +
            "      vec2 neck=vec2(0.,-.014);p.xz=neck+rot(p.xz-neck,uPose[7].zw);n.xz=rot(n.xz,uPose[7].zw);\n" +
            "    }else if(part>=7.){\n" +
            "      vec4 arms=part<=8.?uPose[4]:uPose[5];\n" +
            "      if(part==7.||part==9.){p.yz=vec2(shoulder,0.)+rot(p.yz-vec2(shoulder,0.),arms.xy);n.yz=rot(n.yz,arms.xy);}\n" +
            "      else{p.yz=vec2(shoulder,0.)+rot(vec2(elbow-shoulder,0.),arms.xy)+rot(p.yz-vec2(elbow,0.),arms.zw);n.yz=rot(n.yz,arms.zw);}\n" +
            "      float turn=uSocialPose.y;\n" +
            "      if((part<=8.&&turn<0.)||(part>=9.&&turn>0.)){\n" +
            "        vec2 joint=vec2(sign(turn)*.196,0.),sweep=vec2(cos(turn),sin(turn));\n" +
            "        p.xz=joint+rot(p.xz-joint,sweep);n.xz=rot(n.xz,sweep);\n" +
            "      }\n" +
            "      if((part==9.||part==10.)&&uSeryogaGrip!=0.){\n" +
            "        vec2 pivot=vec2(.194,0.),turn=vec2(cos(uSeryogaGrip),sin(uSeryogaGrip));\n" +
            "        p.xz=pivot+rot(p.xz-pivot,turn);n.xz=rot(n.xz,turn);\n" +
            "      }\n" +
            "      if(uStoryPose.x!=0.){\n" +
            "        float side=part<=8.?-1.:1.;vec2 joint=vec2(side*.196,shoulder);\n" +
            "        vec2 outward=vec2(cos(uStoryPose.x),side*sin(uStoryPose.x));\n" +
            "        p.xy=joint+rot(p.xy-joint,outward);n.xy=rot(n.xy,outward);\n" +
            "      }\n" +
            "    }\n" +
            "    p.yz=loweredHip+rot(p.yz-vec2(hip,0.),uPose[1].zw);n.yz=rot(n.yz,uPose[1].zw);\n" +
            "    float sway=uStepTurning.z*smoothstep(hip,1.39,aPos.y);vec2 lean=vec2(cos(sway),sin(sway));\n" +
            "    p.xy=vec2(0.,loweredHip.x)+rot(p.xy-vec2(0.,loweredHip.x),lean);n.xy=rot(n.xy,lean);\n" +
            "  }\n" +
            "}\n" +
            "void fallenJoint(float part,out vec3 p,out vec3 n){\n" +
            "  int i=3*int(clamp(part,0.,11.));vec4 point=vec4(aPos,1.);\n" +
            "  vec4 a=uFallParts[i],b=uFallParts[i+1],c=uFallParts[i+2];\n" +
            "  p=vec3(dot(a,point),dot(b,point),dot(c,point));\n" +
            "  n=vec3(dot(a.xyz,aUv.xyz),dot(b.xyz,aUv.xyz),dot(c.xyz,aUv.xyz));\n" +
            "}\n" +
            "void main(){\n" +
            "  vec3 p=aPos,n=aUv.xyz;float part=floor(aUv.w*127.+.5);\n" +
            "  float second=floor(aJointBlend.x*255.+.5),bias=aJointBlend.y;\n" +
            "  vPortraitUvKind=vec3(0.);\n" +
            "  jointPose(part,p,n,vPortraitUvKind);\n" +
            "  if(bias>0.){\n" +
            "    vec3 q=aPos,m=aUv.xyz,mouth=vec3(0.);jointPose(second,q,m,mouth);\n" +
            "    p=mix(p,q,bias);n=mix(n,m,bias);\n" +
            "  }\n" +
            "  vec3 scale=uPose[7].xyx;p*=scale;n/=scale;\n" +
            "  if(uStoryPose.z!=0.){\n" +
            "    vec2 roll=vec2(cos(uStoryPose.z),sin(uStoryPose.z));p.xy=rot(p.xy,roll);n.xy=rot(n.xy,roll);\n" +
            "  }\n" +
            "  vec2 yaw=vec2(uPose[0].w,uPose[1].x);p.xz=rot(p.xz,yaw);n.xz=rot(n.xz,yaw);\n" +
            "  vec2 away=uPose[6].xy,r=uPose[6].zw;float depth=dot(p.xz,away),normalDepth=dot(n.xz,away);\n" +
            "  p.xz+=away*(p.y*r.y+depth*(r.x-1.));p.y=r.x*p.y-r.y*depth+.19*r.y;\n" +
            "  p.y+=.19*r.y*uStoryPose.w;\n" +
            "  n.xz+=away*(n.y*r.y+normalDepth*(r.x-1.));n.y=r.x*n.y-r.y*normalDepth;\n" +
            "  vec3 world=p+uPose[0].xyz;\n" +
            "  if(uFallWeight>0.){\n" +
            "    vec3 fallen,fallenNormal;fallenJoint(part,fallen,fallenNormal);\n" +
            "    if(bias>0.){\n" +
            "      vec3 q,m;fallenJoint(second,q,m);\n" +
            "      fallen=mix(fallen,q,bias);fallenNormal=mix(fallenNormal,m,bias);\n" +
            "    }\n" +
            "    world=mix(world,fallen,uFallWeight);n=mix(n,fallenNormal,uFallWeight);\n" +
            "  }\n" +
            "  n=normalize(n);\n" +
            "  float material=floor(aColor.a*255.+.5);vec3 color=aColor.rgb;\n" +
            "  if(material==0.)color*=uPalette[0];else if(material==1.)color*=uPalette[1];\n" +
            "  else if(material==2.)color*=uPalette[2];else if(material==3.)color*=uPalette[3];\n" +
            "  if(uFaceMode==1.&&material==2.)color=uResidentSkin;\n" +
            "  float wet=part<11.?uResidentWetness.x:uResidentWetness.y*smoothstep(1.57,1.70,aPos.y);\n" +
            "  color*=1.-.23*wet;\n" +
            "  vec3 sun=normalize(uSun);\n" +
            "  float light=.63+.35*max(dot(n,sun),0.)+.10*max(n.y,0.);\n" +
            "  vec3 h=normalize(sun+normalize(uEye-world));\n" +
            "  float sheen=(.052+.039*wet)*pow(max(dot(n,h),0.),14.);\n" +
            "  vPaint=clamp((color*light+sheen)*uLighting,0.,1.);\n" +
            "  vPortraitNormal=vec3(0.);vPortraitView=vec3(0.);\n" +
            "  vPortraitSun=vec3(0.);vPortraitLighting=vec3(0.);\n" +
            "  if(material>=5.){\n" +
            "    vPortraitUvKind.z=material-4.;\n" +
            "    if(material!=6.){\n" +
            "      vec3 bytes=floor(aColor.rgb*255.+.5);\n" +
            "      vec2 low=vec2(floor(bytes.b/16.),mod(bytes.b,16.));\n" +
            "      vPortraitUvKind.xy=(bytes.rg*16.+low)/4095.;\n" +
            "    }\n" +
            "    vPortraitNormal=n;vPortraitView=uEye-world;vPortraitSun=sun;\n" +
            "    vPortraitLighting=uLighting*(1.-.23*wet);\n" +
            "  }\n" +
            "  if(uFaceMode==1.&&part==11.&&material!=0.)vPortraitUvKind.z=-2.;\n" +
            "  gl_Position=uVP*vec4(world,1.);\n" +
            "}\n";
    private static final String FRAGMENT =
            "#ifdef GL_OES_standard_derivatives\n" +
            "#extension GL_OES_standard_derivatives : enable\n" +
            "#endif\n" +
            "precision mediump float;varying lowp vec3 vPaint;uniform sampler2D uPortrait;\n" +
            PORTRAIT_VARYINGS +
            "vec3 bumpNormal(vec3 n,vec2 slope){\n" +
            "#ifdef GL_OES_standard_derivatives\n" +
            // Keep the derivative basis away from mediump underflow on older devices.
            "  vec3 dx=-256.*dFdx(vPortraitView),dy=-256.*dFdy(vPortraitView);\n" +
            "  vec2 ux=256.*dFdx(vPortraitUvKind.xy),uy=256.*dFdy(vPortraitUvKind.xy);\n" +
            "  vec3 x=cross(dy,n),y=cross(n,dx);\n" +
            "  vec3 t=x*ux.x+y*uy.x,b=x*ux.y+y*uy.y;\n" +
            "  float q=max(dot(t,t),dot(b,b));\n" +
            "  if(q>.0001&&q<8192.)return normalize(n-(t*slope.x+b*slope.y)*inversesqrt(q));\n" +
            "#endif\n" +
            "  vec3 tangent=cross(n,vec3(0.,1.,0.));\n" +
            "  if(dot(tangent,tangent)<.01)tangent=cross(n,vec3(1.,0.,0.));\n" +
            "  tangent=normalize(tangent);\n" +
            "  return normalize(n-tangent*slope.x-cross(n,tangent)*slope.y);\n" +
            "}\n" +
            "vec4 glassColor(vec3 n,vec3 view,vec3 halfway){\n" +
            "  n=faceforward(n,-view,n);\n" +
            "  float fresnel=pow(1.-clamp(dot(n,view),0.,1.),4.);\n" +
            "  float horizon=reflect(-view,n).y;\n" +
            "  float sky=smoothstep(-.035,.16,horizon)*(1.-smoothstep(.32,.57,horizon));\n" +
            "  float glint=pow(max(dot(n,halfway),0.),52.);\n" +
            "  vec3 reflection=mix(vec3(.48,.57,.70),vec3(.72,.81,.95),sky);\n" +
            "  reflection=reflection*(.50+.50*vPortraitLighting)+.30*glint;\n" +
            "  float opacity=min(.115,.022+.052*fresnel+.024*sky+.032*glint);\n" +
            "  return vec4(clamp(reflection,0.,1.),opacity);\n" +
            "}\n" +
            "void main(){\n" +
            "  float kind=vPortraitUvKind.z;\n" +
            "  if(kind< -1.)discard;\n" +
            "  if(kind<.5){\n" +
            "    vec3 paint=vPaint;\n" +
            "    if(kind<0.&&abs(vPortraitUvKind.y)<.024){\n" +
            "      float open=-kind;\n" +
            "      vec2 seam=vec2(vPortraitUvKind.x/.033,(vPortraitUvKind.y+.006*open)/(.002+.010*open));\n" +
            "      paint*=1.-.58*open*(1.-smoothstep(.40,1.,dot(seam,seam)));\n" +
            "    }\n" +
            "    gl_FragColor=vec4(paint,1.);return;\n" +
            "  }\n" +
            "  vec3 n=normalize(vPortraitNormal),view=normalize(vPortraitView);\n" +
            "  vec3 sun=normalize(vPortraitSun),sum=sun+view;\n" +
            "  vec3 halfway=sum*inversesqrt(max(dot(sum,sum),.0001));\n" +
            "  if(kind>1.5&&kind<2.5){gl_FragColor=glassColor(n,view,halfway);return;}\n" +
            "  vec4 skin=texture2D(uPortrait,vPortraitUvKind.xy);\n" +
            "  if(kind>6.5){\n" +
            "    float relief=1.-smoothstep(2.5,32.,dot(vPortraitView,vPortraitView));\n" +
            "    if(relief>0.){\n" +
            "      const float texel=1./2048.;\n" +
            "      float du=texture2D(uPortrait,vPortraitUvKind.xy+vec2(texel,0.)).a-skin.a;\n" +
            "      float dv=skin.a-texture2D(uPortrait,vPortraitUvKind.xy-vec2(0.,texel)).a;\n" +
            "      n=bumpNormal(n,clamp(vec2(du,dv)*1.75,-.095,.095)*relief);\n" +
            "    }\n" +
            "    float light=.57+.35*smoothstep(-.28,.95,dot(n,sun))+.09*max(0.,n.y);\n" +
            "    float sheen=kind<7.5?.017:.037;\n" +
            "    float glint=sheen*pow(max(dot(n,halfway),0.),kind<7.5?11.:25.);\n" +
            "    gl_FragColor=vec4(clamp((skin.rgb*light+glint)*vPortraitLighting,0.,1.),1.);return;\n" +
            "  }\n" +
            "  if(kind>5.5){\n" +
            "    float strands=skin.a;if(strands<.025)discard;\n" +
            "    float light=.73+.27*smoothstep(-.35,.90,dot(n,sun));\n" +
            "    gl_FragColor=vec4(skin.rgb*light*vPortraitLighting,.76*strands);return;\n" +
            "  }\n" +
            "  if(kind>4.5){\n" +
            "    if(skin.a<.42)discard;\n" +
            "    n=faceforward(n,-view,n);\n" +
            "    float light=.72+.27*max(dot(n,sun),0.)+.10*max(n.y,0.);\n" +
            "    float shine=.023*pow(max(dot(n,halfway),0.),21.);\n" +
            "    gl_FragColor=vec4(clamp((skin.rgb*light+shine)*vPortraitLighting,0.,1.),1.);return;\n" +
            "  }\n" +
            "  if(kind>3.5){\n" +
            "    float light=.69+.33*smoothstep(-.3,.9,dot(n,sun));\n" +
            "    float shine=.071*pow(max(dot(n,halfway),0.),36.);\n" +
            "    gl_FragColor=vec4(clamp((skin.rgb*light+shine)*vPortraitLighting,0.,1.),1.);return;\n" +
            "  }\n" +
            "  float relief=1.-smoothstep(9.,64.,dot(vPortraitView,vPortraitView));\n" +
            "  if(relief>0.){\n" +
            "    float texel=kind>2.5?1./2048.:1./1024.;\n" +
            "    float du=texture2D(uPortrait,vPortraitUvKind.xy+vec2(texel,0.)).a-skin.a;\n" +
            "    float dv=skin.a-texture2D(uPortrait,vPortraitUvKind.xy-vec2(0.,texel)).a;\n" +
            "    n=bumpNormal(n,clamp(vec2(du,dv)*2.1,-.069,.069)*relief);\n" +
            "  }\n" +
            "  float light=.64+.29*smoothstep(-.20,.88,dot(n,sun))+.07*max(n.y,0.);\n" +
            "  float glint=.034*pow(max(dot(n,halfway),0.),33.);\n" +
            "  vec3 fill=kind>2.5?vec3(.051,.028,.018)*(1.-max(dot(n,sun),0.)):vec3(0.);\n" +
            "  vec3 color=(skin.rgb*(light+fill)+glint)*vPortraitLighting;\n" +
            "  gl_FragColor=vec4(clamp(color,0.,1.),1.);\n" +
            "}\n";
}
