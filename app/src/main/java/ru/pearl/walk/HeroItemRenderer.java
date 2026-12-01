package ru.pearl.walk;

import android.opengl.GLES30;
import android.opengl.Matrix;
import java.nio.FloatBuffer;
import static android.opengl.GLES20.*;

/** One opaque draw for the pair of grips, articulated chain links and blades. */
final class HeroItemRenderer {
    private static final int STRIDE = TideBladeMesh.STRIDE;

    // aUv.xyz carries the local normal. Its signed fourth component selects the part and hand.
    private static final String VERTEX =
            "attribute vec3 aPos;\n" +
            "attribute vec4 aUv;\n" +
            "attribute vec4 aColor;\n" +
            "attribute float aLink;\n" +
            "uniform mat4 uVP;\n" +
            "uniform mat4 uRightGrip;\n" +
            "uniform mat4 uRightBlade;\n" +
            "uniform mat4 uLeftGrip;\n" +
            "uniform mat4 uLeftBlade;\n" +
            "uniform float uDaylight;\n" +
            "uniform float uHeat;\n" +
            "varying mediump vec3 vColor;\n" +
            "void main() {\n" +
            "    mat4 grip = uRightGrip, blade = uRightBlade;\n" +
            "    if (aUv.w < 0.0) { grip = uLeftGrip; blade = uLeftBlade; }\n" +
            "    float part = abs(aUv.w);\n" +
            "    vec3 point, n;\n" +
            "    if (part > 2.5) {\n" +
            "        vec3 eye = (grip * vec4(0.0, " + TideBladeMesh.GRIP_EYE + ", 0.0, 1.0)).xyz;\n" +
            "        vec3 delta = blade[3].xyz - eye;\n" +
            "        float span = length(delta);\n" +
            "        float exposed = span - (aLink + .5) * " + TideBladeMesh.LINK_PITCH + ";\n" +
            "        if (exposed <= -.023) {\n" +
            "            vColor = vec3(0.0); gl_Position = vec4(2.0, 2.0, 2.0, 1.0); return;\n" +
            "        }\n" +
            "        float station = max(0.0, exposed / span);\n" +
            "        float scale = smoothstep(-.023, .042, exposed);\n" +
            "        vec3 sag = vec3(0.0, -" + TideBladeMesh.CHAIN_SAG + " * (1.0 - smoothstep(" +
                    TideBladeMesh.REST_SPAN + ", " + TideBladeMesh.TAUT_SPAN + ", span)), 0.0);\n" +
            "        vec3 tangent = normalize(delta + sag * (1.0 - 2.0 * station));\n" +
            "        vec3 crossAxis = abs(dot(blade[0].xyz, tangent)) < .85 ? blade[0].xyz : blade[2].xyz;\n" +
            "        vec3 normal = normalize(cross(crossAxis, tangent));\n" +
            "        vec3 across = cross(tangent, normal);\n" +
            "        vec3 center = eye + delta * station + sag * station * (1.0 - station);\n" +
            "        point = center + scale * (across * aPos.x + tangent * aPos.y + normal * aPos.z);\n" +
            "        n = normalize(across * aUv.x + tangent * aUv.y + normal * aUv.z);\n" +
            "    } else {\n" +
            "        mat4 model = grip;\n" +
            "        if (part > 1.5) model = blade;\n" +
            "        point = (model * vec4(aPos, 1.0)).xyz;\n" +
            "        n = (model * vec4(aUv.xyz, 0.0)).xyz;\n" +
            "    }\n" +
            "    n = normalize(n);\n" +
            "    vec3 key = vec3(-.38, .82, -.43);\n" +
            // The perspective matrix supplies the view direction for both world and hallway cameras.
            "    vec3 view = -normalize(vec3(uVP[0].w, uVP[1].w, uVP[2].w));\n" +
            "    float light = max(0., dot(n, key));\n" +
            "    float rim = 1. - abs(dot(n, view));\n" +
            "    float glint = pow(abs(dot(n, normalize(key + view))), 12.);\n" +
            "    vec3 shade = mix(vec3(.38, .46, .54), vec3(.62, .66, .72), uDaylight);\n" +
            "    vec3 reflectance = mix(vec3(.44, .57, .73), vec3(.86, .92, .98), uDaylight);\n" +
            "    vec3 metal = reflectance * (.062 + .24 * glint + .16 * rim * rim);\n" +
            "    metal += vec3(.22, .08, .035) * uHeat * (.39 + .61 * rim);\n" +
            "    vColor = aColor.rgb * (shade + .29 * light) + aColor.a * metal;\n" +
            "    gl_Position = uVP * vec4(point, 1.0);\n" +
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

