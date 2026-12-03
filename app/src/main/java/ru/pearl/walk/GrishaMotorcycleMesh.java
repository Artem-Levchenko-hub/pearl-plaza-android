package ru.pearl.walk;

import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.ShortBuffer;

/** Shared, metre-scale roadster and sport motorcycle geometry, including their riders. */
final class GrishaMotorcycleMesh {
    static final int STRIDE = 20;
    private static final int BODY = 0, FRONT = 1, REAR = 2, STEERING = 3, ELBOW = 5;
    private static final int WRIST = 12, HEAD = 13, STAND = 14;
    private static final int MATTE = 0, PAINT = 1, METAL = 2, HEADLAMP = 3, TAILLAMP = 4;
    private static final int JACKET = 5, VISOR = 6, SHADOW = 7;
    private static final int RUBBER = 0x24262a, FRAME = 0x292d31, SEAT = 0x29272a;
    private static final int CAST_ALLOY = 0x62666a, STEEL = 0x818994, SOFT_METAL = 0x3c434b;
    private static final int LEATHER = 0x242936, DENIM = 0x3c4654, BOOT = 0x242427;
    private static final float FRONT_Z = GrishaMotorcycles.FRONT_AXLE, REAR_Z = GrishaMotorcycles.REAR_AXLE;

    final ByteBuffer vertices = ByteBuffer.allocateDirect(4096 * STRIDE).order(ByteOrder.nativeOrder());
    final ShortBuffer indices = ByteBuffer.allocateDirect(24576 * Short.BYTES)
            .order(ByteOrder.nativeOrder()).asShortBuffer();
    final int shadowIndices, bodyIndices, riderIndices;

    static GrishaMotorcycleMesh build(boolean sport) {
        return new GrishaMotorcycleMesh(sport);
    }

    private GrishaMotorcycleMesh(boolean sport) {
        quad(v(-.66f,.017f,-1.19f), v(-.66f,.017f,1.17f), v(.66f,.017f,1.17f),
                v(.66f,.017f,-1.19f), 0x141515, SHADOW, BODY);
        shadowIndices = indices.position();
        wheel(true, sport);
        wheel(false, sport);
        frame(sport);
        bodywork(sport);
        bodyIndices = indices.position() - shadowIndices;
        rider(sport);
        riderIndices = indices.position() - shadowIndices - bodyIndices;
        vertices.flip();
        indices.flip();
    }

