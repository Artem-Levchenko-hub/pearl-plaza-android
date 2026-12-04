package ru.pearl.walk;

import android.opengl.GLES30;
import android.opengl.Matrix;
import android.util.Log;
import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import static android.opengl.GLES20.*;

/** Opaque birthday scenery, in world metres beside the matching story objectives. */
final class BirthdaySiteRenderer {
    private static final int STRIDE = 16;
    private static final String VERTEX =
            "attribute vec3 aPos; attribute vec4 aColor; uniform mat4 uVP; uniform float uDaylight,uOpacity;" +
            "varying mediump vec3 vColor; varying mediump float vOpacity;" +
            "void main(){vColor=aColor.rgb*mix(uDaylight,1.,aColor.a);" +
            "vOpacity=uOpacity<1.?uOpacity*aColor.a:1.;gl_Position=uVP*vec4(aPos,1.);}";
    private static final String FRAGMENT =
            "precision mediump float; varying mediump vec3 vColor; varying mediump float vOpacity;" +
            "void main(){gl_FragColor=vec4(vColor,vOpacity);}";

    private Prop ashtray, cigarette, ember, smoke, bench, bucket, snake;
    private final Prop[] dailyFixtures = new Prop[NpcDailySite.ALL.length];
    private Prop dailyCup, dailyPhone;
    private final float[] placed = new float[16], propModel = new float[16];
    private float bucketFloor, snakeFloor;
    private final Facade bakery = new Facade("story/bakery-exterior.site", BirthdayScenario.Stage.BAKERY_LIZA);
    private final Facade grisha = new Facade("story/grisha-exterior.site", BirthdayScenario.Stage.GRISHA_HALL);
    private final Facade denis = new Facade("story/denis-exterior.site", BirthdayScenario.Stage.DENIS_HOME);
    private int program, position, color, vp, daylight, opacity, buffer, vertexArray;

