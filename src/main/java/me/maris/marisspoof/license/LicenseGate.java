package me.maris.marisspoof.license;

import java.io.File;
import java.io.IOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.time.Duration;
import java.util.regex.Pattern;
import me.maris.marisspoof.MarisSpoofPlugin;
import me.maris.marisspoof.engine.ProbeAnalyzer;
import org.bukkit.Bukkit;
import org.bukkit.configuration.file.YamlConfiguration;

public final class LicenseGate {
    private static final String DEFAULT_BASE_URL = "http://mbasic8.pikamc.vn:25208";
    private static final String LICENSE_FILE_NAME = "license.yml";
    private static final String LICENSE_TEMPLATE = "input-key: \"PUT YOUR KEY HERE\" # Enter your key here\n";
    private static final Pattern OK_PATTERN = Pattern.compile("\"ok\"\\s*:\\s*true");
    private final MarisSpoofPlugin plugin;
    private final HttpClient httpClient;
    private final RemoteEngineClient remoteEngineClient;
    private String verifiedKey = "";
    private String verifiedIpAddress = "127.0.0.1";
    private String verifiedBuyerName = "Unknown";

    public LicenseGate(MarisSpoofPlugin plugin) {
        this.plugin = plugin;
        this.httpClient = HttpClient.newBuilder()
                .connectTimeout(Duration.ofSeconds(5))
                .build();
        this.remoteEngineClient = new RemoteEngineClient(plugin, this.httpClient);
    }

    public boolean ensureVerified() {
        File dataFolder = this.plugin.getDataFolder();
        if (!dataFolder.exists()) {
            dataFolder.mkdirs();
        }

        File licenseFile = new File(dataFolder, LICENSE_FILE_NAME);
        if (!licenseFile.exists()) {
            createLicenseFile(licenseFile);
            this.plugin.getLogger().warning("The license.yml file doesn't exist, but the system has created it. Please enter the key there.");
            return false;
        }

        String key = loadLicenseKey(licenseFile);
        if (key.isBlank() || key.equalsIgnoreCase("PUT YOUR KEY HERE")) {
            this.plugin.getLogger().severe("Your key is incorrect or has expired.");
            return false;
        }

        if (!verifyRemote(key)) {
            this.plugin.getLogger().severe("Your key is incorrect or has expired.");
            return false;
        }

        this.verifiedKey = key;
        this.plugin.getLogger().info("\u001B[32mVerified. You can now use the plugin's functionality.\u001B[0m");
        return true;
    }

    public String verifiedKey() {
        return this.verifiedKey;
    }

    public String verifiedBuyerName() {
        return this.verifiedBuyerName;
    }

    public ProbeAnalyzer loadProbeAnalyzer() {
        if (this.verifiedKey.isBlank()) {
            return null;
        }
        return this.remoteEngineClient.load(resolveBaseUrl(), this.verifiedKey, this.verifiedIpAddress);
    }

    public ProbeAnalyzer reloadProbeAnalyzer() {
        ProbeAnalyzer analyzer = loadProbeAnalyzer();
        if (analyzer == null) {
            this.plugin.getLogger().warning("Unable to load the protected probe analyzer from the license server. Reason=" + this.remoteEngineClient.lastFailureReason());
        }
        return analyzer;
    }

    private void createLicenseFile(File licenseFile) {
        try {
            Files.writeString(licenseFile.toPath(), LICENSE_TEMPLATE, StandardCharsets.UTF_8);
        } catch (IOException exception) {
            throw new IllegalStateException("Unable to create license.yml", exception);
        }
    }

    private String loadLicenseKey(File licenseFile) {
        YamlConfiguration yaml = YamlConfiguration.loadConfiguration(licenseFile);
        String inputKey = yaml.getString("input-key", "");
        return inputKey == null ? "" : inputKey.trim();
    }

    private boolean verifyRemote(String key) {
        this.verifiedIpAddress = resolveServerAddress();
        String url = resolveBaseUrl() + "/api/license/verify";
        String payload = "{\"plugin\":\"MarisSpoof\",\"key\":\"" + escapeJson(key) + "\"}";
        HttpRequest request = HttpRequest.newBuilder()
                .uri(URI.create(url))
                .timeout(Duration.ofSeconds(8))
                .header("Content-Type", "application/json")
                .header("X-Forwarded-For", this.verifiedIpAddress)
                .POST(HttpRequest.BodyPublishers.ofString(payload, StandardCharsets.UTF_8))
                .build();

        try {
            HttpResponse<String> response = this.httpClient.send(request, HttpResponse.BodyHandlers.ofString(StandardCharsets.UTF_8));
            if (response.statusCode() >= 200 && response.statusCode() < 300) {
                String body = response.body();
                if (OK_PATTERN.matcher(body).find()) {
                    String buyerName = extractJsonString(body, "buyerName");
                    if (buyerName != null && !buyerName.isBlank()) {
                        this.verifiedBuyerName = buyerName;
                    } else {
                        String userId = extractJsonString(body, "userId");
                        if (userId != null && !userId.isBlank()) {
                            this.verifiedBuyerName = userId;
                        }
                    }
                    return true;
                }
            }
            return false;
        } catch (InterruptedException exception) {
            Thread.currentThread().interrupt();
            return false;
        } catch (IOException exception) {
            return false;
        }
    }

    String resolveBaseUrl() {
        String env = System.getenv("MARIS_LICENSE_URL");
        if (env != null && !env.isBlank()) {
            return env.trim();
        }
        return DEFAULT_BASE_URL;
    }

    String resolveServerAddress() {
        try {
            HttpRequest request = HttpRequest.newBuilder()
                    .uri(URI.create("https://api.ipify.org"))
                    .timeout(Duration.ofSeconds(5))
                    .GET()
                    .build();
            HttpResponse<String> response = this.httpClient.send(request, HttpResponse.BodyHandlers.ofString(StandardCharsets.UTF_8));
            if (response.statusCode() >= 200 && response.statusCode() < 300) {
                String body = response.body() == null ? "" : response.body().trim();
                if (!body.isBlank()) {
                    return body;
                }
            }
        } catch (InterruptedException exception) {
            Thread.currentThread().interrupt();
        } catch (IOException ignored) {
        }

        try {
            return Bukkit.getIp() == null || Bukkit.getIp().isBlank() ? "127.0.0.1" : Bukkit.getIp().trim();
        } catch (Throwable ignored) {
            return "127.0.0.1";
        }
    }

    String escapeJson(String value) {
        return value.replace("\\", "\\\\").replace("\"", "\\\"");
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
}