    private final float[] rightGrip = new float[16], rightBlade = new float[16];
    private final float[] leftGrip = new float[16], leftBlade = new float[16];
    private int program, buffer, array, vertexCount;
    private int position, normal, color, link, vpUniform, daylightUniform, coverageUniform, heatUniform;
    private int rightGripUniform, rightBladeUniform, leftGripUniform, leftBladeUniform;

    void load(boolean useVao, ProgramLinker linker) {
        program = linker.link(VERTEX, FRAGMENT);
        position = glGetAttribLocation(program, "aPos");
        normal = glGetAttribLocation(program, "aUv");
        color = glGetAttribLocation(program, "aColor");
        link = glGetAttribLocation(program, "aLink");
        vpUniform = glGetUniformLocation(program, "uVP");
        daylightUniform = glGetUniformLocation(program, "uDaylight");
        coverageUniform = glGetUniformLocation(program, "uCoverage");
        heatUniform = glGetUniformLocation(program, "uHeat");
        rightGripUniform = glGetUniformLocation(program, "uRightGrip");
        rightBladeUniform = glGetUniformLocation(program, "uRightBlade");
        leftGripUniform = glGetUniformLocation(program, "uLeftGrip");
        leftBladeUniform = glGetUniformLocation(program, "uLeftBlade");

        FloatBuffer vertices = TideBladeMesh.vertices();
        vertexCount = vertices.remaining() / (STRIDE / Float.BYTES);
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

    void drawPickup(float[] vp, HeroInventory inventory, float daylight,
                    float eyeX, float eyeY, float eyeZ) {
        if (inventory.hasItem()) return;
        float dx = inventory.pickupX - eyeX, dy = inventory.pickupY - eyeY;
        float dz = inventory.pickupZ - eyeZ;
        if (dx * dx + dy * dy + dz * dz > 36 * 36) return;

        pickupModels(rightGrip, rightBlade, inventory, 1f);
        pickupModels(leftGrip, leftBlade, inventory, -1f);
        draw(vp, daylight, 1f, 0f);
    }

    private static void pickupModels(float[] grip, float[] blade, HeroInventory inventory,
                                     float side) {
        // Clear the tiled finish above the collision floor and keep the chain slack.
        Matrix.setIdentityM(grip, 0);
        Matrix.translateM(grip, 0, inventory.pickupX + side * .23f,
                inventory.pickupY + .069f, inventory.pickupZ + side * .08f);
        Matrix.rotateM(grip, 0, 12f + side * 8f, 0, 1, 0);
        Matrix.rotateM(grip, 0, 90f, 1, 0, 0);
        System.arraycopy(grip, 0, blade, 0, blade.length);
        Matrix.translateM(blade, 0, 0, TideBladeMesh.GRIP_EYE + .23f, 0);
        Matrix.rotateM(blade, 0, side * 11f, 0, 0, 1);
    }

    void drawHeld(float[] vp, HeroCombat combat, float[] pose, float x, float y, float z,
                  float heading, float tip, float daylight, float coverage) {
        combat.heldModels(rightGrip, rightBlade, leftGrip, leftBlade, pose, x, y, z, heading, tip);
        draw(vp, daylight, coverage, combat.heat());
    }

    private void draw(float[] vp, float daylight, float coverage, float heat) {
        glUseProgram(program);
        glUniformMatrix4fv(vpUniform, 1, false, vp, 0);
        glUniformMatrix4fv(rightGripUniform, 1, false, rightGrip, 0);
        glUniformMatrix4fv(rightBladeUniform, 1, false, rightBlade, 0);
        glUniformMatrix4fv(leftGripUniform, 1, false, leftGrip, 0);
        glUniformMatrix4fv(leftBladeUniform, 1, false, leftBlade, 0);
        glUniform1f(daylightUniform, Math.max(0f, Math.min(1f, daylight)));
        glUniform1f(coverageUniform, coverage);
        glUniform1f(heatUniform, heat);
        if (array != 0) GLES30.glBindVertexArray(array);
        else {
            glBindBuffer(GL_ARRAY_BUFFER, buffer);
            attributes();
        }
        glDrawArrays(GL_TRIANGLES, 0, vertexCount);
        if (array != 0) GLES30.glBindVertexArray(0);
        else {
            glDisableVertexAttribArray(link);
            glBindBuffer(GL_ARRAY_BUFFER, 0);
        }
    }

    private void attributes() {
        glEnableVertexAttribArray(position);
        glEnableVertexAttribArray(normal);
        glEnableVertexAttribArray(color);
        glEnableVertexAttribArray(link);
        glVertexAttribPointer(position, 3, GL_FLOAT, false, STRIDE, 0);
        glVertexAttribPointer(normal, 4, GL_FLOAT, false, STRIDE, 3 * Float.BYTES);
        glVertexAttribPointer(color, 4, GL_FLOAT, false, STRIDE, 7 * Float.BYTES);
        glVertexAttribPointer(link, 1, GL_FLOAT, false, STRIDE, 11 * Float.BYTES);
    }
}
