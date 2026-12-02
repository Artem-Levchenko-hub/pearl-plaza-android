package ru.pearl.walk;

import android.opengl.GLES30;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.FloatBuffer;
import static android.opengl.GLES20.*;

/** Original upper-gallery booth, fur hat, and stationary live vendor. */
final class HatShopRenderer {
    private static final int FLOATS = 6;
    private static final int STRIDE = FLOATS * Float.BYTES;
    private static final String VERTEX =
            "attribute vec3 aPos,aColor; uniform mat4 uVP; uniform float uLum;" +
            "varying mediump vec3 vColor;" +
            "void main(){vColor=aColor*uLum;gl_Position=uVP*vec4(aPos,1.);}";
    private static final String FRAGMENT =
            "precision mediump float; varying mediump vec3 vColor;" +
            "void main(){gl_FragColor=vec4(vColor,1.);}";
    private static final float[] VENDOR_PALETTE = {
            .37f, .24f, .30f, .25f, .29f, .29f, .75f, .55f, .45f, .20f, .13f, .12f
    };
    private static final float[][] PAPAKHA = {
            {0f, .89f}, {.08f, .97f}, {.24f, 1f}, {.37f, .998f}, {.51f, 1f}, {.65f, 1.007f},
            {.78f, .99f}, {.94f, .95f}, {1f, .80f}, {.94f, .62f}, {.87f, .38f}, {.86f, 0f}
    };
    private static final float[][] KNIT = {
            {0f, .78f}, {.08f, 1f}, {.32f, 1f}, {.50f, .94f},
            {.75f, .77f}, {.91f, .53f}, {1f, .24f}, {.98f, 0f}
    };
    private final float[] pose = new float[32], extra = {0f, 0f, 0f, 1f, 0f};
    private int program, position, color, matrix, luminance, buffer, vao, count;

    void load(boolean vertexArrays, HeroItemRenderer.ProgramLinker linker) {
        program = linker.link(VERTEX, FRAGMENT);
        position = glGetAttribLocation(program, "aPos");
        color = glGetAttribLocation(program, "aColor");
        matrix = glGetUniformLocation(program, "uVP");
        luminance = glGetUniformLocation(program, "uLum");
        FloatBuffer vertices = mesh();
        count = vertices.remaining() / FLOATS;
        int[] handle = new int[1];
        glGenBuffers(1, handle, 0);
        buffer = handle[0];
        glBindBuffer(GL_ARRAY_BUFFER, buffer);
        glBufferData(GL_ARRAY_BUFFER, vertices.remaining() * Float.BYTES, vertices, GL_STATIC_DRAW);
        vao = 0;
        if (vertexArrays) {
            GLES30.glGenVertexArrays(1, handle, 0);
            vao = handle[0];
            GLES30.glBindVertexArray(vao);
            attributes();
            GLES30.glBindVertexArray(0);
        }
        glBindBuffer(GL_ARRAY_BUFFER, 0);
    }

    void draw(Scene scene, NpcRenderer cast, Runner hero, LiveCutscene live,
              float eyeX, float eyeY, float eyeZ, float[] lighting, long now) {
        if (program == 0 || !visible(scene.planes, eyeX, eyeY, eyeZ)) return;
        glUseProgram(program);
        glUniformMatrix4fv(matrix, 1, false, scene.vp, 0);
        glUniform1f(luminance, .96f - .07f * lighting[0]);
        if (vao != 0) GLES30.glBindVertexArray(vao);
        else attributes();
        glDrawArrays(GL_TRIANGLES, 0, count);
        if (vao != 0) GLES30.glBindVertexArray(0);
        else {
            glDisableVertexAttribArray(position);
            glDisableVertexAttribArray(color);
        }
        glBindBuffer(GL_ARRAY_BUFFER, 0);

        float time = live != null && live.atHatShop() ? live.seconds() : now % 40_000_000_000L / 1.0e9f;
        boolean speaking = live != null && live.atHatShop() && live.speaker() == LiveCutscene.Speaker.HAT_VENDOR;
        vendorPose(hero, time, speaking);
        cast.drawStory(scene, eyeX, eyeY, eyeZ, lighting, true, BirthdayStageData.VLAD_GUEST_MODEL,
                VENDOR_PALETTE, pose, extra);
    }

