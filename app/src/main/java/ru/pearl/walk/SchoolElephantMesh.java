package ru.pearl.walk;

import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.ShortBuffer;
import java.util.ArrayList;

/** Hand-shaped cross sections of the original elephant. Metre units, facing -Z. */
final class SchoolElephantMesh {
    static final int STRIDE = 36;
    private static final int SKIN = 0x81898b, TRUNK = 0x80888a, LEG = 0x767f80;
    private static final int EAR = 0x7e8788, INNER_EAR = 0xa18788, PAD = 0x626969;
    private static final int IVORY = 0xe3d5b8, NAIL = 0xa8a49b;
    private static final int SOLID = 0, CURL = 1, FLAP = 2, TAIL = 3, SHADE = -1;

    final ByteBuffer vertices;
    final ShortBuffer triangles;
    final int shadeIndices;

    private SchoolElephantMesh(ByteBuffer vertices, ShortBuffer triangles, int shadeIndices) {
        this.vertices = vertices;
        this.triangles = triangles;
        this.shadeIndices = shadeIndices;
    }

    static SchoolElephantMesh build() {
        Sculpt mesh = new Sculpt();
        mesh.shadow(-.12f, 1.30f, 1.97f, 29);
        for (int side : new int[] {-1, 1}) {
            mesh.shadow(side * SchoolElephant.LEG_X, SchoolElephant.FRONT_Z, .39f, .45f, 39);
            mesh.shadow(side * SchoolElephant.LEG_X, SchoolElephant.REAR_Z, .37f, .44f, 39);
        }
        int shade = mesh.faces.size();

        mesh.tube(new float[][] {
                {0f,1.62f,-1.17f,.39f,.48f},{0f,1.64f,-.92f,.69f,.69f},
                {0f,1.66f,-.61f,.83f,.90f},{0f,1.58f,-.25f,.92f,.95f},
                {0f,1.56f,.24f,.91f,.89f},{0f,1.52f,.73f,.79f,.78f},
                {0f,1.53f,1.10f,.62f,.63f},{0f,1.56f,1.35f,.39f,.43f},
                {0f,1.59f,1.49f,.12f,.17f},{0f,1.60f,1.53f,.035f,.053f}
        }, 20, SKIN, SOLID, .78f);
        mesh.tube(new float[][] {
                {0f,1.85f,-1.90f,.25f,.30f},{0f,2.01f,-1.79f,.39f,.47f},
                {0f,2.11f,-1.60f,.51f,.56f},{0f,2.12f,-1.39f,.58f,.56f},
                {0f,2.09f,-1.17f,.56f,.51f},{0f,1.97f,-.97f,.45f,.39f},
                {0f,1.88f,-.88f,.28f,.25f}
        }, 20, SKIN, SOLID, 0f);
        mesh.tube(new float[][] {
                {0f,1.94f,-1.73f,.285f,.27f},{.012f,1.78f,-1.99f,.253f,.237f},
                {.020f,1.58f,-2.094f,.216f,.205f},{.027f,1.37f,-2.147f,.182f,.179f},
                {.037f,1.17f,-2.182f,.156f,.151f},{.051f,.975f,-2.219f,.136f,.133f},
                {.059f,.789f,-2.286f,.118f,.116f},{.070f,.645f,-2.392f,.105f,.103f},
                {.079f,.530f,-2.528f,.091f,.090f},{.083f,.486f,-2.660f,.082f,.078f},
                {.079f,.490f,-2.782f,.073f,.070f},{.068f,.528f,-2.885f,.068f,.062f},
                {.061f,.555f,-2.940f,.058f,.053f}
        }, 16, TRUNK, CURL, 1f);
        // Two rounded apertures belong to the animated end cap.
        mesh.ellipsoid(.041f,.558f,-2.944f,.014f,.018f,.011f,0x414c4c,CURL,1f);
        mesh.ellipsoid(.083f,.558f,-2.944f,.014f,.018f,.011f,0x414c4c,CURL,1f);
        for (int side : new int[] {-1, 1}) {
            foot(mesh, side, SchoolElephant.FRONT_Z, false);
            foot(mesh, side, SchoolElephant.REAR_Z, true);
            ear(mesh, side);
            mesh.ellipsoid(side*.452f,2.187f,-1.676f,.097f,.067f,.083f,0x6e7676,SOLID,0f);
            mesh.ellipsoid(side*.476f,2.190f,-1.709f,.056f,.039f,.052f,0x4b4641,SOLID,0f);
            mesh.ellipsoid(side*.495f,2.192f,-1.734f,.040f,.029f,.037f,0x272c2b,SOLID,0f);
            mesh.ellipsoid(side*.511f,2.205f,-1.752f,.011f,.011f,.010f,0xd8d0bc,SOLID,0f);
            mesh.tube(new float[][] {
                    {side*.286f,1.817f,-1.777f,.075f,.077f},{side*.331f,1.730f,-1.941f,.069f,.070f},
                    {side*.397f,1.635f,-2.066f,.055f,.054f},{side*.447f,1.594f,-2.200f,.039f,.040f},
                    {side*.464f,1.601f,-2.309f,.023f,.024f},{side*.470f,1.633f,-2.380f,.006f,.006f}
            }, 10, IVORY, SOLID, 0f);
        }
        mesh.tube(new float[][] {
                {0f,1.675f,1.333f,.075f,.07f},{0f,1.559f,1.545f,.059f,.054f},
                {-.012f,1.349f,1.673f,.043f,.047f},{-.034f,1.095f,1.746f,.039f,.041f},
                {-.072f,.850f,1.753f,.031f,.036f},{-.11f,.656f,1.706f,.024f,.026f}
        }, 10, 0x737c7d, TAIL, .80f);
        mesh.ellipsoid(-.110f,.629f,1.710f,.065f,.112f,.052f,0x454644,TAIL,.82f);
        return mesh.finish(shade);
    }

