package ru.pearl.walk;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.opengl.GLES30;
import android.opengl.GLUtils;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.nio.BufferUnderflowException;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.util.Arrays;

import static android.opengl.GLES20.*;

/** World-space props for the authored scenes, using one shared vertex buffer and sign atlas. */
final class BirthdayStageProps {
    private static final int MESH_MAGIC = 0x31504350; // PCP1, little endian
    private static final int STRIDE = 8 * Float.BYTES;
    private static final int MAX_MESH_VERTICES = 160000;
    private static final int INK_UNIT = 2;
    private static final int TRANSPARENT_CAPACITY = BirthdayStageData.MAX_STATIC_PROPS
            + BirthdayStageData.MAX_FRAME_PROPS;

    private final BirthdayStageData.Prop[] translucent = new BirthdayStageData.Prop[TRANSPARENT_CAPACITY];
    private final float[] distances = new float[TRANSPARENT_CAPACITY];
    private final float[] normal = new float[9];
    private final int[] state = new int[2];
    private int[] first, counts;
    private int program, vertices, vertexArray, ink;
    private int vpUniform, eyeUniform, lightUniform, sunUniform;
    private int modelUniform, normalUniform, colorUniform, surfaceUniform, rectUniform;

    /** Recreates the handles for the current context, including after context loss. */
    void load(Context context) throws IOException {
        program = vertices = vertexArray = ink = 0;
        try (InputStream meshes = context.getAssets().open("story/props.bin");
             InputStream letters = context.getAssets().open("story/ink.png")) {
            load(meshes, letters);
        }
    }

    private void load(InputStream meshes, InputStream letters) throws IOException {
        MeshBank bank = readMeshes(meshes);
        byte[] atlas = readBytes(letters, 8 * 1024 * 1024);
        try {
            first = bank.first;
            counts = bank.counts;
            program = link();
            vpUniform = glGetUniformLocation(program, "uVP");
            eyeUniform = glGetUniformLocation(program, "uEye");
            lightUniform = glGetUniformLocation(program, "uLight");
            sunUniform = glGetUniformLocation(program, "uSun");
            modelUniform = glGetUniformLocation(program, "uRows[0]");
            normalUniform = glGetUniformLocation(program, "uNormal");
            colorUniform = glGetUniformLocation(program, "uColor");
            surfaceUniform = glGetUniformLocation(program, "uSurface");
            rectUniform = glGetUniformLocation(program, "uInkRect");
            glUseProgram(program);
            glUniform1i(glGetUniformLocation(program, "uInk"), INK_UNIT);

            int[] handle = new int[1];
            glGenBuffers(1, handle, 0);
            vertices = handle[0];
            glBindBuffer(GL_ARRAY_BUFFER, vertices);
            glBufferData(GL_ARRAY_BUFFER, bank.vertices.remaining(), bank.vertices, GL_STATIC_DRAW);
            String version = glGetString(GL_VERSION);
            if (version != null && version.startsWith("OpenGL ES 3.")) {
                GLES30.glGenVertexArrays(1, handle, 0);
                vertexArray = handle[0];
                GLES30.glBindVertexArray(vertexArray);
                attributes();
                GLES30.glBindVertexArray(0);
            }
            glBindBuffer(GL_ARRAY_BUFFER, 0);
            loadAtlas(atlas, handle);
        } catch (RuntimeException | IOException failure) {
            release();
            throw failure;
        }
    }

