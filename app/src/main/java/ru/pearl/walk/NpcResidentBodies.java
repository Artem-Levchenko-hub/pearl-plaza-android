package ru.pearl.walk;

import java.io.DataInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.util.zip.GZIPInputStream;

/** Clothed resident meshes and their two strongest joint influences per vertex. */
final class NpcResidentBodies {
    static final String MESH = "resident-bodies.npb", ATLAS = "resident-bodies.webp";
    static final int STRIDE = 24, COUNT = NpcResidentFaces.COUNT;
    private static final int PACKED_STRIDE = 16, MAX_VERTICES = 16000, MAX_INDICES = 45000;

    final ByteBuffer vertices, indices;
    final int[] vertexOffsets = new int[COUNT], indexOffsets = new int[COUNT], counts = new int[COUNT];

    private NpcResidentBodies(byte[][] packed, byte[][] triangles) {
        int vertexSize = 0, indexSize = 0;
        for (int i = 0; i < COUNT; i++) {
            vertexOffsets[i] = vertexSize;
            indexOffsets[i] = indexSize;
            counts[i] = triangles[i].length / Short.BYTES;
            vertexSize += packed[i].length / PACKED_STRIDE * STRIDE;
            indexSize += triangles[i].length;
        }
        vertices = ByteBuffer.allocateDirect(vertexSize).order(ByteOrder.LITTLE_ENDIAN);
        indices = ByteBuffer.allocateDirect(indexSize);
        for (int i = 0; i < COUNT; i++) {
            ByteBuffer source = ByteBuffer.wrap(packed[i]).order(ByteOrder.LITTLE_ENDIAN);
            while (source.hasRemaining()) {
                for (int axis = 0; axis < 3; axis++) vertices.putFloat(source.getShort() / 10000f);
                vertices.putInt(source.getInt());   // normal and primary joint
                vertices.putInt(source.getInt());   // UV and material
                vertices.putShort(source.getShort()).putShort((short) 0);  // secondary joint and weight
            }
            indices.put(triangles[i]);
        }
        vertices.flip();
        indices.flip();
    }

    static NpcResidentBodies read(InputStream source) throws IOException {
        try (InputStream raw = source; DataInputStream input = new DataInputStream(new GZIPInputStream(raw))) {
            if (input.readInt() != 0x4e504231 || Short.reverseBytes(input.readShort()) != COUNT)
                throw new IOException("Unexpected resident body header");
            byte[][] packed = new byte[COUNT][], triangles = new byte[COUNT][];
            for (int i = 0; i < COUNT; i++) {
                int vertices = Integer.reverseBytes(input.readInt()), indices = Integer.reverseBytes(input.readInt());
                if (vertices <= 0 || vertices > MAX_VERTICES || indices <= 0 || indices > MAX_INDICES
                        || indices % 3 != 0)
                    throw new IOException("Invalid resident body size");
                input.readFully(packed[i] = new byte[vertices * PACKED_STRIDE]);
                input.readFully(triangles[i] = new byte[indices * Short.BYTES]);
                validate(packed[i], triangles[i], vertices);
            }
            if (input.read() != -1) throw new IOException("Extra resident body mesh data");
            return new NpcResidentBodies(packed, triangles);
        }
    }

    private static void validate(byte[] packed, byte[] triangles, int vertices) throws IOException {
        for (int i = 0; i < packed.length; i += PACKED_STRIDE) {
            int material = packed[i + 13] & 0xff;
            if ((packed[i + 9] & 0xff) > 11 || (packed[i + 14] & 0xff) > 11
                    || (packed[i + 15] & 0xff) > 128 || material != 7 && material != 11 && material != 12)
                throw new IOException("Invalid resident joint or material");
        }
        ByteBuffer index = ByteBuffer.wrap(triangles).order(ByteOrder.LITTLE_ENDIAN);
        while (index.hasRemaining()) {
            if ((index.getShort() & 0xffff) >= vertices) throw new IOException("Invalid resident body index");
        }
    }
}
