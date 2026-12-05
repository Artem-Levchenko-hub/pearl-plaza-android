package ru.pearl.walk;

import android.opengl.GLES30;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.FloatBuffer;
import java.util.Random;
import static android.opengl.GLES20.*;

/** A heap of loose straw and the strands thrown from its crown on contact. */
final class HaystackRenderer {
    static final float SCATTER_DURATION = 1.12f;
    private static final float RANGE = 110f, BOUNDS = 3.4f;
    private static final float TURN = (float) (2.0 * Math.PI);
    private static final int SECTORS = 40, RINGS = 11;
    private static final int SURFACE_STRANDS = 530, GROUND_STRANDS = 118, FLYING_STRANDS = 64;
    private static final int SHADOW_VERTICES = 6;
    private static final int HEAP_VERTICES = SECTORS * (3 + (RINGS - 1) * 6)
            + (SURFACE_STRANDS + GROUND_STRANDS) * 9;
    private static final int SCATTER_VERTICES = FLYING_STRANDS * 9;
    private static final int STRIDE = 13 * Float.BYTES;
    private static final int[] RIBBON_TRIANGLES = {0, 1, 2, 2, 1, 3, 2, 3, 4};
    private int program, buffer, array, position, normal, color, motion, vp, origin, eye, day, impact;

