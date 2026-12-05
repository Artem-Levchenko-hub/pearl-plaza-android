package ru.pearl.walk;

import android.opengl.GLES30;

import static android.opengl.GLES20.*;

/** Draws the elephant with the same sun and ambient colour as the street cast. */
final class SchoolElephantRenderer {
    private static final float DRAW_RADIUS = 82f;
    private static final float COS = (float) Math.cos(SchoolElephant.HEADING);
    private static final float SIN = (float) Math.sin(SchoolElephant.HEADING);
    private static final int STRIDE = SchoolElephantMesh.STRIDE;
    private final int[] buffers = new int[2];
    private int program, position, normal, colour, animation, projection, origin, heading, motion, light;
    private int vertexArray, indexCount, shadowCount;

    void load(Scene scene, boolean useVao) {
        program = vertexArray = buffers[0] = buffers[1] = 0;
        program = scene.link(VERTEX, FRAGMENT);
        position = glGetAttribLocation(program, "aPos");
        normal = glGetAttribLocation(program, "aUv");
        colour = glGetAttribLocation(program, "aColor");
        animation = glGetAttribLocation(program, "aMotion");
        projection = glGetUniformLocation(program, "uVP");
        origin = glGetUniformLocation(program, "uOrigin");
        heading = glGetUniformLocation(program, "uHeading");
        motion = glGetUniformLocation(program, "uMotion");
        light = glGetUniformLocation(program, "uDayCycle");
        SchoolElephantMesh mesh = SchoolElephantMesh.build();
        indexCount = mesh.triangles.remaining();
        shadowCount = mesh.shadeIndices;
        glGenBuffers(buffers.length, buffers, 0);
        if (useVao) {
            int[] handle = new int[1];
            GLES30.glGenVertexArrays(1, handle, 0);
            vertexArray = handle[0];
            GLES30.glBindVertexArray(vertexArray);
        }
        glBindBuffer(GL_ARRAY_BUFFER, buffers[0]);
        glBufferData(GL_ARRAY_BUFFER, mesh.vertices.remaining(), mesh.vertices, GL_STATIC_DRAW);
        glBindBuffer(GL_ELEMENT_ARRAY_BUFFER, buffers[1]);
        glBufferData(GL_ELEMENT_ARRAY_BUFFER, mesh.triangles.remaining() * Short.BYTES, mesh.triangles, GL_STATIC_DRAW);
        if (vertexArray != 0) {
            attributes();
            GLES30.glBindVertexArray(0);
        }
        glBindBuffer(GL_ARRAY_BUFFER, 0);
        glBindBuffer(GL_ELEMENT_ARRAY_BUFFER, 0);
    }

    void draw(Scene scene, SchoolElephant elephant, float eyeX, float eyeY, float eyeZ, float[] lighting) {
        if (program == 0 || !elephant.present) return;
        float x = SchoolElephant.X, y = elephant.floor, z = SchoolElephant.Z;
        float dx = eyeX - x, dz = eyeZ - z;
        if (dx * dx + dz * dz > DRAW_RADIUS * DRAW_RADIUS
                || !Mesh.visible(scene.planes, x - 3.2f, y, z - 3.2f, x + 3.2f, y + 2.75f, z + 3.2f)) return;
        glUseProgram(program);
        glUniformMatrix4fv(projection, 1, false, scene.vp, 0);
        glUniform3f(origin, x, y, z);
        glUniform2f(heading, COS, SIN);
        glUniform2f(motion, elephant.phase(), elephant.greeting());
        glUniform4fv(light, 1, lighting, 0);
        if (vertexArray != 0) GLES30.glBindVertexArray(vertexArray);
        else {
            glBindBuffer(GL_ARRAY_BUFFER, buffers[0]);
            glBindBuffer(GL_ELEMENT_ARRAY_BUFFER, buffers[1]);
            attributes();
        }
        glEnable(GL_DEPTH_TEST);
        glEnable(GL_BLEND);
        glBlendFunc(GL_SRC_ALPHA, GL_ONE_MINUS_SRC_ALPHA);
        glDepthMask(false);
        glDrawElements(GL_TRIANGLES, shadowCount, GL_UNSIGNED_SHORT, 0);
        glDepthMask(true);
        glDisable(GL_BLEND);
        glDrawElements(GL_TRIANGLES, indexCount - shadowCount, GL_UNSIGNED_SHORT, shadowCount * Short.BYTES);
        if (vertexArray != 0) GLES30.glBindVertexArray(0);
        else {
            glDisableVertexAttribArray(position);
            glDisableVertexAttribArray(normal);
            glDisableVertexAttribArray(colour);
            glDisableVertexAttribArray(animation);
            glBindBuffer(GL_ARRAY_BUFFER, 0);
            glBindBuffer(GL_ELEMENT_ARRAY_BUFFER, 0);
        }
    }