    void load(Scene scene, boolean useVao) {
        program = scene.link(VERTEX, FRAGMENT);
        position = glGetAttribLocation(program, "aPos");
        color = glGetAttribLocation(program, "aColor");
        vp = glGetUniformLocation(program, "uVP");
        daylight = glGetUniformLocation(program, "uDaylight");
        opacity = glGetUniformLocation(program, "uOpacity");

        Geometry geometry = new Geometry();
        geometry.begin(scene.world, BirthdayScenario.Stage.SERYOGA);
        buildAshtray(geometry);
        ashtray = geometry.finish(28f);
        geometry.begin(0f, 0f, 0f);
        buildCigarette(geometry);
        cigarette = geometry.finish(2f);
        geometry.begin(0f, 0f, 0f);
        geometry.ellipsoid(0f, SeryogaStaging.CIGARETTE_LENGTH - .003f, 0f, .0056f, .004f, .0056f, 0xF29A58, 255);
        ember = geometry.finish(2f);
        geometry.begin(0f, 0f, 0f);
        geometry.wisp();
        smoke = geometry.finish(2f);
        geometry.begin(scene.world, BirthdayScenario.Stage.CLINIC_BENCH);
        buildBench(geometry);
        bench = geometry.finish(45f);
        geometry.begin(scene.world, BirthdayScenario.Stage.CANAL_SNAKE);
        snakeFloor = geometry.y;
        buildSnake(geometry);
        snake = geometry.finish(58f);
        geometry.begin(scene.world, BirthdayScenario.Stage.CANAL_BUCKET);
        bucketFloor = geometry.y;
        buildBucket(geometry);
        bucket = geometry.finish(28f);
        loadDailyProps(geometry);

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

    boolean ashtrayVisible(Scene scene, float eyeX, float eyeZ) {
        return ashtray != null && ashtray.visible(scene.planes, eyeX, eyeZ);
    }

    void draw(Scene scene, BirthdayScenario.Stage stage, float eyeX, float eyeZ, float[] lighting) {
        if (program == 0 || stage == null) return;
        Prop primary = null;
        Prop nearby = null;
        switch (stage) {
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
        boolean ashtrayVisible = ashtrayVisible(scene, eyeX, eyeZ);
        boolean benchVisible = bench.visible(scene.planes, eyeX, eyeZ);
        LiveCutscene live = scene.liveCutscene;
        boolean smallSnake = stage.collected == 4 && stage.saveCode >= BirthdayScenario.Stage.DENIS_HOME.saveCode
                && stage.saveCode <= BirthdayScenario.Stage.COMPLETE.saveCode && (live == null || !live.poursWater());
        if (smallSnake) primary = snake;
        boolean mainVisible = primary != null && primary.visible(scene.planes, eyeX, eyeZ);
        boolean nearbyVisible = nearby != null && nearby.visible(scene.planes, eyeX, eyeZ);
        if (!ashtrayVisible && !benchVisible && !mainVisible && !nearbyVisible) return;

        begin(scene.vp, lighting);
        if (ashtrayVisible) ashtray.draw();
        if (benchVisible) bench.draw();
        if (nearbyVisible) nearby.draw();
        if (mainVisible) {
            if (smallSnake) {
                BirthdayScenario.Stage anchor = BirthdayScenario.Stage.CANAL_SNAKE;
                Matrix.translateM(placed, 0, scene.vp, 0, anchor.x, snakeFloor, anchor.z);
                Matrix.scaleM(placed, 0, .0984f, .0984f, .0984f);
                Matrix.translateM(placed, 0, -anchor.x, -snakeFloor, -anchor.z);
                glUniformMatrix4fv(vp, 1, false, placed, 0);
            }
            primary.draw();
        }
        if (ashtrayVisible && live != null && live.atSeryoga() && scene.seryogaStaging.cigaretteVisible)
            drawCigarette(scene.vp, scene.seryogaStaging, eyeX, eyeZ);
        end();
    }

    private void drawCigarette(float[] projection, SeryogaStaging motion, float eyeX, float eyeZ) {
        Matrix.setIdentityM(propModel, 0);
        propModel[0] = motion.axisY;
        propModel[1] = -motion.axisX;
        propModel[4] = motion.axisX;
        propModel[5] = motion.axisY;
        propModel[12] = motion.gripX;
        propModel[13] = motion.gripY;
        propModel[14] = motion.gripZ;
        placeProp(projection);
        cigarette.draw();
        if (motion.ember <= .08f) return;
        ember.draw();

        float dx = eyeX - motion.tipX, dz = eyeZ - motion.tipZ;
        float distance = Math.max(.001f, (float) Math.hypot(dx, dz));
        glEnable(GL_BLEND);
        glBlendFunc(GL_SRC_ALPHA, GL_ONE_MINUS_SRC_ALPHA);
        glDepthMask(false);
        for (int i = 1; i >= 0; i--) {
            float cycle = motion.time * .9f + i * .5f;
            float age = cycle - (float) Math.floor(cycle);
            float size = .009f + .024f * age;
            Matrix.setIdentityM(propModel, 0);
            propModel[0] = dz / distance * size;
            propModel[2] = -dx / distance * size;
            propModel[5] = size * 1.25f;
            propModel[12] = motion.tipX - .036f * age;
            propModel[13] = motion.tipY + .012f + .134f * age;
            propModel[14] = motion.tipZ + .011f * (float) Math.sin(cycle * 4.8f);
            float life = SeryogaStaging.ease(0f, .20f, age) * (1f - age);
            glUniform1f(opacity, .43f * life * motion.ember);
            placeProp(projection);
            smoke.draw();
        }
        glUniform1f(opacity, 1f);
        glDepthMask(true);
        glDisable(GL_BLEND);
    }

    private void placeProp(float[] projection) {
        Matrix.multiplyMM(placed, 0, projection, 0, propModel, 0);
        glUniformMatrix4fv(vp, 1, false, placed, 0);
    }

    void drawCarriedBucket(Scene scene, Runner runner, float[] lighting) {
        BirthdayScenario.Stage pickup = BirthdayScenario.Stage.CANAL_BUCKET;
        Matrix.translateM(placed, 0, scene.vp, 0, runner.x, runner.y + .380f, runner.z);
        Matrix.rotateM(placed, 0, (float) -Math.toDegrees(runner.heading), 0f, 1f, 0f);
        Matrix.translateM(placed, 0, -pickup.x, -bucketFloor, -.50f - pickup.z);
        begin(placed, lighting);
        bucket.draw();
        end();
    }

    private void loadDailyProps(Geometry g) {
        for (int i = 0; i < dailyFixtures.length; i++) {
            g.begin(0f, 0f, 0f);
            switch (NpcDailySite.ALL[i].kind) {
                case COFFEE: buildCoffeeCounter(g); break;
                case BENCH: buildResidentBench(g); break;
                case SIGN: buildDirectionSign(g); break;
            }
            dailyFixtures[i] = g.finish(42f);
        }
        g.begin(0f, 0f, 0f);
        g.ring(-.038f, .025f, -.010f, .028f, 0xe3d6b9);
        g.ring(-.010f, .028f, .038f, .034f, 0xc28c55);
        g.ring(.038f, .034f, .065f, .037f, 0xf1e5cc);
        g.ring(.065f, .039f, .077f, .038f, 0x352c27);
        g.disk(.077f, .038f, 0x413832);
        dailyCup = g.finish(24f);
        g.begin(0f, 0f, 0f);
        g.box(-.034f, -.064f, -.010f, .034f, .078f, .009f, 0x26323a);
        g.box(-.029f, -.054f, .009f, .029f, .073f, .011f, 0x86a9b7);
        g.box(-.023f, .016f, .011f, .023f, .055f, .012f, 0xd0e4db);
        g.box(-.018f, -.025f, .011f, .018f, -.020f, .012f, 0x5e8197);
        dailyPhone = g.finish(24f);
    }

    void drawDaily(Scene scene, NpcRenderer actors, NpcOutingPose hero, float eyeX, float eyeZ, float[] lighting) {
        if (program == 0) return;
        boolean bound = false;
        for (int i = 0; i < dailyFixtures.length; i++) {
            NpcDailySite site = NpcDailySite.ALL[i];
            Prop fixture = dailyFixtures[i];
            float dx = site.x - eyeX, dz = site.z - eyeZ;
            if (dx * dx + dz * dz > fixture.range2 || !Mesh.visible(scene.planes,
                    site.x - 1.18f, site.y, site.z - 1.18f, site.x + 1.18f, site.y + 2f, site.z + 1.18f)) continue;
            siteTransform(scene, site.x, site.y, site.z, site.heading);
            if (!bound) begin(placed, lighting);
            else glUniformMatrix4fv(vp, 1, false, placed, 0);
            bound = true;
            fixture.draw();
            if (site.kind == NpcDailySite.Kind.COFFEE && !actors.dailyCoffeeTaken[i]
                    && !(site == NpcDailySite.PLAZA_CAFE_GUEST && hero.cupVisible)) {
                Matrix.translateM(placed, 0, .290f, 1.073f, -.475f);
                glUniformMatrix4fv(vp, 1, false, placed, 0);
                dailyCup.draw();
            }
        }
        for (int i = 0; i < actors.dailyPropCount; i++) {
            NpcRenderer.DailyPropPose hand = actors.dailyProps[i];
            Prop prop = hand.phone ? dailyPhone : dailyCup;
            float dx = hand.x - eyeX, dz = hand.z - eyeZ;
            if (dx * dx + dz * dz > prop.range2) continue;
            siteTransform(scene, hand.x, hand.y, hand.z, hand.heading);
            Matrix.rotateM(placed, 0, (float) Math.toDegrees(hand.tilt), 1f, 0f, 0f);
            if (!bound) begin(placed, lighting);
            else glUniformMatrix4fv(vp, 1, false, placed, 0);
            bound = true;
            prop.draw();
        }
        if (hero.cupVisible) {
            siteTransform(scene, hero.cupX, hero.cupY, hero.cupZ, hero.cupHeading);
            Matrix.rotateM(placed, 0, (float) Math.toDegrees(hero.cupTilt), 1f, 0f, 0f);
            if (!bound) begin(placed, lighting);
            else glUniformMatrix4fv(vp, 1, false, placed, 0);
            dailyCup.draw();
            bound = true;
        }
        if (bound) end();
    }

    private void siteTransform(Scene scene, float x, float y, float z, float heading) {
        Matrix.translateM(placed, 0, scene.vp, 0, x, y, z);
        Matrix.rotateM(placed, 0, (float) -Math.toDegrees(heading), 0f, 1f, 0f);
    }

    private static void buildCoffeeCounter(Geometry g) {
        g.box(-.59f, .014f, -1.01f, .59f, .080f, -.53f, 0x2c3333);
        g.box(-.57f, .080f, -.998f, .57f, 1.004f, -.55f, 0x445454);
        g.box(-.61f, 1.004f, -1.03f, .61f, 1.035f, -.435f, 0xc29b74);
        for (int i = 0; i < 10; i++) {
            float x = -.536f + .108f * i;
            g.box(x, .102f, -.554f, x + .100f, .977f, -.542f, i % 3 == 0 ? 0x51716d : 0x4a6663);
        }
        g.box(-.50f, 1.036f, -1.015f, .085f, 1.660f, -.684f, 0x313536);
        g.box(-.471f, 1.445f, -.685f, .063f, 1.625f, -.670f, 0xcbd0cb);
        g.box(-.418f, 1.489f, -.670f, -.154f, 1.580f, -.668f, 0x293b40);
        g.box(-.403f, 1.536f, -.668f, -.170f, 1.557f, -.666f, 0x9dd0b7);
        g.box(-.122f, 1.499f, -.671f, -.075f, 1.569f, -.662f, 0xcb754e);
        g.box(-.434f, 1.040f, -.695f, .026f, 1.075f, -.548f, 0x7e8d8c);
        g.box(-.290f, 1.307f, -.691f, -.156f, 1.446f, -.610f, 0x202724);
        g.box(.145f, 1.038f, -.797f, .514f, 1.060f, -.613f, 0x555754);
        g.box(.196f, 1.064f, -.760f, .465f, 1.176f, -.649f, 0xeee3cd);
        g.box(-.57f, 1.661f, -1.01f, .57f, 1.938f, -.925f, 0x355b53);
        g.box(-.19f, 1.718f, -.925f, .16f, 1.735f, -.919f, 0xf5e5c8);
        g.box(-.15f, 1.744f, -.925f, .087f, 1.854f, -.917f, 0xf5e5c8);
        g.box(.084f, 1.810f, -.925f, .146f, 1.835f, -.916f, 0xf5e5c8);
        g.box(.126f, 1.768f, -.925f, .146f, 1.832f, -.916f, 0xf5e5c8);
    }

    private static void buildResidentBench(Geometry g) {
        for (float side : new float[]{-.73f, .73f}) {
            g.box(side - .055f, .016f, .321f, side + .055f, .399f, .398f, 0x353e3c);
            g.box(side - .056f, .016f, .649f, side + .056f, .831f, .723f, 0x394241);
            g.box(side - .062f, .355f, .228f, side + .062f, .394f, .710f, 0x424c47);
        }
        for (int i = 0; i < 5; i++) {
            float z = .163f + i * .095f;
            g.box(-.92f, .392f, z, .92f, .435f, z + .088f, i % 2 == 0 ? 0xae8053 : 0xbe9065);
        }
        for (int i = 0; i < 3; i++) {
            float y = .526f + i * .103f;
            g.box(-.92f, y, .621f + i * .014f, .92f, y + .083f, .663f + i * .014f, 0xb78558);
        }
    }

    private static void buildDirectionSign(Geometry g) {
        g.box(-.118f, .010f, -1.067f, .118f, .059f, -.869f, 0x667273);
        g.box(-.054f, .059f, -1.009f, .054f, 1.765f, -.922f, 0x53716f);
        for (int i = 0; i < 3; i++) {
            float y = 1.173f + i * .188f, arrow = i == 1 ? -1f : 1f;
            g.box(-.536f, y, -1.064f, .536f, y + .165f, -.875f, i == 2 ? 0x427e79 : 0x295651);
            g.box(-.412f * arrow - .087f, y + .067f, -.875f, -.412f * arrow + .087f, y + .089f, -.867f, 0xffefd6);
            float tip = -.261f * arrow, edge = -.351f * arrow;
            g.triangle(new Point(edge, y + .033f, -.865f), new Point(tip, y + .078f, -.865f),
                    new Point(edge, y + .124f, -.865f), 0xffefd6, 0);
            g.box(-.14f, y + .068f, -.875f, .16f, y + .091f, -.867f, 0xe2dfc7);
        }
    }

    private void begin(float[] viewProjection, float[] lighting) {
        glUseProgram(program);
        glUniformMatrix4fv(vp, 1, false, viewProjection, 0);
        glUniform1f(daylight, Math.max(.36f, 1f - .68f * lighting[0]));
        glUniform1f(opacity, 1f);
        if (vertexArray != 0) GLES30.glBindVertexArray(vertexArray);
        else attributes();
    }

    private void end() {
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
        denis.draw(scene, eyeX, eyeY, eyeZ, lighting);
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
            // The street-level facades extend at most three metres from their story markers.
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
        // The low scrap under the pelvis leaves room to tuck both boots inside.
        g.box(-.074f, .893f, -.084f, .003f, .902f, -.018f, 0x71675D);
        g.box(-.16f, .899f, -.054f, -.097f, .910f, -.040f, 0xA38769);
        g.box(.091f, .901f, -.125f, .109f, .917f, -.080f, 0xC5B49B);
    }

    private static void buildCigarette(Geometry geometry) {
        float end = SeryogaStaging.CIGARETTE_LENGTH;
        geometry.disk(0f, .0064f, 0xB98C59);
        geometry.ring(0f, .0064f, .028f, .0064f, 0xC89661);
        geometry.ring(.028f, .0064f, end - .009f, .0064f, 0xE6E1D3);
        geometry.ring(end - .009f, .0064f, end, .0054f, 0x514843);
        geometry.disk(end, .0054f, 0x423A35);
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
        g.ring(0f, .173f, .451f, .226f, 0x557984);
        g.ring(.451f, .226f, .470f, .238f, 0xA1B0A3);
        g.ring(.470f, .238f, .449f, .217f, 0xA1B0A3);
        g.ring(.449f, .217f, .403f, .195f, 0x3E6067);
        g.disk(.391f, .196f, 0x719EA6);
        for (int i = 0; i < 10; i++) {
            double a = Math.PI * i / 10, b = Math.PI * (i + 1) / 10;
            Point outerA = handle(a, .014f, -.010f), outerB = handle(b, .014f, -.010f);
            Point innerA = handle(a, -.014f, -.010f), innerB = handle(b, -.014f, -.010f);
            Point frontA = handle(a, .014f, .010f), frontB = handle(b, .014f, .010f);
            Point frontInnerA = handle(a, -.014f, .010f), frontInnerB = handle(b, -.014f, .010f);
            int finish = i >= 3 && i <= 6 ? 0x344C4D : 0xA1B0A3;
            g.quad(outerA, innerA, innerB, outerB, finish);
            g.quad(outerA, outerB, frontB, frontA, finish);
            g.quad(frontA, frontB, frontInnerB, frontInnerA, finish);
            g.quad(innerA, frontInnerA, frontInnerB, innerB, finish);
        }
    }

    private static Point handle(double angle, float width, float z) {
        return new Point((.233f + width) * (float) Math.cos(angle),
                .398f + (.295f + width) * (float) Math.sin(angle), z);
    }

    private static void buildSnake(Geometry g) {
        // The parked coil follows the same centre line used by the animated pour.
        float[][] sections = {
                {-5.51f, .148f, -1.09f, .10f}, {-4.98f, .250f, -.70f, .20f},
                {-4.47f, .313f, -.05f, .30f}, {-3.71f, .377f, .55f, .38f},
                {-2.71f, .440f, .70f, .48f}, {-1.74f, .478f, .30f, .60f},
                {-.91f, .567f, -.37f, .65f}, {.17f, .694f, -.76f, .69f},
                {1.28f, .770f, -.74f, .70f}, {2.16f, .885f, -.32f, .65f}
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
        g.ellipsoid(2.68f, 1.075f, -.05f, .79f, .55f, .56f, 0x5D8068, 0);
        g.ellipsoid(3.16f, .740f, .08f, .60f, .18f, .39f, 0xC9B777, 0);
        g.ellipsoid(3.15f, .936f, .07f, .61f, .29f, .42f, 0x88A479, 0);
        for (int side : new int[] {-1, 1}) {
            float z = side * .407f;
            g.ellipsoid(2.82f, 1.28f, z, .198f, .168f, .095f, 0xE2CC75, 0);
            g.ellipsoid(2.90f, 1.29f, z + side * .054f, .058f, .115f, .032f, 0x223429, 0);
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
        ByteBuffer vertices = ByteBuffer.allocateDirect(4096 * STRIDE).order(ByteOrder.nativeOrder());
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

        void wisp() {
            Point center = new Point(0f, 0f, 0f);
            for (int i = 0; i < 8; i++) {
                double a = Math.PI * i / 4, b = Math.PI * (i + 1) / 4;
                wispVertex(center, 255);
                wispVertex(new Point((float) Math.cos(a), (float) Math.sin(a), 0f), 0);
                wispVertex(new Point((float) Math.cos(b), (float) Math.sin(b), 0f), 0);
            }
        }

        private void wispVertex(Point point, int alpha) {
            vertex(point, (byte) 0xC7, (byte) 0xC5, (byte) 0xBD, (byte) alpha);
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
            if (vertices.remaining() < STRIDE) {
                ByteBuffer larger = ByteBuffer.allocateDirect(vertices.capacity() * 2).order(vertices.order());
                vertices.flip();
                larger.put(vertices);
                vertices = larger;
            }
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
