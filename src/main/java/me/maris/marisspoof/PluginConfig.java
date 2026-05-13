package me.maris.marisspoof;

import java.io.File;
import java.util.Locale;
import org.bukkit.NamespacedKey;
import org.bukkit.Sound;
import org.bukkit.Registry;
import org.bukkit.configuration.file.FileConfiguration;
import org.bukkit.configuration.file.YamlConfiguration;

public record PluginConfig(
        boolean checkOnJoin,
        boolean debug,
        boolean opsecDetector,
        boolean antiSpoofBrand,
        String baselineText,
        long closeDelayTicks,
        long signResponseTimeoutTicks,
        long signRetryDelayTicks,
        long delaySeconds,
        int pipelineBurstSize,
        long pipelineBurstIntervalTicks,
        int maxSignKeysPerProbe,
        int signMaxAttempts,
        int warningKickAmount,
        String punishCommand,
        boolean clientSpooferGuard,
        int anvilWindowId,
        Sound alertSound,
        Sound alertsEnabledSound,
        Sound alertsDisabledSound,
        Sound translateSentSound,
        Sound noModsFoundSound,
        String databaseType,
        String sqliteFile,
        String mysqlHost,
        int mysqlPort,
        String mysqlDatabase,
        String mysqlUsername,
        String mysqlPassword
) {
    public static PluginConfig load(MarisSpoofPlugin plugin) {
        FileConfiguration config = plugin.getConfig();
        YamlConfiguration sounds = YamlConfiguration.loadConfiguration(new File(plugin.getDataFolder(), "sounds.yml"));
        Sound alertSound = sound(sounds.getString("alert", "BLOCK_NOTE_BLOCK_BELL"), Sound.BLOCK_NOTE_BLOCK_BELL);
        Sound alertsEnabledSound = sound(sounds.getString("alerts-enabled", "BLOCK_BEACON_ACTIVATE"), Sound.BLOCK_BEACON_ACTIVATE);
        Sound alertsDisabledSound = sound(sounds.getString("alerts-disabled", "BLOCK_BEACON_DEACTIVATE"), Sound.BLOCK_BEACON_DEACTIVATE);
        Sound translateSentSound = sound(sounds.getString("translate-sent", "BLOCK_NOTE_BLOCK_COW_BELL"), Sound.BLOCK_NOTE_BLOCK_COW_BELL);
        Sound noModsFoundSound = sound(sounds.getString("no-mods-found", "ENTITY_VILLAGER_NO"), Sound.ENTITY_VILLAGER_NO);
        return new PluginConfig(
                config.getBoolean("check-on-join", true),
                config.getBoolean("debug", false),
                config.getBoolean("opsec-detector", true),
                config.getBoolean("anti-brand-spoof.enabled", true),
                "Title Screen",
                config.getLong("close-delay-ticks", 0L),
                Math.max(5L, config.getLong("sign-response-timeout-ticks", 12L)),
                Math.max(1L, config.getLong("sign-retry-delay-ticks", 4L)),
                Math.max(0L, config.getLong("delay-seconds", 1L)),
                24,
                1L,
                4,
                Math.max(1, config.getInt("sign-max-attempts", 2)),
                config.getInt("warning-kick-amount", 2),
                config.getString("punish-command", "tempban %player% 15m using prohibited mods"),
                config.getBoolean("clientspoofer.strict-vanilla-guard", true),
                21,
                alertSound,
                alertsEnabledSound,
                alertsDisabledSound,
                translateSentSound,
                noModsFoundSound,
                config.getString("database.type", "sqlite"),
                config.getString("database.sqlite-file", "marisspoof.db"),
                config.getString("database.mysql.host", "localhost"),
                config.getInt("database.mysql.port", 3306),
                config.getString("database.mysql.database", "marisspoof"),
                config.getString("database.mysql.username", "root"),
                config.getString("database.mysql.password", "")
        );
    }


    private static Sound sound(String configuredSound, Sound fallback) {
        if (configuredSound == null || configuredSound.isBlank()) {
            return fallback;
        }
        String normalized = configuredSound.trim();
        NamespacedKey configuredKey = NamespacedKey.fromString(normalized.toLowerCase(Locale.ROOT));
        if (configuredKey != null) {
            Sound namespacedSound = Registry.SOUNDS.get(configuredKey);
            if (namespacedSound != null) {
                return namespacedSound;
            }
        }

        String legacyName = normalized.toUpperCase(Locale.ROOT);
        for (Sound sound : Registry.SOUNDS) {
            NamespacedKey key = Registry.SOUNDS.getKey(sound);
            if (key == null) {
                continue;
            }
            String enumLikeName = key.getKey()
                    .replace('.', '_')
                    .toUpperCase(Locale.ROOT);
            if (enumLikeName.equals(legacyName)) {
                return sound;
            }
        }
        return fallback;
    }
}