    private void wheel(boolean front, boolean sport) {
        float axle = front ? FRONT_Z : REAR_Z;
        float radius = front ? GrishaMotorcycles.FRONT_RADIUS : GrishaMotorcycles.REAR_RADIUS;
        float half = front ? .073f : sport ? .105f : .093f;
        int part = front ? FRONT : REAR;
        ring(axle, radius, new float[][] {
                {-half*.85f,.225f}, {-half,.275f}, {-half*.72f,radius-.010f}, {0f,radius},
                {half*.72f,radius-.010f}, {half,.275f}, {half*.85f,.225f}
        }, 18, RUBBER, MATTE, part);
        int rim = sport ? 0x494d53 : 0x65696c;
        ring(axle, radius, new float[][] {
                {-half*.86f,.224f}, {-half*.84f,.242f}, {half*.84f,.242f},
                {half*.86f,.224f}, {-half*.86f,.224f}
        }, 14, rim, METAL, part);
        tube(v(-half*.95f,radius,axle), v(half*.95f,radius,axle), .065f,.065f, 12, SOFT_METAL,METAL,part);
        for (int i = 0; i < 6; i++) {
            float angle = (float) (Math.PI * i / 3);
            float twist = sport ? .21f : -.12f;
            tube(v(0,radius + .057f*cos(angle),axle + .057f*sin(angle)),
                    v(0,radius + .232f*cos(angle+twist),axle + .232f*sin(angle+twist)),
                    sport ? .022f : .016f,.010f, 5, rim,METAL,part);
        }
        int brakeSides = front ? 2 : 1;
        for (int i = 0; i < brakeSides; i++) {
            float side = i == 0 ? -1f : 1f, x = side * (half + .022f);
            float outer = front ? .158f : .128f;
            ring(axle, radius, new float[][] {
                    {x-.003f,.093f}, {x-.003f,outer}, {x+.003f,outer},
                    {x+.003f,.093f}, {x-.003f,.093f}
            }, 14, 0x949a9d, METAL, part);
            V face = v(side,0,0);
            for (int j = 0; j < 8; j++) {
                float angle = (float) (Math.PI * j / 4);
                V centre = v(x,radius,axle), spoke = v(0,cos(angle),sin(angle));
                int hub = vertex(centre.add(spoke.scale(.048f)),face,SOFT_METAL,METAL,part);
                int left = vertex(centre.add(v(0,.097f*cos(angle-.13f),.097f*sin(angle-.13f))),
                        face,SOFT_METAL,METAL,part);
                int right = vertex(centre.add(v(0,.097f*cos(angle+.13f),.097f*sin(angle+.13f))),
                        face,SOFT_METAL,METAL,part);
                triangle(hub,left,right);
                float hole = outer - .018f;
                V rotor = centre.add(spoke.scale(hole)).add(v(side*.0045f,0,0));
                int dimple = vertex(rotor.add(spoke.scale(.006f)),face,0x42474b,MATTE,part);
                int dimpleA = vertex(rotor.add(v(0,-.005f*cos(angle+.75f),-.005f*sin(angle+.75f))),
                        face,0x42474b,MATTE,part);
                int dimpleB = vertex(rotor.add(v(0,-.005f*cos(angle-.75f),-.005f*sin(angle-.75f))),
                        face,0x42474b,MATTE,part);
                triangle(dimple,dimpleA,dimpleB);
            }
        }
    }

    private void frame(boolean sport) {
        float axleHeight = GrishaMotorcycles.FRONT_RADIUS;
        tube(v(-.15f,.77f,-.41f),v(.15f,.77f,-.41f),.046f,.046f,6,FRAME,MATTE,BODY);
        for (int i = -1; i <= 1; i += 2) {
            float x = i * .143f;
            tube(v(i*.09f,.83f,-.49f),v(x,.47f,.12f),.026f,.027f,7,FRAME,MATTE,BODY);
            tube(v(x,.47f,.12f),v(i*.135f,.77f,.32f),.023f,.023f,6,FRAME,MATTE,BODY);
            tube(v(i*.095f,.44f,-.25f),v(x,.36f,.19f),.025f,.025f,6,FRAME,MATTE,BODY);
            tube(v(x,.43f,.12f),v(i*.119f,.328f,REAR_Z),.043f,.032f,6,SOFT_METAL,METAL,BODY);
            tube(v(i*.113f,.37f,.62f),v(i*.109f,.69f,.37f),.021f,.019f,6,STEEL,METAL,BODY);
            for (int coil = 0; coil < 5; coil++) {
                float height = .445f + coil * .036f;
                float z = .56f - coil * .026f;
                tube(v(i*.113f,height,z),v(i*.113f,height+.019f,z-.013f),
                        .034f,.034f,7,0x373b41,METAL,BODY);
            }
            tube(v(i*.135f,MotorcycleRig.PEG_AXIS_Y,MotorcycleRig.PEG_Z),
                    v(i*.282f,MotorcycleRig.PEG_AXIS_Y,MotorcycleRig.PEG_Z),.017f,.022f,8,FRAME,MATTE,BODY);

            float fork = i * .109f;
            V hub = v(fork,axleHeight,FRONT_Z), slider = v(fork,.635f,-.599f), clamp = v(fork,.907f,-.491f);
            tube(hub,slider,.043f,.041f,8,SOFT_METAL,METAL,STEERING);
            tube(slider,clamp,.029f,.029f,8,sport ? 0xaa8b55 : STEEL,METAL,STEERING);
            box(v(fork-i*.031f,.409f,-.658f),v(fork+i*.018f,.487f,-.606f),0x46484a,MATTE,STEERING);
        }
        tube(v(-.136f,.868f,-.501f),v(.136f,.868f,-.501f),.022f,.022f,7,SOFT_METAL,METAL,STEERING);
        ellipsoid(v(0,.435f,.045f), .169f,.142f,.193f,0f,12,6,CAST_ALLOY,METAL,BODY);
        ellipsoid(v(0,.397f,.203f), .143f,.100f,.114f,0f,10,5,SOFT_METAL,METAL,BODY);
        for (int fin = 0; fin < 6; fin++) {
            float y = .476f + .032f * fin, z = -.082f - .013f * fin;
            box(v(-.179f,y,z-.093f),v(.179f,y+.017f,z+.098f),
                    fin % 2 == 0 ? 0x56595c : 0x686b6d,METAL,BODY);
        }
        box(v(-.177f,.442f,-.347f),v(.177f,.652f,-.294f),0x303438,MATTE,BODY);
        for (int i = -1; i <= 1; i += 2) {
            float x = i * .092f;
            V a = v(x,.536f,-.206f), b = v(x,.426f,-.291f), c = v(i*.135f,.286f,-.204f);
            tube(a,b,.024f,.025f,7,0x94866c,METAL,BODY);
            tube(b,c,.025f,.026f,7,0x767066,METAL,BODY);
            tube(c,v(i*.187f,.302f,.394f),.026f,.029f,7,CAST_ALLOY,METAL,BODY);
            tube(v(i*.180f,.307f,.395f),v(i*.219f,.422f,.804f),
                    sport && i < 0 ? .032f : .064f,sport && i < 0 ? .031f : .052f,
                    10, sport ? 0x4c5056 : STEEL,METAL,BODY);
            tube(v(i*.218f,.420f,.793f),v(i*.222f,.431f,.833f),
                    .032f,.028f,8,FRAME,MATTE,BODY);
        }
        // Both side stands lift with the running pose; only the parked bikes use them.
        tube(v(-.138f,.302f,.255f),v(-.352f,.056f,.296f),.015f,.014f,
                6,FRAME,MATTE,STAND);
        box(v(-.380f,.046f,.267f),v(-.326f,.055f,.327f),FRAME,MATTE,STAND);
    }

