package ru.pearl.walk;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.ByteArrayInputStream;
import java.io.File;
import java.io.IOException;
import java.io.InputStream;
import java.net.HttpURLConnection;
import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayDeque;
import java.util.Arrays;
import java.util.HashMap;
import java.util.Map;
import java.util.Queue;
import java.util.stream.Stream;

/** Exercises the release updater using HTTPS-shaped responses and real temporary files. */
public final class AndroidReleaseCheck {
    private static final String SITE = "https://github.com/Artem-Levchenko-hub/pearl-plaza-android";
    private static final URI API = URI.create("https://api.github.com/repos/Artem-Levchenko-hub/pearl-plaza-android/releases?per_page=25");
    private static final URI ASSET = URI.create("https://release-assets.githubusercontent.com/github-production-release-asset/42/example?sp=r&sig=fake");
    private static final byte[] APK = bytes("known verified payload");
    private static final String HASH = "3b35d3915ecfef03b9496f6d9d1ff0f0420a16eb0572fc89ce614e86efa09ffb";

    public static void main(String[] args) throws Exception {
        AndroidRelease update = selectRelease();
        downloadAndVerify(update);
        verifyRawArtifact();
        verifyRawParts();
        System.out.println("Android release lookup, HTTPS redirects, one-file and multipart transfers, SHA-256 and atomic cache publication passed.");
    }

    private static void verifyRawArtifact() throws Exception {
        String commit = "6270e07a0ee98a1f4a21cecfd16e0fd560c2b6c0";
        String file = "Pearl-Plaza-0.7.20-Android.apk";
        URI url = URI.create("https://raw.githubusercontent.com/Artem-Levchenko-hub/pearl-plaza-android/" + commit + "/" + file);
        String marker = "<!-- pearl-android-apk " + commit + " " + APK.length + " " + HASH + " " + file + " -->";
        JSONArray releases = new JSONArray()
                .put(release(40).put("body", "Public download\r\n\r\n" + marker + "\r\n[url](https://elsewhere.invalid/file)"))
                .put(release(41).put("body", marker + "\n" + marker))
                .put(release(42).put("body", marker.replace(commit, "codex/android-updates")))
                .put(release(43).put("body", marker.replace(" " + APK.length + " ", " 104857601 ")))
                .put(release(44).put("body", marker.replace(file, "../" + file)))
                .put(release(45).put("tag_name", "old-draft").put("body", marker));
        byte[] feed = bytes(releases.toString());
        AndroidRelease chosen = AndroidRelease.query(39, new Wire().body(API, 200, feed));
        require(chosen != null && chosen.versionCode == 40 && chosen.apkUri.equals(url)
                && chosen.size == APK.length && chosen.sha256.equals(HASH), "Select only the pinned artifact from our own repo");
        require(AndroidRelease.query(40, new Wire().body(API, 200, feed)) == null, "Never update to the current raw artifact");
        Path directory = Files.createTempDirectory("plaza-raw-check");
        File local = directory.resolve(file).toFile();
        try {
            chosen.downloadTo(local, new Wire().body(url, 200, APK));
            require(chosen.matches(local), "Pin the integrity of the raw update the same way as an attachment");
        } finally {
            Files.deleteIfExists(local.toPath());
            Files.delete(directory);
        }
    }

