package me.maris.marisspoof.license;

import java.io.IOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.security.GeneralSecurityException;
import java.security.MessageDigest;
import java.lang.reflect.Method;
import java.time.Duration;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Base64;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import javax.crypto.Cipher;
import javax.crypto.spec.GCMParameterSpec;
import javax.crypto.spec.SecretKeySpec;
import me.maris.marisspoof.MarisSpoofPlugin;
import me.maris.marisspoof.engine.AnalysisResult;
import me.maris.marisspoof.engine.DetectionType;
import me.maris.marisspoof.engine.ProbeAnalyzer;
import me.maris.marisspoof.engine.ProbeDefinition;
import me.maris.marisspoof.engine.RawProbeResponse;

final class RemoteEngineClient {
    private static final String ENGINE_ENDPOINT = "/api/protected/probe-engine";
    private static final int GCM_TAG_BITS = 128;
    private static final String DEFAULT_SIGNATURE_SECRET = "c1ebcqcb17cr12cev1ytce81tv18ec198c1tecv91c1sjqdqkdqkdqjd";
    private final MarisSpoofPlugin plugin;
    private final HttpClient httpClient;
    private final ProtectedEngineCache cache;
    private volatile String lastFailureReason = "unknown";

    RemoteEngineClient(MarisSpoofPlugin plugin, HttpClient httpClient) {
        this.plugin = plugin;
        this.httpClient = httpClient;
        this.cache = new ProtectedEngineCache(plugin.getDataFolder().toPath());
    }

    ProbeAnalyzer load(String baseUrl, String licenseKey, String ipAddress) {
        RemoteClassPayload payload = null;
        try {
            payload = fetchPayload(baseUrl, licenseKey, ipAddress);
            if (payload != null) {
                this.cache.write(payload);
                this.lastFailureReason = "none";
            }
        } catch (Throwable throwable) {
            this.lastFailureReason = "fetch_failed:" + throwable.getClass().getSimpleName();
        }
        if (payload == null) {
            payload = this.cache.read();
            if (payload != null) {
                this.lastFailureReason = "using_cache";
            }
        }
        if (payload == null || payload.className().isBlank() || payload.nonce().isBlank() || payload.payload().isBlank() || payload.signature().isBlank()) {
            this.lastFailureReason = "payload_missing";
            return null;
        }
        try {
            String expected = ProtectedEngineCache.computeSignature(payload.className(), payload.nonce(), payload.payload(), licenseKey, resolveSignatureSecret());
            if (!MessageDigest.isEqual(expected.getBytes(StandardCharsets.UTF_8), payload.signature().getBytes(StandardCharsets.UTF_8))) {
                this.lastFailureReason = "signature_mismatch";
                return null;
            }
            byte[] classBytes = decryptPayload(licenseKey, payload.nonce(), payload.payload());
            RemoteProtectedClassLoader classLoader = new RemoteProtectedClassLoader(this.plugin.getClass().getClassLoader());
            Class<?> loaded = classLoader.define(payload.className(), classBytes);
            Object instance = loaded.getDeclaredConstructor().newInstance();
            if (instance instanceof ProbeAnalyzer analyzer) {
                this.lastFailureReason = "none";
                return analyzer;
            }
            Method fallback = loaded.getMethod("analyzeMap", Map.class);
            this.lastFailureReason = "none";
            return response -> {
                try {
                    @SuppressWarnings("unchecked")
                    Map<String, Object> out = (Map<String, Object>) fallback.invoke(instance, toPayloadMap(response));
                    return fromResultMap(out);
                } catch (Throwable ignored) {
                    return new AnalysisResult(List.of(), DetectionType.NONE);
                }
            };
        } catch (Throwable throwable) {
            this.lastFailureReason = "load_failed:" + throwable.getClass().getSimpleName();
            return null;
        }
    }