    private static void foot(Sculpt mesh, int side, float z, boolean rear) {
        float x = side * SchoolElephant.LEG_X;
        mesh.tube(new float[][] {
                {x,0f,z-.043f,.206f,.229f},{x,.026f,z-.043f,.236f,.255f},
                {x,.112f,z-.035f,.251f,.266f},{x,.245f,z+.009f,.195f,.208f},
                {x,.500f,z+.010f,.187f,.198f},{x,.792f,z,.210f,.219f},
                {x,.994f,z+(rear?.062f:-.036f),rear?.237f:.217f,.234f},
                {x,1.25f,z+(rear?.075f:-.025f),.275f,.303f},
                {x,1.53f,z+(rear?.060f:-.040f),.306f,.319f}
        }, 16, LEG, SOLID, 0f);
        for(int n=-1;n<=1;n++) {
            float wx = .118f * n;
            mesh.ellipsoid(x+wx,.058f,z-.280f+.023f*Math.abs(n),.053f,.047f,.022f,
                    NAIL,SOLID,0f);
        }
    }

    private static void ear(Sculpt mesh, int side) {
        float[][] rim = {
                {.420f,2.472f,-1.390f},{.605f,2.599f,-1.342f},{.848f,2.591f,-1.240f},
                {1.076f,2.485f,-1.098f},{1.182f,2.286f,-1.050f},{1.162f,2.091f,-1.077f},
                {1.049f,1.918f,-1.160f},{.927f,1.785f,-1.211f},{.763f,1.613f,-1.231f},
                {.641f,1.596f,-1.205f},{.541f,1.722f,-1.251f},{.463f,1.912f,-1.321f},
                {.422f,2.143f,-1.381f},{.419f,2.320f,-1.393f}
        };
        int n = rim.length;
        int[] outer = new int[n], lip = new int[n], inner = new int[n];
        float cx=.733f, cy=2.129f, cz=-1.387f;
        int face = mesh.vertex(new Vec(side*cx,cy,cz), INNER_EAR, 255, FLAP, side*.40f);
        int back = mesh.vertex(new Vec(side*cx,cy+.025f,cz+.126f), EAR, 255, FLAP, side*.40f);
        for(int i=0;i<n;i++) {
            float[] p=rim[i];
            float w=side*clamp((p[0]-.456f)/.728f);
            outer[i]=mesh.vertex(new Vec(side*p[0],p[1],p[2]+.017f),EAR,255,FLAP,w);
            lip[i]=mesh.vertex(new Vec(side*mix(cx,p[0],.84f),mix(cy,p[1],.84f),mix(cz,p[2],.84f)-.038f),EAR,255,FLAP,w*.84f);
            inner[i]=mesh.vertex(new Vec(side*mix(cx,p[0],.55f),mix(cy,p[1],.55f),mix(cz,p[2],.55f)-.059f),
                    shade(INNER_EAR,1f+.04f*(float)Math.sin(i*.7f)),255,FLAP,mix(side*.40f,w,.55f));
        }
        for(int i=0;i<n;i++) {
            int j=(i+1)%n;
            // The rim is clockwise on the right-hand frontal plane.
            mesh.oriented(face, inner[i], inner[j], side);
            mesh.oriented(inner[i], lip[i], lip[j], side);
            mesh.oriented(inner[i], lip[j], inner[j], side);
            mesh.oriented(lip[i], outer[i], outer[j], side);
            mesh.oriented(lip[i], outer[j], lip[j], side);
            mesh.oriented(back, outer[j], outer[i], side);
        }
    }