    private void bodywork(boolean sport) {
        shell(new float[][] {
                {-.489f,.819f,.055f,.055f}, {-.405f,.851f,.154f,.108f},
                {-.296f,.869f,.202f,.149f}, {-.141f,.863f,.220f,.143f},
                {.035f,.831f,.184f,.115f}, {.178f,.792f,.090f,.062f}
        }, 12, 0xd7dde0, PAINT, BODY);
        tube(v(0,.994f,-.204f),v(0,1.014f,-.202f),.052f,.048f,12,STEEL,METAL,BODY);
        shell(new float[][] {
                {.101f,.805f,.084f,.037f}, {.228f,.801f,.148f,.042f},
                {.425f,.805f,.147f,.044f}, {.550f,.820f,.110f,.038f},
                {.772f,.833f,.076f,.028f}
        }, 10, SEAT, MATTE, BODY);
        shell(new float[][] {
                {.178f,.715f,.108f,.065f}, {.414f,.715f,.145f,.085f},
                {.637f,.735f,.118f,.071f}, {.864f,.783f,.076f,.038f}
        }, 10, 0xb8bbc2, PAINT, BODY);
        fender(GrishaMotorcycles.FRONT_RADIUS, FRONT_Z,.115f,
                sport ? 0xb8bdc2 : 0x818482, sport ? PAINT : METAL, STEERING);
        fender(GrishaMotorcycles.REAR_RADIUS, REAR_Z,.115f, FRAME,MATTE,BODY);
        V rightGrip = grip(sport,1), leftGrip = grip(sport,-1);
        V mount = v(0,.912f,-.493f);
        tube(leftGrip,mount,.018f,.022f,7,SOFT_METAL,METAL,STEERING);
        tube(mount,rightGrip,.022f,.018f,7,SOFT_METAL,METAL,STEERING);
        for (int side : new int[] {-1, 1}) {
            V end = grip(sport,side).add(v(side*.056f,0,0));
            tube(grip(sport,side).add(v(-side*.061f,0,0)),end,.021f,.024f,8,RUBBER,MATTE,STEERING);
            tube(v(side*.14f,.914f,-.486f),v(side*.361f,1.106f,-.592f),
                    .008f,.008f,6,SOFT_METAL,METAL,STEERING);
            ellipsoid(v(side*.370f,1.107f,-.590f),.077f,.033f,.030f,
                    0f,10,4,0x363b42,METAL,STEERING);
            ellipsoid(v(side*.370f,1.099f,-.564f),.064f,.026f,.006f,
                    0f,8,4,0x85969a,METAL,STEERING);
        }
        if (sport) {
            shell(new float[][] {
                    {-.764f,.779f,.078f,.037f}, {-.697f,.799f,.181f,.093f},
                    {-.568f,.823f,.216f,.121f}, {-.415f,.802f,.177f,.121f}
            }, 10, 0xe0e3e6, PAINT, STEERING);
            for (int side : new int[] {-1, 1}) {
                ellipsoid(v(side*.092f,.803f,-.757f),.060f,.024f,.023f,.15f,10,4,
                        0xe6e3cc,HEADLAMP,STEERING);
                ellipsoid(v(side*.176f,.574f,-.280f),.047f,.171f,.226f,.32f,10,6,
                        0xc9c9cd,PAINT,BODY);
                ellipsoid(v(side*.198f,.578f,-.285f),.014f,.051f,.101f,.34f,8,4,
                        0x303438,MATTE,BODY);
            }
            shell(new float[][] {
                    {-.657f,.877f,.119f,.032f}, {-.580f,.956f,.140f,.062f},
                    {-.492f,1.031f,.105f,.044f}
            }, 8, 0x43515b, VISOR, STEERING);
        } else {
            tube(v(0,.809f,-.564f),v(0,.809f,-.688f),.099f,.091f,16,FRAME,METAL,STEERING);
            tube(v(0,.809f,-.682f),v(0,.809f,-.705f),.092f,.090f,16,STEEL,METAL,STEERING);
            ellipsoid(v(0,.809f,-.707f),.078f,.078f,.015f,0f,14,5,
                    0xf2e9cc,HEADLAMP,STEERING);
        }
        ellipsoid(v(0,.756f,.860f),.074f,.031f,.022f,0f,10,4,0xaf2125,TAILLAMP,BODY);
        box(v(-.093f,.644f,.810f),v(.093f,.709f,.827f),0xaca99d,MATTE,BODY);
        box(v(-.062f,.667f,.827f),v(.041f,.686f,.830f),0x403f3d,MATTE,BODY);
        for (int side : new int[] {-1, 1}) {
            ellipsoid(v(side*.142f,.735f,.802f),.033f,.021f,.022f,0f,8,4,0xc47722,MATTE,BODY);
            ellipsoid(v(side*.199f,.801f,-.590f),.031f,.017f,.022f,0f,8,4,0xbc7729,MATTE,STEERING);
        }
    }

