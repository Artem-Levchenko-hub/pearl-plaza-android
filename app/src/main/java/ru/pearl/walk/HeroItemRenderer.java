package ru.pearl.walk;

import android.opengl.GLES30;
import android.opengl.Matrix;
import java.nio.Buffer;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.FloatBuffer;
import static android.opengl.GLES20.*;

/** One opaque procedural mesh for the resonator pickup and held item. */
final class HeroItemRenderer {
    private static final int FLOATS_PER_VERTEX = 10;
    private static final int STRIDE = FLOATS_PER_VERTEX * Float.BYTES;
    private static final float TAU = (float) (2 * Math.PI);
    private static final float[] GRIP = {.17f, .22f, .23f, 0};
    private static final float[] BRONZE = {.79f, .54f, .25f, 0};
    private static final float[] FRAME = {.24f, .31f, .33f, 0};
    private static final float[] INLAY = {.15f, .67f, .65f, .42f};
    private static final float[] CORE = {.26f, .89f, .78f, .54f};

    // aUv shares the scene's second vertex attribute location and carries normals here.
    private static final String VERTEX =
            "attribute vec3 aPos;\n" +
            "attribute vec3 aUv;\n" +
            "attribute vec4 aColor;\n" +
            "uniform mat4 uVP;\n" +
            "uniform mat4 uModel;\n" +
            "uniform float uDaylight;\n" +
            "varying mediump vec3 vColor;\n" +
            "void main() {\n" +
            "    vec3 n = (uModel * vec4(aUv, 0.0)).xyz;\n" +
            "    float light = max(0.0, dot(n, vec3(-0.38, 0.82, -0.43)));\n" +
            "    vec3 night = vec3(0.26, 0.33, 0.43) + 0.18 * light;\n" +
            "    vec3 day = vec3(0.60, 0.58, 0.55) + 0.46 * light;\n" +
            "    vColor = aColor.rgb * (mix(night, day, uDaylight) + aColor.a);\n" +
            "    gl_Position = uVP * uModel * vec4(aPos, 1.0);\n" +
            "}\n";
    private static final String FRAGMENT =
            "precision mediump float;\n" +
            "uniform float uCoverage;\n" +
            "varying mediump vec3 vColor;\n" +
            "void main() {\n" +
            "    if (uCoverage < 1.) {\n" +
            "        vec2 pixel = floor(mod(gl_FragCoord.xy, 4.));\n" +
            "        vec2 fine = mod(pixel, 2.), coarse = floor(pixel * .5);\n" +
            "        float f = 2. * mod(fine.x + fine.y, 2.) + fine.y;\n" +
            "        float c = 2. * mod(coarse.x + coarse.y, 2.) + coarse.y;\n" +
            "        if (uCoverage < (4. * f + c + .5) / 16.) discard;\n" +
            "    }\n" +
            "    gl_FragColor = vec4(vColor, 1.0);\n" +
            "}\n";

    interface ProgramLinker {
        int link(String vertex, String fragment);
    }

    private final float[] model = new float[16];
    private int program, buffer, array, vertexCount;
    private int position, normal, color, vpUniform, modelUniform, daylightUniform, coverageUniform;

    void load(boolean useVao, ProgramLinker linker) {
        program = linker.link(VERTEX, FRAGMENT);
        position = glGetAttribLocation(program, "aPos");
        normal = glGetAttribLocation(program, "aUv");
        color = glGetAttribLocation(program, "aColor");
        vpUniform = glGetUniformLocation(program, "uVP");
        modelUniform = glGetUniformLocation(program, "uModel");
        daylightUniform = glGetUniformLocation(program, "uDaylight");
        coverageUniform = glGetUniformLocation(program, "uCoverage");

        FloatBuffer vertices = mesh();
        vertexCount = vertices.remaining() / FLOATS_PER_VERTEX;
        int[] handle = new int[1];
        glGenBuffers(1, handle, 0);
        buffer = handle[0];
        glBindBuffer(GL_ARRAY_BUFFER, buffer);
        glBufferData(GL_ARRAY_BUFFER, vertices.remaining() * Float.BYTES, vertices, GL_STATIC_DRAW);
        array = 0;
        if (useVao) {
            GLES30.glGenVertexArrays(1, handle, 0);
            array = handle[0];
            GLES30.glBindVertexArray(array);
            attributes();
            GLES30.glBindVertexArray(0);
        }
        glBindBuffer(GL_ARRAY_BUFFER, 0);
    }

    void drawPickup(float[] vp, HeroInventory inventory, float timeSeconds, float daylight,
                    float eyeX, float eyeY, float eyeZ) {
        if (inventory.hasItem()) return;
        float dx = inventory.pickupX - eyeX, dy = inventory.pickupY - eyeY;
        float dz = inventory.pickupZ - eyeZ;
        if (dx * dx + dy * dy + dz * dz > 36 * 36) return;

        float bob = .035f * (float) Math.sin(timeSeconds * TAU / 4f);
        Matrix.setIdentityM(model, 0);
        Matrix.translateM(model, 0, inventory.pickupX, inventory.pickupY + .31f + bob, inventory.pickupZ);
        Matrix.rotateM(model, 0, (timeSeconds % 8f) * 45f, 0, 1, 0);
        Matrix.rotateM(model, 0, 13, 0, 0, 1);
        draw(vp, daylight, 1);
    }

    void drawHeld(float[] vp, float[] pose, float x, float y, float z,
                  float heading, float tip, float daylight, float coverage) {
        HeroCombat.heldModel(model, pose, x, y, z, heading, tip);
        draw(vp, daylight, coverage);
    }

