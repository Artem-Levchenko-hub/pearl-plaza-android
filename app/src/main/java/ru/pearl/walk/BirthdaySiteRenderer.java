package ru.pearl.walk;

import android.opengl.GLES30;
import android.util.Log;
import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import static android.opengl.GLES20.*;

/** Opaque birthday scenery, in world metres beside the matching story objectives. */
final class BirthdaySiteRenderer {
    private static final int STRIDE = 16;
    private static final String VERTEX =
            "attribute vec3 aPos; attribute vec4 aColor; uniform mat4 uVP; uniform float uDaylight;" +
            "varying mediump vec3 vColor;" +
            "void main(){vColor=aColor.rgb*mix(uDaylight,1.,aColor.a);gl_Position=uVP*vec4(aPos,1.);}";
    private static final String FRAGMENT =
            "precision mediump float; varying mediump vec3 vColor;" +
            "void main(){gl_FragColor=vec4(vColor,1.);}";

    private Prop ashtray, ember, bench, bucket, snake;
    private final Facade bakery = new Facade("story/bakery-exterior.site", BirthdayScenario.Stage.BAKERY_LIZA);
    private final Facade grisha = new Facade("story/grisha-exterior.site", BirthdayScenario.Stage.GRISHA_HALL);
    private int program, position, color, vp, daylight, buffer, vertexArray;

    void load(Scene scene, boolean useVao) {
        program = scene.link(VERTEX, FRAGMENT);
        position = glGetAttribLocation(program, "aPos");
        color = glGetAttribLocation(program, "aColor");
        vp = glGetUniformLocation(program, "uVP");
        daylight = glGetUniformLocation(program, "uDaylight");

        Geometry geometry = new Geometry();
        geometry.begin(scene.world, BirthdayScenario.Stage.SERYOGA);
        buildAshtray(geometry);
        ashtray = geometry.finish(28f);
        geometry.begin(scene.world, BirthdayScenario.Stage.SERYOGA);
        geometry.ellipsoid(.147f, .922f, -.003f, .012f, .012f, .012f, 0xFFA64E, 255);
        ember = geometry.finish(20f);
        geometry.begin(scene.world, BirthdayScenario.Stage.CLINIC_BENCH);
        buildBench(geometry);
        bench = geometry.finish(45f);
        geometry.begin(scene.world, BirthdayScenario.Stage.CANAL_SNAKE);
        buildSnake(geometry);
        snake = geometry.finish(58f);
        geometry.begin(scene.world, BirthdayScenario.Stage.CANAL_BUCKET);
        buildBucket(geometry);
        bucket = geometry.finish(28f);

        int[] handle = new int[1];
        glGenBuffers(1, handle, 0);
        buffer = handle[0];
        glBindBuffer(GL_ARRAY_BUFFER, buffer);
        geometry.vertices.flip();
        glBufferData(GL_ARRAY_BUFFER, geometry.vertices.remaining(), geometry.vertices, GL_STATIC_DRAW);
        vertexArray = 0;
        if (useVao) {
            GLES30.glGenVertexArrays(1, handle, 0);
            vertexArray = handle[0];
            GLES30.glBindVertexArray(vertexArray);
            attributes();
            GLES30.glBindVertexArray(0);
        }
        glBindBuffer(GL_ARRAY_BUFFER, 0);
    }

