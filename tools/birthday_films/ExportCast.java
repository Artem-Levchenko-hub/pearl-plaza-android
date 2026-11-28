import java.io.InputStream;
import java.lang.reflect.Constructor;
import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.nio.ByteBuffer;
import java.nio.file.Files;
import java.nio.file.Path;

/** Exports desktop footage inputs from the compiled Android renderer without a GL context. */
public final class ExportCast {
    public static void main(String[] args) throws Exception {
        if (args.length != 2) throw new IllegalArgumentException("ExportCast.java ASSETS OUTPUT");
        Path assets = Path.of(args[0]), output = Path.of(args[1]);
        Files.createDirectories(output);

        Class<?> renderer = Class.forName("ru.pearl.walk.NpcRenderer");
        Class<?> meshClass = Class.forName(renderer.getName() + "$PortraitMesh");
        Method read = meshClass.getDeclaredMethod("read", InputStream.class, boolean.class);
        read.setAccessible(true);
        Object head, body;
        try (InputStream file = Files.newInputStream(assets.resolve("grisha-head.bin"))) {
            head = read.invoke(null, file, false);
        }
        try (InputStream file = Files.newInputStream(assets.resolve("grisha-body.bin"))) {
            body = read.invoke(null, file, true);
        }
        Class<?> buffersClass = Class.forName(renderer.getName() + "$MeshData");
        Constructor<?> build = buffersClass.getDeclaredConstructor(meshClass, meshClass);
        build.setAccessible(true);
        Object buffers = build.newInstance(head, body);
        int human = field(buffersClass, "humanIndices").getInt(buffers);
        int rival = field(buffersClass, "rivalIndices").getInt(buffers);
        int lenses = field(meshClass, "glassIndices").getInt(head);
        int grisha = field(buffersClass, "grishaIndices").getInt(buffers) - lenses;
        Files.write(output.resolve("vertices.bin"), bytes(field(buffersClass, "vertices").get(buffers)));
        Files.write(output.resolve("indices.bin"), bytes(field(buffersClass, "indices").get(buffers)));
        Files.writeString(output.resolve("ranges.txt"),
                human + " 0\n" + rival + " " + 2 * human + "\n" +
                grisha + " " + 2 * (human + rival) + "\n" +
                lenses + " " + 2 * (human + rival + grisha) + "\n");
        Files.writeString(output.resolve("shader.vert"), (String) field(renderer, "VERTEX").get(null));
        Files.writeString(output.resolve("shader.frag"), (String) field(renderer, "FRAGMENT").get(null));
    }

    private static Field field(Class<?> owner, String name) throws ReflectiveOperationException {
        Field field = owner.getDeclaredField(name);
        field.setAccessible(true);
        return field;
    }

    private static byte[] bytes(Object value) {
        ByteBuffer buffer = ((ByteBuffer) value).asReadOnlyBuffer();
        byte[] result = new byte[buffer.remaining()];
        buffer.get(result);
        return result;
    }
}