    private void draw(float[] vp, float daylight, float coverage) {
        glUseProgram(program);
        glUniformMatrix4fv(vpUniform, 1, false, vp, 0);
        glUniformMatrix4fv(modelUniform, 1, false, model, 0);
        glUniform1f(daylightUniform, Math.max(0, Math.min(1, daylight)));
        glUniform1f(coverageUniform, coverage);
        if (array != 0) GLES30.glBindVertexArray(array);
        else {
            glBindBuffer(GL_ARRAY_BUFFER, buffer);
            attributes();
        }
        glDrawArrays(GL_TRIANGLES, 0, vertexCount);
        if (array != 0) GLES30.glBindVertexArray(0);
        else glBindBuffer(GL_ARRAY_BUFFER, 0);
    }

    private void attributes() {
        glEnableVertexAttribArray(position);
        glEnableVertexAttribArray(normal);
        glEnableVertexAttribArray(color);
        glVertexAttribPointer(position, 3, GL_FLOAT, false, STRIDE, 0);
        glVertexAttribPointer(normal, 3, GL_FLOAT, false, STRIDE, 3 * Float.BYTES);
        glVertexAttribPointer(color, 4, GL_FLOAT, false, STRIDE, 6 * Float.BYTES);
    }

    private static FloatBuffer mesh() {
        Geometry g = new Geometry();
        g.tube(-.224f, .43f, .024f, .029f, 8, FRAME);
        g.tube(-.154f, .111f, .034f, .031f, 8, GRIP);
        g.tube(-.230f, -.180f, .033f, .039f, 8, BRONZE);
        g.tube(.320f, .390f, .048f, .045f, 10, BRONZE);
        g.tube(.112f, .137f, .036f, .034f, 8, BRONZE);
        g.tube(-.173f, -.148f, .035f, .038f, 8, BRONZE);
        float ringY = HeroCombat.RING_CENTER_Y;
        g.ring(ringY, HeroCombat.RING_MAJOR_RADIUS, HeroCombat.RING_TUBE_RADIUS, 16, 6, BRONZE);
        g.ring(ringY, .090f, .009f, 14, 5, INLAY);
        g.crystal(ringY, .056f, .043f, CORE);
        ((Buffer) g.vertices).flip();
        return g.vertices;
    }

    private static final class Geometry {
        final FloatBuffer vertices = ByteBuffer.allocateDirect(2048 * STRIDE)
                .order(ByteOrder.nativeOrder()).asFloatBuffer();

        void tube(float low, float high, float base, float top, int sides, float[] tint) {
            float[] bottomCenter = {0, low, 0}, topCenter = {0, high, 0};
            for (int i = 0; i < sides; i++) {
                float a = i * TAU / sides, b = (i + 1) * TAU / sides;
                float[] bottomA = circle(low, base, a), bottomB = circle(low, base, b);
                float[] topA = circle(high, top, a), topB = circle(high, top, b);
                quad(bottomA, topA, topB, bottomB, tint);
                triangle(bottomCenter, bottomA, bottomB, tint);
                triangle(topCenter, topB, topA, tint);
            }
        }

        void ring(float y, float outer, float tube, int sides, int sections, float[] tint) {
            for (int i = 0; i < sides; i++) {
                float a = i * TAU / sides, b = (i + 1) * TAU / sides;
                for (int j = 0; j < sections; j++) {
                    float c = j * TAU / sections, d = (j + 1) * TAU / sections;
                    quad(ringPoint(y, outer, tube, a, c), ringPoint(y, outer, tube, b, c),
                            ringPoint(y, outer, tube, b, d), ringPoint(y, outer, tube, a, d), tint);
                }
            }
        }

        void crystal(float y, float height, float radius, float[] tint) {
            float[] top = {0, y + height, 0}, bottom = {0, y - height, 0};
            for (int i = 0; i < 4; i++) {
                float[] a = circle(y, radius, i * TAU / 4);
                float[] b = circle(y, radius, (i + 1) * TAU / 4);
                triangle(top, b, a, tint);
                triangle(bottom, a, b, tint);
            }
        }

        private static float[] circle(float y, float radius, float angle) {
            return new float[]{radius * (float) Math.cos(angle), y, radius * (float) Math.sin(angle)};
        }

        private static float[] ringPoint(float y, float outer, float tube, float a, float b) {
            float radius = outer + tube * (float) Math.cos(b);
            return new float[]{radius * (float) Math.cos(a), y + radius * (float) Math.sin(a),
                    tube * (float) Math.sin(b)};
        }

        private void quad(float[] a, float[] b, float[] c, float[] d, float[] tint) {
            triangle(a, b, c, tint);
            triangle(a, c, d, tint);
        }

        private void triangle(float[] a, float[] b, float[] c, float[] tint) {
            float abX = b[0] - a[0], abY = b[1] - a[1], abZ = b[2] - a[2];
            float acX = c[0] - a[0], acY = c[1] - a[1], acZ = c[2] - a[2];
            float x = abY * acZ - abZ * acY;
            float y = abZ * acX - abX * acZ;
            float z = abX * acY - abY * acX;
            float scale = 1f / (float) Math.sqrt(x * x + y * y + z * z);
            vertex(a, x * scale, y * scale, z * scale, tint);
            vertex(b, x * scale, y * scale, z * scale, tint);
            vertex(c, x * scale, y * scale, z * scale, tint);
        }

        private void vertex(float[] point, float x, float y, float z, float[] tint) {
            vertices.put(point).put(x).put(y).put(z).put(tint);
        }
    }
}
