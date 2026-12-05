package ru.pearl.walk;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.nio.BufferUnderflowException;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.util.Arrays;

/** One authored camera, cast and props sequence from the packaged PCS1 assets. */
final class BirthdayStageData {
    static final int WORLD = 1, CUTOUT = 2, HARD_CUT = 4;
    static final int VLAD_GUEST_MODEL = 4, LIZA_MODEL = 5;
    static final int DOG_BRACE = 4;
    static final int MAX_STATIC_PROPS = 128, MAX_FRAME_PROPS = 256, MAX_MESHES = 32;
    private static final int MAX_NPCS = 16, MAX_DOGS = 4;
    private static final int MAX_BYTES = 24 * 1024 * 1024;
    private static final int MAGIC = 0x31534350; // PCS1, little endian
    private static final int[] NPC_ROTATIONS = {3, 6, 8, 10, 12, 14, 16, 18, 20, 22, 24, 26, 30};

    static final class Npc {
        int model, id;
        final float[] palette = new float[12], pose = new float[32], extra = new float[5];
    }

    static final class Hero {
        boolean present, pocket;
        final float[] base = new float[7], rig = new float[32], hands = new float[8];
    }

    static final class Dog {
        int clip;
        final float[] pose = new float[8];
    }

    static final class Prop {
        static final int PLAIN = 0, SIGN = 1, SHADOW = 2, SMOKE = 3, EAR = 4;
        int kind, material;
        final float[] affine = new float[12], rgba = new float[4], inkRect = new float[4];
        float shine, glow;
    }

    static final class Frame {
        final float[] camera = new float[10], lighting = new float[4], cutout = new float[6];
        final Hero hero = new Hero();
        final Npc[] npcs = new Npc[MAX_NPCS];
        final Dog[] dogs = new Dog[MAX_DOGS];
        final Prop[] props = new Prop[MAX_FRAME_PROPS];
        int flags, npcCount, dogCount, propCount;

        Frame() {
            for (int i = 0; i < npcs.length; i++) npcs[i] = new Npc();
            for (int i = 0; i < dogs.length; i++) dogs[i] = new Dog();
            for (int i = 0; i < props.length; i++) props[i] = new Prop();
        }
    }

    final Prop[] staticProps;
    final int hz, frameCount;
    private final ByteBuffer wire;
    private final int[] offsets;
    private final Frame result = new Frame();
    private Frame first = new Frame(), second = new Frame();
    private int firstIndex = -1, secondIndex = -1;

    /** Closes the source after loading and checking this one sequence. */
    static BirthdayStageData read(InputStream source) throws IOException {
        try (InputStream input = source) {
            ByteArrayOutputStream bytes = new ByteArrayOutputStream(16 * 1024);
            byte[] block = new byte[16384];
            int length;
            while ((length = input.read(block)) != -1) {
                if (length > MAX_BYTES - bytes.size()) throw invalid("file too large");
                bytes.write(block, 0, length);
            }
            return new BirthdayStageData(ByteBuffer.wrap(bytes.toByteArray()).order(ByteOrder.LITTLE_ENDIAN));
        } catch (BufferUnderflowException truncated) {
            throw new IOException("Truncated PCS1 sequence", truncated);
        }
    }

    private BirthdayStageData(ByteBuffer wire) throws IOException {
        this.wire = wire;
        if (wire.getInt() != MAGIC) throw invalid("header");
        hz = readInt(wire, 1, 120, "frame rate", true);
        frameCount = readInt(wire, 1, 24000, "frame count", true);
        staticProps = new Prop[readInt(wire, 0, MAX_STATIC_PROPS, "static prop count", true)];
        for (int i = 0; i < staticProps.length; i++) {
            staticProps[i] = new Prop();
            readProp(wire, staticProps[i], true);
        }
        offsets = new int[frameCount];
        for (int i = 0; i < frameCount; i++) {
            offsets[i] = wire.position();
            readFrame(wire, first, true);
        }
        if (wire.hasRemaining()) throw invalid("trailing data");
    }

    float duration() { return (frameCount - 1) / (float) hz; }

