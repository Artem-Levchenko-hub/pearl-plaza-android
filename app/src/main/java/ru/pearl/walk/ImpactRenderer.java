package ru.pearl.walk;

import android.opengl.GLES30;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.FloatBuffer;
import static android.opengl.GLES20.*;

/** Draws nearby fragments and ground stains in one batch. */
final class ImpactRenderer {
    private static final String VERTEX =
            "attribute vec3 aPos,aColor;uniform mat4 uVP;uniform vec3 uEye;uniform float uLight;"
                    + "varying lowp vec3 vColor;void main(){gl_Position=uVP*vec4(aPos,1.);"
                    + "float fog=smoothstep(19.,72.,length(aPos-uEye));"
                    + "vColor=mix(aColor*uLight,vec3(.65,.73,.75)*uLight,fog);}";
    private static final String FRAGMENT = "precision mediump float;varying lowp vec3 vColor;"
            + "void main(){gl_FragColor=vec4(vColor,1.);}";
    private static final float[] CORNERS = {-.76f,-.44f,-.33f, .71f,-.39f,-.48f,
            .30f,-.45f,.71f, -.16f,.81f,.11f};
    private static final int[] TRIANGLES = {0,1,2, 0,3,1, 1,3,2, 2,3,0};
    private static final float[] FACE_LIGHT = {.59f,.81f,.94f,1.05f};
    private static final float[] REMAINS_CORNERS = {-.65f,-1f,-1.11f, .59f,-1f,-.78f,
            .52f,-1f,.85f, -.53f,-1f,1.22f, -.38f,.20f,-1.23f, .38f,.39f,-.61f,
            .33f,.45f,.67f, -.43f,.18f,1.04f};
    private static final int[] REMAINS_TRIANGLES = {0,1,2, 0,2,3, 0,4,5, 0,5,1, 1,5,6, 1,6,2,
            2,6,7, 2,7,3, 3,7,4, 3,4,0, 4,7,6, 4,6,5};
    private static final float[] REMAINS_LIGHT = {.5f,.5f,.79f,.79f,.96f,.96f,.64f,.64f,.86f,.86f,1.18f,1.07f};
    private static final float[] FRAGMENT_CORNERS = {-1,-1,-1, 1,-.91f,-1, 1,-1,1, -1,-.89f,1,
            -.94f,.87f,-1, .95f,1,-1, .91f,.91f,1, -.96f,1,1};
    private static final int MAX_VERTICES = Math.max(REMAINS_TRIANGLES.length, ImpactEffects.STAIN_POINTS * 3);
    private static final int STRIDE = 6 * Float.BYTES;

    private final FloatBuffer vertices;
    private final float[] corners = new float[REMAINS_CORNERS.length];
    private int program, vp, eye, light, buffer, array;

    ImpactRenderer(int capacity) {
        vertices = ByteBuffer.allocateDirect(capacity * MAX_VERTICES * STRIDE)
                .order(ByteOrder.nativeOrder()).asFloatBuffer();
    }

    void load(Scene scene, boolean useVao) {
        program = scene.link(VERTEX, FRAGMENT);
        vp = glGetUniformLocation(program, "uVP");
        eye = glGetUniformLocation(program, "uEye");
        light = glGetUniformLocation(program, "uLight");
        int[] id = new int[1];
        glGenBuffers(1, id, 0);
        buffer = id[0];
        array = 0;
        if (useVao) {
            GLES30.glGenVertexArrays(1, id, 0);
            array = id[0];
            GLES30.glBindVertexArray(array);
            glBindBuffer(GL_ARRAY_BUFFER, buffer);
            attributes();
            GLES30.glBindVertexArray(0);
            glBindBuffer(GL_ARRAY_BUFFER, 0);
        }
    }

    void draw(Scene scene, ImpactEffects impact, float eyeX, float eyeY, float eyeZ, float daylight) {
        if (!impact.hasPieces()) return;
        vertices.clear();
        for (ImpactEffects.Piece piece : impact.pieces) {
            if (piece.life <= 0f) continue;
            float dx = piece.x - eyeX, dy = piece.y - eyeY, dz = piece.z - eyeZ;
            if (dx * dx + dy * dy + dz * dz > 63f * 63f) continue;
            append(piece);
        }
        int count = vertices.position() / 6;
        if (count == 0) return;
        vertices.flip();
        glUseProgram(program);
        glUniformMatrix4fv(vp, 1, false, scene.vp, 0);
        glUniform3f(eye, eyeX, eyeY, eyeZ);
        glUniform1f(light, daylight);
        glBindBuffer(GL_ARRAY_BUFFER, buffer);
        glBufferData(GL_ARRAY_BUFFER, vertices.remaining() * Float.BYTES, vertices, GL_STREAM_DRAW);
        if (array != 0) GLES30.glBindVertexArray(array);
        else attributes();
        glDrawArrays(GL_TRIANGLES, 0, count);
        if (array != 0) GLES30.glBindVertexArray(0);
        else {
            glDisableVertexAttribArray(0);
            glDisableVertexAttribArray(2);
        }
        glBindBuffer(GL_ARRAY_BUFFER, 0);
    }

    private static void attributes() {
        glEnableVertexAttribArray(0);
        glVertexAttribPointer(0, 3, GL_FLOAT, false, STRIDE, 0);
        glEnableVertexAttribArray(2);
        glVertexAttribPointer(2, 3, GL_FLOAT, false, STRIDE, 3 * Float.BYTES);
    }

