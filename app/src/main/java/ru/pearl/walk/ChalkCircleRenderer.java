package ru.pearl.walk;

import android.opengl.GLES30;
import android.opengl.Matrix;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.FloatBuffer;
import static android.opengl.GLES20.*;

/** Ground chalk, the native scene's woman and her cigarette smoke in district coordinates. */
final class ChalkCircleRenderer {
    private static final String PLANE_VERTEX =
            "attribute vec2 aPos;uniform mat4 uVP;uniform vec3 uOrigin,uU,uV;varying mediump vec2 v;" +
            "void main(){v=aPos;gl_Position=uVP*vec4(uOrigin+aPos.x*uU+aPos.y*uV,1.);}";
    private static final String PLANE_FRAGMENT =
            "precision mediump float;varying mediump vec2 v;uniform float uChalk,uAlpha;uniform vec3 uTint;" +
            "float grain(vec2 p){return fract(52.9829*fract(dot(p,vec2(.06711,.00584))));}" +
            "void main(){float coverage;if(uChalk>.5){" +
            "float theta=atan(v.y,v.x);float lengthM=.83*length(v);" +
            "float stroke=.744+.009*sin(7.*theta+.7)+.006*sin(13.*theta);" +
            "float grit=grain(floor(151.*v));" +
            "float width=.034+.004*sin(19.*theta)+.003*cos(31.*theta)+.004*(grit-.5);" +
            "float primary=1.-smoothstep(.017,width,abs(lengthM-stroke));" +
            "float trace=1.-smoothstep(.003,.015,abs(lengthM-stroke+.034+.008*sin(5.*theta)));" +
            "float pressure=.94+.045*sin(3.*theta+.7);" +
            "float dense=primary*pressure*(.78+.22*grit);" +
            "coverage=dense+.29*(1.-dense)*trace*(.36+.64*grit);" +
            "}else{float d=length(v);coverage=(1.-smoothstep(0.,.99,d))*(1.-.28*d);}" +
            "float alpha=coverage*uAlpha;if(alpha<.008)discard;gl_FragColor=vec4(uTint,alpha);}";
    private static final String FIGURE_VERTEX =
            "attribute vec3 aPos,aNormal;attribute vec4 aColor;uniform mat4 uVP,uModel;" +
            "uniform vec3 uSun;uniform float uDay;varying mediump vec3 paint;" +
            "void main(){vec4 world=uModel*vec4(aPos,1.);" +
            "vec3 n=normalize(uModel[0].xyz*aNormal.x+uModel[1].xyz*aNormal.y+uModel[2].xyz*aNormal.z);" +
            "paint=aColor.rgb*(.62+.32*max(0.,dot(n,uSun))+.06*max(n.y,0.))*uDay;" +
            "gl_Position=uVP*world;}";
    private static final String FIGURE_FRAGMENT =
            "precision mediump float;varying mediump vec3 paint;void main(){gl_FragColor=vec4(paint,1.);}";
    private static final float DRAW_RANGE = 38f;

    private final float[] root = new float[16], part = new float[16], placed = new float[16];
    private ChalkCircleFigure figure;
    private float chalkY, figureY;
    private int planeProgram, planePosition, planeVp, planeOrigin, planeU, planeV, planeChalk, planeAlpha, planeTint;
    private int bodyProgram, bodyPosition, bodyNormal, bodyColor, bodyVp, bodyModel, bodySun, bodyDay;
    private int planeBuffer, bodyBuffer, planeVao, bodyVao;

    void load(Scene scene, boolean useVao) {
        chalkY = scene.world.floorNear(ChalkCircle.X, ChalkCircle.Z, 0f) + .007f;
        figureY = scene.world.floorNear(ChalkCircle.WOMAN_X, ChalkCircle.WOMAN_Z, 0f);
        figure = new ChalkCircleFigure();
        planeProgram = scene.link(PLANE_VERTEX, PLANE_FRAGMENT);
        planePosition = glGetAttribLocation(planeProgram, "aPos");
        planeVp = glGetUniformLocation(planeProgram, "uVP");
        planeOrigin = glGetUniformLocation(planeProgram, "uOrigin");
        planeU = glGetUniformLocation(planeProgram, "uU");
        planeV = glGetUniformLocation(planeProgram, "uV");
        planeChalk = glGetUniformLocation(planeProgram, "uChalk");
        planeAlpha = glGetUniformLocation(planeProgram, "uAlpha");
        planeTint = glGetUniformLocation(planeProgram, "uTint");
        bodyProgram = scene.link(FIGURE_VERTEX, FIGURE_FRAGMENT);
        bodyPosition = glGetAttribLocation(bodyProgram, "aPos");
        bodyNormal = glGetAttribLocation(bodyProgram, "aNormal");
        bodyColor = glGetAttribLocation(bodyProgram, "aColor");
        bodyVp = glGetUniformLocation(bodyProgram, "uVP");
        bodyModel = glGetUniformLocation(bodyProgram, "uModel");
        bodySun = glGetUniformLocation(bodyProgram, "uSun");
        bodyDay = glGetUniformLocation(bodyProgram, "uDay");

        int[] ids = new int[2];
        FloatBuffer quad = ByteBuffer.allocateDirect(8 * Float.BYTES)
                .order(ByteOrder.nativeOrder()).asFloatBuffer();
        quad.put(new float[]{-1f, -1f, 1f, -1f, -1f, 1f, 1f, 1f}).flip();
        glGenBuffers(2, ids, 0);
        planeBuffer = ids[0];
        bodyBuffer = ids[1];
        glBindBuffer(GL_ARRAY_BUFFER, planeBuffer);
        glBufferData(GL_ARRAY_BUFFER, 8 * Float.BYTES, quad, GL_STATIC_DRAW);
        glBindBuffer(GL_ARRAY_BUFFER, bodyBuffer);
        glBufferData(GL_ARRAY_BUFFER, figure.vertices.remaining(), figure.vertices, GL_STATIC_DRAW);
        planeVao = bodyVao = 0;
        if (useVao) {
            GLES30.glGenVertexArrays(2, ids, 0);
            planeVao = ids[0];
            bodyVao = ids[1];
            GLES30.glBindVertexArray(planeVao);
            planeAttributes();
            GLES30.glBindVertexArray(bodyVao);
            bodyAttributes();
            GLES30.glBindVertexArray(0);
        }
        glBindBuffer(GL_ARRAY_BUFFER, 0);
    }

