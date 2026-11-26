import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.HashMap;

/** Preserve every triangle, vertex attribute and culling bound while sharing exact vertices. */
public class PackMeshes {
    private static final int STRIDE = 24;
    private static final int MAX_VERTICES = 65535;

    private static void number(ByteArrayOutputStream out, int value) {
        for (int byteIndex = 0; byteIndex < 4; byteIndex++) out.write(value >>> (byteIndex * 8));
    }

    private static void pack(Path file, Path destination) throws IOException {
        byte[] source = Files.readAllBytes(file);
        ByteBuffer input = ByteBuffer.wrap(source).order(ByteOrder.LITTLE_ENDIAN);
        int batches = input.getInt();
        int drawCalls = 0, totalIndices = 0, totalUnique = 0;
        ByteArrayOutputStream body = new ByteArrayOutputStream();
        for (int batch = 0; batch < batches; batch++) {
            byte[] bounds = new byte[24];
            input.get(bounds);
            int vertices = input.getInt();
            if (vertices <= 0 || vertices % 3 != 0 || vertices > input.remaining() / STRIDE)
                throw new IOException("Invalid triangle count in " + file);
            int end = input.position() + vertices * STRIDE;
            while (input.position() < end) {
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
        System.out.printf("%s: %d corners -> %d unique vertices (%d batches)%n",
                          file.getFileName(), totalIndices, totalUnique, drawCalls);
    }

    public static void main(String[] args) throws IOException {
        Path src = Path.of(args[0]), out = Path.of(args[1]);
        Files.createDirectories(out);
        for (String name : new String[]{"world", "grass", "hero", "hero-lod"}) {
            Path file = src.resolve(name+".bin");
            Path packed = out.resolve(name+".pmesh");
            pack(file, packed);
        }
    }
}
