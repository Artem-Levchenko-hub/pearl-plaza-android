import java.io.ByteArrayOutputStream;
import java.io.DataOutputStream;
import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.HashMap;
import java.util.ArrayList;
import java.util.List;

/** Preserve every triangle, vertex attribute and culling bound while sharing exact vertices. */
public class PackMeshes {
    private static final int STRIDE = 24;
    private static final int MAX_VERTICES = 65535;

    private static void number(ByteArrayOutputStream out, int value) {
        for (int byteIndex = 0; byteIndex < 4; byteIndex++) out.write(value >>> (byteIndex * 8));
    }

    private static void pack(Path file, Path destination, Path visibilityFile) throws IOException {
        byte[] source = Files.readAllBytes(file);
        ByteBuffer input = ByteBuffer.wrap(source).order(ByteOrder.LITTLE_ENDIAN);
        int batches = input.getInt();
        int drawCalls = 0, totalIndices = 0, totalUnique = 0;
        ByteArrayOutputStream body = new ByteArrayOutputStream();
        List<VisibilityBounds[]> groups = new ArrayList<>();
        for (int batch = 0; batch < batches; batch++) {
            byte[] bounds = new byte[24];
            input.get(bounds);
            int vertices = input.getInt();
            if (vertices <= 0 || vertices % 3 != 0 || vertices > input.remaining() / STRIDE)
                throw new IOException("Invalid triangle count in " + file);
            int end = input.position() + vertices * STRIDE;
            while (input.position() < end) {
                int start = input.position();
                HashMap<ByteBuffer,Integer> ids = new HashMap<>();
                ByteArrayOutputStream data = new ByteArrayOutputStream();
                ByteArrayOutputStream indices = new ByteArrayOutputStream();
                while (input.position() < end && ids.size() <= MAX_VERTICES - 3) {
                    for (int corner = 0; corner < 3; corner++) {
                        int at = input.position();
                        ByteBuffer key = ByteBuffer.wrap(source, at, STRIDE);
                        Integer index = ids.get(key);
                        if (index == null) {
                            index = ids.size();
                            ids.put(key, index);
                            data.write(source, at, STRIDE);
                        }
                        indices.write(index);
                        indices.write(index >>> 8);
                        input.position(at + STRIDE);
                    }
                }
                body.writeBytes(bounds);
                number(body, ids.size());
                number(body, indices.size()/2);
                data.writeTo(body);
                indices.writeTo(body);
                drawCalls++;
                if (visibilityFile != null)
                    groups.add(visibilityRanges(input, start, input.position()));
                totalUnique += ids.size();
                totalIndices += indices.size()/2;
            }
        }
        if (input.hasRemaining()) throw new IOException("Trailing data in " + file);
        ByteArrayOutputStream packed = new ByteArrayOutputStream(body.size()+8);
        packed.writeBytes(new byte[]{'P','M','I','1'});
        number(packed, drawCalls);
        body.writeTo(packed);
        Files.write(destination, packed.toByteArray());
        if (visibilityFile != null) writeVisibility(visibilityFile, groups);
        System.out.printf("%s: %d corners -> %d unique vertices (%d batches)%n",
                          file.getFileName(), totalIndices, totalUnique, drawCalls);
    }

    // The input order is fixed: coplanar overlays must win exactly the same
    // depth ties as before. Partition only consecutive triangles.
    private static final int BLOCK_TRIANGLES = 32;
    private static final class VisibilityBounds {
        final float[] min = {Float.POSITIVE_INFINITY, Float.POSITIVE_INFINITY, Float.POSITIVE_INFINITY};
        final float[] max = {Float.NEGATIVE_INFINITY, Float.NEGATIVE_INFINITY, Float.NEGATIVE_INFINITY};
        int triangles;

