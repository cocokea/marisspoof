package me.maris.marisspoof.license;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.GeneralSecurityException;
import java.security.MessageDigest;
import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;
import java.time.Instant;
import java.util.Base64;
import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;

final class ProtectedEngineCache {
    private static final long DEFAULT_TTL_SECONDS = 6L * 60L * 60L;
    private static final String LEGACY_FILE = ".runtime.bin";
    private static final String LEGACY_DIR_FILE = "cache/protected-engine.cache";

    private final Path dataFolder;
    private final String jdbcUrl;

    ProtectedEngineCache(Path dataFolder) {
        this.dataFolder = dataFolder;
        this.jdbcUrl = "jdbc:sqlite:" + dataFolder.resolve("marisspoof.db").toAbsolutePath();
    }

    RemoteClassPayload read() {
        migrateLegacyFileIfPresent();
        try {
            ensureSchema();
            try (Connection connection = connection();
                 PreparedStatement statement = connection.prepareStatement(
                         "SELECT class_name, nonce, payload, signature, cached_at FROM marisspoof_runtime_cache WHERE cache_key = 1")) {
                try (ResultSet result = statement.executeQuery()) {
                    if (!result.next()) {
                        return null;
                    }
                    long cachedAt = result.getLong("cached_at");
                    if (isExpired(cachedAt)) {
                        deleteRow(connection);
                        return null;
                    }
                    return new RemoteClassPayload(
                            result.getString("class_name"),
                            result.getString("nonce"),
                            result.getString("payload"),
                            result.getString("signature")
                    );
                }
            }
        } catch (SQLException ignored) {
            return null;
        }
    }

    void write(RemoteClassPayload payload) {
        migrateLegacyFileIfPresent();
        try {
            ensureSchema();
            try (Connection connection = connection();
                 PreparedStatement statement = connection.prepareStatement(
                         "INSERT INTO marisspoof_runtime_cache(cache_key, class_name, nonce, payload, signature, cached_at) " +
                                 "VALUES(1, ?, ?, ?, ?, ?) " +
                                 "ON CONFLICT(cache_key) DO UPDATE SET class_name = excluded.class_name, nonce = excluded.nonce, " +
                                 "payload = excluded.payload, signature = excluded.signature, cached_at = excluded.cached_at")) {
                statement.setString(1, payload.className());
                statement.setString(2, payload.nonce());
                statement.setString(3, payload.payload());
                statement.setString(4, payload.signature());
                statement.setLong(5, Instant.now().getEpochSecond());
                statement.executeUpdate();
            }
            cleanupLegacyFiles();
        } catch (SQLException ignored) {
        }
    }

    private void ensureSchema() throws SQLException {
        try {
            Files.createDirectories(this.dataFolder);
        } catch (IOException ignored) {
        }
        try (Connection connection = connection(); Statement statement = connection.createStatement()) {
            statement.executeUpdate(
                    "CREATE TABLE IF NOT EXISTS marisspoof_runtime_cache (" +
                            "cache_key INTEGER PRIMARY KEY," +
                            "class_name TEXT NOT NULL," +
                            "nonce TEXT NOT NULL," +
                            "payload TEXT NOT NULL," +
                            "signature TEXT NOT NULL," +
                            "cached_at INTEGER NOT NULL" +
                            ")"
            );
        }
    }

    private Connection connection() throws SQLException {
        return DriverManager.getConnection(this.jdbcUrl);
    }

    private void deleteRow(Connection connection) throws SQLException {
        try (PreparedStatement statement = connection.prepareStatement(
                "DELETE FROM marisspoof_runtime_cache WHERE cache_key = 1")) {
            statement.executeUpdate();
        }
    }

