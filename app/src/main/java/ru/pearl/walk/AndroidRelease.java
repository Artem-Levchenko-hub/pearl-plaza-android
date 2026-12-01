package ru.pearl.walk;

import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.InterruptedIOException;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.URI;
import java.net.URISyntaxException;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.Locale;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import javax.net.ssl.HttpsURLConnection;

/** Public release metadata and verified APK downloads. Package trust is checked by the installer. */
final class AndroidRelease {
    private static final String REPO = "Artem-Levchenko-hub/pearl-plaza-android";
    private static final URI RELEASES = URI.create("https://api.github.com/repos/" + REPO + "/releases?per_page=25");
    private static final Pattern TAG = Pattern.compile("plaza-android-([1-9][0-9]*)");
    private static final String NUMBER = "(?:0|[1-9][0-9]*)";
    private static final String PRERELEASE = "(?:" + NUMBER + "|[0-9A-Za-z-]*[A-Za-z-][0-9A-Za-z-]*)";
    private static final String BUILD = "[0-9A-Za-z-]+";
    private static final Pattern APK_NAME = Pattern.compile("Pearl-Plaza-(" + NUMBER + "[.]" + NUMBER + "[.]" + NUMBER
            + "(?:-" + PRERELEASE + "(?:[.]" + PRERELEASE + ")*)?(?:[+]" + BUILD + "(?:[.]" + BUILD + ")*)?)-Android[.]apk");
    private static final Pattern SHA256 = Pattern.compile("sha256:([0-9a-fA-F]{64})");
    private static final Pattern RAW_APK = Pattern.compile("(?m)^<!-- pearl-android-apk ([0-9a-f]{40}) "
            + "([1-9][0-9]{0,9}) ([0-9a-f]{64}) (Pearl-Plaza-[0-9A-Za-z.+-]+-Android[.]apk) -->$");
    private static final char[] HEX = "0123456789abcdef".toCharArray();
    private static final long MAX_APK_BYTES = 2L * 1024 * 1024 * 1024; // GitHub's individual release asset limit.
    private static final long MAX_RAW_APK_BYTES = 100L * 1024 * 1024; // GitHub's Git blob limit.
    private static final int MAX_RELEASE_BYTES = 4 * 1024 * 1024;
    private static final int MAX_ASSET_REDIRECTS = 5;
    private static final int BUFFER_BYTES = 32 * 1024;

    @FunctionalInterface
    interface ConnectionFactory {
        HttpURLConnection open(URI uri) throws IOException;
    }

    interface Progress { void transferred(long bytes); }

    private static final ConnectionFactory HTTPS = uri -> (HttpsURLConnection) uri.toURL().openConnection();

    final long versionCode, size;
    final String versionName, sha256;
    final URI apkUri;

    private AndroidRelease(long versionCode, String versionName, long size, String sha256, URI apkUri) {
        this.versionCode = versionCode;
        this.versionName = versionName;
        this.size = size;
        this.sha256 = sha256;
        this.apkUri = apkUri;
    }

    static AndroidRelease query(long installedCode) throws IOException {
        return query(installedCode, HTTPS);
    }

    static AndroidRelease query(long installedCode, ConnectionFactory transport) throws IOException {
        HttpURLConnection connection = open(RELEASES, transport);
        try {
            connection.setRequestProperty("Accept", "application/vnd.github+json");
            connection.setRequestProperty("X-GitHub-Api-Version", "2022-11-28");
            requireOk(connection.getResponseCode(), "Release lookup");
            try (InputStream input = connection.getInputStream()) {
                JSONArray releases = new JSONArray(readMetadata(input));
                AndroidRelease latest = null;
                for (int i = 0; i < releases.length(); i++) {
                    AndroidRelease candidate = fromRelease(releases.optJSONObject(i), latest == null ? installedCode : latest.versionCode);
                    if (candidate != null) latest = candidate;
                }
                return latest;
            } catch (JSONException error) {
                throw new IOException("Invalid release metadata", error);
            }
        } finally {
            connection.disconnect();
        }
    }