    void draw(Scene scene, BirthdayScenario.Stage stage, float eyeX, float eyeZ, float[] lighting) {
        if (program == 0 || stage == null) return;
        Prop primary = null;
        Prop nearby = null;
        switch (stage) {
            case CLINIC_BENCH:
            case BAKERY_LIZA:
            case ARTEM_WAKE:
            case GRISHA_CALL:
                primary = bench;
                break;
            case CANAL_SNAKE:
            case CANAL_BUCKET:
                primary = snake;
                nearby = bucket;
                break;
            case CANAL_DOUSE:
                primary = snake;
                break;
            default: break;
        }
        boolean ashtrayVisible = ashtray.visible(scene.planes, eyeX, eyeZ);
        LiveCutscene live = scene.liveCutscene;
        boolean emberVisible = ashtrayVisible && (stage == BirthdayScenario.Stage.SERYOGA
                || live != null && live.atSeryoga() && live.seryogaTransfer() < 1f)
                && ember.visible(scene.planes, eyeX, eyeZ);
        boolean mainVisible = primary != null && primary.visible(scene.planes, eyeX, eyeZ);
        boolean nearbyVisible = nearby != null && nearby.visible(scene.planes, eyeX, eyeZ);
        if (!ashtrayVisible && !mainVisible && !nearbyVisible) return;

        glUseProgram(program);
        glUniformMatrix4fv(vp, 1, false, scene.vp, 0);
        glUniform1f(daylight, Math.max(.36f, 1f - .68f * lighting[0]));
        if (vertexArray != 0) GLES30.glBindVertexArray(vertexArray);
        else attributes();
        if (ashtrayVisible) ashtray.draw();
        if (emberVisible) ember.draw();
        if (mainVisible) primary.draw();
        if (nearbyVisible) nearby.draw();
        if (vertexArray != 0) {
            GLES30.glBindVertexArray(0);
        } else {
            glDisableVertexAttribArray(position);
            glDisableVertexAttribArray(color);
        }
        glBindBuffer(GL_ARRAY_BUFFER, 0);
    }

    void drawFacades(Scene scene, float eyeX, float eyeY, float eyeZ, float[] lighting) {
        bakery.draw(scene, eyeX, eyeY, eyeZ, lighting);
        grisha.draw(scene, eyeX, eyeY, eyeZ, lighting);
    }

    private static final class Facade {
        private static final float DRAW_RANGE = 52f;
        private final String asset;
        private final BirthdayScenario.Stage approach;
        private BirthdayStageData scenery;
        private BirthdayStageData.Frame frame;
        private boolean unavailable;

        Facade(String asset, BirthdayScenario.Stage approach) {
            this.asset = asset;
            this.approach = approach;
        }

        void draw(Scene scene, float eyeX, float eyeY, float eyeZ, float[] lighting) {
            float dx = eyeX - approach.x, dz = eyeZ - approach.z;
            if (unavailable || dx * dx + dz * dz > DRAW_RANGE * DRAW_RANGE) return;
            // Both street-level facades extend at most three metres from their story markers.
            if (!Mesh.visible(scene.planes, approach.x - 3f, approach.y - .05f, approach.z - 3f,
                    approach.x + 3f, approach.y + 3f, approach.z + 3f)) return;
            try {
                if (scenery == null) {
                    scenery = BirthdayStageData.read(scene.context.getAssets().open(asset));
                    frame = scenery.sample(0f);
                }
                BirthdayStageProps props = scene.authoredProps();
                props.draw(scene.vp, lighting, eyeX, eyeY, eyeZ, scenery, frame, false);
                props.draw(scene.vp, lighting, eyeX, eyeY, eyeZ, scenery, frame, true);
            } catch (IOException failure) {
                unavailable = true;
                Log.e("PearlWalk", "Cannot load " + asset, failure);
            }
        }
    }

    private void attributes() {
        glBindBuffer(GL_ARRAY_BUFFER, buffer);
        glVertexAttribPointer(position, 3, GL_FLOAT, false, STRIDE, 0);
        glVertexAttribPointer(color, 4, GL_UNSIGNED_BYTE, true, STRIDE, 3 * Float.BYTES);
        glEnableVertexAttribArray(position);
        glEnableVertexAttribArray(color);
    }

    static ByteBuffer clinicBenchVertices() {
        Geometry geometry = new Geometry();
        geometry.begin(0f, .003f, 0f);
        buildBench(geometry);
        geometry.vertices.flip();
        return geometry.vertices;
    }