    private void loadAtlas(byte[] bytes, int[] handle) throws IOException {
        BitmapFactory.Options options = new BitmapFactory.Options();
        options.inScaled = false;
        options.inPremultiplied = false;
        options.inJustDecodeBounds = true;
        BitmapFactory.decodeByteArray(bytes, 0, bytes.length, options);
        if (options.outWidth <= 0 || options.outHeight <= 0) throw new IOException("Invalid story sign atlas");
        glGetIntegerv(GL_MAX_TEXTURE_SIZE, handle, 0);
        int limit = Math.max(64, handle[0]);
        options.inJustDecodeBounds = false;
        options.inSampleSize = 1;
        while (Math.max(options.outWidth, options.outHeight) / options.inSampleSize > limit)
            options.inSampleSize *= 2;
        Bitmap bitmap = BitmapFactory.decodeByteArray(bytes, 0, bytes.length, options);
        if (bitmap == null) throw new IOException("Could not decode story sign atlas");
        saveTexture();
        try {
            glGenTextures(1, handle, 0);
            ink = handle[0];
            glBindTexture(GL_TEXTURE_2D, ink);
            GLUtils.texImage2D(GL_TEXTURE_2D, 0, bitmap, 0);
            glTexParameteri(GL_TEXTURE_2D, GL_TEXTURE_MIN_FILTER, GL_LINEAR);
            glTexParameteri(GL_TEXTURE_2D, GL_TEXTURE_MAG_FILTER, GL_LINEAR);
            glTexParameteri(GL_TEXTURE_2D, GL_TEXTURE_WRAP_S, GL_CLAMP_TO_EDGE);
            glTexParameteri(GL_TEXTURE_2D, GL_TEXTURE_WRAP_T, GL_CLAMP_TO_EDGE);
        } finally {
            restoreTexture();
            bitmap.recycle();
        }
    }

    /** Opaque props go before the cast. Shadows, signs and smoke blend after the cast. */
    void draw(float[] vp, float[] lighting, float eyeX, float eyeY, float eyeZ,
              BirthdayStageData data, BirthdayStageData.Frame frame, boolean transparent) {
        if (program == 0 || data.staticProps.length + frame.propCount == 0) return;
        int sorted = 0;
        boolean useInk = false;
        if (transparent) {
            for (int i = 0; i < data.staticProps.length + frame.propCount; i++) {
                BirthdayStageData.Prop prop = propAt(data, frame, i);
                if (!drawable(prop) || !translucent(prop)) continue;
                if (prop.material == BirthdayStageData.Prop.SIGN) useInk = true;
                float dx = prop.affine[3] - eyeX, dy = prop.affine[7] - eyeY, dz = prop.affine[11] - eyeZ;
                float distance = prop.material == BirthdayStageData.Prop.SHADOW
                        ? Float.POSITIVE_INFINITY : dx * dx + dy * dy + dz * dz;
                int order = sorted++;
                while (order > 0 && distances[order - 1] < distance) {
                    translucent[order] = translucent[order - 1];
                    distances[order] = distances[order - 1];
                    order--;
                }
                translucent[order] = prop;
                distances[order] = distance;
            }
            if (sorted == 0) return;
        }

        glUseProgram(program);
        glUniformMatrix4fv(vpUniform, 1, false, vp, 0);
        glUniform3f(eyeUniform, eyeX, eyeY, eyeZ);
        glUniform3f(sunUniform, lighting[2], .92f, lighting[3]);
        float night = lighting[0], dusk = lighting[1];
        if ((frame.flags & BirthdayStageData.WORLD) != 0) {
            glUniform3f(lightUniform, .98f - .55f * night + .07f * dusk,
                    .99f - .48f * night - .05f * dusk, 1f - .35f * night - .10f * dusk);
        } else {
            glUniform3f(lightUniform, 1.11f - .14f * night, 1.04f - .13f * night, .95f - .11f * night);
        }
        if (vertexArray != 0) GLES30.glBindVertexArray(vertexArray);
        else attributes();
        glEnable(GL_DEPTH_TEST);
        if (useInk) {
            saveTexture();
            glBindTexture(GL_TEXTURE_2D, ink);
        }
        try {
            if (transparent) {
                glEnable(GL_BLEND);
                glBlendFunc(GL_SRC_ALPHA, GL_ONE_MINUS_SRC_ALPHA);
                glDepthMask(false);
                for (int i = 0; i < sorted; i++) draw(translucent[i]);
            } else {
                glDisable(GL_BLEND);
                glDepthMask(true);
                for (int i = 0; i < data.staticProps.length + frame.propCount; i++) {
                    BirthdayStageData.Prop prop = propAt(data, frame, i);
                    if (drawable(prop) && !translucent(prop)) draw(prop);
                }
            }
        } finally {
            if (transparent) {
                glDepthMask(true);
                glDisable(GL_BLEND);
                Arrays.fill(translucent, 0, sorted, null);
            }
            if (useInk) restoreTexture();
            if (vertexArray != 0) GLES30.glBindVertexArray(0);
            else {
                glDisableVertexAttribArray(0);
                glDisableVertexAttribArray(1);
                glDisableVertexAttribArray(2);
            }
            glBindBuffer(GL_ARRAY_BUFFER, 0);
        }
    }

