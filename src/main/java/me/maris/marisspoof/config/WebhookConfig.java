package me.maris.marisspoof.config;

import java.io.File;
import org.bukkit.configuration.file.YamlConfiguration;
import me.maris.marisspoof.MarisSpoofPlugin;

public record WebhookConfig(
        boolean enabled,
        String url,
        String username,
        String avatarUrl,
        String title,
        String description,
        String footer,
        int color,
        boolean showVersion,
        boolean showBrand
) {
    public static final String DEFAULT_AVATAR_URL = "https://i.pinimg.com/736x/c3/24/2b/c3242b34eb235ae3e79fe6f9bb7d56c8.jpg";

    public static WebhookConfig load(MarisSpoofPlugin plugin) {
        File file = new File(plugin.getDataFolder(), "webhooks.yml");
        YamlConfiguration yaml = YamlConfiguration.loadConfiguration(file);
        String avatarUrl = yaml.getString("discord.avatar-url", "");
        if (avatarUrl == null || avatarUrl.isBlank()) {
            avatarUrl = DEFAULT_AVATAR_URL;
        }
        return new WebhookConfig(
                yaml.getBoolean("discord.enabled", false),
                yaml.getString("discord.url", ""),
                yaml.getString("discord.username", "MarisSpoof"),
                avatarUrl,
                yaml.getString("discord.embed.title", "MarisSpoof Detection"),
                yaml.getString("discord.embed.description", "%player% triggered %type%."),
                yaml.getString("discord.embed.footer", "MarisSpoof"),
                yaml.getInt("discord.embed.color", 16766720),
                yaml.getBoolean("discord.embed.show-version", true),
                yaml.getBoolean("discord.embed.show-brand", true)
        );
    }
}