    private void fender(float centreY,float axle,float width,int colour,int material,int part) {
        for (int i = 0; i < 8; i++) {
            float a = -1.10f + i * .2775f, b = a + .2775f;
            float y0 = centreY + (centreY+.025f)*cos(a), y1 = centreY + (centreY+.025f)*cos(b);
            float z0 = axle + (centreY+.025f)*sin(a), z1 = axle + (centreY+.025f)*sin(b);
            float hm = width * (1f - .20f * Math.abs(sin((a+b)*.5f)));
            quad(v(-hm,y0,z0),v(-hm,y1,z1),v(hm,y1,z1),v(hm,y0,z0),colour,material,part);
            quad(v(-hm,y0-.032f,z0),v(-hm,y1-.032f,z1),v(-hm,y1,z1),
                    v(-hm,y0,z0),colour,material,part);
            quad(v(hm,y0,z0),v(hm,y1,z1),v(hm,y1-.032f,z1),
                    v(hm,y0-.032f,z0),colour,material,part);
        }
    }

    private static V grip(boolean sport, int side) {
        return v(side*MotorcycleRig.gripX(sport),MotorcycleRig.gripY(sport),MotorcycleRig.gripZ(sport));
    }

    private void rider(boolean sport) {
        float torsoLean = sport ? -.64f : -.41f;
        float chestY = sport ? 1.158f : 1.214f, chestZ = sport ? .087f : .158f;
        ellipsoid(v(0,.888f,.318f),.191f,.091f,.145f,0f,12,5,DENIM,MATTE,BODY);
        ellipsoid(v(0,chestY,chestZ),.202f,.303f,.136f,torsoLean,14,7,0x9ca1a5,JACKET,BODY);
        ellipsoid(v(0,chestY+.134f,chestZ-.086f),.198f,.116f,.128f,
                torsoLean,12,5,0x9da2a7,JACKET,BODY);
        float headZ = sport ? -.152f : -.036f;
        tube(v(0,chestY+.208f,headZ+.028f),v(0,chestY+.300f,headZ),
                .071f,.068f,8,LEATHER,MATTE,BODY);
        float headY = sport ? 1.522f : 1.583f;
        helmet(headY,headZ);
        for (int side : new int[] {-1,1}) {
            V hip = v(side*.145f,.910f,.283f);
            V knee = v(side*.218f,.625f,-.153f);
            V ankle = v(side*.220f,.425f,.244f);
            V foot = v(side*.222f,.421f,.130f);
            tube(hip,knee,.094f,.068f,9,DENIM,MATTE,BODY);
            ellipsoid(knee,.071f,.076f,.077f,0f,10,5,0x424951,MATTE,BODY);
            tube(knee,ankle,.069f,.061f,9,DENIM,MATTE,BODY);
            ellipsoid(foot,.064f,.059f,.127f,.19f,10,5,BOOT,MATTE,BODY);
            tube(ankle.add(v(0,-.008f,0)),ankle.add(v(0,.135f,-.124f)),.059f,.052f,
                    8,BOOT,MATTE,BODY);
            V shoulder = v(side*.178f,chestY+.136f,chestZ-.053f);
            V elbow = v(side*.289f,sport ? 1.077f : 1.130f,sport ? -.144f : -.048f);
            V hand = grip(sport,side).add(v(0,.032f,.021f));
            ellipsoid(shoulder,.082f,.108f,.089f,-.49f,10,5,0xadb0b1,JACKET,BODY);
            tube(shoulder,elbow,.075f,.062f,9,0x91979b,JACKET,BODY);
            ellipsoid(elbow,.064f,.067f,.068f,0f,10,5,0x81888b,JACKET,ELBOW);
            tube(elbow,hand,.059f,.039f,9,0xa1a5a9,JACKET,ELBOW,WRIST);
            ellipsoid(hand,.053f,.039f,.051f,-.46f,10,5,LEATHER,MATTE,WRIST);
        }
        // Centre seams and shoulder panels provide a readable fitted silhouette.
        tube(v(0,chestY+.20f,chestZ-.226f),v(0,chestY-.15f,chestZ-.042f),
                .008f,.009f,5,LEATHER,MATTE,BODY);
        tube(v(-.157f,chestY+.128f,chestZ+.073f),v(.157f,chestY+.128f,chestZ+.073f),
                .013f,.013f,5,0x73808a,JACKET,BODY);
    }