    private static void verifyRawParts() throws Exception {
        String commit = "6270e07a0ee98a1f4a21cecfd16e0fd560c2b6c0";
        String file = "Pearl-Plaza-0.7.58-Android.apk";
        String base = "https://raw.githubusercontent.com/Artem-Levchenko-hub/pearl-plaza-android/" + commit + "/" + file;
        URI first = URI.create(base + ".part01"), second = URI.create(base + ".part02");
        String marker = "<!-- pearl-android-parts " + commit + " " + APK.length + " " + HASH + " " + file + " 12 -->";
        JSONArray releases = new JSONArray()
                .put(release(78).put("body", marker))
                .put(release(79).put("body", marker + "\n" + marker))
                .put(release(80).put("body", marker.replace(" 12 -->", " -->")))
                .put(release(81).put("body", marker.replace(" 12 -->", " 104857601 -->")))
                .put(release(82).put("body", marker.replace(" 12 -->", " " + APK.length + " -->")))
                .put(release(83).put("body", marker + "\n" + marker.replace("-parts ", "-apk ").replace(" 12 -->", " -->")));
        AndroidRelease chosen = AndroidRelease.query(77, new Wire().body(API, 200, bytes(releases.toString())));
        require(chosen != null && chosen.versionCode == 78 && chosen.size == APK.length,
                "Only a unique, bounded multipart declaration should be accepted");
        byte[] start = Arrays.copyOfRange(APK, 0, 12), end = Arrays.copyOfRange(APK, 12, APK.length);
        Path directory = Files.createTempDirectory("plaza-parts-check");
        Path destination = directory.resolve(file);
        try {
            long[] transferred = {0L};
            Wire good = new Wire().body(first, 200, start, "12").body(second, 200, end, Integer.toString(end.length));
            chosen.downloadTo(destination.toFile(), good, bytes -> {
                require(bytes > transferred[0] && bytes <= APK.length, "Progress must continue across part boundaries");
                transferred[0] = bytes;
            });
            require(good.remaining() == 0 && transferred[0] == APK.length && chosen.matches(destination.toFile()),
                    "The parts must produce the exact expected APK in order");
            for (byte[] badEnd : new byte[][] { Arrays.copyOf(end, end.length - 1), new byte[end.length] }) {
                expectFailure(() -> chosen.downloadTo(destination.toFile(), new Wire().body(first, 200, start)
                        .body(second, 200, badEnd)));
                unchanged(directory, destination, APK);
            }
            expectFailure(() -> chosen.downloadTo(destination.toFile(), new Wire().body(first, 200, start)
                    .redirect(second, ASSET.toString())));
            unchanged(directory, destination, APK);
        } finally {
            Files.deleteIfExists(destination);
            Files.delete(directory);
        }
    }

    private static AndroidRelease selectRelease() throws Exception {
        JSONObject good = asset(40, "0.7.20-rc.1");
        JSONObject alternateRepo = asset(99, "0.8.0").put("browser_download_url",
                url(99, "0.8.0").replace("/pearl-plaza-android/", "/elsewhere/"));
        JSONObject wrongTag = asset(96, "0.8.0").put("browser_download_url", url(40, "0.8.0"));
        JSONArray releases = new JSONArray()
                .put(release(39, asset(39, "0.7.19")))
                .put(release(200).put("body", "[APK](https://elsewhere.invalid/install.apk)"))
                .put(release(40, good).put("prerelease", true))
                .put(release(38, asset(38, "0.7.18")))
                .put(release(95, asset(95, "0.8.0").put("size", 3_000_000_000L)))
                .put(release(94, asset(94, "0.8.0").put("size", APK.length + .5)))
                .put(release(98, asset(98, "0.8.0")).put("tag_name", "v0.8.0"))
                .put(release(97, asset(97, "0.8.0").put("digest", "sha256:invalid")))
                .put(release(96, wrongTag))
                .put(release(93, asset(93, "0.8.0").put("state", "new")))
                .put(release(92, asset(92, "0.8.0").put("name", "Pearl-Plaza-0.8.0.zip")))
                .put(release(99, alternateRepo))
                .put(release(100, asset(100, "0.8.0")).put("draft", true))
                .put(release(101, asset(101, "0.8.0"), asset(101, "0.8.1")));
        Wire wire = new Wire().body(API, 200, bytes(releases.toString()));
        AndroidRelease chosen = AndroidRelease.query(39, wire);
        require(chosen != null && chosen.versionCode == 40 && "0.7.20-rc.1".equals(chosen.versionName)
                        && chosen.size == APK.length && HASH.equals(chosen.sha256)
                        && URI.create(url(40, "0.7.20-rc.1")).equals(chosen.apkUri),
                "Pick the highest newer canonical, uploaded APK even on a prerelease");
        require(wire.remaining() == 0, "The API is the sole source of release metadata");

        Wire none = new Wire().body(API, 200, bytes(releases.toString()));
        require(AndroidRelease.query(40, none) == null, "Ignore equal and older updates");
        expectFailure(() -> AndroidRelease.query(39, new Wire().body(API, 403, bytes("rate limited"))));
        expectFailure(() -> AndroidRelease.query(39, new Wire().body(API, 200, bytes("not JSON"))));
        expectFailure(() -> AndroidRelease.query(39, new Wire().redirect(API, ASSET.toString())));
        return chosen;
    }