    private static void buildAshtray(Geometry g) {
        g.ring(0f, .17f, .033f, .16f, 0x444847);
        g.ring(.033f, .13f, .818f, .14f, 0x444847);
        g.ring(.818f, .14f, .838f, .255f, 0x6F7169);
        g.ring(.838f, .255f, .917f, .29f, 0x6F7169);
        g.ring(.917f, .29f, .943f, .28f, 0xA3A49B);
        g.ring(.943f, .28f, .943f, .232f, 0xA3A49B);
        g.ring(.943f, .232f, .893f, .213f, 0x474D47);
        g.disk(.893f, .213f, 0x262E2D);
        g.box(-.083f, .905f, -.020f, .113f, .935f, .015f, 0xE5D4AC);
        g.box(.113f, .907f, -.019f, .136f, .933f, .014f, 0x55443A);
        g.box(-.16f, .899f, .053f, -.078f, .912f, .067f, 0xA38769);
        g.box(.091f, .901f, -.125f, .109f, .917f, -.080f, 0xC5B49B);
    }

    private static void buildBench(Geometry g) {
        // The seat faces the east approach. Long slats follow the sidewalk.
        for (int slat = 0; slat < 3; slat++) {
            float x = -.281f + slat * .195f;
            g.box(x, .422f, -1.065f, x + .178f, .502f, 1.065f, slat == 1 ? 0x765745 : 0x695143);
        }
        g.box(-.292f, .615f, -1.065f, -.228f, .751f, 1.065f, 0x82614B);
        g.box(-.292f, .775f, -1.065f, -.228f, .915f, 1.065f, 0x82614B);
        for (int end : new int[] {-1, 1}) {
            float z = .81f * end;
            g.box(-.184f, 0f, z - .04f, .247f, .438f, z + .04f, 0x4C5553);
            g.box(-.271f, .367f, z - .032f, -.207f, .894f, z + .032f, 0x4C5553);
        }
    }

    private static void buildBucket(Geometry g) {
        g.ring(0f, .159f, .425f, .209f, 0x557984);
        g.ring(.425f, .209f, .452f, .222f, 0xA1B0A3);
        g.ring(.452f, .222f, .452f, .195f, 0xA1B0A3);
        g.ring(.452f, .195f, .361f, .183f, 0x3E6067);
        g.disk(.379f, .185f, 0x84AFB4);
        for (int i = 0; i < 10; i++) {
            double a = Math.PI * i / 10, b = Math.PI * (i + 1) / 10;
            Point outerA = handle(a, .014f, -.010f), outerB = handle(b, .014f, -.010f);
            Point innerA = handle(a, -.014f, -.010f), innerB = handle(b, -.014f, -.010f);
            Point frontA = handle(a, .014f, .010f), frontB = handle(b, .014f, .010f);
            Point frontInnerA = handle(a, -.014f, .010f), frontInnerB = handle(b, -.014f, .010f);
            g.quad(outerA, innerA, innerB, outerB, 0xA1B0A3);
            g.quad(outerA, outerB, frontB, frontA, 0xA1B0A3);
            g.quad(frontA, frontB, frontInnerB, frontInnerA, 0xA1B0A3);
            g.quad(innerA, frontInnerA, frontInnerB, innerB, 0xA1B0A3);
        }
    }

    private static Point handle(double angle, float width, float z) {
        return new Point((.211f + width) * (float) Math.cos(angle),
                .333f + (.268f + width) * (float) Math.sin(angle), z);
    }