    private void helmet(float height,float z) {
        ellipsoid(v(0,height,z),.135f,.158f,.152f,.08f,16,8,0x49515a,METAL,HEAD);
        ellipsoid(v(0,height-.077f,z-.084f),.113f,.068f,.085f,
                -.13f,12,6,0x323940,METAL,HEAD);
        int start = vertexCount();
        for (int row = 0; row <= 3; row++) {
            float t = row / 3f;
            for (int i = 0; i <= 12; i++) {
                float angle = (i-6)*.1875f;
                float y = -.029f + t*.077f - .018f*(1f-cos(angle));
                float rx = .139f, rz = .159f;
                vertex(v(rx*sin(angle),height+y,z-rz*cos(angle)),
                        v(sin(angle),y*.42f,-cos(angle)),0x506479,VISOR,HEAD);
            }
        }
        for (int row = 0; row < 3; row++) {
            for (int i = 0; i < 12; i++) {
                int a = start + row*13 + i, b = a+13;
                triangle(a,a+1,b);
                triangle(a+1,b+1,b);
            }
        }
    }

    /** Cross sections perpendicular to the longitudinal axis, ordered from front to back. */
    private void shell(float[][] section,int sides,int colour,int material,int part) {
        int base = vertexCount();
        for (int row = 0; row < section.length; row++) {
            float[] p = section[row], a = section[Math.max(0,row-1)], b = section[Math.min(section.length-1,row+1)];
            for (int i = 0; i < sides; i++) {
                float angle = (float) (Math.PI * 2 * i / sides), s = sin(angle), c = cos(angle);
                V tangent = v(-p[2]*s,p[3]*c,0);
                V along = v((b[2]-a[2])*c,b[1]-a[1]+(b[3]-a[3])*s,b[0]-a[0]);
                vertex(v(p[2]*c,p[1]+p[3]*s,p[0]),tangent.cross(along).unit(),colour,material,part);
            }
        }
        for (int row = 1; row < section.length; row++) join(base+(row-1)*sides,base+row*sides,sides);
        float[] first = section[0], last = section[section.length-1];
        cap(base, sides, v(0,first[1],first[0]),v(0,0,-1),colour,material,part,true);
        cap(base+(section.length-1)*sides,sides,v(0,last[1],last[0]),v(0,0,1),colour,material,part,false);
    }

