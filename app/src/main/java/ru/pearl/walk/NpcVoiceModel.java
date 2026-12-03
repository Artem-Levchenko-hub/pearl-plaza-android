package ru.pearl.walk;

import android.content.Context;
import android.content.res.AssetManager;

import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.InterruptedIOException;
import java.io.OutputStream;
import java.net.URL;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.HashSet;
import java.util.Set;
import java.util.concurrent.TimeUnit;
import java.util.regex.Pattern;
import java.util.zip.ZipEntry;
import java.util.zip.ZipInputStream;

import javax.net.ssl.HttpsURLConnection;

/** Installs the pinned Vosk model in private, non-backed-up storage. */
final class NpcVoiceModel {
    private static final String MODEL = "vosk-model-small-ru-0.22";
    private static final String ARCHIVE = MODEL + ".zip";
    private static final int ARCHIVE_SIZE = 46_236_750;
    private static final String SHA256 = "961d5ff98a17f4aa6de69864d0aa71fa5bac682301d2b5d17a3f24c5c99a46d4";
    private static final String[] SOURCES = {
            "https://alphacephei.com/vosk/models/" + ARCHIVE,
            "https://huggingface.co/rhasspy/vosk-models/resolve/e7ac2109d134b5f2404ba95389b2fb51916d4cab/ru/" + ARCHIVE,
            "https://github.com/BartekReterski/VoskModels/releases/download/v1/" + ARCHIVE
    };
    private static final String[] REQUIRED_FILES = {
            "am/final.mdl", "conf/model.conf", "conf/mfcc.conf",
            "graph/Gr.fst", "graph/HCLr.fst", "graph/disambig_tid.int", "graph/phones/word_boundary.int",
            "ivector/final.dubm", "ivector/final.ie", "ivector/final.mat", "ivector/global_cmvn.stats",
            "ivector/online_cmvn.conf", "ivector/splice.conf"
    };
    private static final int[] REQUIRED_SIZES = {
            15_862_383, 289, 131, 32_288_259, 32_993_810, 25, 2_166, 168_048, 9_927_287, 44_975, 1_077, 95, 35
    };
    private static final int BUFFER_SIZE = 64 * 1024;
    private static final int MAX_UNPACKED = 96 * 1024 * 1024;
    private static final int MAX_ENTRIES = 64;
    private static final int CONNECT_TIMEOUT_MS = 10_000, READ_TIMEOUT_MS = 15_000;
    private static final long DOWNLOAD_LIMIT = TimeUnit.MINUTES.toNanos(5);
    private static final Pattern ENTRY_COMPONENT = Pattern.compile("[A-Za-z0-9_.-]+");
    private static final Object INSTALL_LOCK = new Object();

    interface Gate {
        boolean isOpen();
    }

    private NpcVoiceModel() {}

    static File install(Context context, Gate gate) throws IOException {
        synchronized (INSTALL_LOCK) {
            requireOpen(gate);
            File privateStorage = context.getNoBackupFilesDir();
            if (privateStorage == null) throw new IOException("Voice model storage unavailable");
            File directory = new File(privateStorage, MODEL);
            File ready = new File(directory, ".ready");
            if (!ready.isFile()) {
                byte[] buffer = new byte[BUFFER_SIZE];
                AssetManager assets = context.getAssets();
                String assetPath = "voice/" + MODEL;
                String[] embedded = assets.list(assetPath);
                File downloaded = null;
                if (embedded != null && embedded.length > 0) {
                    copyAssets(assets, assetPath, directory, buffer, gate);
                } else {
                    makeDirectory(privateStorage);
                    downloaded = new File(privateStorage, ARCHIVE);
                    try (FileInputStream cached = verifiedArchive(downloaded, buffer, gate)) {
                        if (cached == null) {
                            download(downloaded, buffer);
                            restoreModel(downloaded, directory, gate);
                        } else extractModel(cached, directory, gate);
                    }
                }
                requireModel(directory);
                requireOpen(gate);
                if (!ready.createNewFile()) throw new IOException("Cannot mark voice model ready");
                if (downloaded != null) downloaded.delete();
            }
            return directory;
        }
    }