    private void migrateLegacyFileIfPresent() {
        Path legacyPrimary = this.dataFolder.resolve(LEGACY_FILE);
        Path legacySecondary = this.dataFolder.resolve(LEGACY_DIR_FILE);
        Path source = Files.exists(legacyPrimary) ? legacyPrimary : (Files.exists(legacySecondary) ? legacySecondary : null);
        if (source == null) {
            return;
        }
        try {
            String body = Files.readString(source, StandardCharsets.UTF_8);
            String className = extract(body, "className");
            String nonce = extract(body, "nonce");
            String payload = extract(body, "payload");
            String signature = extract(body, "signature");
            String cachedAt = extract(body, "cachedAt");
            if (className == null || nonce == null || payload == null || signature == null || cachedAt == null) {
                cleanupLegacyFiles();
                return;
            }
            long cachedEpochSeconds;
            try {
                cachedEpochSeconds = Long.parseLong(cachedAt);
            } catch (NumberFormatException ignored) {
                cleanupLegacyFiles();
                return;
            }
            if (isExpired(cachedEpochSeconds)) {
                cleanupLegacyFiles();
                return;
            }
            ensureSchema();
            try (Connection connection = connection();
                 PreparedStatement statement = connection.prepareStatement(
                         "INSERT INTO marisspoof_runtime_cache(cache_key, class_name, nonce, payload, signature, cached_at) " +
                                 "VALUES(1, ?, ?, ?, ?, ?) " +
                                 "ON CONFLICT(cache_key) DO NOTHING")) {
                statement.setString(1, className);
                statement.setString(2, nonce);
                statement.setString(3, payload);
                statement.setString(4, signature);
                statement.setLong(5, cachedEpochSeconds);
                statement.executeUpdate();
            }
        } catch (IOException | SQLException ignored) {
        } finally {
            cleanupLegacyFiles();
        }
    }

    private void cleanupLegacyFiles() {
        try {
            Files.deleteIfExists(this.dataFolder.resolve(LEGACY_FILE));
        } catch (IOException ignored) {
        }
        Path legacyNested = this.dataFolder.resolve(LEGACY_DIR_FILE);
        try {
            Files.deleteIfExists(legacyNested);
        } catch (IOException ignored) {
        }
        Path legacyDir = this.dataFolder.resolve("cache");
        try {
            if (Files.exists(legacyDir)) {
                try (var stream = Files.list(legacyDir)) {
                    if (stream.findAny().isEmpty()) {
                        Files.deleteIfExists(legacyDir);
                    }
                }
            }
        } catch (IOException ignored) {
        }
    }

    private boolean isExpired(long cachedEpochSeconds) {
        long now = Instant.now().getEpochSecond();
        return now - cachedEpochSeconds > DEFAULT_TTL_SECONDS;
    }

    private String extract(String json, String field) {
        String pattern = "\"" + field + "\"";
        int start = json.indexOf(pattern);
        if (start < 0) {
            return null;
        }
        int colon = json.indexOf(':', start + pattern.length());
        if (colon < 0) {
            return null;
        }
        int quoteStart = json.indexOf('"', colon + 1);
        if (quoteStart < 0) {
            return null;
        }
        StringBuilder out = new StringBuilder();
        boolean escaped = false;
        for (int i = quoteStart + 1; i < json.length(); i++) {
            char current = json.charAt(i);
            if (escaped) {
                out.append(current);
                escaped = false;
                continue;
            }
            if (current == '\\') {
                escaped = true;
                continue;
            }
            if (current == '"') {
                return out.toString();
            }
            out.append(current);
        }
        return null;
    }

    static String computeSignature(String className, String nonce, String payload, String key, String secret) throws GeneralSecurityException {
        Mac mac = Mac.getInstance("HmacSHA256");
        mac.init(new SecretKeySpec(buildSignatureKey(key, secret), "HmacSHA256"));
        String input = className + "|" + nonce + "|" + payload;
        return Base64.getEncoder().encodeToString(mac.doFinal(input.getBytes(StandardCharsets.UTF_8)));
    }

    private static byte[] buildSignatureKey(String key, String secret) throws GeneralSecurityException {
        MessageDigest digest = MessageDigest.getInstance("SHA-256");
        return digest.digest((secret + "|" + key).getBytes(StandardCharsets.UTF_8));
    }
}
