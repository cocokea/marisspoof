package me.maris.marisspoof.brand;

import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import me.maris.marisspoof.MarisSpoofPlugin;
import me.maris.marisspoof.PluginConfig;
import me.maris.marisspoof.alert.AlertService;
import me.maris.marisspoof.platform.ClientInfo;
import org.bukkit.entity.Player;

public final class BrandSpoofService {
    private static final List<String> MODDED_CHANNEL_PREFIXES = List.of(
            "fml:",
            "forge:",
            "neoforge:",
            "fabric:",
            "quilt:",
            "wdl:"
    );
    private static final List<String> MODDED_CHANNEL_EXACT = List.of(
            "fml",
            "forge",
            "fabric-networking-api-v1:main",
            "fabric-screen-handler-api-v1:open_screen"
    );
    private final MarisSpoofPlugin plugin;
    private final PluginConfig config;
    private final AlertService alertService;
    private final Set<UUID> alerted = ConcurrentHashMap.newKeySet();

    public BrandSpoofService(MarisSpoofPlugin plugin, PluginConfig config, AlertService alertService) {
        this.plugin = plugin;
        this.config = config;
        this.alertService = alertService;
    }

    public void scheduleJoinCheck(Player player) {
        if (!this.config.antiSpoofBrand()) {
            return;
        }
        this.plugin.platformScheduler().runPlayerLater(player, 20L, new CheckTask(this, player));
    }

    public void scheduleProbeCheck(Player player) {
        if (!this.config.antiSpoofBrand()) {
            return;
        }
        this.plugin.platformScheduler().runPlayer(player, new CheckTask(this, player));
    }

    public void clear(UUID playerId) {
        this.alerted.remove(playerId);
    }

    private void check(Player player) {
        if (!player.isOnline()) {
            return;
        }
        if (!this.alerted.add(player.getUniqueId())) {
            return;
        }
        ClientInfo clientInfo = this.plugin.clientPlatformResolver().resolve(player);
        String reason = detectReason(clientInfo);
        if (reason == null) {
            this.alerted.remove(player.getUniqueId());
            return;
        }
        this.alertService.broadcastBrandSpoofAlert(player, clientInfo, reason);
        debug("Detected suspicious client brand for " + player.getName()
                + ": reason=" + reason
                + ", rawBrand='" + clientInfo.rawBrand() + '\''
                + ", channels=" + clientInfo.pluginChannels());
    }

    private String detectReason(ClientInfo clientInfo) {
        if (clientInfo.claimedBedrock() && !clientInfo.verifiedBedrock()) {
            return "claims Bedrock without Floodgate/Geyser verification";
        }
        if (clientInfo.verifiedBedrock()) {
            return null;
        }

        String rawBrand = clientInfo.rawBrand() == null ? "" : clientInfo.rawBrand().trim();
        if (rawBrand.isBlank()) {
            return null;
        }
        if (!looksVanillaish(rawBrand)) {
            return null;
        }

        Set<String> suspiciousChannels = findSuspiciousChannels(clientInfo.pluginChannels());
        if (!suspiciousChannels.isEmpty()) {
            return "claims vanilla but exposes modded channels: " + String.join(", ", suspiciousChannels);
        }
        return null;
    }

    private boolean looksVanillaish(String rawBrand) {
        String lower = rawBrand.toLowerCase(Locale.ROOT);
        return lower.equals("vanilla") || lower.equals("unknown");
    }

    private Set<String> findSuspiciousChannels(List<String> channels) {
        Set<String> suspicious = new LinkedHashSet<>();
        for (String channel : channels) {
            if (channel == null || channel.isBlank()) {
                continue;
            }
            String lower = channel.toLowerCase(Locale.ROOT);
            if (MODDED_CHANNEL_EXACT.contains(lower)) {
                suspicious.add(channel);
                continue;
            }
            for (String prefix : MODDED_CHANNEL_PREFIXES) {
                if (lower.startsWith(prefix)) {
                    suspicious.add(channel);
                    break;
                }
            }
        }
        return suspicious;
    }

    private void debug(String message) {
        if (this.config.debug()) {
            this.plugin.getLogger().info("[Debug] " + message);
        }
    }

    private static final class CheckTask implements Runnable {
        private final BrandSpoofService service;
        private final Player player;

        private CheckTask(BrandSpoofService service, Player player) {
            this.service = service;
            this.player = player;
        }

        @Override
        public void run() {
            this.service.check(this.player);
        }
    }
}