    private RemoteClassPayload fetchPayload(String baseUrl, String licenseKey, String ipAddress) throws IOException, InterruptedException {
        String url = baseUrl + ENGINE_ENDPOINT;
        String requestBody = "{\"plugin\":\"MarisSpoof\",\"key\":\"" + escapeJson(licenseKey) + "\"}";
        HttpRequest request = HttpRequest.newBuilder()
                .uri(URI.create(url))
                .timeout(Duration.ofSeconds(8))
                .header("Content-Type", "application/json")
                .header("X-Forwarded-For", ipAddress)
                .POST(HttpRequest.BodyPublishers.ofString(requestBody, StandardCharsets.UTF_8))
                .build();
        HttpResponse<String> response = this.httpClient.send(request, HttpResponse.BodyHandlers.ofString(StandardCharsets.UTF_8));
        if (response.statusCode() < 200 || response.statusCode() >= 300) {
            this.lastFailureReason = "http_" + response.statusCode();
            return null;
        }
        String body = response.body();
        String className = extractJsonString(body, "className");
        String nonce = extractJsonString(body, "nonce");
        String payload = extractJsonString(body, "payload");
        String signature = extractJsonString(body, "signature");
        if (className == null || nonce == null || payload == null || signature == null) {
            this.lastFailureReason = "json_parse_failed";
            return null;
        }
        return new RemoteClassPayload(className, nonce, payload, signature);
    }

    private byte[] decryptPayload(String licenseKey, String nonceBase64, String payloadBase64) throws GeneralSecurityException {
        byte[] nonce = Base64.getDecoder().decode(nonceBase64);
        byte[] payload = Base64.getDecoder().decode(payloadBase64);
        Cipher cipher = Cipher.getInstance("AES/GCM/NoPadding");
        cipher.init(Cipher.DECRYPT_MODE, buildSecretKey(licenseKey), new GCMParameterSpec(GCM_TAG_BITS, nonce));
        return cipher.doFinal(payload);
    }

    private SecretKeySpec buildSecretKey(String licenseKey) throws GeneralSecurityException {
        MessageDigest digest = MessageDigest.getInstance("SHA-256");
        byte[] keyBytes = digest.digest(("MarisSpoof|" + licenseKey).getBytes(StandardCharsets.UTF_8));
        return new SecretKeySpec(keyBytes, "AES");
    }

    private String resolveSignatureSecret() {
        String env = System.getenv("MARIS_PROTECTED_SECRET");
        return env != null && !env.isBlank() ? env.trim() : DEFAULT_SIGNATURE_SECRET;
    }

    private String extractJsonString(String json, String field) {
        if (json == null || json.isBlank()) {
            return null;
        }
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

    private String escapeJson(String value) {
        return value.replace("\\", "\\\\").replace("\"", "\\\"");
    }

    private Map<String, Object> toPayloadMap(RawProbeResponse response) {
        Map<String, Object> payload = new HashMap<>();
        payload.put("lines", Arrays.asList(response.lines()));
        payload.put("baseline", response.baseline());
        payload.put("token", response.token());
        payload.put("rawBrand", response.rawBrand());
        payload.put("opsecDetector", response.opsecDetector());
        payload.put("clientSpooferGuard", response.clientSpooferGuard());
        List<Map<String, Object>> definitions = new ArrayList<>();
        for (ProbeDefinition definition : response.definitions()) {
            Map<String, Object> row = new HashMap<>();
            row.put("translationKey", definition.translationKey());
            row.put("label", definition.label());
            row.put("alert", definition.alert());
            row.put("punish", definition.punish());
            row.put("method", definition.method());
            definitions.add(row);
        }
        payload.put("definitions", definitions);
        return payload;
    }

    private AnalysisResult fromResultMap(Map<String, Object> out) {
        if (out == null) {
            return new AnalysisResult(List.of(), DetectionType.NONE);
        }
        List<String> labels = new ArrayList<>();
        Object labelsValue = out.get("detectedLabels");
        if (labelsValue instanceof List<?> list) {
            for (Object entry : list) {
                if (entry != null) {
                    labels.add(String.valueOf(entry));
                }
            }
        }
        String typeName = String.valueOf(out.getOrDefault("type", "NONE"));
        DetectionType type;
        try {
            type = DetectionType.valueOf(typeName);
        } catch (IllegalArgumentException ignored) {
            type = DetectionType.NONE;
        }
        return new AnalysisResult(List.copyOf(labels), type);
    }

    String lastFailureReason() {
        return this.lastFailureReason;
    }
}