    private void vendorPose(Runner hero, float time, boolean speaking) {
        pose[0] = HatShop.VENDOR_X;
        pose[1] = HatShop.Y;
        pose[2] = HatShop.VENDOR_Z;
        pose[3] = -1f;
        float offer = speaking ? HatShop.smooth(time, 5.52f, 5.88f) *
                (1f - HatShop.smooth(time, 7.43f, 7.74f)) : 0f;
        turn(6, .022f * (float) Math.sin(time * 2.2f) + .055f * offer);
        turn(8, .028f); turn(10, .028f);
        turn(12, -.020f); turn(14, -.020f);
        turn(16, .09f + .82f * offer); turn(18, .18f + 1.51f * offer);
        turn(20, .03f + .17f * offer); turn(22, .21f + .28f * offer);
        turn(26, 0f);
        pose[28] = .99f;
        pose[29] = 1.01f;
        float glance = 0f;
        if (HatShop.inReach(hero)) {
            double face = Math.atan2(hero.x - HatShop.VENDOR_X, HatShop.VENDOR_Z - hero.z);
            glance = (float) Math.max(-.40, Math.min(.40, Math.IEEEremainder(face - Math.PI, Math.PI * 2)));
        }
        turn(30, glance);
        extra[0] = .11f * offer;
        extra[1] = -.035f + .13f * offer + (speaking ? .036f * (float) Math.sin(time * 8f) : 0f);
    }

    private void turn(int index, float angle) {
        pose[index] = (float) Math.cos(angle);
        pose[index + 1] = (float) Math.sin(angle);
    }

    private void attributes() {
        glBindBuffer(GL_ARRAY_BUFFER, buffer);
        glVertexAttribPointer(position, 3, GL_FLOAT, false, STRIDE, 0);
        glVertexAttribPointer(color, 3, GL_FLOAT, false, STRIDE, 3 * Float.BYTES);
        glEnableVertexAttribArray(position);
        glEnableVertexAttribArray(color);
    }

    private static boolean visible(float[] planes, float x, float y, float z) {
        float dx = x - HatShop.X, dz = z - HatShop.Z;
        if (Math.abs(y - HatShop.Y) > 7f || dx * dx + dz * dz > 40f * 40f) return false;
        for (int i = 0; i < planes.length; i += 4) {
            if (planes[i] * HatShop.X + planes[i + 1] * (HatShop.Y + 1.15f)
                    + planes[i + 2] * HatShop.Z + planes[i + 3] < -2.1f) return false;
        }
        return true;
    }

    static FloatBuffer mesh() {
        Geometry g = new Geometry();
        final int green = 0x2b5350, edge = 0x57736c, dark = 0x263a3b;
        final int oak = 0xc29362, gold = 0xe8c17e, card = 0xeee3c5;
        g.box(-1.28f, .011f, .12f, 1.28f, .072f, .71f, dark);
        g.box(-1.22f, .073f, HatShop.COUNTER_BACK, 1.22f, .974f, .68f, green);
        g.box(-1.25f, .974f, HatShop.COUNTER_BACK - .04f, 1.25f, HatShop.COUNTER_TOP, HatShop.COUNTER_FRONT, oak);
        g.box(-1.19f, .175f, .677f, 1.19f, .191f, .687f, edge);
        for (int i = 0; i < 3; i++) {
            float x = i * .77f - .77f;
            g.box(x - .355f, .23f, .680f, x + .355f, .85f, .694f, 0x39625a);
            g.box(x - .082f, .718f, .693f, x + .082f, .737f, .715f, gold);
        }
        for (int sx : new int[]{-1, 1}) for (int sz : new int[]{-1, 1}) {
            float x = sx * HatShop.POST_X, z = sz * HatShop.POST_Z, s = HatShop.POST_HALF_WIDTH;
            g.box(x - s, .016f, z - s, x + s, HatShop.CANOPY_BOTTOM, z + s, dark);
            g.box(x - s - .021f, .017f, z - s - .021f, x + s + .021f, .062f, z + s + .021f, edge);
        }
        g.box(-1.41f, HatShop.CANOPY_BOTTOM, -.83f, 1.41f, HatShop.CANOPY_TOP, .83f, green);
        g.box(-1.43f, 2.325f, -.84f, 1.43f, 2.37f, .84f, oak);
        g.box(-.81f, 2.183f, .828f, .81f, 2.321f, .847f, dark);
        g.letters("ШАПКИ", 0f, 2.192f, .850f, .0175f, card);
        g.box(-1.09f, 2.173f, .13f, 1.09f, 2.181f, .175f, 0xf2d8a1);

        g.box(-.44f, HatShop.COUNTER_TOP, .21f, .20f, 1.072f, .66f, 0x62452e);
        g.hat(-.11f, 1.074f, .42f, .231f, .306f, 0x383d40, PAPAKHA, .047f);
        g.hat(-.80f, 1.044f, .37f, .165f, .192f, 0x935346, KNIT, .018f);
        g.hat(.67f, 1.044f, .35f, .176f, .205f, 0x60818d, KNIT, .018f);
        g.box(-.33f, .855f, .717f, .33f, .974f, .737f, 0xcfb389);
        g.letters("ПАПАХА", 0f, .879f, .739f, .010f, dark);
        g.vertices.flip();
        return g.vertices;
    }