    void load(Scene scene, boolean useVao) {
        program = scene.link(VERTEX, FRAGMENT);
        position = glGetAttribLocation(program, "aPos");
        normal = glGetAttribLocation(program, "aUv");
        color = glGetAttribLocation(program, "aColor");
        motion = glGetAttribLocation(program, "aMotion");
        vp = glGetUniformLocation(program, "uVP");
        origin = glGetUniformLocation(program, "uOrigin");
        eye = glGetUniformLocation(program, "uEye");
        day = glGetUniformLocation(program, "uDayCycle");
        impact = glGetUniformLocation(program, "uImpact");
        int[] handle = new int[1];
        glGenBuffers(1, handle, 0);
        buffer = handle[0];
        FloatBuffer mesh = buildMesh();
        glBindBuffer(GL_ARRAY_BUFFER, buffer);
        glBufferData(GL_ARRAY_BUFFER, mesh.remaining() * Float.BYTES, mesh, GL_STATIC_DRAW);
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

    void draw(Scene scene, float x, float floor, float z, float eyeX, float eyeY, float eyeZ,
              float[] lighting, RoofHayLeap leap, float elapsed) {
        float dx = eyeX - x, dz = eyeZ - z;
        if (program == 0 || dx * dx + dz * dz > RANGE * RANGE
                || !Mesh.visible(scene.planes, x - BOUNDS, floor - .05f, z - BOUNDS,
                        x + BOUNDS, floor + 2.55f, z + BOUNDS)) return;
        float age = leap == null ? -1f : elapsed - leap.impactTime;
        glUseProgram(program);
        glUniformMatrix4fv(vp, 1, false, scene.vp, 0);
        glUniform3f(origin, x, floor, z);
        glUniform3f(eye, eyeX, eyeY, eyeZ);
        glUniform4fv(day, 1, lighting, 0);
        glUniform3f(impact, age, leap == null ? 0f : leap.impactX - x, leap == null ? 0f : leap.impactZ - z);
        if (array != 0) GLES30.glBindVertexArray(array);
        else {
            glBindBuffer(GL_ARRAY_BUFFER, buffer);
            attributes();
        }

        glEnable(GL_BLEND);
        glBlendFunc(GL_SRC_ALPHA, GL_ONE_MINUS_SRC_ALPHA);
        glDepthMask(false);
        glDrawArrays(GL_TRIANGLES, 0, SHADOW_VERTICES);
        glDepthMask(true);
        glDisable(GL_BLEND);
        glDrawArrays(GL_TRIANGLES, SHADOW_VERTICES, HEAP_VERTICES);
        if (age >= 0f && age < SCATTER_DURATION) {
            glEnable(GL_BLEND);
            glDepthMask(false);
            glDrawArrays(GL_TRIANGLES, SHADOW_VERTICES + HEAP_VERTICES, SCATTER_VERTICES);
            glDepthMask(true);
            glDisable(GL_BLEND);
        }

        if (array != 0) GLES30.glBindVertexArray(0);
        else {
            glDisableVertexAttribArray(position);
            glDisableVertexAttribArray(normal);
            glDisableVertexAttribArray(color);
            glDisableVertexAttribArray(motion);
            glBindBuffer(GL_ARRAY_BUFFER, 0);
        }
    }

    void release() {
        if (array != 0) GLES30.glDeleteVertexArrays(1, new int[] {array}, 0);
        if (buffer != 0) glDeleteBuffers(1, new int[] {buffer}, 0);
        if (program != 0) glDeleteProgram(program);
        array = buffer = program = 0;
    }

    private void attributes() {
        glEnableVertexAttribArray(position);
        glEnableVertexAttribArray(normal);
        glEnableVertexAttribArray(color);
        glEnableVertexAttribArray(motion);
        glVertexAttribPointer(position, 3, GL_FLOAT, false, STRIDE, 0);
        glVertexAttribPointer(normal, 3, GL_FLOAT, false, STRIDE, 3 * Float.BYTES);
        glVertexAttribPointer(color, 3, GL_FLOAT, false, STRIDE, 6 * Float.BYTES);
        glVertexAttribPointer(motion, 4, GL_FLOAT, false, STRIDE, 9 * Float.BYTES);
    }

    private static FloatBuffer buildMesh() {
        FloatBuffer mesh = ByteBuffer.allocateDirect((SHADOW_VERTICES + HEAP_VERTICES + SCATTER_VERTICES) * STRIDE)
                .order(ByteOrder.nativeOrder()).asFloatBuffer();
        for (int corner : new int[] {0, 2, 1, 1, 2, 3}) {
            float x = (corner & 1) == 0 ? -2.62f : 2.62f;
            float z = (corner & 2) == 0 ? -2.19f : 2.19f;
            vertex(mesh, x, .013f, z, 0f, 1f, 0f, .13f, .10f, .068f, -1f, 0f, 0f, 0f);
        }
        for (int sector = 0; sector < SECTORS; sector++) {
            float a = sector * TURN / SECTORS, b = (sector + 1) * TURN / SECTORS;
            for (int ring = 0; ring < RINGS; ring++) {
                float r0 = (float) ring / RINGS, r1 = (float) (ring + 1) / RINGS;
                surface(mesh, r0, b);
                surface(mesh, r1, b);
                surface(mesh, r1, a);
                if (ring == 0) continue;
                surface(mesh, r0, a);
                surface(mesh, r0, b);
                surface(mesh, r1, a);
            }
        }
        Random random = new Random(6173939L);
        for (int i = 0; i < SURFACE_STRANDS; i++) {
            float a = TURN * random.nextFloat();
            boolean crown = i < 55;
            float r = crown ? .08f + .27f * random.nextFloat()
                    : .08f + .87f * (float) Math.sqrt(random.nextFloat());
            float length = .045f + .145f * random.nextFloat();
            float slant = (random.nextFloat() - .42f) * .48f;
            float lift = (crown ? .05f : .010f) + .094f * random.nextFloat() * random.nextFloat();
            float[] start = point(r, a, .012f);
            float[] bend = point(r + length * .58f, a + slant * .45f, lift);
            float[] tip = point(r + length, a + slant, lift * .55f);
            blade(mesh, start, bend, tip, .007f + .010f * random.nextFloat(), random.nextFloat(), 1f, 0f, 0f, 0f);
        }
        for (int i = 0; i < GROUND_STRANDS; i++) {
            float a = TURN * random.nextFloat();
            float r = .93f + .16f * random.nextFloat();
            float[] start = point(r, a, 0f);
            float[] bend = point(r + .025f, a + .052f, 0f);
            float[] tip = point(r + .062f, a + .073f, 0f);
            start[1] = .020f;
            bend[1] = .029f + .025f * random.nextFloat();
            tip[1] = .024f;
            blade(mesh, start, bend, tip, .008f, random.nextFloat() * .68f, 1f, 0f, 0f, 0f);
        }
        for (int i = 0; i < FLYING_STRANDS; i++) {
            float a = TURN * random.nextFloat(), c = (float) Math.cos(a), s = (float) Math.sin(a);
            float r = .05f + .42f * random.nextFloat();
            float y = RoofHayLeap.HAY_HEIGHT - .22f * random.nextFloat();
            float speed = .68f + 2.2f * random.nextFloat(), length = .09f + .24f * random.nextFloat();
            float[] start = {c * r, y, s * r};
            float[] bend = {start[0] + length * c * .62f, y + length * .44f, start[2] + length * s * .71f};
            float[] tip = {start[0] + length * (c - s * .2f), y + length * .28f, start[2] + length * (s + c * .2f)};
            blade(mesh, start, bend, tip, .011f + .007f * random.nextFloat(), .35f + .65f * random.nextFloat(),
                    2f, c * speed, 1.20f + 2.62f * random.nextFloat(), s * speed);
        }
        mesh.flip();
        return mesh;
    }

    private static float[] point(float r, float a, float lift) {
        float edge = 1f + .043f * (float) Math.sin(3f * a + .2f) + .031f * (float) Math.cos(5f * a - 1.1f)
                + .013f * (float) Math.sin(9f * a);
        float shoulder = Math.max(0f, (Math.min(r, 1f) - .11f) / .89f);
        float y = RoofHayLeap.HAY_HEIGHT * (float) Math.pow(Math.cos(.5 * Math.PI * shoulder), 1.18);
        y += .075f * r * (1f - r) * (float) Math.sin(4f * a + r * 14f) - .021f * r;
        return new float[] {2.035f * r * edge * (float) Math.cos(a), y + lift,
                1.69f * r * edge * (float) Math.sin(a)};
    }

    private static void surface(FloatBuffer mesh, float r, float a) {
        float[] p = point(r, a, 0f);
        float nx = 0f, ny = 1f, nz = 0f;
        if (r > 0f) {
            float[] radial = point(r + .002f, a, 0f), angular = point(r, a + .004f, 0f);
            float rx = radial[0] - p[0], ry = radial[1] - p[1], rz = radial[2] - p[2];
            float ax = angular[0] - p[0], ay = angular[1] - p[1], az = angular[2] - p[2];
            nx = ay * rz - az * ry;
            ny = az * rx - ax * rz;
            nz = ax * ry - ay * rx;
            float length = (float) Math.sqrt(nx * nx + ny * ny + nz * nz);
            nx /= length;
            ny /= length;
            nz /= length;
        }
        float shade = .89f + .07f * (float) Math.sin(8f * a + 19f * r) * r - .15f * r * r;
        vertex(mesh, p[0], p[1], p[2], nx, ny, nz, .81f * shade, .55f * shade, .179f * shade,
                0f, 0f, 0f, 0f);
    }

    private static void blade(FloatBuffer mesh, float[] start, float[] bend, float[] tip, float width,
                              float tint, float kind, float vx, float vy, float vz) {
        float dx = tip[0] - start[0], dz = tip[2] - start[2];
        float scale = width / (float) Math.hypot(dx, dz);
        float sx = -dz * scale, sz = dx * scale;
        for (int corner : RIBBON_TRIANGLES) {
            float[] p = corner < 2 ? start : corner < 4 ? bend : tip;
            float side = corner == 4 ? 0f : (corner % 2 == 0 ? 1f : -1f) * (corner < 2 ? .8f : .58f);
            float shade = corner < 2 ? .84f : 1f;
            vertex(mesh, p[0] + sx * side, p[1], p[2] + sz * side, 0f, 1f, 0f,
                    shade * (.48f + .49f * tint), shade * (.28f + .49f * tint), shade * (.070f + .26f * tint),
                    kind, vx, vy, vz);
        }
    }

    private static void vertex(FloatBuffer mesh, float x, float y, float z, float nx, float ny, float nz,
                               float r, float g, float b, float kind, float vx, float vy, float vz) {
        mesh.put(x).put(y).put(z).put(nx).put(ny).put(nz).put(r).put(g).put(b);
        mesh.put(kind).put(vx).put(vy).put(vz);
    }

    private static final String VERTEX =
            "attribute vec3 aPos,aUv,aColor;attribute vec4 aMotion;uniform mat4 uVP;\n" +
            "uniform vec3 uOrigin,uEye,uImpact;uniform mediump vec4 uDayCycle;\n" +
            "varying mediump vec4 vColor;varying mediump vec3 vLocal;\n" +
            "varying mediump float vKind,vFog,vDetail;\n" +
            "void main(){\n" +
            "  vec3 p=aPos;float kind=aMotion.x,t=uImpact.x,alpha=1.;vKind=kind;vLocal=p;\n" +
            "  if(kind>1.5){\n" +
            "    float delay=.052*fract(14.1*abs(aMotion.y+aMotion.w));\n" +
            "    float age=max(0.,t-delay);\n" +
            "    p.xz+=uImpact.yz+aMotion.yw*age*(1.-.21*age);\n" +
            "    p.y=max(.017,p.y+aMotion.z*age-4.905*age*age);\n" +
            "    alpha=smoothstep(0.,.045,t-delay)*(1.-smoothstep(.64," + SCATTER_DURATION + ",t));\n" +
            "  }else if(kind>=0.){\n" +
            "    float hit=smoothstep(0.,.105,t)*(1.-smoothstep(.18,.70,t));\n" +
            "    vec2 d=p.xz-uImpact.yz;\n" +
            "    float pressure=hit*exp(-1.5*dot(d,d))*clamp(p.y/" + RoofHayLeap.HAY_HEIGHT + ",0.,1.);\n" +
            "    p.y-=.49*pressure;p.xz+=.24*d*pressure;\n" +
            "  }\n" +
            "  vec3 world=uOrigin+p;float dist=length(world-uEye);\n" +
            "  vec3 sun=normalize(vec3(uDayCycle.z,.44+.51*max(0.,uDayCycle.w),.66*uDayCycle.w));\n" +
            "  vec3 tint=mix(vec3(1.02,.99,.94),vec3(.42,.49,.65),uDayCycle.x);\n" +
            "  tint+=uDayCycle.y*vec3(.15,.056,.012);\n" +
            "  float shade=.63+.40*max(0.,dot(aUv,sun))+.05*max(aUv.y,0.);\n" +
            "  if(kind<0.)alpha*=.28*(1.-.6*uDayCycle.x);\n" +
            "  vColor=vec4(aColor*tint*shade,alpha);\n" +
            "  vFog=smoothstep(32.,118.,dist);vDetail=1.-smoothstep(17.,37.,dist);\n" +
            "  gl_Position=uVP*vec4(world,1.);\n" +
            "}";

    private static final String FRAGMENT =
            "precision mediump float;uniform mediump vec4 uDayCycle;\n" +
            "varying vec4 vColor;varying vec3 vLocal;varying float vKind,vFog,vDetail;\n" +
            "float grain(vec2 p){return fract(52.9829*fract(dot(p,vec2(.06711,.00584))));}\n" +
            "void main(){\n" +
            "  vec4 paint=vColor;\n" +
            "  if(vKind<0.){\n" +
            "    float r=length(vLocal.xz/vec2(2.62,2.19));\n" +
            "    paint.a*=1.-smoothstep(.36,1.,r);\n" +
            "  }else if(vKind<.5){\n" +
            "    float bend=sin(dot(vLocal,vec3(3.8,8.,2.6)))+.45*sin(dot(vLocal,vec3(8.,3.7,-6.2)));\n" +
            "    float a=sin(dot(vLocal,vec3(58.,23.,74.))+7.5*bend);\n" +
            "    float b=sin(dot(vLocal,vec3(46.,27.,-66.))-5.1*bend);\n" +
            "    float fibre=grain(floor(vec2(63.*vLocal.x+81.*vLocal.z,37.*vLocal.y-9.*vLocal.x)));\n" +
            "    paint.rgb*=1.+vDetail*(.25*(fibre-.52)+.092*a+.045*b);\n" +
            "  }\n" +
            "  vec3 fog=mix(vec3(.72,.81,.83),vec3(.090,.123,.185),uDayCycle.x);\n" +
            "  gl_FragColor=vec4(mix(paint.rgb,fog,vFog),paint.a);\n" +
            "}";
}
