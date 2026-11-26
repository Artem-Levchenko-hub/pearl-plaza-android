package ru.pearl.walk;

import android.content.Context;
import android.content.res.AssetManager;

import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.InterruptedIOException;

/** Copies the verified APK model files to private, non-backed-up storage for Vosk. */
final class NpcVoiceModel {
    private static final String MODEL = "vosk-model-small-ru-0.22";
    private static final Object INSTALL_LOCK = new Object();

    interface Gate {
        boolean isOpen();
    }

    private NpcVoiceModel() {}

    static File install(Context context, Gate gate) throws IOException {
        synchronized (INSTALL_LOCK) {
            if (!gate.isOpen()) throw new InterruptedIOException();
            File privateStorage = context.getNoBackupFilesDir();
            if (privateStorage == null) throw new IOException("Voice model storage unavailable");
            File directory = new File(privateStorage, MODEL);
            File ready = new File(directory, ".ready");
            if (!ready.isFile()) {
                copyAssets(context.getAssets(), "voice/" + MODEL, directory,
                        new byte[64 * 1024], gate);
                if (!ready.createNewFile()) throw new IOException("Cannot mark voice model ready");
            }
            return directory;
        }
    }

    private static void copyAssets(AssetManager assets, String path, File target, byte[] buffer,
                                   Gate gate) throws IOException {
        if (!gate.isOpen()) throw new InterruptedIOException();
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
                if (!gate.isOpen()) throw new InterruptedIOException();
                output.write(buffer, 0, count);
            }
        }
    }
}