    private static final class Geometry {
        final FloatBuffer vertices = ByteBuffer.allocateDirect(7_500 * STRIDE)
                .order(ByteOrder.nativeOrder()).asFloatBuffer();

        void box(float x, float y, float z, float xx, float yy, float zz, int color) {
            float[] a = {x, y, z}, b = {xx, y, z}, c = {xx, yy, z}, d = {x, yy, z};
            float[] e = {x, y, zz}, f = {xx, y, zz}, g = {xx, yy, zz}, h = {x, yy, zz};
            quad(e, f, g, h, color);
            quad(b, a, d, c, tint(color, .83f));
            quad(a, e, h, d, tint(color, .89f));
            quad(f, b, c, g, tint(color, .77f));
            quad(d, h, g, c, tint(color, 1.10f));
            quad(a, b, f, e, tint(color, .67f));
        }

        void hat(float x, float y, float z, float radius, float height, int color, float[][] rings, float grain) {
            final int sides = 32;
            for (int row = 0; row < rings.length - 1; row++) {
                for (int i = 0; i < sides; i++) {
                    int next = (i + 1) % sides;
                    float[] a = tuft(x, y, z, radius, height, rings[row], row, i, sides, grain);
                    float[] b = tuft(x, y, z, radius, height, rings[row], row, next, sides, grain);
                    float[] c = tuft(x, y, z, radius, height, rings[row + 1], row + 1, next, sides, grain);
                    float[] d = tuft(x, y, z, radius, height, rings[row + 1], row + 1, i, sides, grain);
                    float spin = (float) Math.cos(i * 2 * Math.PI / sides - .55);
                    float fleck = (float) Math.sin(i * 41.73 + row * 26.14);
                    quad(b, a, d, c, tint(color, .92f + .14f * spin + .11f * fleck + (row > 3 ? .07f : 0f)));
                }
            }
        }

        private float[] tuft(float x, float y, float z, float radius, float height, float[] ring,
                             int row, int side, int sides, float grain) {
            double angle = side * 2 * Math.PI / sides;
            float uneven = ring[1] == 0f ? 0f : grain * (float) Math.sin(side * 19.31 + row * 72.12);
            float r = radius * ring[1] * (1f + uneven);
            return new float[]{x + r * (float) Math.cos(angle), y + height * (ring[0] + uneven * .22f),
                    z + r * (float) Math.sin(angle)};
        }

        void letters(String text, float center, float y, float z, float unit, int color) {
            float left = center - .5f * (6 * text.length() - 1) * unit;
            for (int i = 0; i < text.length(); i++) {
                int[] rows = glyph(text.charAt(i));
                for (int row = 0; row < rows.length; row++) {
                    for (int col = 0; col < 5; col++) {
                        if ((rows[row] & (16 >> col)) == 0) continue;
                        float x = left + (6 * i + col) * unit, yy = y + (6 - row) * unit;
                        quad(new float[]{x, yy, z}, new float[]{x + unit, yy, z},
                                new float[]{x + unit, yy + unit, z}, new float[]{x, yy + unit, z}, color);
                    }
                }
            }
        }

        private int[] glyph(char c) {
            switch (c) {
                case 'Ш': return new int[]{21, 21, 21, 21, 21, 21, 31};
                case 'А': return new int[]{14, 17, 17, 31, 17, 17, 17};
                case 'П': return new int[]{31, 17, 17, 17, 17, 17, 17};
                case 'К': return new int[]{17, 18, 20, 24, 20, 18, 17};
                case 'И': return new int[]{17, 17, 19, 21, 25, 17, 17};
                case 'Х': return new int[]{17, 17, 10, 4, 10, 17, 17};
                default: throw new IllegalArgumentException("Unsupported hat shop letter " + c);
            }
        }

        private void quad(float[] a, float[] b, float[] c, float[] d, int color) {
            vertex(a, color); vertex(b, color); vertex(c, color);
            vertex(a, color); vertex(c, color); vertex(d, color);
        }

        private void vertex(float[] p, int color) {
            vertices.put(HatShop.X + p[0]).put(HatShop.Y + p[1]).put(HatShop.Z + p[2]);
            vertices.put((color >> 16 & 255) / 255f).put((color >> 8 & 255) / 255f).put((color & 255) / 255f);
        }

        private static int tint(int rgb, float amount) {
            int r = Math.min(255, Math.round((rgb >> 16 & 255) * amount));
            int g = Math.min(255, Math.round((rgb >> 8 & 255) * amount));
            int b = Math.min(255, Math.round((rgb & 255) * amount));
            return r << 16 | g << 8 | b;
        }
    }
}
