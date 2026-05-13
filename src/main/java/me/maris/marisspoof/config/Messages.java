package me.maris.marisspoof.config;

import java.io.File;
import me.maris.marisspoof.MarisSpoofPlugin;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.serializer.legacy.LegacyComponentSerializer;
import org.bukkit.configuration.file.YamlConfiguration;

public record Messages(
        String prefix,
        String modsAlertLine,
        String brandAlertLine,
        String brandSpoofAlertLine,
        String unauthorizedModKick,
        String opsecKick,
        String clientSpooferKick,
        String noModsFound,
        String reloaded,
        String playerNotFound,
        String noPermission,
        String alertsDisabled,
        String alertsEnabled,
        String translateSent
) {
    private static final String DEFAULT_PREFIX = "&#FFD900modchecker &7» ";
    private static final LegacyComponentSerializer LEGACY_SERIALIZER = LegacyComponentSerializer.builder()
            .character('&')
            .hexColors()
            .useUnusualXRepeatedCharacterHexFormat()
            .build();

    public static Messages load(MarisSpoofPlugin plugin) {
        File file = new File(plugin.getDataFolder(), "message.yml");
        YamlConfiguration yaml = YamlConfiguration.loadConfiguration(file);
        String prefix = yaml.getString("prefix", DEFAULT_PREFIX);
        return new Messages(
                prefix,
                yaml.getString("mods-alert-line", prefix + "&#FFD900%player% &7suspected of using mods: &#0098FF%mods%"),
                yaml.getString("brand-alert-line", prefix + "&#FFD900%player% &7has joined and used &#00FF83%brands% &7for version &#00FF83%version%"),
                yaml.getString("brand-spoof-alert-line", prefix + "&#FFD900%player% &7may be spoofing client brand &#00FF83%brand% &7(%reason%)"),
                yaml.getString("unauthorized-mod-kick", String.join("\n",
                        "&#FF0000Unauthorized mod detected",
                        "",
                        "&fDetected mod: &7%labels%",
                        "",
                        "&fPlease remove the mod before joining the server.",
                        "",
                        "&7Contact support at",
                        "&#008DFFdiscord.gg/example")),
                yaml.getString("opsec-kick", "&fPlease delete &#FCFF00Opsec &fbefore joining the server."),
                yaml.getString("clientspoofer-kick", "&fPlease delete &#FFD900ClientSpoofer &fbefore accessing the server."),
                yaml.getString("no-mods-found", prefix + "&#FFD900%player% &7has no detected mods."),
                yaml.getString("reloaded", prefix + "&aPlugin reloaded."),
                yaml.getString("player-not-found", prefix + "&cPlayer not found."),
                yaml.getString("no-permission", "%prefix%&cYou do not have permission."),
                yaml.getString("alerts-disabled", "&7You have disabled modchecker alerts."),
                yaml.getString("alerts-enabled", "&7You have enabled modchecker alerts."),
                yaml.getString("translate-sent", "&7You have sent translatable keys to &#FCFF00%player%")
        );
    }

    public Component format(String raw) {
        return LEGACY_SERIALIZER.deserialize(raw.replace("%prefix%", this.prefix));
    }

    public Component format(String raw, String placeholder, String value) {
        return format(raw.replace(placeholder, value));
    }

    public Component format(String raw, String placeholderA, String valueA, String placeholderB, String valueB) {
        return format(raw.replace(placeholderA, valueA).replace(placeholderB, valueB));
    }

    public Component format(String raw, String placeholderA, String valueA, String placeholderB, String valueB, String placeholderC, String valueC) {
        return format(raw
                .replace(placeholderA, valueA)
                .replace(placeholderB, valueB)
                .replace(placeholderC, valueC));
    }
}