    /** Samples without allocating on the render thread. The result is reused on the next call. */
    Frame sample(float seconds) {
        float position = Float.isNaN(seconds) ? 0f : Math.max(0f, Math.min(frameCount - 1f, seconds * hz));
        int left = (int) position;
        if (firstIndex != left) {
            if (secondIndex == left) {
                Frame previous = first;
                first = second;
                second = previous;
                secondIndex = firstIndex;
            } else {
                decode(left, first);
            }
            firstIndex = left;
        }
        float t = position - left;
        Frame next = first;
        if (t > 0f) {
            if (secondIndex != left + 1) {
                decode(left + 1, second);
                secondIndex = left + 1;
            }
            if ((second.flags & HARD_CUT) == 0 && ((first.flags ^ second.flags) & (WORLD | CUTOUT)) == 0) {
                next = second;
            } else {
                t = 0f;
            }
        }
        blend(first, next, t, result);
        return result;
    }

    private void decode(int index, Frame frame) {
        wire.position(offsets[index]);
        try {
            readFrame(wire, frame, false);
        } catch (IOException impossibleAfterValidation) {
            throw new IllegalStateException(impossibleAfterValidation);
        }
    }

    private static void readFrame(ByteBuffer data, Frame frame, boolean check) throws IOException {
        readFloats(data, frame.camera, check);
        readFloats(data, frame.lighting, check);
        readFloats(data, frame.cutout, check);
        frame.flags = readInt(data, 0, WORLD | CUTOUT | HARD_CUT, "frame flags", check);
        if (check) {
            float[] camera = frame.camera;
            float dx = camera[0] - camera[3], dy = camera[1] - camera[4], dz = camera[2] - camera[5];
            if (camera[6] <= 0f || camera[6] >= 179f || camera[8] <= 0f || camera[9] <= camera[8]
                    || dx * dx + dy * dy + dz * dz < 1e-8f) throw invalid("camera");
            if ((frame.flags & CUTOUT) != 0)
                for (int axis = 0; axis < 3; axis++)
                    if (frame.cutout[axis] > frame.cutout[axis + 3]) throw invalid("cutout");
        }
        frame.npcCount = readInt(data, 0, MAX_NPCS, "NPC count", check);
        for (int i = 0; i < frame.npcCount; i++) {
            Npc npc = frame.npcs[i];
            npc.model = readInt(data, 0, LIZA_MODEL, "NPC model", check);
            npc.id = readInt(data, 0, Integer.MAX_VALUE, "cast ID", check);
            if (check)
                for (int earlier = 0; earlier < i; earlier++)
                    if (frame.npcs[earlier].id == npc.id) throw invalid("repeated cast ID");
            readFloats(data, npc.palette, check);
            readFloats(data, npc.pose, check);
            readFloats(data, npc.extra, check);
        }
        Hero hero = frame.hero;
        hero.present = readInt(data, 0, 1, "hero presence", check) != 0;
        hero.pocket = false;
        if (hero.present) {
            readFloats(data, hero.base, check);
            readFloats(data, hero.rig, check);
            readFloats(data, hero.hands, check);
            hero.pocket = readInt(data, 0, 1, "hero pocket", check) != 0;
        }
        frame.dogCount = readInt(data, 0, MAX_DOGS, "dog count", check);
        for (int i = 0; i < frame.dogCount; i++) {
            Dog dog = frame.dogs[i];
            dog.clip = readInt(data, 0, DOG_BRACE, "dog animation", check);
            readFloats(data, dog.pose, check);
        }
        frame.propCount = readInt(data, 0, MAX_FRAME_PROPS, "frame prop count", check);
        for (int i = 0; i < frame.propCount; i++) readProp(data, frame.props[i], check);
    }

    private static void readProp(ByteBuffer data, Prop prop, boolean check) throws IOException {
        prop.kind = readInt(data, 0, MAX_MESHES - 1, "prop mesh", check);
        prop.material = readInt(data, Prop.PLAIN, Prop.EAR, "prop material", check);
        readFloats(data, prop.affine, check);
        readFloats(data, prop.rgba, check);
        prop.shine = readFloat(data, check);
        prop.glow = readFloat(data, check);
        readFloats(data, prop.inkRect, check);
    }

    private static int readInt(ByteBuffer data, int minimum, int maximum, String name, boolean check) throws IOException {
        int value = data.getInt();
        if (check && (value < minimum || value > maximum)) throw invalid(name);
        return value;
    }

    private static float readFloat(ByteBuffer data, boolean check) throws IOException {
        float value = data.getFloat();
        if (check && !Float.isFinite(value)) throw invalid("non-finite value");
        return value;
    }

    private static void readFloats(ByteBuffer data, float[] target, boolean check) throws IOException {
        for (int i = 0; i < target.length; i++) target[i] = readFloat(data, check);
    }

    private static IOException invalid(String field) { return new IOException("Invalid PCS1 " + field); }