        void include(VisibilityBounds other) {
            for (int axis = 0; axis < 3; axis++) {
                min[axis] = Math.min(min[axis], other.min[axis]);
                max[axis] = Math.max(max[axis], other.max[axis]);
            }
            triangles += other.triangles;
        }
        double cost() {
            // Projected ground footprint with a margin for a pedestrian's view.
            // Charge a draw overhead so a compact object stays in one range.
            return (max[0] - min[0] + 115d) * (max[2] - min[2] + 115d) * (triangles + 300d);
        }
    }

    private static VisibilityBounds[] visibilityRanges(ByteBuffer src, int start, int end) {
        int total = (end - start) / (3 * STRIDE);
        if (total < 768) {
            VisibilityBounds range = new VisibilityBounds();
            range.triangles = total;
            return new VisibilityBounds[]{range};
        }
        List<VisibilityBounds> blocks = new ArrayList<>();
        for (int first = start; first < end; first += BLOCK_TRIANGLES * 3 * STRIDE) {
            int stop = Math.min(end, first + BLOCK_TRIANGLES * 3 * STRIDE);
            VisibilityBounds block = new VisibilityBounds();
            block.triangles = (stop - first) / (3 * STRIDE);
            for (int v = first; v < stop; v += STRIDE) {
                int material = Byte.toUnsignedInt(src.get(v + 23));
                // Wind moves grass by 18 mm. The clip-depth bias on road paint
                // can keep it visible about 1.65 m past the 350 m far plane.
                float pad = material == 37 ? 2f : .025f;
                for (int axis = 0; axis < 3; axis++) {
                    float p = src.getFloat(v + axis * 4);
                    block.min[axis] = Math.min(block.min[axis], p - pad);
                    block.max[axis] = Math.max(block.max[axis], p + pad);
                }
            }
            blocks.add(block);
        }
        List<VisibilityBounds> leaves = new ArrayList<>();
        splitVisibility(blocks, 0, blocks.size(), leaves);
        return leaves.toArray(new VisibilityBounds[0]);
    }

    private static void splitVisibility(List<VisibilityBounds> blocks, int first, int end,
                                        List<VisibilityBounds> leaves) {
        VisibilityBounds right = new VisibilityBounds();
        double[] suffixCosts = new double[end - first];
        for (int i = end - 1; i >= first; i--) {
            right.include(blocks.get(i));
            suffixCosts[i - first] = right.cost();
        }
        int best = -1;
        if (right.triangles >= 768) {
            VisibilityBounds left = new VisibilityBounds();
            double threshold = right.cost() * .94;
            for (int cut = first + 1; cut < end; cut++) {
                left.include(blocks.get(cut - 1));
                double cost = left.cost() + suffixCosts[cut - first];
                if (cost < threshold) { threshold = cost; best = cut; }
            }
        }
        if (best < 0) {
            leaves.add(right);
            return;
        }
        splitVisibility(blocks, first, best, leaves);
        splitVisibility(blocks, best, end, leaves);
    }

    private static void writeVisibility(Path path, List<VisibilityBounds[]> groups) throws IOException {
        try (DataOutputStream out = new DataOutputStream(Files.newOutputStream(path))) {
            out.writeInt(0x50565231); // PVR1
            out.writeInt(groups.size());
            for (VisibilityBounds[] ranges : groups) {
                int count = 0;
                for (VisibilityBounds range : ranges) count += range.triangles * 3;
                out.writeInt(count);
                out.writeInt(ranges.length == 1 ? 0 : ranges.length);
                if (ranges.length == 1) continue;
                int end = 0;
                for (VisibilityBounds range : ranges) {
                    end += range.triangles * 3;
                    out.writeInt(end);
                    for (float v : range.min) out.writeFloat(v);
                    for (float v : range.max) out.writeFloat(v);
                }
            }
        }
    }

    public static void main(String[] args) throws IOException {
        Path src = Path.of(args[0]), out = Path.of(args[1]);
        Files.createDirectories(out);
        for (String name : new String[]{"world", "grass", "hero", "hero-lod"}) {
            Path file = src.resolve(name+".bin");
            Path packed = out.resolve(name+".pmesh");
            pack(file, packed, name.equals("world") ? out.resolve("world.visibility") : null);
        }
    }
}