    private static void copyAssets(AssetManager assets, String path, File target, byte[] buffer,
                                   Gate gate) throws IOException {
        requireOpen(gate);
        String[] children = assets.list(path);
        if (children == null) throw new IOException("Cannot read voice model assets");
        if (children.length != 0) {
            if (!target.isDirectory() && !target.mkdirs()) {
                throw new IOException("Cannot create voice model directory");
            }
            for (String name : children) {
                copyAssets(assets, path + "/" + name, new File(target, name), buffer, gate);
            }
            return;
        }

        try (InputStream input = assets.open(path, AssetManager.ACCESS_STREAMING);
             FileOutputStream output = new FileOutputStream(target)) {
            int count;
            while ((count = input.read(buffer)) != -1) {
                requireOpen(gate);
                output.write(buffer, 0, count);
            }
        }
    }

    private static void download(File archive, byte[] buffer) throws IOException {
        IOException failure = new IOException("Could not obtain the Russian voice model");
        for (String source : SOURCES) {
            requireOpen(() -> true);
            File pending = File.createTempFile(MODEL, ".part", archive.getParentFile());
            HttpsURLConnection connection = null;
            try {
                long started = System.nanoTime();
                connection = connect(new URL(source));
                int declared = connection.getContentLength();
                if (declared >= 0 && declared != ARCHIVE_SIZE) throw new IOException("Unexpected voice model size");
                MessageDigest digest = sha256();
                try (InputStream input = connection.getInputStream(); FileOutputStream output = new FileOutputStream(pending)) {
                    // Finish caching an initiated transfer across brief proximity changes.
                    long received = copy(input, output, buffer, ARCHIVE_SIZE, digest,
                            () -> System.nanoTime() - started < DOWNLOAD_LIMIT);
                    if (received != ARCHIVE_SIZE || !matches(digest)) throw new IOException("Voice model archive verification failed");
                    output.getFD().sync();
                }
                if (!pending.renameTo(archive)) throw new IOException("Cannot cache verified voice model");
                return;
            } catch (IOException unavailable) {
                if (Thread.currentThread().isInterrupted()) throw unavailable;
                failure.addSuppressed(unavailable);
            } finally {
                if (connection != null) connection.disconnect();
                pending.delete();
            }
        }
        throw failure;
    }

    private static HttpsURLConnection connect(URL url) throws IOException {
        for (int hop = 0; hop <= 5; hop++) {
            requireOpen(() -> true);
            if (!"https".equals(url.getProtocol()) || url.getUserInfo() != null)
                throw new IOException("Invalid voice model URL");
            HttpsURLConnection connection = (HttpsURLConnection) url.openConnection();
            connection.setInstanceFollowRedirects(false);
            connection.setConnectTimeout(CONNECT_TIMEOUT_MS);
            connection.setReadTimeout(READ_TIMEOUT_MS);
            connection.setUseCaches(false);
            connection.setRequestProperty("Accept-Encoding", "identity");
            boolean keep = false;
            try {
                int status = connection.getResponseCode();
                if (status == HttpsURLConnection.HTTP_OK) {
                    keep = true;
                    return connection;
                }
                if (status != 301 && status != 302 && status != 303 && status != 307 && status != 308)
                    throw new IOException("Voice model server HTTP " + status);
                String location = connection.getHeaderField("Location");
                if (location == null) throw new IOException("Missing voice model redirect");
                url = new URL(url, location);
            } finally {
                if (!keep) connection.disconnect();
            }
        }
        throw new IOException("Too many voice model redirects");
    }

    static void restoreModel(File archive, File target, Gate gate) throws IOException {
        try (FileInputStream input = verifiedArchive(archive, new byte[BUFFER_SIZE], gate)) {
            if (input == null) throw new IOException("Voice model archive verification failed");
            extractModel(input, target, gate);
        }
        requireModel(target);
    }

    private static FileInputStream verifiedArchive(File archive, byte[] buffer, Gate gate) throws IOException {
        requireOpen(gate);
        if (!archive.isFile() || archive.length() != ARCHIVE_SIZE) return null;
        FileInputStream input = new FileInputStream(archive);
        boolean verified = false;
        try {
            MessageDigest digest = sha256();
            if (copy(input, null, buffer, ARCHIVE_SIZE, digest, gate) != ARCHIVE_SIZE || !matches(digest)) return null;
            input.getChannel().position(0);
            verified = true;
            return input;
        } finally {
            if (!verified) input.close();
        }
    }

