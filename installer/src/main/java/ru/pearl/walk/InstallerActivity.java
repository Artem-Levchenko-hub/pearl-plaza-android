package ru.pearl.walk;

import android.app.Activity;
import android.app.PendingIntent;
import android.content.ActivityNotFoundException;
import android.content.Intent;
import android.content.res.ColorStateList;
import android.content.pm.PackageInfo;
import android.content.pm.PackageInstaller;
import android.content.pm.PackageManager;
import android.content.pm.Signature;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.graphics.drawable.RippleDrawable;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.provider.Settings;
import android.view.Gravity;
import android.view.View;
import android.view.WindowInsets;
import android.widget.Button;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ProgressBar;
import android.widget.ScrollView;
import android.widget.TextView;

import ru.pearl.walk.installer.R;

import java.io.File;
import java.io.FileInputStream;
import java.io.IOException;
import java.io.OutputStream;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/** Downloads a signed release for the game and opens Android's installer. */
public final class InstallerActivity extends Activity {
    private static final String GAME = "ru.pearl.walk";
    private static final String SIGNER = "b8d38a11730412d80a34a1a6f9b05601d0e9b069ae3d6ac0faee34d617157ab4";
    private static final int INK = 0xff0c1b1a;
    private static final int IVORY = 0xfffcf1d9;
    private static final int MUTED = 0xffbbcec3;
    private static final int GOLD = 0xfff3ca85;
    private final ExecutorService worker = Executors.newSingleThreadExecutor();
    private TextView status;
    private ProgressBar progress;
    private Button action;
    private AndroidRelease ready;
    private File apk;
    private boolean busy, waitingForPermission;
    private volatile boolean closed;

    @Override protected void onCreate(Bundle state) {
        super.onCreate(state);
        buildScreen();
        checkRelease();
    }

    @Override protected void onResume() {
        super.onResume();
        if (waitingForPermission) {
            waitingForPermission = false;
            if (mayInstall()) install();
        } else if (!busy && ready != null && installedVersion() >= ready.versionCode) {
            showOpenGame();
        }
    }

    @Override protected void onDestroy() {
        closed = true;
        worker.shutdownNow();
        super.onDestroy();
    }

    private void buildScreen() {
        getWindow().setStatusBarColor(INK);
        getWindow().setNavigationBarColor(INK);
        ScrollView scroll = new ScrollView(this);
        scroll.setFillViewport(true);
        scroll.setBackground(shape(0xff1b3730, INK, 0));
        if (Build.VERSION.SDK_INT >= 35) {
            scroll.setOnApplyWindowInsetsListener((view, insets) -> {
                android.graphics.Insets safe = insets.getInsets(WindowInsets.Type.systemBars() | WindowInsets.Type.displayCutout());
                view.setPadding(safe.left, safe.top, safe.right, safe.bottom);
                return insets;
            });
        }
        LinearLayout column = new LinearLayout(this);
        column.setOrientation(LinearLayout.VERTICAL);
        column.setGravity(Gravity.CENTER);
        column.setPadding(dp(24), dp(24), dp(24), dp(24));
        scroll.addView(column);
        setContentView(scroll);

        ImageView artwork = new ImageView(this);
        artwork.setImageResource(R.drawable.gift);
        artwork.setScaleType(ImageView.ScaleType.CENTER_CROP);
        artwork.setBackground(shape(INK, INK, 21));
        artwork.setClipToOutline(true);
        artwork.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
        column.addView(artwork, new LinearLayout.LayoutParams(dp(252), dp(166)));

        TextView title = label("Жемчужный\nпереполох", 34, IVORY);
        title.setTypeface(Typeface.create("serif", Typeface.BOLD));
        title.setLetterSpacing(-.035f);
        title.setPadding(0, dp(14), 0, dp(11));
        column.addView(title, new LinearLayout.LayoutParams(-1, -2));

        LinearLayout panel = new LinearLayout(this);
        panel.setOrientation(LinearLayout.VERTICAL);
        panel.setGravity(Gravity.CENTER_HORIZONTAL);
        panel.setPadding(dp(16), dp(14), dp(16), dp(14));
        GradientDrawable panelBackground = shape(0xff1d342d, 0xff122923, 19);
        panelBackground.setStroke(dp(1), 0x44f3ca85);
        panel.setBackground(panelBackground);
        column.addView(panel, new LinearLayout.LayoutParams(-1, -2));
        status = label("", 16, IVORY);
        status.setAccessibilityLiveRegion(View.ACCESSIBILITY_LIVE_REGION_POLITE);
        panel.addView(status, new LinearLayout.LayoutParams(-1, -2));
        progress = new ProgressBar(this, null, android.R.attr.progressBarStyleHorizontal);
        progress.setMax(100);
        progress.setProgressTintList(ColorStateList.valueOf(GOLD));
        progress.setIndeterminateTintList(ColorStateList.valueOf(GOLD));
        panel.addView(progress, new LinearLayout.LayoutParams(-1, dp(24)));
        action = new Button(this);
        action.setAllCaps(false);
        action.setTypeface(Typeface.DEFAULT_BOLD);
        action.setTextColor(0xff241b11);
        action.setTextSize(16);
        action.setMinHeight(dp(52));
        action.setPadding(dp(14), dp(7), dp(14), dp(7));
        action.setBackground(new RippleDrawable(ColorStateList.valueOf(0x24302011),
                shape(0xfff9db9f, 0xffd7a65d, 27), null));
        LinearLayout.LayoutParams actionLayout = new LinearLayout.LayoutParams(-1, -2);
        actionLayout.topMargin = dp(12);
        panel.addView(action, actionLayout);

        TextView source = label("Загрузка из релизов GitHub", 13, MUTED);
        source.setPadding(0, dp(12), 0, 0);
        column.addView(source);
    }