    private static AndroidRelease fromRelease(JSONObject release, long minimumCode) {
        if (release == null || release.optBoolean("draft")) return null;
        String tag = release.optString("tag_name");
        Matcher version = TAG.matcher(tag);
        if (!version.matches()) return null;
        long code;
        try {
            code = Long.parseLong(version.group(1));
        } catch (NumberFormatException error) {
            return null;
        }
        JSONArray assets = release.optJSONArray("assets");
        if (code <= minimumCode || assets == null) return null;

        JSONObject upload = null;
        String name = null, label = null;
        for (int i = 0; i < assets.length(); i++) {
            JSONObject asset = assets.optJSONObject(i);
            if (asset == null || !"uploaded".equals(asset.optString("state"))) continue;
            String fileName = asset.optString("name");
            Matcher apk = APK_NAME.matcher(fileName);
            if (!apk.matches()) continue;
            if (upload != null) return null;
            upload = asset;
            name = fileName;
            label = apk.group(1);
        }
        if (upload == null) return fromRawRelease(release.optString("body"), code);
        Object length = upload.opt("size");
        if (!(length instanceof Integer) && !(length instanceof Long)) return null;
        long size = ((Number) length).longValue();
        Matcher digest = SHA256.matcher(upload.optString("digest"));
        if (size <= 0 || size >= MAX_APK_BYTES || !digest.matches()) return null;

        URI expected = URI.create("https://github.com/" + REPO + "/releases/download/" + tag + "/" + name);
        if (!isOfficialReleaseUrl(upload.optString("browser_download_url"), expected)) return null;
        return new AndroidRelease(code, label, size, digest.group(1).toLowerCase(Locale.ROOT), expected);
    }

    private static AndroidRelease fromRawRelease(String body, long code) {
        Matcher marker = RAW_APK.matcher(body);
        if (!marker.find()) return null;
        String commit = marker.group(1), digest = marker.group(3), name = marker.group(4);
        long size = Long.parseLong(marker.group(2));
        Matcher label = APK_NAME.matcher(name);
        if (size > MAX_RAW_APK_BYTES || !label.matches() || marker.find()) return null;
        // Release notes identify the immutable file. Its URL always stays in this repository.
        URI apk = URI.create("https://raw.githubusercontent.com/" + REPO + "/" + commit + "/" + name);
        return new AndroidRelease(code, label.group(1), size, digest, apk);
    }

    private static boolean isOfficialReleaseUrl(String value, URI expected) {
        try {
            URI uri = new URI(value);
            return strictHttps(uri) && "github.com".equalsIgnoreCase(uri.getHost()) && uri.getRawQuery() == null
                    && expected.getPath().equals(uri.getPath());
        } catch (URISyntaxException error) {
            return false;
        }
    }

    void downloadTo(File destination, Progress progress) throws IOException {
        downloadTo(destination, HTTPS, progress);
    }

    void downloadTo(File destination, ConnectionFactory transport) throws IOException {
        downloadTo(destination, transport, null);
    }

    void downloadTo(File destination, ConnectionFactory transport, Progress progress) throws IOException {
        URI uri = apkUri;
        for (int redirects = 0; ; redirects++) {
            HttpURLConnection connection = open(uri, transport);
            try {
                connection.setRequestProperty("Accept", "application/octet-stream");
                int status = connection.getResponseCode();
                if (status == 301 || status == 302 || status == 303 || status == 307 || status == 308) {
                    if (redirects == MAX_ASSET_REDIRECTS) throw new IOException("Too many release asset redirects");
                    uri = assetRedirect(uri, connection.getHeaderField("Location"));
                    continue;
                }
                requireOk(status, "APK download");
                saveApk(connection, destination.getAbsoluteFile(), progress);
                return;
            } finally {
                connection.disconnect();
            }
        }
    }

    boolean matches(File apk) throws IOException {
        if (!apk.isFile() || apk.length() != size) return false;
        try (InputStream input = new FileInputStream(apk)) {
            return transferMatches(input, null, null);
        }
    }