    private static void downloadAndVerify(AndroidRelease release) throws Exception {
        Path folder = Files.createTempDirectory("plaza-release-check");
        Path destination = folder.resolve("update.apk");
        File apkFile = destination.toFile();
        byte[] previous = bytes("existing cache");
        try {
            Files.write(destination, previous);
            Wire good = new Wire().redirect(release.apkUri, ASSET.toString())
                    .body(ASSET, 200, APK, Long.toString(release.size));
            long[] received = {0L, 0L};
            release.downloadTo(apkFile, good, bytes -> {
                require(bytes > received[0] && bytes <= APK.length, "Download progress must be monotonic and bounded");
                received[0] = bytes;
                received[1]++;
            });
            require(received[0] == APK.length && received[1] > 1, "Report progress during download, before publication");
            require(good.remaining() == 0 && release.matches(apkFile), "The verified redirect download must replace the cache");
            unchanged(folder, destination, APK);

            for (byte[] invalid : new byte[][] {
                    Arrays.copyOf(APK, APK.length - 1), Arrays.copyOf(APK, APK.length + 1), new byte[APK.length]
            }) {
                Files.write(destination, previous);
                Wire bad = new Wire().redirect(release.apkUri, ASSET.toString()).body(ASSET, 200, invalid);
                expectFailure(() -> release.downloadTo(apkFile, bad));
                unchanged(folder, destination, previous);
            }
            Wire wrongHeader = new Wire().body(release.apkUri, 200, APK, Long.toString(release.size + 1));
            expectFailure(() -> release.downloadTo(apkFile, wrongHeader));
            unchanged(folder, destination, previous);
            require(!release.matches(apkFile), "Reject stale cache with a different length");
            Files.write(destination, new byte[APK.length]);
            require(!release.matches(apkFile), "Reject cached corruption even at the exact length");
            rejectRedirects(release, apkFile);
            unchanged(folder, destination, new byte[APK.length]);
        } finally {
            try (Stream<Path> files = Files.list(folder)) {
                for (Path path : files.toArray(Path[]::new)) Files.delete(path);
            }
            Files.delete(folder);
        }
    }

    private static void rejectRedirects(AndroidRelease release, File target) throws Exception {
        for (String location : new String[] {
                "http://release-assets.githubusercontent.com/example",
                "https://release-assets.githubusercontent.com.invalid/example",
                "https://user@release-assets.githubusercontent.com/example",
                "https://release-assets.githubusercontent.com:8443/example",
                "https://github.com/Someone/An-Other-Repo/releases/download/anything/update.apk",
                "//api.github.com/repos/elsewhere/releases/download/anything/replacement.apk"
        }) {
            Wire wire = new Wire().redirect(release.apkUri, location);
            expectFailure(() -> release.downloadTo(target, wire));
            require(wire.remaining() == 0, "The first request should be made and its unsafe redirect rejected before connecting");
        }

        Wire cycle = new Wire().redirect(release.apkUri, ASSET.toString());
        for (int i = 0; i < 12; i++) cycle.redirect(ASSET, ASSET.toString());
        expectFailure(() -> release.downloadTo(target, cycle));
        require(cycle.remaining() > 0, "An official host redirect loop must be bounded");
    }

