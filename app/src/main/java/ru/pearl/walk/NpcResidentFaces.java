package ru.pearl.walk;

import java.io.DataInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.util.zip.GZIPInputStream;

/** Resident face meshes, packed offline with a shared material atlas. */
final class NpcResidentFaces {
    static final String MESH = "resident-faces.npf", ATLAS = "resident-faces.webp";
    static final int STRIDE = 20;
    static final int LIZA = NpcSystem.MAX_HUMANS, VLAD = LIZA + 1, COUNT = VLAD + 1;
    private static final int PACKED_STRIDE = 13, MAX_VERTICES = 12000, MAX_INDICES = 50000;

    final ByteBuffer vertices, indices;
    final int[] vertexBytes = new int[COUNT], indexBytes = new int[COUNT], count = new int[COUNT];
    final float[] mouth = new float[COUNT];
    final float[] skin = new float[3 * COUNT];

    private NpcResidentFaces(byte[][] vertices, byte[][] indices, float[] lip, float[] skinTone) {
        int vertexSize = 0, indexSize = 0;
        for (int i = 0; i < COUNT; i++) {
            vertexBytes[i] = vertexSize;
            indexBytes[i] = indexSize;
            count[i] = indices[i].length / Short.BYTES;
            mouth[i] = lip[i];
            vertexSize += vertices[i].length / PACKED_STRIDE * STRIDE;
            indexSize += indices[i].length;
        }
        this.vertices = ByteBuffer.allocateDirect(vertexSize).order(ByteOrder.LITTLE_ENDIAN);
        this.indices = ByteBuffer.allocateDirect(indexSize);
        for (int i = 0; i < COUNT; i++) {
            ByteBuffer packed = ByteBuffer.wrap(vertices[i]).order(ByteOrder.LITTLE_ENDIAN);
            while (packed.hasRemaining()) {
                for (int axis = 0; axis < 3; axis++) this.vertices.putFloat(packed.getShort() / 10000f);
                this.vertices.put(packed.get()).put(packed.get()).put(packed.get()).put((byte) 11);
                this.vertices.putInt(packed.getInt());
            }
            this.indices.put(indices[i]);
        }
        this.vertices.flip();
        this.indices.flip();
        System.arraycopy(skinTone, 0, skin, 0, skin.length);
    }

    static NpcResidentFaces read(InputStream source) throws IOException {
        try (InputStream raw = source; DataInputStream input = new DataInputStream(new GZIPInputStream(raw))) {
            if (input.readInt() != 0x4e504633 || Short.reverseBytes(input.readShort()) != COUNT)
                throw new IOException("Unexpected resident face header");
            byte[][] vertices = new byte[COUNT][], indices = new byte[COUNT][];
            float[] mouth = new float[COUNT];
            float[] skin = new float[3 * COUNT];
            for (int i = 0; i < COUNT; i++) {
                int v = Integer.reverseBytes(input.readInt()), n = Integer.reverseBytes(input.readInt());
                mouth[i] = Float.intBitsToFloat(Integer.reverseBytes(input.readInt()));
                if (v <= 0 || v > MAX_VERTICES || n <= 0 || n > MAX_INDICES || n % 3 != 0
                        || !Float.isFinite(mouth[i]) || mouth[i] < 1.49f || mouth[i] > 1.70f)
                    throw new IOException("Invalid resident face dimensions");
                for (int color = 0; color < 3; color++) skin[3 * i + color] = input.readUnsignedByte() / 255f;
                input.readFully(vertices[i] = new byte[v * PACKED_STRIDE]);
                input.readFully(indices[i] = new byte[n * Short.BYTES]);
                ByteBuffer index = ByteBuffer.wrap(indices[i]).order(ByteOrder.LITTLE_ENDIAN);
                while (index.hasRemaining()) {
                    if ((index.getShort() & 0xffff) >= v) throw new IOException("Invalid resident face index");
                }
            }
            if (input.read() != -1) throw new IOException("Extra resident face mesh data");
            return new NpcResidentFaces(vertices, indices, mouth, skin);
        }
    }
}