    private static void buildSnake(Geometry g) {
        // Set the river creature back from the interaction point so the path stays clear.
        float[][] sections = {
                {-4.8f, .07f, -2.18f, .03f}, {-4.2f, .15f, -1.95f, .14f},
                {-3.5f, .24f, -1.68f, .25f}, {-2.55f, .36f, -1.55f, .41f},
                {-1.55f, .44f, -1.69f, .50f}, {-.55f, .49f, -2.06f, .53f},
                {.42f, .54f, -2.29f, .55f}, {1.28f, .65f, -2.16f, .53f},
                {2.02f, .79f, -1.78f, .46f}
        };
        for (int i = 1; i < sections.length; i++) {
            float[] previous = sections[i - 1], next = sections[i];
            for (int side = 0; side < 8; side++) {
                g.quad(section(previous, side), section(next, side), section(next, side + 1),
                        section(previous, side + 1), side >= 4 ? 0xB4A671 : 0x65876E);
            }
            if (i >= 3 && i <= 7) {
                float x = next[0], y = next[1] + next[3] * .65f, z = next[2];
                Point tip = new Point(x - .23f, y + .38f, z - .07f);
                g.triangle(new Point(x - .27f, y, z), tip, new Point(x + .11f, y, z + .14f), 0x9DB383, 0);
                g.triangle(new Point(x + .11f, y, z + .14f), tip, new Point(x + .11f, y, z - .14f), 0x9DB383, 0);
                g.triangle(new Point(x + .11f, y, z - .14f), tip, new Point(x - .27f, y, z), 0x9DB383, 0);
            }
        }
        g.ellipsoid(2.12f, .805f, -1.72f, .68f, .437f, .47f, 0x5D8068, 0);
        g.ellipsoid(2.47f, .646f, -1.64f, .51f, .16f, .38f, 0xC9B777, 0);
        g.ellipsoid(2.49f, .79f, -1.64f, .53f, .25f, .39f, 0x88A479, 0);
        for (int side : new int[] {-1, 1}) {
            float z = -1.68f + side * .407f;
            g.ellipsoid(2.34f, .95f, z, .114f, .109f, .061f, 0xE2CC75, 0);
            g.ellipsoid(2.369f, .947f, z + side * .054f, .029f, .069f, .017f, 0x223429, 0);
        }
    }

    private static Point section(float[] s, int side) {
        double angle = side * Math.PI / 4;
        return new Point(s[0], Math.max(.012f, s[1] + s[3] * .84f * (float) Math.sin(angle)),
                s[2] + s[3] * (float) Math.cos(angle));
    }

    private static final class Prop {
        final int first, count;
        final float[] bounds;
        final float range2;

        Prop(int first, int count, float[] bounds, float radius) {
            this.first = first;
            this.count = count;
            this.bounds = bounds;
            range2 = radius * radius;
        }

        boolean visible(float[] planes, float x, float z) {
            float dx = Math.max(0f, Math.max(bounds[0] - x, x - bounds[3]));
            float dz = Math.max(0f, Math.max(bounds[2] - z, z - bounds[5]));
            return dx * dx + dz * dz < range2
                    && Mesh.visible(planes, bounds[0], bounds[1], bounds[2], bounds[3], bounds[4], bounds[5]);
        }

        void draw() {
            glDrawArrays(GL_TRIANGLES, first, count);
        }
    }

    private static final class Geometry {
        private static final int RING_SIDES = 20;
        final ByteBuffer vertices = ByteBuffer.allocateDirect(4096 * STRIDE).order(ByteOrder.nativeOrder());
        private float x, y, z;
        private float[] bounds;
        private int first;

        void begin(World world, BirthdayScenario.Stage stage) {
            begin(stage.x, world.floorNear(stage.x, stage.z, stage.y) + .003f, stage.z);
        }

        void begin(float x, float y, float z) {
            first = vertices.position() / STRIDE;
            this.x = x;
            this.y = y;
            this.z = z;
            bounds = new float[] {
                    Float.POSITIVE_INFINITY, Float.POSITIVE_INFINITY, Float.POSITIVE_INFINITY,
                    Float.NEGATIVE_INFINITY, Float.NEGATIVE_INFINITY, Float.NEGATIVE_INFINITY
            };
        }

        Prop finish(float radius) {
            return new Prop(first, vertices.position() / STRIDE - first, bounds, radius);
        }

        void box(float left, float low, float front, float right, float top, float back, int rgb) {
            Point a = new Point(left, low, front), b = new Point(right, low, front);
            Point c = new Point(right, low, back), d = new Point(left, low, back);
            Point e = new Point(left, top, front), f = new Point(right, top, front);
            Point h = new Point(left, top, back), i = new Point(right, top, back);
            quad(a, e, f, b, rgb);
            quad(d, c, i, h, rgb);
            quad(a, d, h, e, rgb);
            quad(b, f, i, c, rgb);
            quad(e, h, i, f, rgb);
            quad(a, b, c, d, rgb);
        }