    private void saveApk(HttpURLConnection connection, File destination, Progress progress) throws IOException {
        String length = connection.getHeaderField("Content-Length");
        if (length != null && !Long.toString(size).equals(length.trim())) {
            throw new IOException("APK download reported the wrong size");
        }

        File part = File.createTempFile("pearl-release-", ".part", destination.getParentFile());
        try {
            try (InputStream input = connection.getInputStream(); FileOutputStream output = new FileOutputStream(part)) {
                if (!transferMatches(input, output, progress)) throw new IOException("APK size or SHA-256 did not match the release");
                output.getFD().sync();
            }
            requireRunning();
            // The partial and final files share a directory, so Android publishes the download with one rename.
            if (!part.renameTo(destination)) throw new IOException("Could not publish the verified APK");
        } catch (IOException | RuntimeException | Error error) {
            if (part.exists() && !part.delete()) error.addSuppressed(new IOException("Could not remove the partial APK"));
            throw error;
        }
    }

    private boolean transferMatches(InputStream input, OutputStream output, Progress progress) throws IOException {
        MessageDigest digest;
        try {
            digest = MessageDigest.getInstance("SHA-256");
        } catch (NoSuchAlgorithmException error) {
            throw new AssertionError(error);
        }
        byte[] buffer = new byte[BUFFER_BYTES];
        long remaining = size;
        while (remaining > 0) {
            requireRunning();
            int count = input.read(buffer, 0, (int) Math.min(buffer.length, remaining));
            if (count < 0) return false;
            if (count == 0) continue;
            if (output != null) output.write(buffer, 0, count);
            digest.update(buffer, 0, count);
            remaining -= count;
            if (progress != null) progress.transferred(size - remaining);
        }
        requireRunning();
        if (input.read() != -1) return false;
        StringBuilder hex = new StringBuilder(64);
        for (byte value : digest.digest()) {
            hex.append(HEX[(value & 0xff) >> 4]).append(HEX[value & 0x0f]);
        }
        return sha256.contentEquals(hex);
    }

    private static HttpURLConnection open(URI uri, ConnectionFactory transport) throws IOException {
        requireRunning();
        HttpURLConnection connection = transport.open(uri);
        connection.setInstanceFollowRedirects(false);
        connection.setUseCaches(false);
        connection.setConnectTimeout(12_000);
        connection.setReadTimeout(25_000);
        connection.setRequestProperty("Accept-Encoding", "identity");
        connection.setRequestProperty("User-Agent", "PearlPlaza-Android-Updater/1");
        return connection;
    }

    private static String readMetadata(InputStream input) throws IOException {
        ByteArrayOutputStream body = new ByteArrayOutputStream();
        byte[] buffer = new byte[BUFFER_BYTES];
        for (;;) {
            requireRunning();
            int count = input.read(buffer);
            if (count < 0) return new String(body.toByteArray(), StandardCharsets.UTF_8);
            if (count > MAX_RELEASE_BYTES - body.size()) throw new IOException("Release metadata is too large");
            body.write(buffer, 0, count);
        }
    }

    private static URI assetRedirect(URI previous, String location) throws IOException {
        if (location == null || location.isEmpty()) throw new IOException("Release asset redirect has no destination");
        URI uri;
        try {
            uri = previous.resolve(new URI(location));
        } catch (URISyntaxException error) {
            throw new IOException("Invalid release asset redirect");
        }
        if (strictHttps(uri)) {
            String host = uri.getHost().toLowerCase(Locale.ROOT);
            if ("release-assets.githubusercontent.com".equals(host) || "objects.githubusercontent.com".equals(host)
                    || "github-releases.githubusercontent.com".equals(host)) return uri;
        }
        throw new IOException("Unsupported release asset redirect");
    }

    private static boolean strictHttps(URI uri) {
        return "https".equalsIgnoreCase(uri.getScheme()) && uri.getHost() != null && uri.getRawUserInfo() == null
                && uri.getRawFragment() == null && (uri.getPort() == -1 || uri.getPort() == 443);
    }

    private static void requireOk(int status, String operation) throws IOException {
        if (status != HttpURLConnection.HTTP_OK) throw new IOException(operation + " returned HTTP " + status);
    }

    private static void requireRunning() throws InterruptedIOException {
        if (Thread.currentThread().isInterrupted()) throw new InterruptedIOException("Release update interrupted");
    }
}
