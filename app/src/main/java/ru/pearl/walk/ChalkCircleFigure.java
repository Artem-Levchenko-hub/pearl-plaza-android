package ru.pearl.walk;

import java.nio.ByteBuffer;
import java.nio.ByteOrder;

/** Original bathrobe, slippers and hand prop for the Decathlon side scene. */
final class ChalkCircleFigure {
    static final int STRIDE = 28;
    static final int BODY = 0, SLEEVE = 1, CUFF = 2, HAND = 3, MOUTH = 4, PARTS = 5;
    static final float SHOULDER_X = .178f, SHOULDER_Y = 1.302f, SHOULDER_Z = -.016f;
    static final float MOUTH_Y = 1.506f, MOUTH_Z = -.113f;
    static final float EMBER_X = .096f, EMBER_Y = .062f, EMBER_Z = -.040f;
    private static final int ROBE = 0x897386, DARK_ROBE = 0x716070, LINING = 0xD8BFC4;
    private static final int BELT = 0xA4869A, SKIN = 0xC99679, SHADE = 0xB27F67, HAIR = 0x4B3533;
    private static final float[][] ROBE_PROFILE = {
            ring(.292f,.243f,.157f), ring(.326f,.245f,.158f), ring(.530f,.228f,.143f),
            ring(.750f,.193f,.126f), ring(.902f,.163f,.115f), ring(1.051f,.181f,.127f),
            ring(1.179f,.213f,.133f), ring(1.284f,.199f,.117f), ring(1.367f,.169f,.098f),
            ring(1.388f,.097f,.075f)
    };

    final ByteBuffer vertices = ByteBuffer.allocateDirect(STRIDE * 24_000).order(ByteOrder.nativeOrder());
    final int[] first = new int[PARTS], count = new int[PARTS];
    float elbowX, elbowY, elbowZ, wristX, wristY, wristZ, mouth, breath;

    ChalkCircleFigure() {
        begin(BODY);
        body();
        end(BODY);
        begin(SLEEVE);
        loft(14, ROBE, ring(0f,.048f,.052f), ring(.16f,.064f,.066f),
                ring(.76f,.057f,.058f), ring(1f,.050f,.051f));
        end(SLEEVE);
        begin(CUFF);
        loft(14, DARK_ROBE, ring(0f,.051f,.052f), ring(.60f,.052f,.049f),
                ring(.84f,.043f,.043f), ring(1f,.039f,.039f));
        loft(14, LINING, ring(.82f,.044f,.044f), ring(.95f,.043f,.043f), ring(1f,.039f,.039f));
        end(CUFF);
        begin(HAND);
        ellipsoid(0f,.026f,-.012f,.031f,.044f,.025f,SKIN);
        ellipsoid(-.024f,.037f,-.025f,.012f,.018f,.012f,SHADE);
        for (int finger = 0; finger < 4; finger++)
            ellipsoid(-.021f + finger * .014f, .058f - .004f * finger, -.022f,
                    .0087f,.015f,.010f,SKIN);
        ellipsoid(-.024f,EMBER_Y,EMBER_Z,.018f,.0058f,.0058f,0xC7935D);
        ellipsoid(.037f,EMBER_Y,EMBER_Z,.061f,.0057f,.0057f,0xE5DFD3);
        ellipsoid(EMBER_X,EMBER_Y,EMBER_Z,.0057f,.0056f,.0056f,0xD97B49);
        ellipsoid(EMBER_X + .004f,EMBER_Y,EMBER_Z,.002f,.0034f,.0034f,0xFFAD67);
        end(HAND);
        begin(MOUTH);
        ellipsoid(0f,0f,0f,.0235f,.0050f,.0042f,0x865152);
        end(MOUTH);
        vertices.flip();
    }

    void pose(float seconds) {
        float inhale = ChalkCircle.smooth(seconds, .26f, 1.03f)
                * (1f - ChalkCircle.smooth(seconds, 1.43f, 2.09f));
        float gesture = ChalkCircle.smooth(seconds, 2.24f, 2.62f)
                * (1f - ChalkCircle.smooth(seconds, 4.24f, 4.83f));
        float smallTurn = (float) Math.sin(seconds * 4.6f) * .016f * gesture;
        elbowX = .245f + .030f * inhale + .031f * gesture;
        elbowY = 1.087f + .138f * inhale + .013f * gesture;
        elbowZ = -.042f - .159f * inhale - .040f * gesture;
        wristX = ChalkCircle.mix(.232f, .042f, inhale) + .056f * gesture;
        wristY = ChalkCircle.mix(1.009f, MOUTH_Y - EMBER_Y, inhale) + .102f * gesture + smallTurn;
        wristZ = ChalkCircle.mix(-.160f, MOUTH_Z - EMBER_Z, inhale) - .097f * gesture;
        float syllables = ChalkCircle.smooth(seconds, ChalkCircle.LINE_START, ChalkCircle.LINE_START + .13f)
                * (1f - ChalkCircle.smooth(seconds, ChalkCircle.LINE_END - .33f, ChalkCircle.LINE_END));
        mouth = 1f + (1.2f + .8f * (float) Math.sin(seconds * 29f)) * syllables;
        breath = .0034f * (float) Math.sin(seconds * 2.55f);
    }

