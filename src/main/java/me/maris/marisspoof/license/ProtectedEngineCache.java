package me.maris.marisspoof.license;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.GeneralSecurityException;
import java.security.MessageDigest;
import java.time.Instant;
import java.util.Base64;
import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;

final class ProtectedEngineCache {
    private static final long DEFAULT_TTL_SECONDS = 6L * 60L * 60L;
    private final Path cacheFile;

    ProtectedEngineCache(Path dataFolder) {
        this.cacheFile = dataFolder.resolve("cache").resolve("protected-engine.cache");
    }

    RemoteClassPayload read() {
        if (!Files.exists(this.cacheFile)) {
            return null;
        }
        try {
            String body = Files.readString(this.cacheFile, StandardCharsets.UTF_8);
            String className = extract(body, "className");
            String nonce = extract(body, "nonce");
            String payload = extract(body, "payload");
            String signature = extract(body, "signature");
            String cachedAt = extract(body, "cachedAt");
            if (className == null || nonce == null || payload == null || signature == null || cachedAt == null) {
                return null;
            }
            long cachedEpochSeconds;
            try {
                cachedEpochSeconds = Long.parseLong(cachedAt);
            } catch (NumberFormatException ignored) {
                return null;
            }
            if (isExpired(cachedEpochSeconds)) {
                return null;
            }
            return new RemoteClassPayload(className, nonce, payload, signature);
        } catch (IOException ignored) {
            return null;
        }
    }

    void write(RemoteClassPayload payload) {
        try {
            Path parent = this.cacheFile.getParent();
            if (parent != null) {
                Files.createDirectories(parent);
            }
            String body = "{\"className\":\"" + escape(payload.className())
                    + "\",\"nonce\":\"" + escape(payload.nonce())
                    + "\",\"payload\":\"" + escape(payload.payload())
                    + "\",\"signature\":\"" + escape(payload.signature())
                    + "\",\"cachedAt\":\"" + Instant.now().getEpochSecond() + "\"}";
            Files.writeString(this.cacheFile, body, StandardCharsets.UTF_8);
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

    private String escape(String value) {
        return value.replace("\\", "\\\\").replace("\"", "\\\"");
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