    private void attributes() {
        glVertexAttribPointer(position, 3, GL_FLOAT, false, STRIDE, 0);
        glVertexAttribPointer(normal, 3, GL_FLOAT, false, STRIDE, 12);
        glVertexAttribPointer(colour, 4, GL_UNSIGNED_BYTE, true, STRIDE, 24);
        glVertexAttribPointer(animation, 2, GL_FLOAT, false, STRIDE, 28);
        glEnableVertexAttribArray(position);
        glEnableVertexAttribArray(normal);
        glEnableVertexAttribArray(colour);
        glEnableVertexAttribArray(animation);
    }

    void release() {
        if (vertexArray != 0) GLES30.glDeleteVertexArrays(1, new int[] {vertexArray}, 0);
        if (buffers[0] != 0) glDeleteBuffers(buffers.length, buffers, 0);
        if (program != 0) glDeleteProgram(program);
        program = vertexArray = buffers[0] = buffers[1] = 0;
    }

    private static final String VERTEX =
            "attribute vec3 aPos,aUv;attribute vec4 aColor;attribute vec2 aMotion;\n" +
            "uniform mat4 uVP;uniform vec3 uOrigin;uniform vec2 uHeading,uMotion;uniform vec4 uDayCycle;\n" +
            "varying mediump vec4 vColor;\n" +
            "vec2 turn(vec2 p,vec2 cs){return vec2(cs.x*p.x-cs.y*p.y,cs.y*p.x+cs.x*p.y);}\n" +
            "void main(){\n" +
            "  vec3 p=aPos,n=aUv;float kind=aMotion.x,w=aMotion.y,t=uMotion.x,g=uMotion.y;\n" +
            "  if(kind==1.){\n" +
            "    float curve=w*w; p.x+=curve*(.050*sin(t*.8+w*2.)+.055*g);\n" +
            "    p.y+=curve*(.030*sin(t*1.2+w*1.1)+.56*g);p.z+=curve*.13*g;\n" +
            "    float a=.40*g*w; n.yz=turn(n.yz,vec2(cos(a),sin(a)));\n" +
            "  }else if(kind==2.){\n" +
            "    float a=w*(.092*sin(t*1.2)+.16*g);p.z+=a;p.y+=.035*g*abs(w);\n" +
            "    n.xz=turn(n.xz,vec2(1.,-.37*a));\n" +
            "  }else if(kind==3.)p.x+=w*.123*sin(t*1.6-w);\n" +
            "  else if(kind==0.)p.x*=1.+w*.008*sin(t*.8);\n" +
            "  p.xz=turn(p.xz,uHeading);n.xz=turn(n.xz,uHeading);\n" +
            "  vec3 sun=normalize(vec3(uDayCycle.z,.68+.31*abs(uDayCycle.w),uDayCycle.w));\n" +
            "  float diffuse=max(dot(normalize(n),sun),0.);\n" +
            "  vec3 tint=mix(vec3(.89,.92,.95),vec3(.42,.51,.66),uDayCycle.x);\n" +
            "  tint+=uDayCycle.y*vec3(.13,.053,.012);\n" +
            "  vec3 skin=aColor.rgb*tint*(.73+.36*diffuse+.075*max(n.y,0.));\n" +
            "  vColor=kind<0.?vec4(aColor.rgb,aColor.a*(1.-.54*uDayCycle.x)):vec4(skin,aColor.a);\n" +
            "  gl_Position=uVP*vec4(uOrigin+p,1.);\n" +
            "}";

    private static final String FRAGMENT =
            "precision mediump float;varying mediump vec4 vColor;void main(){gl_FragColor=vColor;}";
}