    private static BirthdayStageData.Prop propAt(BirthdayStageData data, BirthdayStageData.Frame frame, int i) {
        return i < data.staticProps.length ? data.staticProps[i] : frame.props[i - data.staticProps.length];
    }

    private boolean drawable(BirthdayStageData.Prop prop) {
        return prop.kind < counts.length && prop.rgba[3] > .0001f;
    }

    private static boolean translucent(BirthdayStageData.Prop prop) {
        int material = prop.material;
        return prop.rgba[3] < .999f || material == BirthdayStageData.Prop.SIGN
                || material == BirthdayStageData.Prop.SHADOW || material == BirthdayStageData.Prop.SMOKE;
    }

    private void attributes() {
        glBindBuffer(GL_ARRAY_BUFFER, vertices);
        glVertexAttribPointer(0, 3, GL_FLOAT, false, STRIDE, 0);
        glVertexAttribPointer(1, 3, GL_FLOAT, false, STRIDE, 3 * Float.BYTES);
        glVertexAttribPointer(2, 2, GL_FLOAT, false, STRIDE, 6 * Float.BYTES);
        glEnableVertexAttribArray(0);
        glEnableVertexAttribArray(1);
        glEnableVertexAttribArray(2);
    }

    private void draw(BirthdayStageData.Prop prop) {
        if (!normalMatrix(prop.affine, normal)) return;
        glUniform4fv(modelUniform, 3, prop.affine, 0);
        glUniformMatrix3fv(normalUniform, 1, false, normal, 0);
        glUniform3fv(colorUniform, 1, prop.rgba, 0);
        glUniform4f(surfaceUniform, prop.shine, prop.glow, prop.rgba[3], prop.material);
        if (prop.material == BirthdayStageData.Prop.SIGN) glUniform4fv(rectUniform, 1, prop.inkRect, 0);
        glDrawArrays(GL_TRIANGLES, first[prop.kind], counts[prop.kind]);
    }

    private static boolean normalMatrix(float[] a, float[] result) {
        // Columns of the inverse transpose, sent in the storage order OpenGL expects.
        result[0] = a[5] * a[10] - a[9] * a[6];
        result[1] = a[9] * a[2] - a[1] * a[10];
        result[2] = a[1] * a[6] - a[5] * a[2];
        result[3] = a[6] * a[8] - a[10] * a[4];
        result[4] = a[10] * a[0] - a[2] * a[8];
        result[5] = a[2] * a[4] - a[6] * a[0];
        result[6] = a[4] * a[9] - a[8] * a[5];
        result[7] = a[8] * a[1] - a[0] * a[9];
        result[8] = a[0] * a[5] - a[4] * a[1];
        float determinant = a[0] * result[0] + a[4] * result[1] + a[8] * result[2];
        if (Math.abs(determinant) < 1e-18f) return false;
        float inverse = 1f / determinant;
        for (int i = 0; i < result.length; i++) result[i] *= inverse;
        return true;
    }

    private void saveTexture() {
        glGetIntegerv(GL_ACTIVE_TEXTURE, state, 0);
        glActiveTexture(GL_TEXTURE0 + INK_UNIT);
        glGetIntegerv(GL_TEXTURE_BINDING_2D, state, 1);
    }