    private static int shade(int colour, float amount) {
        int r = Math.min(255, Math.round((colour >> 16 & 255) * amount));
        int g = Math.min(255, Math.round((colour >> 8 & 255) * amount));
        int b = Math.min(255, Math.round((colour & 255) * amount));
        return r << 16 | g << 8 | b;
    }

    private static float clamp(float value) { return Math.min(1f, Math.max(0f, value)); }
    private static float mix(float a,float b,float amount) { return a+(b-a)*amount; }

    private static final class Vec {
        final float x, y, z;
        Vec(float x,float y,float z) { this.x=x; this.y=y; this.z=z; }
        Vec add(Vec b) { return new Vec(x+b.x,y+b.y,z+b.z); }
        Vec sub(Vec b) { return new Vec(x-b.x,y-b.y,z-b.z); }
        Vec scale(float s) { return new Vec(s*x,s*y,s*z); }
        Vec cross(Vec b) { return new Vec(y*b.z-z*b.y,z*b.x-x*b.z,x*b.y-y*b.x); }
        Vec unit() {
            float length=(float)Math.sqrt(x*x+y*y+z*z);
            return length<1e-10f ? new Vec(0f,1f,0f) : scale(1f/length);
        }
    }

    private static final class Vertex {
        final Vec p;
        final int rgb, alpha, kind;
        final float weight;
        float nx, ny, nz;
        Vertex(Vec p,int rgb,int alpha,int kind,float weight) {
            this.p=p;this.rgb=rgb;this.alpha=alpha;this.kind=kind;this.weight=weight;
        }
        void accumulate(Vec n) { nx+=n.x;ny+=n.y;nz+=n.z; }
    }

    private static final class Sculpt {
        final ArrayList<Vertex> vertices = new ArrayList<>();
        final ArrayList<Integer> faces = new ArrayList<>();

        int vertex(Vec p,int color,int alpha,int kind,float weight) {
            vertices.add(new Vertex(p,color,alpha,kind,weight));
            return vertices.size()-1;
        }

        void triangle(int a,int b,int c) {
            Vertex v=vertices.get(a),w=vertices.get(b),u=vertices.get(c);
            Vec cross=w.p.sub(v.p).cross(u.p.sub(v.p));
            v.accumulate(cross);w.accumulate(cross);u.accumulate(cross);
            faces.add(a);faces.add(b);faces.add(c);
        }

        void oriented(int a,int b,int c,int side) {
            if(side>0)triangle(a,b,c);else triangle(a,c,b);
        }