    private static void blend(Frame a, Frame b, float t, Frame out) {
        out.flags = a.flags;
        mix(a.camera, b.camera, t, out.camera);
        out.camera[7] = angle(a.camera[7], b.camera[7], t);
        mix(a.lighting, b.lighting, t, out.lighting);
        mix(a.cutout, b.cutout, t, out.cutout);
        out.npcCount = a.npcCount;
        for (int i = 0; i < a.npcCount; i++) {
            Npc npc = a.npcs[i], match = npc, dst = out.npcs[i];
            if (t > 0f)
                for (int j = 0; j < b.npcCount; j++)
                    if (b.npcs[j].id == npc.id && b.npcs[j].model == npc.model) {
                        match = b.npcs[j];
                        break;
                    }
            dst.id = npc.id;
            dst.model = npc.model;
            mix(npc.palette, match.palette, t, dst.palette);
            mix(npc.pose, match.pose, t, dst.pose);
            if (npc != match)
                for (int index : NPC_ROTATIONS) normalizePair(dst.pose, npc.pose, match.pose, index, t);
            mix(npc.extra, match.extra, t, dst.extra);
            dst.extra[1] = angle(npc.extra[1], match.extra[1], t);
            dst.extra[2] = angle(npc.extra[2], match.extra[2], t);
        }
        out.hero.present = a.hero.present;
        out.hero.pocket = a.hero.pocket;
        if (a.hero.present) {
            Hero match = b.hero.present ? b.hero : a.hero;
            mix(a.hero.base, match.base, t, out.hero.base);
            out.hero.base[3] = angle(a.hero.base[3], match.base[3], t);
            out.hero.base[4] = angle(a.hero.base[4], match.base[4], t);
            mix(a.hero.rig, match.rig, t, out.hero.rig);
            mix(a.hero.hands, match.hands, t, out.hero.hands);
        }
        out.dogCount = a.dogCount;
        for (int i = 0; i < a.dogCount; i++) {
            Dog dog = a.dogs[i], dst = out.dogs[i];
            Dog match = i < b.dogCount && b.dogs[i].clip == dog.clip ? b.dogs[i] : dog;
            dst.clip = dog.clip;
            mix(dog.pose, match.pose, t, dst.pose);
            dst.pose[3] = angle(dog.pose[3], match.pose[3], t);
            dst.pose[6] = angle(dog.pose[6], match.pose[6], t);
            dst.pose[7] = angle(dog.pose[7], match.pose[7], t);
        }
        out.propCount = a.propCount;
        for (int i = 0; i < a.propCount; i++) {
            Prop prop = a.props[i], dst = out.props[i];
            Prop match = t > 0f && a.propCount == b.propCount && sameProp(prop, b.props[i]) ? b.props[i] : prop;
            dst.kind = prop.kind;
            dst.material = prop.material;
            mix(prop.affine, match.affine, t, dst.affine);
            mix(prop.rgba, match.rgba, t, dst.rgba);
            dst.shine = mix(prop.shine, match.shine, t);
            dst.glow = mix(prop.glow, match.glow, t);
            System.arraycopy(prop.inkRect, 0, dst.inkRect, 0, prop.inkRect.length);
        }
    }

    private static boolean sameProp(Prop a, Prop b) {
        if (a.kind != b.kind || a.material != b.material || !Arrays.equals(a.inkRect, b.inkRect)) return false;
        float dx = a.affine[3] - b.affine[3], dy = a.affine[7] - b.affine[7], dz = a.affine[11] - b.affine[11];
        return dx * dx + dy * dy + dz * dz <= 2.25f;
    }

    private static void normalizePair(float[] out, float[] a, float[] b, int i, float t) {
        float length = (float) Math.hypot(out[i], out[i + 1]);
        if (length > .01f) {
            out[i] /= length;
            out[i + 1] /= length;
        } else {
            float[] source = t < .5f ? a : b;
            out[i] = source[i];
            out[i + 1] = source[i + 1];
        }
    }

    private static void mix(float[] a, float[] b, float t, float[] out) {
        if (a == b || t == 0f) {
            System.arraycopy(a, 0, out, 0, a.length);
            return;
        }
        for (int i = 0; i < a.length; i++) out[i] = mix(a[i], b[i], t);
    }

    private static float mix(float a, float b, float t) { return a + (b - a) * t; }
    private static float angle(float a, float b, float t) {
        return a == b || t == 0f ? a : a + (float) Math.IEEEremainder(b - a, 2 * Math.PI) * t;
    }
}
