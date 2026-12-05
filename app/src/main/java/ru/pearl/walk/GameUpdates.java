package ru.pearl.walk;

import android.app.Activity;
import android.app.AlertDialog;
import android.app.PendingIntent;
import android.content.Intent;
import android.content.pm.PackageInfo;
import android.content.pm.PackageInstaller;
import android.content.pm.PackageManager;
import android.content.pm.Signature;
import android.net.Uri;
import android.os.Build;
import android.os.SystemClock;
import android.provider.Settings;
import android.util.Log;
import android.widget.Toast;

import java.io.File;
import java.io.FileInputStream;
import java.io.IOException;
import java.io.OutputStream;
import java.util.Arrays;
import java.util.HashSet;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/** Checks for signed Android releases and hands verified APKs to the system installer. */
final class GameUpdates {
    interface Panel { void show(AlertDialog dialog); }
    interface Status { void show(String message); }

    private static final long CHECK_INTERVAL = 5 * 60_000L;
    private final Activity activity;
    private final Panel panel;
    private final Status status;
    private final ExecutorService worker = Executors.newSingleThreadExecutor();
    private final File cache;
    private AndroidRelease ready;
    private long lastAttempt, offered;
    private boolean busy, manual, waitingForPermission;
    private volatile boolean closed;

    GameUpdates(Activity activity, Panel panel, Status status) {
        this.activity = activity;
        this.panel = panel;
        this.status = status;
        cache = new File(activity.getCacheDir(), "android-updates");
    }

    void start() {
        check(false);
    }

    void onResume() {
        if (waitingForPermission) {
            waitingForPermission = false;
            if (mayInstall()) install();
        }
        check(false);
    }

    void checkManually() {
        if (ready != null && fileFor(ready).isFile()) {
            offer();
        } else {
            ready = null;
            check(true);
        }
    }

    boolean offerIfReady() {
        if (ready == null || offered == ready.versionCode || busy) return false;
        offer();
        return true;
    }

    private void offer() {
        offered = ready.versionCode;
        status.show(null);
        panel.show(new AlertDialog.Builder(activity).setTitle("Обновление готово")
                .setMessage("Версия " + ready.versionName + " загружена.")
                .setPositiveButton("Установить", (dialog, which) -> install())
                .setNegativeButton("Позже", null).create());
    }

    private void check(boolean userRequested) {
        if (closed || ready != null) return;
        manual |= userRequested;
        if (busy) return;
        long now = SystemClock.elapsedRealtime();
        if (!userRequested && lastAttempt > 0 && now - lastAttempt < CHECK_INTERVAL) return;
        lastAttempt = now;
        busy = true;
        status.show("Проверяю обновления…");
        worker.execute(() -> {
            try {
                long installedCode = version(installed(0));
                AndroidRelease release = AndroidRelease.query(installedCode);
                discardInstalled(installedCode);
                if (release != null) {
                    if (!cache.isDirectory() && !cache.mkdirs()) throw new IOException("Update cache unavailable");
                    File apk = fileFor(release);
                    if (apk.isFile()) reportStatus("Проверяю файл " + release.versionName + "…");
                    if (!release.matches(apk)) download(release, apk);
                    reportStatus("Проверяю подпись обновления…");
                    verifyPackage(apk, release);
                }
                finishCheck(release, false);
            } catch (IOException | PackageManager.NameNotFoundException | SecurityException e) {
                if (!closed) Log.w("PearlUpdate", "Could not prepare Android update", e);
                finishCheck(null, true);
            }
        });
    }

    private void download(AndroidRelease release, File apk) throws IOException {
        String title = "Скачиваю " + release.versionName + " · ";
        reportStatus(title + "0%");
        release.downloadTo(apk, new AndroidRelease.Progress() {
            private int lastPercent;

            @Override public void transferred(long bytes) {
                int percent = (int) (100 * bytes / release.size);
                if (percent >= lastPercent + 5 || percent == 100) {
                    lastPercent = percent;
                    reportStatus(title + percent + "%");
                }
            }
        });
    }

    private void reportStatus(String message) {
        activity.runOnUiThread(() -> {
            if (!closed) status.show(message);
        });
    }

    private void finishCheck(AndroidRelease release, boolean failed) {
        activity.runOnUiThread(() -> {
            if (closed) return;
            busy = false;
            ready = release;
            status.show(release == null ? null : "Обновление " + release.versionName + " готово");
            if (manual && release == null) toast(failed ? "Не удалось получить обновление с GitHub" : "Установлена актуальная версия");
            if (manual && release != null) offered = 0L;
            manual = false;
        });
    }

    private File fileFor(AndroidRelease release) {
        return new File(cache, release.versionCode + ".apk");
    }

