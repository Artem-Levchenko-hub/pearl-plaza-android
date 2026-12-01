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
    static final float TIP_X = .079f, TIP_Y = .590f;
    private static final int LINK_COUNT = 15;
    private static final float TAU = (float) (2d * Math.PI);
    private static final int GRIP = 1, BLADE = 2, LINK = 3;

    // The 0.5.0 profile: height from the eye, spine X, edge X, ridge X, half-thickness.
    private static final float[][] PROFILE = {
            {.027f, -.039f, .052f, -.002f, .022f},
            {.089f, -.070f, .107f,  .010f, .033f},
            {.217f, -.109f, .150f,  .031f, .042f},
            {.356f, -.100f, .164f,  .041f, .044f},
            {.494f, -.041f, .126f,  .060f, .030f},
            { TIP_Y, TIP_X, TIP_X, TIP_X, 0f}
    };

    // Nearby small spheres follow the outer edge from heel through the taper.
    // The renderer mirrors X for the left blade, and the contact solver does the same.
    static final float[][] CONTACT = {
            {.039f, .077f, .086f}, {.102f, .197f, .092f},
            {.125f, .335f, .095f}, {.107f, .465f, .074f},
            { TIP_X, .565f, .060f}
    };

    private static final float[] LEATHER = {.12f, .12f, .13f, 0f};
    private static final float[] WRAP = {.24f, .23f, .22f, 0f};
    private static final float[] COLLAR = {.52f, .49f, .46f, .025f};
    private static final float[] SPINE = {.27f, .28f, .29f, 0f};
    private static final float[] RIDGE = {.47f, .48f, .50f, .025f};
    private static final float[] EDGE = {.82f, .83f, .85f, .045f};
    private static final float[] CHAIN = {.65f, .65f, .67f, .060f};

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
        g.tube(-.123f, -.093f, .047f, .034f, 8, COLLAR);
        for (int band = 0; band < 5; band++) {
            float y = -.087f + band * .033f;
            g.tube(y, y + .012f, .031f, .034f, 8, WRAP);
        }
        g.tube(.071f, .100f, .040f, .034f, 8, COLLAR);
        g.loop(GRIP_EYE, .020f, .029f, .006f, .007f, false, 8, COLLAR);
    }

    private static void buildBlade(Geometry g) {
        g.part = BLADE;
        g.loop(0f, .024f, .027f, .007f, .006f, true, 8, COLLAR);
        g.tube(.006f, .064f, .026f, .043f, 8, COLLAR);
        for (int face : new int[]{1, -1}) {
            for (int i = 1; i < PROFILE.length; i++) {
                float[][] a = section(PROFILE[i - 1], face), b = section(PROFILE[i], face);
                for (int surface = 0; surface < 3; surface++) {
                    float[] tint = surface == 2 ? EDGE : surface == 0 ? SPINE : RIDGE;
                    g.bladeFace(a[surface], a[surface + 1], b[surface + 1], b[surface], face, tint);
                }
            }
        }
        float[][] near = section(PROFILE[0], 1), far = section(PROFILE[0], -1);
        for (int surface = 0; surface < 3; surface++) {
            g.quad(far[surface], far[surface + 1], near[surface + 1], near[surface], COLLAR);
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
