package ru.pearl.walk;

import android.content.Context;
import android.content.res.AssetManager;
import android.security.keystore.KeyGenParameterSpec;
import android.security.keystore.KeyProperties;
import android.util.AtomicFile;

import java.io.File;
import java.io.FileNotFoundException;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.security.GeneralSecurityException;
import java.security.KeyStore;
import java.util.Arrays;

import javax.crypto.Cipher;
import javax.crypto.KeyGenerator;
import javax.crypto.SecretKey;
import javax.crypto.spec.GCMParameterSpec;

/** Keeps personal keys encrypted and reads the optional shared test asset off the UI thread. */
final class NpcKeyStore {
    enum Source { NONE, PERSONAL, PUBLIC_TEST, PERSONAL_UNAVAILABLE, PUBLIC_TEST_WITH_UNAVAILABLE_PERSONAL }

    private static final String PROVIDER = "AndroidKeyStore";
    private static final String ALIAS = "ru.pearl.walk.npc-dialogue-v1";
    private static final String TRANSFORMATION = "AES/GCM/NoPadding";
    private static final String TOKEN_PREFIX = "sk-aitunnel-";
    private static final String PUBLIC_TEST_ASSET = "npc-public-test-key";
    private static final int MAX_KEY_LENGTH = 512;
    private static final int MAX_ASSET_BYTES = MAX_KEY_LENGTH + 2; // Allow a trailing CRLF.
    private static final byte VERSION = 1;
    private static final int NONCE_SIZE = 12;
    private static final int TAG_BITS = 128;
    private static final int HEADER_SIZE = 1 + NONCE_SIZE;
    private static final int RECORD_OVERHEAD = HEADER_SIZE + TAG_BITS / 8;
    private static final Object LOCK = new Object();

    private static final class Credential {
        final Source source;
        final String token;

        Credential(Source source, String token) {
            this.source = source;
            this.token = token;
        }
    }

    private final AtomicFile file;
    private final AssetManager assets;

    NpcKeyStore(Context context) {
        file = new AtomicFile(new File(context.getNoBackupFilesDir(), "npc-dialogue-key"));
        assets = context.getAssets();
    }

    boolean hasKey() {
        return load() != null;
    }

    String load() {
        return readCredential().token;
    }

    Source source() {
        return readCredential().source;
    }

    private Credential readCredential() {
        synchronized (LOCK) {
            boolean personalUnavailable;
            try {
                String personal = readPersonal();
                if (personal != null) return new Credential(Source.PERSONAL, personal);
                personalUnavailable = true;
            } catch (FileNotFoundException missing) {
                personalUnavailable = file.getBaseFile().exists();
            } catch (IOException | GeneralSecurityException | RuntimeException ignored) {
                personalUnavailable = true;
            }

            String shared = readPublicTest();
            if (shared != null) {
                Source source = personalUnavailable ? Source.PUBLIC_TEST_WITH_UNAVAILABLE_PERSONAL : Source.PUBLIC_TEST;
                return new Credential(source, shared);
            }
            return new Credential(personalUnavailable ? Source.PERSONAL_UNAVAILABLE : Source.NONE, null);
        }
    }

    private String readPersonal() throws IOException, GeneralSecurityException {
        byte[] record = file.readFully();
        if (record.length <= RECORD_OVERHEAD || record.length > MAX_KEY_LENGTH + RECORD_OVERHEAD
                || record[0] != VERSION) return null;
        SecretKey key = (SecretKey) openStore().getKey(ALIAS, null);
        if (key == null) return null;
        Cipher cipher = Cipher.getInstance(TRANSFORMATION);
        cipher.init(Cipher.DECRYPT_MODE, key, new GCMParameterSpec(TAG_BITS, record, 1, NONCE_SIZE));
        byte[] plain = cipher.doFinal(record, HEADER_SIZE, record.length - HEADER_SIZE);
        try {
            String token = new String(plain, StandardCharsets.US_ASCII);
            return validToken(token) ? token : null;
        } finally {
            Arrays.fill(plain, (byte) 0);
        }
    }

    private String readPublicTest() {
        byte[] bytes = new byte[MAX_ASSET_BYTES + 1];
        try (InputStream input = assets.open(PUBLIC_TEST_ASSET)) {
            int length = 0;
            while (length < bytes.length) {
                int count = input.read(bytes, length, bytes.length - length);
                if (count < 0) {
                    String token = new String(bytes, 0, length, StandardCharsets.US_ASCII).trim();
                    return validToken(token) ? token : null;
                }
                length += count;
            }
        } catch (IOException | RuntimeException ignored) {
            // The asset is optional.
        } finally {
            Arrays.fill(bytes, (byte) 0);
        }
        return null;
    }

    boolean save(String input) {
        String token = input == null ? "" : input.trim();
        if (!validToken(token)) return false;
        synchronized (LOCK) {
            byte[] plain = token.getBytes(StandardCharsets.US_ASCII);
            FileOutputStream output = null;
            try {
                KeyStore store = openStore();
                SecretKey key = (SecretKey) store.getKey(ALIAS, null);
                if (key == null) key = createKey();
                Cipher cipher = Cipher.getInstance(TRANSFORMATION);
                cipher.init(Cipher.ENCRYPT_MODE, key);
                byte[] nonce = cipher.getIV();
                if (nonce.length != NONCE_SIZE) return false;
                byte[] encrypted = cipher.doFinal(plain);
                byte[] record = new byte[HEADER_SIZE + encrypted.length];
                record[0] = VERSION;
                System.arraycopy(nonce, 0, record, 1, NONCE_SIZE);
                System.arraycopy(encrypted, 0, record, HEADER_SIZE, encrypted.length);
                output = file.startWrite();
                output.write(record);
                output.getFD().sync();
                file.finishWrite(output);
                output = null;
                return Arrays.equals(record, file.readFully());
            } catch (IOException | GeneralSecurityException | RuntimeException ignored) {
                if (output != null) file.failWrite(output);
                return false;
            } finally {
                Arrays.fill(plain, (byte) 0);
            }
        }
    }

    boolean clear() {
        synchronized (LOCK) {
            try {
                file.delete();
                openStore().deleteEntry(ALIAS);
                return true;
            } catch (IOException | GeneralSecurityException | RuntimeException ignored) {
                return false;
            }
        }
    }

    private static boolean validToken(String token) {
        if (!token.startsWith(TOKEN_PREFIX) || token.length() == TOKEN_PREFIX.length()
                || token.length() > MAX_KEY_LENGTH) return false;
        for (int i = TOKEN_PREFIX.length(); i < token.length(); i++) {
            char c = token.charAt(i);
            if (c < '!' || c > '~') return false;
        }
        return true;
    }

    private static KeyStore openStore() throws IOException, GeneralSecurityException {
        KeyStore store = KeyStore.getInstance(PROVIDER);
        store.load(null);
        return store;
    }

    private static SecretKey createKey() throws GeneralSecurityException {
        KeyGenerator generator = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, PROVIDER);
        generator.init(new KeyGenParameterSpec.Builder(ALIAS, KeyProperties.PURPOSE_ENCRYPT | KeyProperties.PURPOSE_DECRYPT)
                .setKeySize(256)
                .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
                .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
                .setRandomizedEncryptionRequired(true)
                .build());
        return generator.generateKey();
    }
}
