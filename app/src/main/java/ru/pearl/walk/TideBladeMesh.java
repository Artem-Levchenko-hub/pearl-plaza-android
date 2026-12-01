package ru.pearl.walk;

import java.nio.Buffer;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.FloatBuffer;

/** Editable source mesh for the original tide blades, in game metres. */
final class TideBladeMesh {
    static final int STRIDE = 12 * Float.BYTES;
    static final float GRIP_EYE = .115f;
    static final float REST_SPAN = .17f, TAUT_SPAN = 1.24f, CHAIN_SAG = .156f;
    static final float LINK_PITCH = .108f;
    private static final int LINK_COUNT = 15;
    private static final float TAU = (float) (2d * Math.PI);
    private static final int GRIP = 1, BLADE = 2, LINK = 3;

    // Height from the chain eye, curved spine X, outer edge X, ridge X, half-thickness.
    private static final float[][] PROFILE = {
            {.029f, -.033f, .046f,  .011f, .024f},
            {.086f, -.092f, .101f, -.017f, .042f},
            {.165f, -.125f, .149f, -.026f, .051f},
            {.295f, -.101f, .175f,  .005f, .045f},
            {.410f, -.037f, .187f,  .066f, .039f},
            {.534f,  .026f, .181f,  .107f, .026f},
            {.610f,  .067f, .178f,  .130f, .017f},
            {.674f,  .155f, .155f,  .155f, 0f}
    };

    // Nearby small spheres follow the outer edge from heel through the taper.
    // The renderer mirrors X for the left blade, and the contact solver does the same.
    static final float[][] CONTACT = {
            {.038f, .077f, .085f}, {.116f, .206f, .094f},
            {.156f, .345f, .10f}, {.163f, .483f, .087f},
            {.155f, .627f, .064f}
    };

    private static final float[] LEATHER = {.10f, .13f, .16f, 0f};
    private static final float[] WRAP = {.24f, .30f, .32f, 0f};
    private static final float[] BRASS = {.80f, .54f, .26f, .07f};
    private static final float[] SPINE = {.21f, .32f, .39f, 0f};
    private static final float[] RIDGE = {.33f, .46f, .55f, .035f};
    private static final float[] AMBER = {1f, .58f, .12f, .71f};
    private static final float[] EDGE = {.85f, .91f, .94f, .085f};
    private static final float[] CHAIN = {.66f, .63f, .56f, .065f};

    private TideBladeMesh() {}

    static FloatBuffer vertices() {
        FloatBuffer output = ByteBuffer.allocateDirect(8192 * STRIDE)
                .order(ByteOrder.nativeOrder()).asFloatBuffer();
        for (int side : new int[]{1, -1}) {
            Geometry g = new Geometry(output, side);
            buildGrip(g);
            buildBlade(g);
            buildChain(g);
        }
        ((Buffer) output).flip();
        return output;
    }

    private static void buildGrip(Geometry g) {
        g.part = GRIP;
        g.tube(-.130f, .088f, .026f, .031f, 8, LEATHER);
        g.tube(-.143f, -.115f, .038f, .048f, 6, BRASS);
        g.tube(-.115f, -.093f, .048f, .034f, 6, BRASS);
        for (int band = 0; band < 6; band++) {
            float y = -.082f + band * .028f;
            g.tube(y, y + .012f, .031f, .034f, 6, WRAP);
        }
        g.tube(.069f, .098f, .040f, .036f, 6, BRASS);
        g.loop(GRIP_EYE, .020f, .029f, .006f, .007f, false, 8, BRASS);
    }

    private static void buildBlade(Geometry g) {
        g.part = BLADE;
        g.loop(0f, .024f, .027f, .007f, .006f, true, 8, BRASS);
        g.tube(.010f, .043f, .030f, .042f, 6, BRASS);
        g.tube(.043f, .096f, .042f, .036f, 6, SPINE);
        for (int face : new int[]{1, -1}) {
            for (int i = 1; i < PROFILE.length; i++) {
                float[][] a = section(PROFILE[i - 1], face), b = section(PROFILE[i], face);
                for (int surface = 0; surface < 3; surface++) {
                    float[] tint = surface == 2 ? EDGE : surface == 0 ? SPINE : RIDGE;
                    g.bladeFace(a[surface], a[surface + 1], b[surface + 1], b[surface], face, tint);
                }
                if (i >= 2 && i <= 6) {
                    // A narrow, tapered amber inlay that follows the raised ridge.
                    float from = i == 2 ? .012f : .080f;
                    float to = i == 6 ? .012f : .080f;
                    g.bladeFace(inlay(a, .27f - from, face), inlay(a, .27f + from, face),
                            inlay(b, .27f + to, face), inlay(b, .27f - to, face), face, AMBER);
                }
            }
        }
        float[][] near = section(PROFILE[0], 1), far = section(PROFILE[0], -1);
        for (int surface = 0; surface < 3; surface++) {
            g.quad(far[surface], far[surface + 1], near[surface + 1], near[surface], BRASS);
        }
    }