        void ring(float y1, float r1, float y2, float r2, int rgb) {
            for (int i = 0; i < RING_SIDES; i++) {
                quad(circle(y1, r1, i), circle(y2, r2, i),
                        circle(y2, r2, i + 1), circle(y1, r1, i + 1), rgb);
            }
        }

        void disk(float height, float radius, int rgb) {
            Point center = new Point(0f, height, 0f);
            for (int i = 0; i < RING_SIDES; i++) {
                triangle(center, circle(height, radius, i + 1), circle(height, radius, i), rgb, 0);
            }
        }

        private static Point circle(float height, float radius, int side) {
            double angle = side * Math.PI * 2 / RING_SIDES;
            return new Point(radius * (float) Math.cos(angle), height, radius * (float) Math.sin(angle));
        }

        void ellipsoid(float x, float y, float z, float rx, float ry, float rz, int rgb, int glow) {
            Point center = new Point(x, y, z), radii = new Point(rx, ry, rz);
            for (int row = 0; row < 4; row++) {
                for (int side = 0; side < 8; side++) {
                    Point a = ellipse(center, radii, row, side);
                    Point b = ellipse(center, radii, row + 1, side);
                    Point c = ellipse(center, radii, row + 1, side + 1);
                    Point d = ellipse(center, radii, row, side + 1);
                    if (row < 3) triangle(a, b, c, rgb, glow);
                    if (row > 0) triangle(a, c, d, rgb, glow);
                }
            }
        }

        private static Point ellipse(Point center, Point radii, int row, int side) {
            double vertical = (row - 2) * Math.PI / 4, angle = side * Math.PI / 4;
            double width = Math.cos(vertical);
            return new Point(center.x + radii.x * (float) (width * Math.cos(angle)),
                    center.y + radii.y * (float) Math.sin(vertical),
                    center.z + radii.z * (float) (width * Math.sin(angle)));
        }

        void quad(Point a, Point b, Point c, Point d, int rgb) {
            triangle(a, b, c, rgb, 0);
            triangle(a, c, d, rgb, 0);
        }

        void triangle(Point a, Point b, Point c, int rgb, int glow) {
            float ux = b.x - a.x, uy = b.y - a.y, uz = b.z - a.z;
            float vx = c.x - a.x, vy = c.y - a.y, vz = c.z - a.z;
            float nx = uy * vz - uz * vy, ny = uz * vx - ux * vz, nz = ux * vy - uy * vx;
            float length = (float) Math.sqrt(nx * nx + ny * ny + nz * nz);
            if (length < 1e-8f) return;
            float shade = glow > 0 ? 1f : .74f + .26f * Math.max(0f, (.32f * nx + .84f * ny + .43f * nz) / length);
            byte red = (byte) Math.round((rgb >> 16 & 255) * shade);
            byte green = (byte) Math.round((rgb >> 8 & 255) * shade);
            byte blue = (byte) Math.round((rgb & 255) * shade);
            vertex(a, red, green, blue, (byte) glow);
            vertex(b, red, green, blue, (byte) glow);
            vertex(c, red, green, blue, (byte) glow);
        }

        private void vertex(Point p, byte red, byte green, byte blue, byte glow) {
            float px = x + p.x, py = y + p.y, pz = z + p.z;
            vertices.putFloat(px).putFloat(py).putFloat(pz);
            vertices.put(red).put(green).put(blue).put(glow);
            bounds[0] = Math.min(bounds[0], px);
            bounds[1] = Math.min(bounds[1], py);
            bounds[2] = Math.min(bounds[2], pz);
            bounds[3] = Math.max(bounds[3], px);
            bounds[4] = Math.max(bounds[4], py);
            bounds[5] = Math.max(bounds[5], pz);
        }
    }

    private static final class Point {
        final float x, y, z;

        Point(float x, float y, float z) {
            this.x = x;
            this.y = y;
            this.z = z;
        }
    }
}
