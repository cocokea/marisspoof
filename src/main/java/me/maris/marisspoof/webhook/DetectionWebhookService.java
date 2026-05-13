package me.maris.marisspoof.webhook;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.Collection;
import java.util.LinkedHashSet;
import java.util.Set;
import me.maris.marisspoof.MarisSpoofPlugin;
import me.maris.marisspoof.config.WebhookConfig;
import me.maris.marisspoof.platform.ClientInfo;
import org.bukkit.entity.Player;

public final class DetectionWebhookService {
    private final MarisSpoofPlugin plugin;
    private final WebhookConfig config;
    private final HttpClient client;

    public DetectionWebhookService(MarisSpoofPlugin plugin, WebhookConfig config) {
        this.plugin = plugin;
        this.config = config;
        this.client = HttpClient.newBuilder()
                .connectTimeout(Duration.ofSeconds(5))
                .build();
    }

    public void sendDetection(Player player, Collection<String> mods, ClientInfo clientInfo, String detectionType) {
        if (!this.config.enabled() || this.config.url().isBlank() || player == null || mods == null || mods.isEmpty()) {
            return;
        }
        String payload = payload(player, mods, clientInfo, detectionType);
        this.plugin.platformScheduler().runAsync(new PostWebhookTask(this, payload));
    }

    private void post(String payload) {
        try {
            HttpRequest request = HttpRequest.newBuilder()
                    .uri(URI.create(this.config.url()))
                    .header("Content-Type", "application/json")
                    .timeout(Duration.ofSeconds(10))
                    .POST(HttpRequest.BodyPublishers.ofString(payload, StandardCharsets.UTF_8))
                    .build();
            this.client.send(request, HttpResponse.BodyHandlers.discarding());
        } catch (Exception exception) {
            if (this.plugin.pluginConfig() != null && this.plugin.pluginConfig().debug()) {
                this.plugin.getLogger().warning("Webhook post failed: " + exception.getClass().getSimpleName());
            }
        }
    }

    private String payload(Player player, Collection<String> mods, ClientInfo clientInfo, String detectionType) {
        String joinedMods = joinUnique(mods);
        String description = this.config.description()
                .replace("%player%", player.getName())
                .replace("%type%", detectionType)
                .replace("%mods%", joinedMods);
        StringBuilder fields = new StringBuilder();
        appendField(fields, "Player", player.getName());
        appendField(fields, "Detection", detectionType);
        appendField(fields, "Mods", joinedMods);
        if (this.config.showVersion() && clientInfo != null && clientInfo.version() != null && !clientInfo.version().isBlank()) {
            appendField(fields, "Version", clientInfo.version());
        }
        if (this.config.showBrand() && clientInfo != null && clientInfo.brands() != null && !clientInfo.brands().isBlank()) {
            appendField(fields, "Brand", clientInfo.brands());
        }
        appendField(fields, "Server", this.plugin.getServer().getName());

        return "{"
                + "\"username\":\"" + escape(this.config.username()) + "\","
                + "\"avatar_url\":\"" + escape(this.config.avatarUrl()) + "\","
                + "\"embeds\":[{"
                + "\"title\":\"" + escape(this.config.title()) + "\","
                + "\"description\":\"" + escape(description) + "\","
                + "\"color\":" + this.config.color() + ","
                + "\"fields\":[" + fields + "],"
                + "\"footer\":{\"text\":\"" + escape(this.config.footer()) + "\"}"
                + "}]"
                + "}";
    }

    private void appendField(StringBuilder fields, String name, String value) {
        if (!fields.isEmpty()) {
            fields.append(',');
        }
        fields.append("{\"name\":\"")
                .append(escape(name))
                .append("\",\"value\":\"")
                .append(escape(value))
                .append("\",\"inline\":true}");
    }

    private static String joinUnique(Collection<String> values) {
        Set<String> unique = new LinkedHashSet<>();
        for (String value : values) {
            if (value != null && !value.isBlank()) {
                unique.add(value.trim());
            }
        }
        return String.join(", ", unique);
    }

    private static final class PostWebhookTask implements Runnable {
        private final DetectionWebhookService service;
        private final String payload;

        private PostWebhookTask(DetectionWebhookService service, String payload) {
            this.service = service;
            this.payload = payload;
        }

        @Override
        public void run() {
            this.service.post(this.payload);
        }
    }

    private static String escape(String input) {
        if (input == null) {
            return "";
        }
        return input
                .replace("\\", "\\\\")
                .replace("\"", "\\\"")
                .replace("\r", "")
                .replace("\n", "\\n");
    }
}