    private void restoreTexture() {
        glBindTexture(GL_TEXTURE_2D, state[1]);
        glActiveTexture(state[0]);
    }

    /** Deletes resources only while their original GL context is current. */
    void release() {
        if (vertexArray != 0) GLES30.glDeleteVertexArrays(1, new int[]{vertexArray}, 0);
        if (vertices != 0) glDeleteBuffers(1, new int[]{vertices}, 0);
        if (ink != 0) glDeleteTextures(1, new int[]{ink}, 0);
        if (program != 0) glDeleteProgram(program);
        program = vertices = vertexArray = ink = 0;
    }

    private static final class MeshBank {
        final int[] first, counts;
        final ByteBuffer vertices;

        MeshBank(int[] first, int[] counts, ByteBuffer vertices) {
            this.first = first;
            this.counts = counts;
            this.vertices = vertices;
        }
    }

    private static MeshBank readMeshes(InputStream source) throws IOException {
        byte[] bytes = readBytes(source, MAX_MESH_VERTICES * STRIDE + 8 + BirthdayStageData.MAX_MESHES * 4);
        ByteBuffer wire = ByteBuffer.wrap(bytes).order(ByteOrder.LITTLE_ENDIAN);
        try {
            if (wire.getInt() != MESH_MAGIC) throw new IOException("Invalid PCP1 prop meshes identifier");
            int meshes = wire.getInt();
            if (meshes < 1 || meshes > BirthdayStageData.MAX_MESHES) throw new IOException("Invalid prop mesh count");
            int[] first = new int[meshes], counts = new int[meshes], offsets = new int[meshes];
            int total = 0;
            for (int i = 0; i < meshes; i++) {
                int count = wire.getInt();
                if (count < 3 || count % 3 != 0 || count > MAX_MESH_VERTICES - total
                        || count * STRIDE > wire.remaining()) throw new IOException("Invalid prop vertex count");
                offsets[i] = wire.position();
                wire.position(wire.position() + count * STRIDE);
                first[i] = total;
                counts[i] = count;
                total += count;
            }
            if (wire.hasRemaining()) throw new IOException("Unexpected data after prop meshes");
            ByteBuffer vertices = ByteBuffer.allocateDirect(total * STRIDE).order(ByteOrder.nativeOrder());
            for (int i = 0; i < meshes; i++) {
                wire.position(offsets[i]);
                for (int field = 0; field < counts[i] * 8; field++) {
                    float value = wire.getFloat();
                    if (!Float.isFinite(value)) throw new IOException("Invalid prop vertex");
                    vertices.putFloat(value);
                }
            }
            vertices.flip();
            return new MeshBank(first, counts, vertices);
        } catch (BufferUnderflowException truncated) {
            throw new IOException("Truncated PCP1 prop meshes", truncated);
        }
    }

    private static byte[] readBytes(InputStream source, int maximum) throws IOException {
        ByteArrayOutputStream bytes = new ByteArrayOutputStream();
        byte[] block = new byte[16384];
        int length;
        while ((length = source.read(block)) != -1) {
            if (length > maximum - bytes.size()) throw new IOException("Story prop asset too large");
            bytes.write(block, 0, length);
        }
        return bytes.toByteArray();
    }

    private static int link() {
        int vertex = 0, fragment = 0, linked = 0;
        boolean success = false;
        int[] status = new int[1];
        try {
            vertex = compile(GL_VERTEX_SHADER, VERTEX, status);
            fragment = compile(GL_FRAGMENT_SHADER, FRAGMENT, status);
            linked = glCreateProgram();
            glAttachShader(linked, vertex);
            glAttachShader(linked, fragment);
            glBindAttribLocation(linked, 0, "aPos");
            glBindAttribLocation(linked, 1, "aNormal");
            glBindAttribLocation(linked, 2, "aTex");
            glLinkProgram(linked);
            glGetProgramiv(linked, GL_LINK_STATUS, status, 0);
            if (status[0] == GL_FALSE) throw new IllegalStateException(glGetProgramInfoLog(linked));
            success = true;
            return linked;
        } finally {
            if (vertex != 0) glDeleteShader(vertex);
            if (fragment != 0) glDeleteShader(fragment);
            if (!success && linked != 0) glDeleteProgram(linked);
        }
    }