    private void append(ImpactEffects.Piece piece) {
        if (piece.kind == ImpactEffects.PieceKind.STAIN) {
            if (piece.resting) appendStain(piece);
            return;
        }
        if (piece.kind == ImpactEffects.PieceKind.FRAGMENT) {
            appendFragment(piece);
            return;
        }
        boolean remains = piece.kind == ImpactEffects.PieceKind.REMAINS;
        boolean spray = piece.kind == ImpactEffects.PieceKind.SPRAY;
        float[] geometry = remains ? REMAINS_CORNERS : CORNERS;
        float c = (float) Math.cos(piece.angle), s = (float) Math.sin(piece.angle);
        float pitch = remains && piece.resting ? 0f : piece.angle * .73f + piece.radius * 42f;
        float leanCos = (float) Math.cos(pitch), leanSin = (float) Math.sin(pitch);
        float size = spray ? piece.radius * Math.min(1f, piece.life * 14f) : piece.radius;
        for (int i = 0; i < geometry.length; i += 3) {
            float x = geometry[i];
            float localY = geometry[i + 1] * (spray ? 1.55f : 1f);
            float y = localY * leanCos - geometry[i + 2] * leanSin;
            float z = localY * leanSin + geometry[i + 2] * leanCos;
            corners[i] = piece.x + (x * c - z * s) * size;
            corners[i + 1] = piece.y + y * size;
            corners[i + 2] = piece.z + (x * s + z * c) * size;
        }
        float red, green, blue;
        if (spray) {
            red = .87f;
            green = .034f;
            blue = .071f;
        } else if (remains) {
            red = .38f + piece.radius * .62f;
            green = .038f;
            blue = .061f;
        } else {
            red = piece.metal ? .43f : .69f;
            green = piece.metal ? .46f : .61f;
            blue = piece.metal ? .49f : .53f;
        }
        int[] triangles = remains ? REMAINS_TRIANGLES : TRIANGLES;
        float[] faceLight = remains ? REMAINS_LIGHT : FACE_LIGHT;
        for (int i = 0; i < triangles.length; i++) {
            int offset = triangles[i] * 3;
            float shade = faceLight[i / 3];
            vertices.put(corners[offset]).put(corners[offset + 1]).put(corners[offset + 2]);
            vertices.put(red * shade).put(green * shade).put(blue * shade);
        }
    }

    private void appendFragment(ImpactEffects.Piece piece) {
        boolean steel = piece.fragment == ImpactEffects.Fragment.STEEL;
        boolean wood = piece.fragment == ImpactEffects.Fragment.WOOD;
        float[] shape = steel || wood ? FRAGMENT_CORNERS : REMAINS_CORNERS;
        float halfLength = piece.length * .5f;
        float c = (float) Math.cos(piece.heading), s = (float) Math.sin(piece.heading);
        float tilt = Math.max(0f, Math.min(1f, (piece.y - piece.floor - piece.radius) / halfLength));
        float spinSin = piece.resting ? 0f : Math.max(-tilt, Math.min(tilt, (float) Math.sin(piece.angle)));
        float spinCos = piece.resting ? 1f : (float) Math.copySign(Math.sqrt(1f-spinSin*spinSin), Math.cos(piece.angle));
        for (int i = 0; i < shape.length; i += 3) {
            float x = shape[i] * piece.radius;
            float y = shape[i + 1] * piece.radius;
            float z = shape[i + 2] * halfLength;
            if (wood && z > 0) x *= .64f;
            float pitchY = y * spinCos - z * spinSin;
            float pitchZ = y * spinSin + z * spinCos;
            corners[i] = piece.x + x * c + pitchZ * s;
            corners[i + 1] = piece.y + pitchY;
            corners[i + 2] = piece.z - x * s + pitchZ * c;
        }
        for (int i = 0; i < REMAINS_TRIANGLES.length; i++) {
            int at = REMAINS_TRIANGLES[i] * 3, face = i / 3;
            float shade = REMAINS_LIGHT[face];
            boolean cutWood = wood && (face == 2 || face == 3 || face == 6 || face == 7);
            float red = steel ? .46f : cutWood ? .68f : wood ? .36f : .24f;
            float green = steel ? .52f : cutWood ? .50f : wood ? .24f : .38f;
            float blue = steel ? .48f : cutWood ? .28f : wood ? .14f : .17f;
            vertices.put(corners[at]).put(corners[at + 1]).put(corners[at + 2]);
            vertices.put(red * shade).put(green * shade).put(blue * shade);
        }
    }

    private void appendStain(ImpactEffects.Piece piece) {
        for (int i = 0; i < ImpactEffects.STAIN_POINTS; i++) {
            vertices.put(piece.x).put(piece.y).put(piece.z);
            vertices.put(.31f).put(.014f).put(.026f);
            appendStainEdge(piece.stainVertices, (i + 1) % ImpactEffects.STAIN_POINTS);
            appendStainEdge(piece.stainVertices, i);
        }
    }

    private void appendStainEdge(float[] outline, int point) {
        int i = point * 3;
        vertices.put(outline[i]).put(outline[i + 1]).put(outline[i + 2]);
        vertices.put(.46f + (point % 3) * .027f).put(.023f).put(.043f);
    }
}