    private static JSONObject release(long code, JSONObject... assets) {
        return new JSONObject().put("tag_name", "plaza-android-" + code).put("draft", false)
                .put("assets", new JSONArray(Arrays.asList(assets)));
    }

    private static JSONObject asset(long code, String version) {
        return new JSONObject().put("state", "uploaded").put("name", "Pearl-Plaza-" + version + "-Android.apk")
                .put("browser_download_url", url(code, version)).put("size", APK.length).put("digest", "sha256:" + HASH);
    }

    private static String url(long code, String version) {
        return SITE + "/releases/download/plaza-android-" + code + "/Pearl-Plaza-" + version + "-Android.apk";
    }

    private static void unchanged(Path folder, Path destination, byte[] expected) throws IOException {
        require(Arrays.equals(Files.readAllBytes(destination), expected), "Cache was changed before its transfer verified");
        try (Stream<Path> files = Files.list(folder)) {
            require(files.count() == 1, "An unverified partial file escaped cleanup");
        }
    }

    private static byte[] bytes(String text) { return text.getBytes(StandardCharsets.UTF_8); }

    private interface IoTask { void run() throws IOException; }

    private static void expectFailure(IoTask task) throws IOException {
        try {
            task.run();
        } catch (IOException expected) {
            return;
        }
        throw new AssertionError("Malformed metadata or transfer was accepted");
    }

    private static void require(boolean ok, String message) {
        if (!ok) throw new AssertionError(message);
    }

    private static final class Wire implements AndroidRelease.ConnectionFactory {
        private final Map<URI, Queue<Connection>> replies = new HashMap<>();

        Wire body(URI uri, int status, byte[] data) throws IOException {
            return body(uri, status, data, null);
        }

        Wire body(URI uri, int status, byte[] data, String length) throws IOException {
            replies.computeIfAbsent(uri, key -> new ArrayDeque<>()).add(new Connection(uri, status, data, length, null));
            return this;
        }

        Wire redirect(URI uri, String to) throws IOException {
            replies.computeIfAbsent(uri, key -> new ArrayDeque<>()).add(new Connection(uri, 302, new byte[0], null, to));
            return this;
        }

        int remaining() { return replies.values().stream().mapToInt(Queue::size).sum(); }

        @Override public HttpURLConnection open(URI uri) {
            Queue<Connection> queue = replies.get(uri);
            require(queue != null && !queue.isEmpty(), "Unexpected network connection to " + uri);
            return queue.remove();
        }
    }

    private static final class Connection extends HttpURLConnection {
        private final int status;
        private final byte[] data;
        private final String length, location;

        Connection(URI uri, int status, byte[] data, String length, String location) throws IOException {
            super(uri.toURL());
            this.status = status;
            this.data = data;
            this.length = length;
            this.location = location;
        }

        @Override public int getResponseCode() {
            require(!getInstanceFollowRedirects() && "GET".equals(getRequestMethod()),
                    "Redirects should be validated by the updater before it opens the next socket");
            require(getRequestProperty("Authorization") == null
                            && "identity".equals(getRequestProperty("Accept-Encoding"))
                            && getRequestProperty("User-Agent") != null,
                    "Requests are public, byte-exact and identify the app");
            return status;
        }

        @Override public String getHeaderField(String name) {
            if ("Location".equalsIgnoreCase(name)) return location;
            if ("Content-Length".equalsIgnoreCase(name)) return length;
            return null;
        }
        @Override public InputStream getInputStream() {
            return new ByteArrayInputStream(data) {
                @Override public synchronized int read(byte[] bytes, int offset, int length) {
                    return super.read(bytes, offset, Math.min(length, 3));
                }
            };
        }
        @Override public void disconnect() { }
        @Override public boolean usingProxy() { return false; }
        @Override public void connect() { }
    }
}