        void tube(float[][] sections,int sides,int color,int kind,float weight) {
            Vec[] points=new Vec[sections.length];
            for(int i=0;i<sections.length;i++)points[i]=new Vec(sections[i][0],sections[i][1],sections[i][2]);
            int start=vertices.size();
            for(int i=0;i<sections.length;i++) {
                float u=i/(float)(sections.length-1);
                Vec tangent=points[Math.min(i+1,points.length-1)].sub(points[Math.max(0,i-1)]).unit();
                Vec across=new Vec(1f,0f,0f).sub(tangent.scale(tangent.x)).unit();
                Vec other=tangent.cross(across).unit();
                for(int j=0;j<sides;j++) {
                    float theta=(float)(j*2*Math.PI/sides);
                    Vec pos=points[i].add(across.scale(sections[i][3]*(float)Math.cos(theta)))
                            .add(other.scale(sections[i][4]*(float)Math.sin(theta)));
                    float tone=1f+.032f*(float)Math.sin(j*.77f+i*.73f)+.022f*(float)Math.cos(theta*2f);
                    if(kind==CURL)tone+=.023f*(float)Math.cos(i*2.65f);
                    if(color==LEG&&i==0)tone=.90f;
                    vertex(pos,shade(color,tone),255,kind,kind==SOLID?weight:u*weight);
                }
            }
            for(int i=1;i<sections.length;i++) {
                int previous=start+(i-1)*sides;
                for(int j=0;j<sides;j++) {
                    int a=previous+j,b=previous+(j+1)%sides;
                    triangle(a,b,b+sides);
                    triangle(a,b+sides,a+sides);
                }
            }
            int last=start+(sections.length-1)*sides;
            int low=vertex(points[0],color==LEG?PAD:color,255,kind,kind==SOLID?weight:0f);
            int high=vertex(points[points.length-1],color,255,kind,weight);
            for(int j=0;j<sides;j++) {
                int k=(j+1)%sides;
                triangle(low,start+k,start+j);
                triangle(high,last+j,last+k);
            }
        }

        void ellipsoid(float x,float y,float z,float rx,float ry,float rz,int color,int kind,float weight) {
            float[][] sections=new float[7][5];
            for(int i=0;i<sections.length;i++) {
                float t=-.999f+1.998f*i/(sections.length-1);
                float r=(float)Math.sqrt(1f-t*t);
                sections[i]=new float[]{x,y,z+t*rz,rx*r,ry*r};
            }
            int start=vertices.size();
            tube(sections,10,color,kind,weight);
            if(kind==SOLID)return;
            // Detail attached to a moving appendage has one common transform.
            for(int i=start;i<vertices.size();i++) {
                Vertex v=vertices.get(i);
                Vertex attached=new Vertex(v.p,v.rgb,v.alpha,kind,weight);
                attached.nx=v.nx;attached.ny=v.ny;attached.nz=v.nz;
                vertices.set(i,attached);
            }
        }

        void shadow(float z,float xRadius,float zRadius,int alpha) { shadow(0f,z,xRadius,zRadius,alpha); }
        void shadow(float x,float z,float xRadius,float zRadius,int alpha) {
            int center=vertex(new Vec(x,.009f,z),0x1d2826,alpha,SHADE,0f);
            int start=vertices.size();
            for(int i=0;i<18;i++) {
                double angle=i*2*Math.PI/18;
                vertex(new Vec(x+xRadius*(float)Math.cos(angle),.009f,z+zRadius*(float)Math.sin(angle)),
                        0x1d2826,0,SHADE,0f);
            }
            for(int j=0;j<18;j++)triangle(center,start+(j+1)%18,start+j);
        }

        SchoolElephantMesh finish(int shadeIndices) {
            ByteBuffer positions=ByteBuffer.allocateDirect(vertices.size()*STRIDE).order(ByteOrder.nativeOrder());
            ShortBuffer indices=ByteBuffer.allocateDirect(faces.size()*Short.BYTES).order(ByteOrder.nativeOrder()).asShortBuffer();
            for(Vertex v:vertices) {
                Vec n=new Vec(v.nx,v.ny,v.nz).unit();
                positions.putFloat(v.p.x).putFloat(v.p.y).putFloat(v.p.z);
                positions.putFloat(n.x).putFloat(n.y).putFloat(n.z);
                positions.put((byte)(v.rgb>>16)).put((byte)(v.rgb>>8)).put((byte)v.rgb).put((byte)v.alpha);
                positions.putFloat(v.kind).putFloat(v.weight);
            }
            for(int i:faces)indices.put((short)i);
            positions.flip();indices.flip();
            return new SchoolElephantMesh(positions,indices,shadeIndices);
        }
    }
}