    /** Revolves an axial section around the wheel axle. */
    private void ring(float z,float y,float[][] section,int sides,int colour,int material,int part) {
        int base = vertexCount();
        for (int row = 0; row < section.length; row++) {
            float[] p = section[row], a = section[Math.max(0,row-1)], b = section[Math.min(section.length-1,row+1)];
            float ax = a[1] - b[1], ar = b[0] - a[0];
            float l = (float) Math.hypot(ax,ar);
            for (int i = 0; i < sides; i++) {
                float angle = (float) (Math.PI * 2 * i / sides), s = sin(angle), c = cos(angle);
                vertex(v(p[0],y+p[1]*c,z+p[1]*s),v(ax/l,ar*c/l,ar*s/l),colour,material,part);
            }
        }
        for (int row = 1; row < section.length; row++) join(base+(row-1)*sides,base+row*sides,sides);
    }

    private void tube(V a,V b,float ra,float rb,int sides,int colour,int material,int part) {
        tube(a,b,ra,rb,sides,colour,material,part,part);
    }

    private void tube(V a,V b,float ra,float rb,int sides,int colour,int material,int partA,int partB) {
        V segment = b.sub(a), axis = segment.unit();
        V u = axis.cross(Math.abs(axis.y)<.84f ? v(0,1,0) : v(1,0,0)).unit(), w = axis.cross(u);
        V taper = axis.scale((ra-rb)/segment.length());
        int base = vertexCount();
        for (int j = 0; j < 2; j++) {
            for (int i = 0; i < sides; i++) {
                float angle = (float) (Math.PI*2*i/sides);
                V radial = u.scale(cos(angle)).add(w.scale(sin(angle)));
                vertex((j == 0 ? a : b).add(radial.scale(j == 0 ? ra : rb)),
                        radial.add(taper).unit(),colour,material,j == 0 ? partA : partB);
            }
        }
        join(base,base+sides,sides);
        cap(base,sides,a,axis.scale(-1f),colour,material,partA,true);
        cap(base+sides,sides,b,axis,colour,material,partB,false);
    }