    private static float[][] section(float[] station, int face) {
        float y = station[0], outer = station[2], ridge = station[3], depth = face * station[4];
        return new float[][]{
                {station[1], y, 0f},
                {ridge, y, depth},
                {ridge + .67f * (outer - ridge), y, .62f * depth},
                {outer, y, 0f}
        };
    }

    private static float[] inlay(float[][] section, float across, int face) {
        float[] ridge = section[1], bevel = section[2];
        return new float[]{ridge[0] + (bevel[0] - ridge[0]) * across, ridge[1],
                ridge[2] + (bevel[2] - ridge[2]) * across + .0023f * face};
    }

    private static void buildChain(Geometry g) {
        g.part = LINK;
        for (int i = 0; i < LINK_COUNT; i++) {
            g.linkStation = i;
            // The reel exposes additional fixed-size links as the blade pays out.
            g.loop(0f, .019f, .062f, .0052f, .0058f, (i & 1) != 0, 6, CHAIN);
        }
    }

    private static final class Geometry {
        final FloatBuffer output;
        final int side;
        int part;
        float linkStation;

        Geometry(FloatBuffer output, int side) {
            this.output = output;
            this.side = side;
        }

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

        void loop(float y, float wide, float tall, float tube, float tubeHeight,
                  boolean turned, int segments, float[] tint) {
            for (int i = 0; i < segments; i++) {
                float a = i * TAU / segments, b = (i + 1) * TAU / segments;
                for (int j = 0; j < 3; j++) {
                    float c = j * TAU / 3, d = (j + 1) * TAU / 3;
                    quad(loopPoint(y, wide, tall, tube, tubeHeight, a, c, turned),
                            loopPoint(y, wide, tall, tube, tubeHeight, b, c, turned),
                            loopPoint(y, wide, tall, tube, tubeHeight, b, d, turned),
                            loopPoint(y, wide, tall, tube, tubeHeight, a, d, turned), tint);
                }
            }
        }

        private static float[] circle(float y, float radius, float angle) {
            return new float[]{radius * (float) Math.cos(angle), y, radius * (float) Math.sin(angle)};
        }

        private static float[] loopPoint(float y, float wide, float tall, float tube, float tubeHeight,
                                         float a, float b, boolean turned) {
            float section = (float) Math.cos(b);
            float x = (wide + tube * section) * (float) Math.cos(a);
            float height = y + (tall + tubeHeight * section) * (float) Math.sin(a);
            float z = tube * (float) Math.sin(b);
            return turned ? new float[]{z, height, -x} : new float[]{x, height, z};
        }

        private void quad(float[] a, float[] b, float[] c, float[] d, float[] tint) {
            triangle(a, b, c, tint);
            triangle(a, c, d, tint);
        }

        private void bladeFace(float[] a, float[] b, float[] c, float[] d, int face, float[] tint) {
            if (face > 0) quad(a, b, c, d, tint);
            else quad(d, c, b, a, tint);
        }

        private void triangle(float[] a, float[] b, float[] c, float[] tint) {
            // Reflect the left-hand mesh and preserve outward triangle winding.
            if (side < 0) {
                float[] swap = b;
                b = c;
                c = swap;
            }
            float abX = (b[0] - a[0]) * side, abY = b[1] - a[1], abZ = b[2] - a[2];
            float acX = (c[0] - a[0]) * side, acY = c[1] - a[1], acZ = c[2] - a[2];
            float x = abY * acZ - abZ * acY;
            float y = abZ * acX - abX * acZ;
            float z = abX * acY - abY * acX;
            float area = x * x + y * y + z * z;
            if (area < 1e-14f) return; // Degenerate half of the last quad at the blade point.
            float scale = 1f / (float) Math.sqrt(area);
            vertex(a, x * scale, y * scale, z * scale, tint);
            vertex(b, x * scale, y * scale, z * scale, tint);
            vertex(c, x * scale, y * scale, z * scale, tint);
        }

        private void vertex(float[] point, float x, float y, float z, float[] tint) {
            output.put(point[0] * side).put(point[1]).put(point[2])
                    .put(x).put(y).put(z).put(side * part).put(tint).put(linkStation);
        }
    }
}
