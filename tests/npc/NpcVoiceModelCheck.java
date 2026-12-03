package ru.pearl.walk;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.IOException;
import java.io.InterruptedIOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Comparator;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;

/** Exercises the offline installer with hostile paths, a closed gate and the pinned archive. */
public final class NpcVoiceModelCheck {
    private static final String PREFIX = "vosk-model-small-ru-0.22/";

    public static void main(String[] args) throws Exception {
        Path temporary = Files.createTempDirectory("npc-voice-model-check-");
        try {
            byte[] zip = archive(PREFIX + "conf/model.conf", PREFIX + "README");
            NpcVoiceModel.extractModel(new ByteArrayInputStream(zip), temporary.toFile(), () -> true);
            require(Files.size(temporary.resolve("conf/model.conf")) == 32_768, "model file extracted");
            require(!Files.exists(temporary.resolve("README")), "only model folders are extracted");
            try {
                NpcVoiceModel.extractModel(new ByteArrayInputStream(archive(PREFIX + "conf/../../escape")), temporary.toFile(), () -> true);
                throw new AssertionError("Unsafe path accepted");
            } catch (IOException expected) {
                require(!Files.exists(temporary.resolveSibling("escape")), "unsafe path must not write outside the target");
            }
            AtomicInteger checks = new AtomicInteger();
            try {
                NpcVoiceModel.extractModel(new ByteArrayInputStream(zip), temporary.toFile(), () -> checks.incrementAndGet() < 4);
                throw new AssertionError("Closed gate did not interrupt extraction");
            } catch (InterruptedIOException expected) {
                require(!Files.exists(temporary.resolve(".ready")), "a canceled install never marks a partial directory ready");
            }
            if (args.length > 0) {
                File official = new File(args[0]);
                NpcVoiceModel.restoreModel(official, temporary.resolve("official").toFile(), () -> true);
                require(Files.size(temporary.resolve("official/am/final.mdl")) == 15_862_383L, "pinned acoustic model");
                require(Files.size(temporary.resolve("official/graph/Gr.fst")) == 32_288_259L, "pinned recognition graph");
            }
            System.out.println("NPC voice archive: allowed paths, traversal, cancellation and pinned archive passed.");
        } finally {
            try (var paths = Files.walk(temporary)) {
                for (Path path : paths.sorted(Comparator.reverseOrder()).toList()) Files.delete(path);
            }
        }
    }

    private static byte[] archive(String... entries) throws IOException {
        ByteArrayOutputStream bytes = new ByteArrayOutputStream();
        try (ZipOutputStream output = new ZipOutputStream(bytes)) {
            for (String entry : entries) {
                output.putNextEntry(new ZipEntry(entry));
                output.write(new byte[32_768]);
                output.closeEntry();
            }
        }
        return bytes.toByteArray();
    }

    private static void require(boolean condition, String description) {
        if (!condition) throw new AssertionError(description);
    }
}