    private static int compile(int type, String source, int[] status) {
        int shader = glCreateShader(type);
        glShaderSource(shader, source);
        glCompileShader(shader);
        glGetShaderiv(shader, GL_COMPILE_STATUS, status, 0);
        if (status[0] != GL_FALSE) return shader;
        String error = glGetShaderInfoLog(shader);
        glDeleteShader(shader);
        throw new IllegalStateException(error);
    }

    private static final String VARYINGS =
            "#ifdef GL_FRAGMENT_PRECISION_HIGH\n" +
            "varying highp vec3 p,n,q;\n" +
            "#else\n" +
            "varying mediump vec3 p,n,q;\n" +
            "#endif\n" +
            "varying mediump vec2 uv;\n";

    private static final String VERTEX =
            "attribute vec3 aPos,aNormal;attribute vec2 aTex;\n" +
            "uniform mat4 uVP;uniform vec4 uRows[3];uniform mat3 uNormal;\n" +
            VARYINGS +
            "void main(){\n" +
            "  vec4 local=vec4(aPos,1.);\n" +
            "  vec3 world=vec3(dot(uRows[0],local),dot(uRows[1],local),dot(uRows[2],local));\n" +
            "  p=world;n=normalize(uNormal*aNormal);q=aPos;uv=aTex;\n" +
            "  gl_Position=uVP*vec4(world,1.);\n" +
            "}\n";

    private static final String FRAGMENT =
            "precision mediump float;\n" +
            "uniform vec3 uColor,uEye,uLight,uSun;uniform vec4 uSurface,uInkRect;uniform sampler2D uInk;\n" +
            VARYINGS +
            "void main(){\n" +
            "  if(uSurface.w==2.){\n" +
            "    float distance=length(2.*uv-1.);\n" +
            "    gl_FragColor=vec4(.095,.103,.12,uSurface.z*(1.-smoothstep(.10,1.,distance)));return;\n" +
            "  }\n" +
            "  if(uSurface.w==3.){\n" +
            "    vec2 here=2.*uv-1.;float density=1.-smoothstep(.03,1.,length(here));\n" +
            "    density*=.78+.22*sin(5.2*here.x+4.3*here.y)*cos(7.9*here.y);\n" +
            "    gl_FragColor=vec4(uColor,uSurface.z*density);return;\n" +
            "  }\n" +
            "  vec3 direction=normalize(n),view=normalize(uEye-p),sun=normalize(uSun);\n" +
            "  float lit=.52+.41*max(dot(direction,sun),0.)+.16*max(direction.y,0.);\n" +
            "  float glint=pow(max(dot(direction,normalize(sun+view)),0.),26.);\n" +
            "  vec4 ink=uSurface.w==1.?texture2D(uInk,mix(uInkRect.xy,uInkRect.zw,uv)):vec4(1.);\n" +
            "  float coarse=sin(dot(q,vec3(277.2,146.1,91.1)))*sin(dot(q,vec3(55.7,271.6,135.9)));\n" +
            "  vec3 base=uColor*ink.rgb;\n" +
            "  if(uSurface.w==4.)base*=mix(vec3(1.),vec3(.77,.58,.55),1.-smoothstep(.42,.80,uv.x));\n" +
            "  vec3 color=(base*(lit+.020*coarse)+uSurface.x*glint*.38)*uLight+base*uSurface.y;\n" +
            "  gl_FragColor=vec4(clamp(color,0.,1.),uSurface.z*ink.a);\n" +
            "}\n";
}
