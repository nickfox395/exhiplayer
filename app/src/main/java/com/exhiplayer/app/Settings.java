package com.exhiplayer.app;

import android.content.Context;
import android.content.SharedPreferences;
import java.io.IOException;
import java.security.GeneralSecurityException;
import java.util.Locale;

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

        Source withDirectory(String path) {
            return new Source(host, port, username, password, path, encoding);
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

    private final SharedPreferences preferences;
    private final PasswordProtection passwordProtection;

    Settings(Context context) {
        preferences = context.getSharedPreferences("settings", Context.MODE_PRIVATE);
        passwordProtection = new PasswordProtection(context);
    }

    Loaded load() {
        String password = "";
        boolean credentialError = false;
        try {
            String encrypted = preferences.getString("password", "");
            if (!encrypted.isEmpty()) password = passwordProtection.decrypt(encrypted);
        } catch (GeneralSecurityException | IOException | IllegalArgumentException exception) {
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
        String encrypted = source.password().isEmpty() ? "" : passwordProtection.encrypt(source.password());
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

}