    private void body() {
        for (int side : new int[] {-1, 1}) {
            float x = side * .085f;
            ellipsoid(x,.046f,-.036f,.070f,.045f,.115f,0x72666B);
            ellipsoid(x,.072f,-.075f,.068f,.042f,.073f,0x8D7883);
            ellipsoid(x,.207f,.005f,.049f,.157f,.052f,SHADE);
        }
        loft(22, ROBE, ROBE_PROFILE);
        loft(22, DARK_ROBE, ring(.288f,.244f,.157f), ring(.305f,.246f,.159f), ring(.321f,.245f,.159f));
        loft(22, BELT, ring(.864f,.178f,.126f), ring(.901f,.179f,.127f), ring(.935f,.169f,.124f));
        ellipsoid(.061f,.900f,-.138f,.059f,.033f,.026f,BELT);
        front(new float[]{.020f,.888f,-.156f}, new float[]{.073f,.898f,-.159f},
                new float[]{.105f,.690f,-.125f}, new float[]{.064f,.669f,-.129f}, BELT);
        front(new float[]{.066f,.897f,-.158f}, new float[]{.112f,.899f,-.155f},
                new float[]{.149f,.771f,-.120f}, new float[]{.116f,.741f,-.125f}, DARK_ROBE);

        // Crossed lapels, stitch edging and a small plain inner top.
        ribbon(0f,1.384f,.154f,0f,1.198f,.072f,.006f,0x5F4E60);
        ribbon(.098f,1.373f,.071f,-.053f,1.154f,.050f,.014f,0xC4A8B5);
        ribbon(-.100f,1.374f,.071f,.062f,.949f,.054f,.017f,LINING);
        ribbon(.045f,.856f,.013f,.094f,.313f,.016f,.007f,0xA38DA0);
        ribbon(-.113f,.825f,.089f,-.127f,.739f,.080f,.008f,BELT);
        loft(14, ROBE, ring(1.011f,.038f,.040f,-.167f,-.120f),
                ring(1.097f,.052f,.052f,-.219f,-.069f), ring(1.202f,.060f,.064f,-.204f,-.014f),
                ring(1.297f,.059f,.058f,-.163f,.000f), ring(1.328f,.037f,.036f,-.156f,.002f));
        loft(14, LINING, ring(1.007f,.038f,.041f,-.165f,-.122f),
                ring(1.035f,.042f,.046f,-.182f,-.109f));
        ellipsoid(-.151f,1.001f,-.143f,.036f,.039f,.025f,SKIN);

        // The head is in the same low-detail scale as the outdoor story cast.
        ellipsoid(0f,1.405f,-.002f,.051f,.078f,.052f,SHADE);
        ellipsoid(0f,1.551f,-.009f,.103f,.132f,.102f,SKIN);
        for (int side : new int[] {-1, 1}) {
            ellipsoid(side*.099f,1.548f,-.002f,.018f,.029f,.021f,SHADE);
            ellipsoid(side*.040f,1.574f,-.102f,.022f,.0098f,.0095f,0xE3C5AA);
            ellipsoid(side*.039f,1.574f,-.111f,.010f,.0092f,.004f,0x524843);
            ellipsoid(side*.040f,1.592f,-.102f,.026f,.0055f,.0065f,HAIR);
        }
        ellipsoid(0f,1.543f,-.108f,.018f,.021f,.017f,SHADE);
        ellipsoid(.001f,1.635f,.013f,.104f,.062f,.105f,HAIR);
        ellipsoid(-.047f,1.612f,-.045f,.059f,.043f,.072f,0x5C4039);
        ellipsoid(.067f,1.602f,.020f,.046f,.066f,.087f,HAIR);
        ellipsoid(0f,1.588f,.069f,.084f,.100f,.051f,HAIR);
        ellipsoid(.034f,1.661f,.089f,.060f,.056f,.051f,0x543930);
    }

