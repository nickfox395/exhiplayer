package com.exhiplayer.app;

import android.content.Context;
import android.content.SharedPreferences;
import android.security.keystore.KeyGenParameterSpec;
import android.security.keystore.KeyProperties;
import android.util.Base64;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.security.GeneralSecurityException;
import java.security.KeyStore;
import java.util.Locale;

import javax.crypto.Cipher;
import javax.crypto.KeyGenerator;
import javax.crypto.SecretKey;
import javax.crypto.spec.GCMParameterSpec;

final class Settings {
    static final int DEFAULT_SYNC_MINUTES = 5;
    static final int MAX_SYNC_MINUTES = 1440;
    enum Repeat { ALL, ONE, OFF }
    enum Order { ASCENDING, DESCENDING, SHUFFLE }

    record Source(String host, int port, String username, String password,
                  String directory, String encoding) {
        boolean configured() {
            return !host.isEmpty();
        }

        String id() {
            return String.join("\n", host.toLowerCase(Locale.ROOT), Integer.toString(port),
                    username, directory, encoding);
        }

        String displayAddress() {
            String address = host.contains(":") ? "[" + host + "]" : host;
            return port == 21 ? address : address + ":" + port;
        }
    }

    record Config(Source source, Repeat repeat, Order order, boolean autoPlay,
                  boolean startupSync, boolean stayAwake, boolean periodicSync, int syncMinutes) {}

    record Loaded(Config config, boolean credentialError) {}

    private static final String KEY_ALIAS = "exhiplayer.ftp.password";
    private final SharedPreferences preferences;

    Settings(Context context) {
        preferences = context.getSharedPreferences("settings", Context.MODE_PRIVATE);
    }

    Loaded load() {
        String password = "";
        boolean credentialError = false;
        try {
            String encrypted = preferences.getString("password", "");
            if (!encrypted.isEmpty()) {
                String[] parts = encrypted.split(":", 2);
                Cipher cipher = Cipher.getInstance("AES/GCM/NoPadding");
                cipher.init(Cipher.DECRYPT_MODE, passwordKey(),
                        new GCMParameterSpec(128, Base64.decode(parts[0], Base64.NO_WRAP)));
                password = new String(cipher.doFinal(Base64.decode(parts[1], Base64.NO_WRAP)),
                        StandardCharsets.UTF_8);
            }
        } catch (GeneralSecurityException | IOException | IllegalArgumentException
                 | IndexOutOfBoundsException exception) {
            credentialError = true;
        }
        Source source = new Source(preferences.getString("host", ""), preferences.getInt("port", 21),
                preferences.getString("username", "anonymous"), password,
                preferences.getString("directory", "/"), preferences.getString("encoding", "UTF-8"));
        Config config = new Config(source, Repeat.valueOf(preferences.getString("repeat", "ALL")),
                Order.valueOf(preferences.getString("order", "ASCENDING")),
                preferences.getBoolean("autoplay", true), preferences.getBoolean("startup_sync", true),
                preferences.getBoolean("stay_awake", true),
                preferences.getBoolean("periodic_sync", false),
                Math.max(1, Math.min(MAX_SYNC_MINUTES,
                        preferences.getInt("sync_minutes", DEFAULT_SYNC_MINUTES))));
        return new Loaded(config, credentialError);
    }

    void save(Config config) throws GeneralSecurityException, IOException {
        Source source = config.source();
        String encrypted = "";
        if (!source.password().isEmpty()) {
            Cipher cipher = Cipher.getInstance("AES/GCM/NoPadding");
            cipher.init(Cipher.ENCRYPT_MODE, passwordKey());
            encrypted = Base64.encodeToString(cipher.getIV(), Base64.NO_WRAP) + ":"
                    + Base64.encodeToString(cipher.doFinal(source.password().getBytes(
                            StandardCharsets.UTF_8)), Base64.NO_WRAP);
        }
        boolean saved = preferences.edit()
                .putString("host", source.host())
                .putInt("port", source.port())
                .putString("username", source.username())
                .putString("password", encrypted)
                .putString("directory", source.directory())
                .putString("encoding", source.encoding())
                .putString("repeat", config.repeat().name())
                .putString("order", config.order().name())
                .putBoolean("autoplay", config.autoPlay())
                .putBoolean("startup_sync", config.startupSync())
                .putBoolean("stay_awake", config.stayAwake())
                .putBoolean("periodic_sync", config.periodicSync())
                .putInt("sync_minutes", config.syncMinutes())
                .commit();
        if (!saved) throw new IOException("Settings write failed");
    }

    private SecretKey passwordKey() throws GeneralSecurityException, IOException {
        KeyStore keyStore = KeyStore.getInstance("AndroidKeyStore");
        keyStore.load(null);
        SecretKey key = (SecretKey) keyStore.getKey(KEY_ALIAS, null);
        if (key != null) return key;

        KeyGenerator generator = KeyGenerator.getInstance(
                KeyProperties.KEY_ALGORITHM_AES, "AndroidKeyStore");
        generator.init(new KeyGenParameterSpec.Builder(KEY_ALIAS,
                KeyProperties.PURPOSE_ENCRYPT | KeyProperties.PURPOSE_DECRYPT)
                .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
                .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
                .build());
        return generator.generateKey();
    }
}
