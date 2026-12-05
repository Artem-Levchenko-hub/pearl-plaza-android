package ru.pearl.walk;

import android.opengl.GLES30;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.FloatBuffer;
import static android.opengl.GLES20.*;

/** The street-level entrance and equipment around the roof access landing. */
final class RoofHayDetailsRenderer {
    private static final int STRIDE = 9 * Float.BYTES;
    private static final float RANGE_SQUARED = 104f * 104f;
    private int program, buffer, array, vp, origin, eye, day, position, normal, tint;
    private int doorVertices, roofVertices;
    private float doorFloor;

    void load(Scene scene, boolean useVao) {
        doorFloor = scene.world.floor(RoofHaySite.ENTRY_X, RoofHaySite.DOOR_Z);
        program = scene.link(VERTEX, FRAGMENT);
        vp = glGetUniformLocation(program, "uVP");
        origin = glGetUniformLocation(program, "uOrigin");
        eye = glGetUniformLocation(program, "uEye");
        day = glGetUniformLocation(program, "uDayCycle");
        position = glGetAttribLocation(program, "aPos");
        normal = glGetAttribLocation(program, "aUv");
        tint = glGetAttribLocation(program, "aColor");

        FloatBuffer door = buildDoor(), roof = buildRoof();
        doorVertices = door.remaining() / 9;
        roofVertices = roof.remaining() / 9;
        int bytes = (doorVertices + roofVertices) * STRIDE;
        FloatBuffer mesh = ByteBuffer.allocateDirect(bytes).order(ByteOrder.nativeOrder()).asFloatBuffer();
        mesh.put(door).put(roof).flip();
        int[] handle = new int[1];
        glGenBuffers(1, handle, 0);
        buffer = handle[0];
        glBindBuffer(GL_ARRAY_BUFFER, buffer);
        glBufferData(GL_ARRAY_BUFFER, bytes, mesh, GL_STATIC_DRAW);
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

    void draw(Scene scene, float eyeX, float eyeY, float eyeZ, float[] lighting) {
        if (program == 0) return;
        float doorX = RoofHaySite.DOOR_X, doorZ = RoofHaySite.DOOR_Z;
        float roofX = RoofHaySite.ROOF_X, roofY = RoofHaySite.ROOF_Y, roofZ = RoofHaySite.ROOF_Z;
        boolean door = inRange(eyeX - doorX, eyeY - doorFloor, eyeZ - doorZ)
                && Mesh.visible(scene.planes, doorX - 1.21f, doorFloor, doorZ - 1.24f,
                        doorX + .10f, doorFloor + 2.77f, doorZ + 1.24f);
        boolean roof = inRange(eyeX - roofX, eyeY - roofY, eyeZ - roofZ)
                && Mesh.visible(scene.planes, roofX - 3.62f, roofY, roofZ - 3.10f,
                        roofX + 3.50f, roofY + 2.15f, roofZ + 3.36f);
        if (!door && !roof) return;

        glUseProgram(program);
        glUniformMatrix4fv(vp, 1, false, scene.vp, 0);
        glUniform3f(eye, eyeX, eyeY, eyeZ);
        glUniform4fv(day, 1, lighting, 0);
        if (array != 0) GLES30.glBindVertexArray(array);
        else {
            glBindBuffer(GL_ARRAY_BUFFER, buffer);
            attributes();
        }
        if (door) {
            glUniform3f(origin, doorX, doorFloor, doorZ);
            glDrawArrays(GL_TRIANGLES, 0, doorVertices);
        }
        if (roof) {
            glUniform3f(origin, roofX, roofY, roofZ);
            glDrawArrays(GL_TRIANGLES, doorVertices, roofVertices);
        }
        if (array != 0) GLES30.glBindVertexArray(0);
        else {
            glDisableVertexAttribArray(position);
            glDisableVertexAttribArray(normal);
            glDisableVertexAttribArray(tint);
            glBindBuffer(GL_ARRAY_BUFFER, 0);
        }
    }

    void release() {
        if (array != 0) GLES30.glDeleteVertexArrays(1, new int[] {array}, 0);
        if (buffer != 0) glDeleteBuffers(1, new int[] {buffer}, 0);
        if (program != 0) glDeleteProgram(program);
        array = buffer = program = 0;
    }

    private static boolean inRange(float dx, float dy, float dz) {
        return dx * dx + dy * dy + dz * dz <= RANGE_SQUARED;
    }

    private void attributes() {
        glEnableVertexAttribArray(position);
        glEnableVertexAttribArray(normal);
        glEnableVertexAttribArray(tint);
        glVertexAttribPointer(position, 3, GL_FLOAT, false, STRIDE, 0);
        glVertexAttribPointer(normal, 3, GL_FLOAT, false, STRIDE, 3 * Float.BYTES);
        glVertexAttribPointer(tint, 3, GL_FLOAT, false, STRIDE, 6 * Float.BYTES);
    }

    private static FloatBuffer buildDoor() {
        Geometry mesh = new Geometry(1400);
        // Stone threshold and jambs, with the leaves set behind a projecting frame.
        mesh.box(-1.13f, 0f, -1.15f, .05f, .036f, 1.15f, 0x999791);
        mesh.box(-.56f, .036f, -.94f, .05f, .105f, .94f, 0xB6B2A4);
        mesh.box(-.19f, .105f, -.91f, .075f, 2.47f, .91f, 0xCAC6B5);
        mesh.box(-.211f, .10f, -.78f, -.19f, 2.35f, .78f, 0x343C3D);
        for (int leaf = -1; leaf <= 1; leaf += 2) {
            float z = leaf * .373f;
            mesh.box(-.230f, .14f, z - .350f, -.205f, 2.19f, z + .350f, 0x535E61);
            mesh.box(-.248f, .182f, z - .294f, -.228f, .445f, z + .294f, 0x434C4E);
            mesh.box(-.248f, 1.392f, z - .293f, -.227f, 2.034f, z + .293f, 0x2D3B42);
            mesh.box(-.258f, 1.433f, z - .252f, -.246f, 1.992f, z + .252f, 0x657D82);
            mesh.box(-.269f, 1.700f, z - .267f, -.255f, 1.723f, z + .267f, 0x414D4E);
            float handle = leaf * .148f;
            mesh.box(-.290f, .98f, handle - .026f, -.231f, 1.18f, handle + .026f, 0x737874);
            mesh.box(-.331f, 1.015f, handle - .016f, -.278f, 1.143f, handle + .016f, 0xB0B7B2);
        }
        mesh.box(-.257f, 2.22f, -.698f, -.210f, 2.324f, .698f, 0x788C8B);
        mesh.box(-.204f, 1.03f, .827f, -.157f, 1.24f, .948f, 0x363D3E);
        for (int row = 0; row < 3; row++) {
            float y = 1.06f + row * .033f;
            for (int column = 0; column < 3; column++) {
                float z = .846f + column * .031f;
                mesh.box(-.214f, y, z, -.203f, y + .012f, z + .012f, 0x85928F);
            }
        }
        mesh.box(-.66f, 2.46f, -1.02f, .078f, 2.584f, 1.02f, 0x747E7D);
        mesh.box(-.69f, 2.561f, -1.055f, .089f, 2.611f, 1.055f, 0x949A94);
        mesh.box(-.48f, 2.419f, -.31f, -.28f, 2.465f, .31f, 0x4B5150);
        mesh.box(-.461f, 2.414f, -.267f, -.301f, 2.432f, .267f, 0xD1BF90);
        return mesh.finish();
    }

    private static FloatBuffer buildRoof() {
        Geometry mesh = new Geometry(2400);
        // Stairwell bulkhead and shallow flashing around its south-facing access door.
        mesh.box(-1.08f, 0f, -2.92f, 1.08f, 1.95f, -1.55f, 0xA49F94);
        mesh.box(-1.15f, 1.91f, -2.98f, 1.15f, 2.00f, -1.49f, 0x626C6D);
        mesh.box(-1.10f, .016f, -2.94f, 1.10f, .125f, -1.53f, 0x6C6C66);
        mesh.box(-.57f, .071f, -1.57f, .57f, 1.81f, -1.47f, 0x3D4748);
        mesh.box(-.513f, .102f, -1.489f, .513f, 1.748f, -1.45f, 0x687773);
        mesh.box(-.435f, 1.24f, -1.451f, .435f, 1.425f, -1.438f, 0x4C5859);
        for (int slat = 0; slat < 4; slat++) {
            float y = 1.251f + .040f * slat;
            mesh.box(-.42f, y, -1.438f, .42f, y + .016f, -1.421f, 0x899494);
        }
        mesh.box(.354f, .80f, -1.449f, .394f, .891f, -1.397f, 0xBDC2BA);
        mesh.box(-.66f, 0f, -1.55f, .66f, .067f, -1.31f, 0x909188);

        // Ventilation pedestal, undercut hood and rain-dark fins.
        mesh.box(-2.47f, 0f, 1.92f, -1.37f, .091f, 3.05f, 0x73736A);
        mesh.box(-2.39f, .091f, 2.05f, -1.45f, .75f, 2.93f, 0x948F80);
        mesh.box(-2.445f, .73f, 1.985f, -1.395f, .86f, 2.986f, 0x636B69);
        mesh.box(-2.44f, .86f, 2.01f, -1.40f, .91f, 2.97f, 0x818784);
        mesh.box(-2.27f, .245f, 2.918f, -1.55f, .708f, 2.951f, 0x465050);
        for (int slat = 0; slat < 7; slat++) {
            float y = .277f + .058f * slat;
            mesh.box(-2.25f, y, 2.945f, -1.57f, y + .023f, 2.977f, 0x828B87);
        }

        mesh.box(1.18f, 0f, 2.05f, 2.60f, .13f, 3.12f, 0x696C63);
        mesh.box(1.25f, .13f, 2.12f, 2.53f, .845f, 3.05f, 0x9AA5A1);
        mesh.box(1.22f, .826f, 2.091f, 2.56f, .889f, 3.078f, 0xB6BDB3);
        mesh.box(1.44f, .231f, 2.103f, 2.35f, .759f, 2.123f, 0x596260);
        for (int slat = 0; slat < 8; slat++) {
            float y = .255f + slat * .062f;
            mesh.box(1.46f, y, 2.080f, 2.33f, y + .022f, 2.119f, 0x89938F);
        }

        // Rain caps and bitumen flashing at the plumbing penetrations.
        mesh.pipe(2.04f, -2.26f, 0f, .043f, .242f, 0x585A52);
        mesh.pipe(2.04f, -2.26f, .043f, .68f, .118f, 0x858E8B);
        mesh.pipe(2.04f, -2.26f, .68f, .727f, .153f, 0xA1A8A1);
        mesh.pipe(2.76f, -2.52f, 0f, .051f, .234f, 0x575A52);
        mesh.pipe(2.76f, -2.52f, .051f, .38f, .134f, 0x858D86);
        mesh.pipe(2.76f, -2.52f, .375f, .424f, .175f, 0xA0A7A0);

        mesh.stripe(-1.59f, -1.34f, 1.59f, -1.34f, .019f, .008f, 0x666962);
        mesh.stripe(-2.90f, 1.60f, 3.14f, 1.60f, .017f, .008f, 0x696A62);
        float mark = RoofHaySite.STANCE_X - RoofHaySite.ROOF_X;
        mesh.stripe(mark + .22f, -.257f, mark - .14f, 0f, .057f, .012f, 0xB9AB71);
        mesh.stripe(mark - .14f, 0f, mark + .22f, .257f, .057f, .012f, 0xB9AB71);
        mesh.stripe(mark - .31f, -.18f, mark - .52f, 0f, .034f, .012f, 0xADA573);
        mesh.stripe(mark - .52f, 0f, mark - .31f, .18f, .034f, .012f, 0xADA573);
        return mesh.finish();
    }

    private static final class Geometry {
        private static final int[][] FACES = {{0,4,6,2},{1,3,7,5},{0,1,5,4},{2,6,7,3},{0,2,3,1},{4,5,7,6}};
        private static final int[] QUAD = {0,1,2,0,2,3};
        private final FloatBuffer mesh;

        Geometry(int vertexCapacity) {
            mesh = ByteBuffer.allocateDirect(vertexCapacity * STRIDE).order(ByteOrder.nativeOrder()).asFloatBuffer();
        }

        FloatBuffer finish() {
            mesh.flip();
            return mesh;
        }

        void box(float xa, float ya, float za, float xb, float yb, float zb, int color) {
            for (int face = 0; face < FACES.length; face++) {
                float sign = face % 2 == 0 ? -1f : 1f;
                float nx = face < 2 ? sign : 0f, ny = face >= 2 && face < 4 ? sign : 0f;
                float nz = face >= 4 ? sign : 0f;
                for (int index : QUAD) {
                    int corner = FACES[face][index];
                    vertex((corner & 1) == 0 ? xa : xb, (corner & 2) == 0 ? ya : yb,
                            (corner & 4) == 0 ? za : zb, nx, ny, nz, color);
                }
            }
        }

        void pipe(float x, float z, float bottom, float top, float radius, int color) {
            for (int i = 0; i < 12; i++) {
                double a = i * Math.PI / 6.0, b = (i + 1) * Math.PI / 6.0;
                float nx = (float) Math.cos((a + b) * .5), nz = (float) Math.sin((a + b) * .5);
                float ax = x + radius * (float) Math.cos(a), az = z + radius * (float) Math.sin(a);
                float bx = x + radius * (float) Math.cos(b), bz = z + radius * (float) Math.sin(b);
                vertex(ax, bottom, az, nx, 0f, nz, color);
                vertex(ax, top, az, nx, 0f, nz, color);
                vertex(bx, bottom, bz, nx, 0f, nz, color);
                vertex(bx, bottom, bz, nx, 0f, nz, color);
                vertex(ax, top, az, nx, 0f, nz, color);
                vertex(bx, top, bz, nx, 0f, nz, color);
                vertex(x, top, z, 0f, 1f, 0f, color);
                vertex(bx, top, bz, 0f, 1f, 0f, color);
                vertex(ax, top, az, 0f, 1f, 0f, color);
            }
        }

        void stripe(float xa, float za, float xb, float zb, float width, float y, int color) {
            float dx = xb - xa, dz = zb - za;
            float half = .5f * width / (float) Math.hypot(dx, dz);
            float sx = -dz * half, sz = dx * half;
            vertex(xa + sx, y, za + sz, 0f, 1f, 0f, color);
            vertex(xb + sx, y, zb + sz, 0f, 1f, 0f, color);
            vertex(xb - sx, y, zb - sz, 0f, 1f, 0f, color);
            vertex(xa + sx, y, za + sz, 0f, 1f, 0f, color);
            vertex(xb - sx, y, zb - sz, 0f, 1f, 0f, color);
            vertex(xa - sx, y, za - sz, 0f, 1f, 0f, color);
        }

        private void vertex(float x, float y, float z, float nx, float ny, float nz, int rgb) {
            mesh.put(x).put(y).put(z).put(nx).put(ny).put(nz);
            mesh.put(((rgb >> 16) & 255) / 255f).put(((rgb >> 8) & 255) / 255f).put((rgb & 255) / 255f);
        }
    }

    private static final String VERTEX =
            "attribute vec3 aPos,aUv,aColor;uniform mat4 uVP;uniform vec3 uOrigin,uEye;\n" +
            "uniform vec4 uDayCycle;varying mediump vec3 paint;varying mediump vec3 grainPosition;\n" +
            "varying mediump float grainFade;\n" +
            "void main(){\n" +
            "  vec3 p=aPos+uOrigin;float distanceToEye=length(p-uEye);\n" +
            "  vec3 sun=normalize(vec3(uDayCycle.z,.42+.54*max(0.,uDayCycle.w),.72*uDayCycle.w));\n" +
            "  float diffuse=.63+.38*max(0.,dot(aUv,sun))+.035*max(0.,aUv.y);\n" +
            "  vec3 tint=mix(vec3(.995,1.,.995),vec3(.39,.51,.66),uDayCycle.x);\n" +
            "  tint+=uDayCycle.y*vec3(.17,.052,.009);\n" +
            "  vec3 fog=mix(vec3(.72,.81,.83),vec3(.090,.123,.185),uDayCycle.x);\n" +
            "  paint=mix(aColor*tint*diffuse,fog,smoothstep(34.,116.,distanceToEye));\n" +
            "  grainPosition=aPos;grainFade=1.-smoothstep(9.,24.,distanceToEye);\n" +
            "  gl_Position=uVP*vec4(p,1.);\n" +
            "}";
    private static final String FRAGMENT =
            "precision mediump float;varying vec3 paint,grainPosition;varying float grainFade;\n" +
            "void main(){\n" +
            "  vec3 grainCell=floor(83.*grainPosition);\n" +
            "  float speck=fract(41.37*fract(dot(grainCell,vec3(.0657,.0246,.0477))));\n" +
            "  gl_FragColor=vec4(paint*(1.+grainFade*.09*(speck-.5)),1.);\n" +
            "}";
}