    private void begin(int part) { first[part] = vertices.position() / STRIDE; }
    private void end(int part) { count[part] = vertices.position() / STRIDE - first[part]; }

    private static float[] ring(float y, float width, float depth) { return ring(y, width, depth, 0f, 0f); }

    private static float[] ring(float y, float width, float depth, float x, float z) {
        return new float[]{y, width, depth, x, z};
    }

    private void ribbon(float x0, float y0, float width0, float x1, float y1, float width1, float lift, int color) {
        float[] left = null, right = null;
        for (int i = 0; i <= 10; i++) {
            float t = i / 10f;
            float x = ChalkCircle.mix(x0, x1, t);
            float y = ChalkCircle.mix(y0, y1, t);
            float width = ChalkCircle.mix(width0, width1, t);
            float[] nextLeft = robePoint(x - width * .5f, y, lift);
            float[] nextRight = robePoint(x + width * .5f, y, lift);
            if (left != null) front(left, right, nextRight, nextLeft, color);
            left = nextLeft;
            right = nextRight;
        }
    }

    private static float[] robePoint(float x, float y, float lift) {
        int row = 1;
        while (row < ROBE_PROFILE.length - 1 && ROBE_PROFILE[row][0] < y) row++;
        float[] low = ROBE_PROFILE[row - 1], high = ROBE_PROFILE[row];
        float t = (y - low[0]) / (high[0] - low[0]);
        float relative = Math.min(.98f, Math.abs(x) / ChalkCircle.mix(low[1], high[1], t));
        float depth = ChalkCircle.mix(low[2], high[2], t) * (float) Math.sqrt(1f - relative * relative);
        return new float[]{x, y, -depth - lift};
    }

    private void ellipsoid(float x, float y, float z, float width, float height, float depth, int color) {
        float[][] rings = new float[7][];
        for (int i = 0; i < rings.length; i++) {
            double latitude = Math.PI * (i / 6.0 - .5);
            float radius = Math.max(.0006f, (float) Math.cos(latitude));
            rings[i] = ring(y + height * (float) Math.sin(latitude), width * radius, depth * radius, x, z);
        }
        loft(width > .08f ? 16 : 12, color, rings);
    }

    private void loft(int sides, int color, float[]... rings) {
        float[][] lower = null;
        for (float[] r : rings) {
            float[][] upper = new float[sides][3];
            for (int edge = 0; edge < sides; edge++) {
                double angle = 2.0 * Math.PI * edge / sides;
                upper[edge][0] = r[3] + r[1] * (float) Math.sin(angle);
                upper[edge][1] = r[0];
                upper[edge][2] = r[4] - r[2] * (float) Math.cos(angle);
            }
            if (lower != null) {
                for (int edge = 0; edge < sides; edge++) {
                    int next = (edge + 1) % sides;
                    triangle(lower[edge], upper[edge], upper[next], color);
                    triangle(lower[edge], upper[next], lower[next], color);
                }
            }
            lower = upper;
        }
    }

    private void front(float[] a, float[] b, float[] c, float[] d, int color) {
        float winding = (b[0] - a[0]) * (d[1] - a[1]) - (b[1] - a[1]) * (d[0] - a[0]);
        if (winding < 0f) {
            triangle(a, b, c, color);
            triangle(a, c, d, color);
        } else {
            triangle(a, d, c, color);
            triangle(a, c, b, color);
        }
    }

    private void triangle(float[] a, float[] b, float[] c, int color) {
        float x = b[0] - a[0], y = b[1] - a[1], z = b[2] - a[2];
        float u = c[0] - a[0], v = c[1] - a[1], w = c[2] - a[2];
        float nx = y * w - z * v, ny = z * u - x * w, nz = x * v - y * u;
        float length = (float) Math.sqrt(nx * nx + ny * ny + nz * nz);
        if (length < .00000001f) return;
        vertex(a, nx / length, ny / length, nz / length, color);
        vertex(b, nx / length, ny / length, nz / length, color);
        vertex(c, nx / length, ny / length, nz / length, color);
    }

    private void vertex(float[] p, float nx, float ny, float nz, int color) {
        vertices.putFloat(p[0]).putFloat(p[1]).putFloat(p[2]).putFloat(nx).putFloat(ny).putFloat(nz);
        vertices.put((byte) (color >> 16)).put((byte) (color >> 8)).put((byte) color).put((byte) 255);
    }
}