    private int dp(int value) { return Math.round(value * getResources().getDisplayMetrics().density); }

    private TextView label(String value, int size, int color) {
        TextView view = new TextView(this);
        view.setText(value);
        view.setTextSize(size);
        view.setTextColor(color);
        view.setGravity(Gravity.CENTER);
        return view;
    }

    private GradientDrawable shape(int top, int bottom, int radius) {
        GradientDrawable drawable = new GradientDrawable(GradientDrawable.Orientation.TL_BR, new int[]{top, bottom});
        drawable.setCornerRadius(dp(radius));
        return drawable;
    }

    private void show(String line, String button, Runnable task) {
        status.setText(line);
        action.setVisibility(task == null ? View.GONE : View.VISIBLE);
        if (task != null) {
            action.setText(button);
            action.setOnClickListener(view -> task.run());
        }
    }

    private void onUi(Runnable update) {
        runOnUiThread(() -> {
            if (!closed) update.run();
        });
    }

    private void checkRelease() {
        if (busy) return;
        busy = true;
        progress.setVisibility(View.VISIBLE);
        progress.setIndeterminate(true);
        show("Проверяю выпуск на GitHub…", null, null);
        worker.execute(() -> {
            try {
                long installed = installedVersion();
                AndroidRelease release = AndroidRelease.query(installed);
                if (release == null) {
                    onUi(installed > 0 ? this::showOpenGame : this::showRetry);
                    return;
                }
                File file = new File(getCacheDir(), "game-" + release.versionCode + ".apk");
                if (!release.matches(file)) download(release, file);
                onUi(() -> {
                    progress.setIndeterminate(true);
                    show("Проверяю подпись игры…", null, null);
                });
                verifyPackage(file, release);
                onUi(() -> {
                    ready = release;
                    apk = file;
                    showReady();
                });
            } catch (IOException | RuntimeException error) {
                onUi(this::showRetry);
            }
        });
    }

    private void download(AndroidRelease release, File file) throws IOException {
        onUi(() -> {
            progress.setIndeterminate(false);
            progress.setProgress(0);
            status.setText("Скачиваю версию " + release.versionName + "…");
        });
        release.downloadTo(file, new AndroidRelease.Progress() {
            private int previouslyShown;

            @Override public void transferred(long bytes) {
                int percent = (int) (100 * bytes / release.size);
                if (percent >= previouslyShown + 2 || percent == 100) {
                    previouslyShown = percent;
                    onUi(() -> {
                        progress.setProgress(percent);
                        status.setText("Скачиваю версию " + release.versionName + " · " + percent + "%");
                    });
                }
            }
        });
    }

    private void showRetry() {
        busy = false;
        progress.setVisibility(View.GONE);
        show("Не удалось получить проверенный APK с GitHub.", "Повторить", this::checkRelease);
    }

    private void showReady() {
        busy = false;
        progress.setVisibility(View.GONE);
        show("Версия " + ready.versionName + " готова к установке.", "Установить игру", this::install);
    }

    private void showOpenGame() {
        busy = false;
        ready = null;
        if (apk != null) {
            apk.delete();
            apk = null;
        }
        progress.setVisibility(View.GONE);
        show("Игра установлена.", "Открыть игру", () -> {
            Intent launch = getPackageManager().getLaunchIntentForPackage(GAME);
            if (launch != null) startActivity(launch);
        });
    }