    void draw(Scene scene, float eyeX, float eyeY, float eyeZ, float[] lighting, LiveCutscene live) {
        if (planeProgram == 0 || bodyProgram == 0) return;
        boolean cut = live != null && ChalkCircle.SHOT_ID.equals(live.shot.id);
        if (!cut && Math.hypot(eyeX - ChalkCircle.X, eyeZ - ChalkCircle.Z) > DRAW_RANGE) return;
        float day = .97f - .59f * lighting[0];
        float chalkLight = 1f - .28f * lighting[0];
        beginPlane(scene.vp);
        setPlane(ChalkCircle.X, chalkY, ChalkCircle.Z, .83f, 0f, 0f, 0f, 0f, -.83f,
                true, 1f, chalkLight, .995f * chalkLight, .985f * chalkLight);
        if (cut) {
            setPlane(ChalkCircle.WOMAN_X, figureY + .007f, ChalkCircle.WOMAN_Z, .37f, 0f, 0f, 0f, 0f, -.32f,
                    false, .34f, .17f * day, .16f * day, .17f * day);
        }
        endPlane();
        if (!cut) return;
        float time = live.seconds();
        figure.pose(time);
        drawFigure(scene.vp, lighting, day);
        drawSmoke(scene.vp, eyeX, eyeZ, time, day);
    }

    private void drawFigure(float[] view, float[] lighting, float day) {
        glUseProgram(bodyProgram);
        glUniformMatrix4fv(bodyVp, 1, false, view, 0);
        glUniform3f(bodySun, lighting[2], .86f, lighting[3]);
        glUniform1f(bodyDay, day);
        if (bodyVao != 0) GLES30.glBindVertexArray(bodyVao);
        else bodyAttributes();
        Matrix.setRotateM(root, 0, -(float) Math.toDegrees(ChalkCircle.WOMAN_HEADING), 0f, 1f, 0f);
        root[12] = ChalkCircle.WOMAN_X;
        root[13] = figureY + figure.breath;
        root[14] = ChalkCircle.WOMAN_Z;
        glUniformMatrix4fv(bodyModel, 1, false, root, 0);
        render(ChalkCircleFigure.BODY);

        bone(ChalkCircleFigure.SHOULDER_X, ChalkCircleFigure.SHOULDER_Y, ChalkCircleFigure.SHOULDER_Z,
                figure.elbowX, figure.elbowY, figure.elbowZ);
        drawPart(ChalkCircleFigure.SLEEVE);
        bone(figure.elbowX, figure.elbowY, figure.elbowZ, figure.wristX, figure.wristY, figure.wristZ);
        drawPart(ChalkCircleFigure.CUFF);
        position(figure.wristX, figure.wristY, figure.wristZ);
        drawPart(ChalkCircleFigure.HAND);
        position(0f, ChalkCircleFigure.MOUTH_Y, ChalkCircleFigure.MOUTH_Z);
        part[5] = figure.mouth;
        drawPart(ChalkCircleFigure.MOUTH);
        if (bodyVao != 0) GLES30.glBindVertexArray(0);
        else {
            glDisableVertexAttribArray(bodyPosition);
            glDisableVertexAttribArray(bodyNormal);
            glDisableVertexAttribArray(bodyColor);
        }
        glBindBuffer(GL_ARRAY_BUFFER, 0);
    }