    private void discardInstalled(long current) {
        File[] files = cache.listFiles();
        if (files == null) return;
        for (File file : files) {
            String name = file.getName();
            if (name.matches("[0-9]{1,10}\\.apk") && Long.parseLong(name.substring(0, name.length() - 4)) <= current) file.delete();
        }
    }

    private boolean mayInstall() {
        return Build.VERSION.SDK_INT < 26 || activity.getPackageManager().canRequestPackageInstalls();
    }

    private void install() {
        if (busy || ready == null || closed) return;
        if (!mayInstall()) {
            Intent permission = new Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES,
                    Uri.parse("package:" + activity.getPackageName()));
            try {
                waitingForPermission = true;
                activity.startActivity(permission);
            } catch (android.content.ActivityNotFoundException e) {
                waitingForPermission = false;
                toast("Открой разрешение на установку для игры в настройках Android");
            }
            return;
        }
        AndroidRelease release = ready;
        File apk = fileFor(release);
        busy = true;
        status.show("Готовлю установку обновления…");
        worker.execute(() -> {
            boolean failed = false;
            try {
                if (!release.matches(apk)) throw new IOException("Update signature input changed");
                verifyPackage(apk, release);
                stageInstall(apk);
            } catch (IOException | PackageManager.NameNotFoundException | RuntimeException e) {
                failed = true;
            }
            boolean showError = failed;
            activity.runOnUiThread(() -> {
                if (closed) return;
                busy = false;
                status.show(null);
                if (showError) toast("Android не смог подготовить установку");
            });
        });
    }

    private void verifyPackage(File apk, AndroidRelease release) throws IOException, PackageManager.NameNotFoundException {
        // Android 9 only populates the archive's SigningInfo when GET_SIGNATURES is requested too.
        int flags = PackageManager.GET_SIGNATURES;
        if (Build.VERSION.SDK_INT >= 28) flags |= PackageManager.GET_SIGNING_CERTIFICATES;
        PackageInfo present = installed(flags);
        PackageInfo candidate = activity.getPackageManager().getPackageArchiveInfo(apk.getPath(), flags);
        if (candidate == null || !present.packageName.equals(candidate.packageName)
                || version(candidate) != release.versionCode || version(candidate) <= version(present)
                || candidate.versionName == null || !(candidate.versionName.equals(release.versionName)
                || candidate.versionName.startsWith(release.versionName + "-"))) throw new IOException("Unexpected Android package or version");
        Signature[] old = signers(present), next = signers(candidate);
        if (old == null || next == null || old.length == 0
                || !new HashSet<>(Arrays.asList(old)).equals(new HashSet<>(Arrays.asList(next))))
            throw new IOException("Update signer differs from the installed app");
    }

    private PackageInfo installed(int flags) throws PackageManager.NameNotFoundException {
        return activity.getPackageManager().getPackageInfo(activity.getPackageName(), flags);
    }

    private static long version(PackageInfo info) {
        return Build.VERSION.SDK_INT >= 28 ? info.getLongVersionCode() : info.versionCode;
    }

    private static Signature[] signers(PackageInfo info) {
        if (Build.VERSION.SDK_INT >= 28) return info.signingInfo == null ? null : info.signingInfo.getApkContentsSigners();
        return info.signatures;
    }

    private void stageInstall(File apk) throws IOException {
        PackageInstaller installer = activity.getPackageManager().getPackageInstaller();
        PackageInstaller.SessionParams params = new PackageInstaller.SessionParams(PackageInstaller.SessionParams.MODE_FULL_INSTALL);
        params.setAppPackageName(activity.getPackageName());
        params.setSize(apk.length());
        if (Build.VERSION.SDK_INT >= 31) params.setRequireUserAction(PackageInstaller.SessionParams.USER_ACTION_REQUIRED);
        int id = installer.createSession(params);
        boolean committed = false;
        try (PackageInstaller.Session session = installer.openSession(id)) {
            try (FileInputStream input = new FileInputStream(apk); OutputStream file = session.openWrite("base.apk", 0, apk.length())) {
                byte[] block = new byte[128 * 1024];
                for (int count; (count = input.read(block)) != -1; ) file.write(block, 0, count);
                session.fsync(file);
            }
            Intent result = new Intent(activity, UpdateInstallReceiver.class).setAction(UpdateInstallReceiver.RESULT);
            int flags = PendingIntent.FLAG_UPDATE_CURRENT | (Build.VERSION.SDK_INT >= 31 ? PendingIntent.FLAG_MUTABLE : 0);
            PendingIntent callback = PendingIntent.getBroadcast(activity, id, result, flags);
            session.commit(callback.getIntentSender());
            committed = true;
        } finally {
            if (!committed) installer.abandonSession(id);
        }
    }

    private void toast(String message) {
        Toast.makeText(activity, message, Toast.LENGTH_SHORT).show();
    }

    void close() {
        closed = true;
        worker.shutdownNow();
    }
}