    static void extractModel(InputStream source, File target, Gate gate) throws IOException {
        requireOpen(gate);
        makeDirectory(target);
        String root = target.getCanonicalPath() + File.separator;
        byte[] buffer = new byte[BUFFER_SIZE];
        Set<String> written = new HashSet<>();
        long available = MAX_UNPACKED;
        try (ZipInputStream zip = new ZipInputStream(source)) {
            int entries = 0;
            for (ZipEntry entry; (entry = zip.getNextEntry()) != null; zip.closeEntry()) {
                requireOpen(gate);
                if (++entries > MAX_ENTRIES) throw new IOException("Too many voice model entries");
                String relative = modelPath(entry);
                if (relative == null || entry.isDirectory()) {
                    available -= copy(zip, null, buffer, available, null, gate);
                    continue;
                }
                if (!written.add(relative)) throw new IOException("Duplicate voice model file");
                File output = new File(target, relative).getCanonicalFile();
                if (!output.getPath().startsWith(root)) throw new IOException("Unsafe voice model file");
                makeDirectory(output.getParentFile());
                try (FileOutputStream file = new FileOutputStream(output)) {
                    available -= copy(zip, file, buffer, available, null, gate);
                }
            }
        }
        requireOpen(gate);
    }

    private static String modelPath(ZipEntry entry) throws IOException {
        String name = entry.getName();
        if (!name.startsWith(MODEL + "/") || name.length() > 160) throw new IOException("Invalid voice model path");
        String relative = name.substring(MODEL.length() + 1);
        if (relative.isEmpty() && entry.isDirectory()) return null;
        if (entry.isDirectory()) relative = relative.substring(0, relative.length() - 1);
        String[] parts = relative.split("/", -1);
        for (String part : parts) {
            if (!ENTRY_COMPONENT.matcher(part).matches() || part.equals(".") || part.equals(".."))
                throw new IOException("Unsafe voice model path");
        }
        switch (parts[0]) {
            case "am": case "conf": case "graph": case "ivector":
                if (parts.length < 2 && !entry.isDirectory()) throw new IOException("Invalid voice model file");
                return relative;
            default: return null;
        }
    }

    private static long copy(InputStream input, OutputStream output, byte[] buffer, long budget,
                             MessageDigest digest, Gate gate) throws IOException {
        long done = 0;
        for (;;) {
            requireOpen(gate);
            int count = input.read(buffer, 0, (int) Math.min(buffer.length, budget - done + 1));
            if (count == -1) return done;
            if (count > budget - done) throw new IOException("Voice model exceeds its size limit");
            requireOpen(gate);
            if (digest != null) digest.update(buffer, 0, count);
            if (output != null) output.write(buffer, 0, count);
            done += count;
        }
    }

    private static MessageDigest sha256() {
        try {
            return MessageDigest.getInstance("SHA-256");
        } catch (NoSuchAlgorithmException unavailable) {
            throw new AssertionError(unavailable);
        }
    }

    private static boolean matches(MessageDigest digest) {
        byte[] hash = digest.digest();
        for (int i = 0; i < hash.length; i++) {
            int high = Character.digit(SHA256.charAt(i * 2), 16), low = Character.digit(SHA256.charAt(i * 2 + 1), 16);
            if ((hash[i] & 255) != (high << 4 | low)) return false;
        }
        return true;
    }

    private static void requireModel(File directory) throws IOException {
        for (int i = 0; i < REQUIRED_FILES.length; i++) {
            File file = new File(directory, REQUIRED_FILES[i]);
            if (!file.isFile() || file.length() != REQUIRED_SIZES[i]) throw new IOException("Incomplete voice model");
        }
    }

    private static void makeDirectory(File directory) throws IOException {
        if (!directory.isDirectory() && !directory.mkdirs()) throw new IOException("Cannot create voice model directory");
    }

    private static void requireOpen(Gate gate) throws InterruptedIOException {
        if (Thread.currentThread().isInterrupted() || !gate.isOpen()) throw new InterruptedIOException();
    }
}
