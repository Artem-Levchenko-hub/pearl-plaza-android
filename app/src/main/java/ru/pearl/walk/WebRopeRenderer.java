package ru.pearl.walk;

import android.opengl.GLES30;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.FloatBuffer;
import static android.opengl.GLES20.*;

/** A depth-tested web strand between the hand and its attachment point. */
final class WebRopeRenderer {
    private static final int SEGMENTS = 20;
    private static final int VERTICES = (SEGMENTS + 1) * 2;
    private static final String VERTEX =
            "attribute vec2 aPos; uniform mat4 uVP;\n"
            + "uniform vec3 uHand, uAnchor, uEye; uniform vec2 uViewport, uCurve;\n"
            + "varying mediump vec2 vRope;\n"
            + "void main() {\n"
            + "    float t = aPos.x, drop = uCurve.x;\n"
            + "    vec3 center = mix(uHand, uAnchor, t) - vec3(0., 4. * drop * t * (1. - t), 0.);\n"
            + "    vec3 tangent = uAnchor - uHand - vec3(0., 4. * drop * (1. - 2. * t), 0.);\n"
            + "    vec4 clip = uVP * vec4(center, 1.);\n"
            + "    vec4 slope = uVP * vec4(tangent, 0.);\n"
            + "    vec2 screenTangent = (slope.xy * clip.w - clip.xy * slope.w) * uViewport;\n"
            + "    vec2 across = vec2(screenTangent.y, -screenTangent.x);\n"
            + "    across /= max(.001, length(across));\n"
            + "    vec3 verticalScale = vec3(uVP[0].y, uVP[1].y, uVP[2].y);\n"
            + "    float pixelsPerMetre = .5 * uViewport.y * length(verticalScale) / max(.65, length(uEye - center));\n"
            + "    float halfWidth = clamp(.019 * pixelsPerMetre, 1.12, 2.35);\n"
            + "    float fromTip = min(t, 1. - t) * uCurve.y;\n"
            + "    halfWidth *= mix(.70, 1., smoothstep(0., .26, fromTip));\n"
            + "    clip.xy += across * (2. * halfWidth * aPos.y * clip.w) / uViewport;\n"
            + "    gl_Position = clip;\n"
            + "    vRope = vec2(aPos.y, t * uCurve.y);\n"
            + "}";
    private static final String FRAGMENT =
            "precision mediump float; varying mediump vec2 vRope;\n"
            + "void main() {\n"
            + "    float edge = smoothstep(.51, .98, abs(vRope.x));\n"
            + "    float twist = sin(11. * vRope.y + 2.8 * vRope.x);\n"
            + "    float shine = 1. - smoothstep(.06, .55, abs(vRope.x + .18 + .07 * twist));\n"
            + "    vec3 body = vec3(.88, .94, .95) + .014 * twist;\n"
            + "    vec3 silk = mix(body, vec3(.27, .35, .41), edge);\n"
            + "    gl_FragColor = vec4(silk + shine * vec3(.092, .056, .043), 1.);\n"
            + "}";

    private int program, position, vp, hand, anchor, eye, viewport, curve, buffer, vertexArray;

    void load(Scene scene, boolean useVao) {
        program = scene.link(VERTEX, FRAGMENT);
        position = glGetAttribLocation(program, "aPos");
        vp = glGetUniformLocation(program, "uVP");
        hand = glGetUniformLocation(program, "uHand");
        anchor = glGetUniformLocation(program, "uAnchor");
        eye = glGetUniformLocation(program, "uEye");
        viewport = glGetUniformLocation(program, "uViewport");
        curve = glGetUniformLocation(program, "uCurve");

        int bytes = VERTICES * 2 * Float.BYTES;
        FloatBuffer strip = ByteBuffer.allocateDirect(bytes).order(ByteOrder.nativeOrder()).asFloatBuffer();
        for (int i = 0; i <= SEGMENTS; i++) {
            float t = (float) i / SEGMENTS;
            strip.put(t).put(-1f);
            strip.put(t).put(1f);
        }
        strip.flip();
        int[] handle = new int[1];
        glGenBuffers(1, handle, 0);
        buffer = handle[0];
        glBindBuffer(GL_ARRAY_BUFFER, buffer);
        glBufferData(GL_ARRAY_BUFFER, bytes, strip, GL_STATIC_DRAW);
        vertexArray = 0;
        if (useVao) {
            GLES30.glGenVertexArrays(1, handle, 0);
            vertexArray = handle[0];
            GLES30.glBindVertexArray(vertexArray);
            bindPosition();
            GLES30.glBindVertexArray(0);
        }
        glBindBuffer(GL_ARRAY_BUFFER, 0);
    }

    void draw(Scene scene, float handX, float handY, float handZ, float anchorX, float anchorY, float anchorZ,
              float ropeLength, float eyeX, float eyeY, float eyeZ) {
        int width = scene.width, height = scene.height;
        if (program == 0 || width <= 0 || height <= 0) return;
        float dx = anchorX - handX, dy = anchorY - handY, dz = anchorZ - handZ;
        float spanSquared = dx * dx + dy * dy + dz * dz;
        if (!(spanSquared > .0004f && spanSquared < Float.POSITIVE_INFINITY)) return;
        float span = (float) Math.sqrt(spanSquared);

        glUseProgram(program);
        glUniformMatrix4fv(vp, 1, false, scene.vp, 0);
        glUniform3f(hand, handX, handY, handZ);
        glUniform3f(anchor, anchorX, anchorY, anchorZ);
        glUniform3f(eye, eyeX, eyeY, eyeZ);
        glUniform2f(viewport, width, height);
        glUniform2f(curve, slackDrop(span, ropeLength), span);
        if (vertexArray != 0) {
            GLES30.glBindVertexArray(vertexArray);
        } else {
            glBindBuffer(GL_ARRAY_BUFFER, buffer);
            bindPosition();
        }
        glDrawArrays(GL_TRIANGLE_STRIP, 0, VERTICES);
        if (vertexArray != 0) {
            GLES30.glBindVertexArray(0);
        } else {
            glDisableVertexAttribArray(position);
            glBindBuffer(GL_ARRAY_BUFFER, 0);
        }
    }

    private static float slackDrop(float span, float length) {
        float slack = length > span ? length - span : 0f;
        // A shallow, level parabola gains about 8 * drop² / (3 * span) in arc length.
        float drop = (float) Math.sqrt(.375f * span * slack);
        return Math.min(drop, Math.min(3.2f, .20f * span));
    }

    private void bindPosition() {
        glEnableVertexAttribArray(position);
        glVertexAttribPointer(position, 2, GL_FLOAT, false, 0, 0);
    }
}