    private long installedVersion() {
        try {
            return version(getPackageManager().getPackageInfo(GAME, 0));
        } catch (PackageManager.NameNotFoundException missing) {
            return 0;
        }
    }

    private static long version(PackageInfo info) {
        return Build.VERSION.SDK_INT >= 28 ? info.getLongVersionCode() : info.versionCode;
    }

    private void verifyPackage(File file, AndroidRelease release) throws IOException {
        int flags = PackageManager.GET_SIGNATURES;
        if (Build.VERSION.SDK_INT >= 28) flags |= PackageManager.GET_SIGNING_CERTIFICATES;
        PackageInfo info = getPackageManager().getPackageArchiveInfo(file.getPath(), flags);
        if (info == null || !GAME.equals(info.packageName) || version(info) != release.versionCode
                || !release.versionName.equals(info.versionName)) {
            throw new IOException("Unexpected game package or version");
        }
        Signature[] signers = Build.VERSION.SDK_INT >= 28 && info.signingInfo != null
                ? info.signingInfo.getApkContentsSigners() : info.signatures;
        if (signers == null || signers.length != 1 || !SIGNER.equals(fingerprint(signers[0]))) {
            throw new IOException("Unexpected game signing certificate");
        }
    }

    private static String fingerprint(Signature signature) {
        try {
            byte[] digest = MessageDigest.getInstance("SHA-256").digest(signature.toByteArray());
            StringBuilder hex = new StringBuilder(64);
            for (byte value : digest) {
                hex.append(Character.forDigit((value & 0xff) >>> 4, 16)).append(Character.forDigit(value & 15, 16));
            }
            return hex.toString();
        } catch (NoSuchAlgorithmException error) {
            throw new AssertionError(error);
        }
    }

    private boolean mayInstall() {
        return Build.VERSION.SDK_INT < 26 || getPackageManager().canRequestPackageInstalls();
    }

    private void install() {
        if (busy || ready == null) return;
        if (installedVersion() >= ready.versionCode) {
            showOpenGame();
            return;
        }
        if (!mayInstall()) {
            try {
                waitingForPermission = true;
                startActivity(new Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES,
                        Uri.parse("package:" + getPackageName())));
            } catch (ActivityNotFoundException unavailable) {
                waitingForPermission = false;
                show("Разрешите установку для «Установщика Плазы» в настройках Android.",
                        "Повторить", this::install);
            }
            return;
        }
        AndroidRelease release = ready;
        File file = apk;
        busy = true;
        show("Готовлю установку. Android попросит подтверждение.", null, null);
        worker.execute(() -> {
            try {
                if (!release.matches(file)) throw new IOException("APK changed after verification");
                stageInstall(file);
                onUi(this::showReady);
            } catch (IOException | RuntimeException error) {
                onUi(() -> {
                    busy = false;
                    show("Android не смог подготовить установку.", "Повторить", this::checkRelease);
                });
            }
        });
    }

    private void stageInstall(File file) throws IOException {
        PackageInstaller installer = getPackageManager().getPackageInstaller();
        PackageInstaller.SessionParams params = new PackageInstaller.SessionParams(PackageInstaller.SessionParams.MODE_FULL_INSTALL);
        params.setAppPackageName(GAME);
        params.setSize(file.length());
        if (Build.VERSION.SDK_INT >= 31) params.setRequireUserAction(PackageInstaller.SessionParams.USER_ACTION_REQUIRED);
        int id = installer.createSession(params);
        boolean committed = false;
        try (PackageInstaller.Session session = installer.openSession(id)) {
            try (FileInputStream input = new FileInputStream(file);
                 OutputStream output = session.openWrite("base.apk", 0, file.length())) {
                byte[] buffer = new byte[128 * 1024];
                for (int count; (count = input.read(buffer)) != -1; ) {
                    if (closed) throw new IOException("Installation interrupted");
                    output.write(buffer, 0, count);
                }
                session.fsync(output);
            }
            Intent result = new Intent(this, UpdateInstallReceiver.class).setAction(UpdateInstallReceiver.RESULT);
            int flags = PendingIntent.FLAG_UPDATE_CURRENT | (Build.VERSION.SDK_INT >= 31 ? PendingIntent.FLAG_MUTABLE : 0);
            session.commit(PendingIntent.getBroadcast(this, id, result, flags).getIntentSender());
            committed = true;
        } finally {
            if (!committed) installer.abandonSession(id);
        }
    }
}