    private void drawSmoke(float[] view, float eyeX, float eyeZ, float time, float day) {
        beginPlane(view);
        for (int plume = 0; plume < 5; plume++) {
            float cycle = time * 1.09f + plume * .218f;
            float age = cycle - (float) Math.floor(cycle);
            float size = .026f + .070f * age;
            float alpha = .18f * ChalkCircle.smooth(age, 0f, .23f) * (1f - age);
            wisp(eyeX, eyeZ, figure.wristX + ChalkCircleFigure.EMBER_X + .09f * age,
                    figure.wristY + ChalkCircleFigure.EMBER_Y + .36f * age,
                    figure.wristZ + ChalkCircleFigure.EMBER_Z - .061f * age,
                    size, alpha, day);
        }
        for (int puff = 2; puff >= 0; puff--) {
            float age = (time - 1.55f - puff * .09f) / .88f;
            if (age <= 0f || age >= 1f) continue;
            wisp(eyeX, eyeZ, .069f * age, ChalkCircleFigure.MOUTH_Y + .16f * age,
                    ChalkCircleFigure.MOUTH_Z - .29f * age, .035f + .104f * age,
                    .24f * ChalkCircle.smooth(age, 0f, .18f) * (1f - age), day);
        }
        endPlane();
    }

    private void wisp(float eyeX, float eyeZ, float x, float y, float z, float size, float alpha, float day) {
        float wx = root[12] + root[0] * x + root[8] * z;
        float wy = root[13] + y;
        float wz = root[14] + root[2] * x + root[10] * z;
        float dx = eyeX - wx, dz = eyeZ - wz;
        float scale = size / Math.max(.01f, (float) Math.hypot(dx, dz));
        setPlane(wx, wy, wz, dz * scale, 0f, -dx * scale, 0f, size * 1.3f, 0f,
                false, alpha, .81f * day, .81f * day, .80f * day);
    }

    private void setPlane(float x, float y, float z, float ux, float uy, float uz, float vx, float vy, float vz,
                          boolean chalk, float alpha, float red, float green, float blue) {
        glUniform3f(planeOrigin, x, y, z);
        glUniform3f(planeU, ux, uy, uz);
        glUniform3f(planeV, vx, vy, vz);
        glUniform1f(planeChalk, chalk ? 1f : 0f);
        glUniform1f(planeAlpha, alpha);
        glUniform3f(planeTint, red, green, blue);
        glDrawArrays(GL_TRIANGLE_STRIP, 0, 4);
    }

    private void position(float x, float y, float z) {
        Matrix.setIdentityM(part, 0);
        part[12] = x;
        part[13] = y;
        part[14] = z;
    }

    private void bone(float x, float y, float z, float endX, float endY, float endZ) {
        position(x, y, z);
        float dx = endX - x, dy = endY - y, dz = endZ - z;
        float horizontal = (float) Math.hypot(dx, dy);
        float inverse = 1f / (float) Math.sqrt(dx * dx + dy * dy + dz * dz);
        part[0] = dy / horizontal;
        part[1] = -dx / horizontal;
        part[4] = dx;
        part[5] = dy;
        part[6] = dz;
        part[8] = part[1] * dz * inverse;
        part[9] = -part[0] * dz * inverse;
        part[10] = (part[0] * dy - part[1] * dx) * inverse;
    }

    private void drawPart(int group) {
        Matrix.multiplyMM(placed, 0, root, 0, part, 0);
        glUniformMatrix4fv(bodyModel, 1, false, placed, 0);
        render(group);
    }

    private void render(int group) { glDrawArrays(GL_TRIANGLES, figure.first[group], figure.count[group]); }

    private void beginPlane(float[] view) {
        glUseProgram(planeProgram);
        glUniformMatrix4fv(planeVp, 1, false, view, 0);
        glEnable(GL_BLEND);
        glBlendFunc(GL_SRC_ALPHA, GL_ONE_MINUS_SRC_ALPHA);
        glDepthMask(false);
        if (planeVao != 0) GLES30.glBindVertexArray(planeVao);
        else planeAttributes();
    }

    private void endPlane() {
        if (planeVao != 0) GLES30.glBindVertexArray(0);
        else glDisableVertexAttribArray(planePosition);
        glBindBuffer(GL_ARRAY_BUFFER, 0);
        glDepthMask(true);
        glDisable(GL_BLEND);
    }

    private void planeAttributes() {
        glBindBuffer(GL_ARRAY_BUFFER, planeBuffer);
        glEnableVertexAttribArray(planePosition);
        glVertexAttribPointer(planePosition, 2, GL_FLOAT, false, 2 * Float.BYTES, 0);
    }

    private void bodyAttributes() {
        int stride = ChalkCircleFigure.STRIDE;
        glBindBuffer(GL_ARRAY_BUFFER, bodyBuffer);
        glEnableVertexAttribArray(bodyPosition);
        glEnableVertexAttribArray(bodyNormal);
        glEnableVertexAttribArray(bodyColor);
        glVertexAttribPointer(bodyPosition, 3, GL_FLOAT, false, stride, 0);
        glVertexAttribPointer(bodyNormal, 3, GL_FLOAT, false, stride, 12);
        glVertexAttribPointer(bodyColor, 4, GL_UNSIGNED_BYTE, true, stride, 24);
    }
}