    private void ellipsoid(V centre,float rx,float ry,float rz,float pitch,int sides,int rows,
                           int colour,int material,int part) {
        float s = sin(pitch), c = cos(pitch);
        int base = vertexCount();
        for (int j = 1; j < rows; j++) {
            float latitude = (float) (Math.PI * (j/(float)rows-.5f));
            for (int i = 0; i < sides; i++) {
                float angle = (float) (Math.PI*2*i/sides);
                float x = cos(angle)*cos(latitude), y = sin(latitude), z = sin(angle)*cos(latitude);
                vertex(centre.add(v(x*rx,y*ry,z*rz).pitch(s,c)),v(x/rx,y/ry,z/rz).pitch(s,c).unit(),
                        colour,material,part);
            }
        }
        for (int j = 1; j < rows-1; j++) join(base+j*sides,base+(j-1)*sides,sides);
        V up = v(0,c,s);
        cap(base,sides,centre.sub(up.scale(ry)),up.scale(-1f),colour,material,part,false);
        cap(base+(rows-2)*sides,sides,centre.add(up.scale(ry)),up,colour,material,part,true);
    }

    private void box(V lo,V hi,int colour,int material,int part) {
        float left = Math.min(lo.x,hi.x), right = Math.max(lo.x,hi.x);
        V a = v(left,lo.y,lo.z), b = v(right,lo.y,lo.z), c = v(right,hi.y,lo.z), d = v(left,hi.y,lo.z);
        V e = v(left,lo.y,hi.z), f = v(right,lo.y,hi.z), g = v(right,hi.y,hi.z), h = v(left,hi.y,hi.z);
        quad(d,c,b,a,colour,material,part);
        quad(e,f,g,h,colour,material,part);
        quad(a,e,h,d,colour,material,part);
        quad(c,g,f,b,colour,material,part);
        quad(h,g,c,d,colour,material,part);
        quad(a,b,f,e,colour,material,part);
    }

    private int vertexCount() { return vertices.position() / STRIDE; }

    private int vertex(V p,V n,int colour,int material,int part) {
        int at = vertexCount();
        vertices.putFloat(p.x).putFloat(p.y).putFloat(p.z)
                .put(normal(n.x)).put(normal(n.y)).put(normal(n.z)).put((byte) part)
                .put((byte)(colour >> 16)).put((byte)(colour >> 8)).put((byte)colour).put((byte)material);
        return at;
    }

    private static byte normal(float value) { return (byte)Math.round(value * 127f); }

    private void triangle(int a,int b,int c) {
        indices.put((short)a).put((short)b).put((short)c);
    }

    private void join(int a,int b,int count) {
        for (int i = 0; i < count; i++) {
            int next = (i+1)%count;
            triangle(a+i,a+next,b+i);
            triangle(a+next,b+next,b+i);
        }
    }

    private void cap(int edge,int count,V origin,V normal,int colour,int material,int part,boolean reverse) {
        int middle = vertex(origin,normal,colour,material,part);
        for (int i = 0; i < count; i++) {
            int first = edge+i, next = edge+(i+1)%count;
            if (reverse) triangle(middle,next,first);
            else triangle(middle,first,next);
        }
    }

    private void quad(V a,V b,V c,V d,int colour,int material,int part) {
        V normal = b.sub(a).cross(c.sub(a)).unit();
        int base = vertex(a,normal,colour,material,part);
        vertex(b,normal,colour,material,part);
        vertex(c,normal,colour,material,part);
        vertex(d,normal,colour,material,part);
        triangle(base,base+1,base+2);
        triangle(base,base+2,base+3);
    }

    private static float cos(float angle) { return (float)Math.cos(angle); }
    private static float sin(float angle) { return (float)Math.sin(angle); }
    private static V v(float x,float y,float z) { return new V(x,y,z); }

    private static final class V {
        final float x,y,z;

        V(float x,float y,float z) { this.x=x; this.y=y; this.z=z; }
        V add(V b) { return v(x+b.x,y+b.y,z+b.z); }
        V sub(V b) { return v(x-b.x,y-b.y,z-b.z); }
        V scale(float s) { return v(x*s,y*s,z*s); }
        V cross(V b) { return v(y*b.z-z*b.y,z*b.x-x*b.z,x*b.y-y*b.x); }
        V pitch(float s,float c) { return v(x,c*y-s*z,s*y+c*z); }
        float length() { return (float)Math.sqrt(x*x+y*y+z*z); }
        V unit() { return scale(1f/length()); }
    }
}
