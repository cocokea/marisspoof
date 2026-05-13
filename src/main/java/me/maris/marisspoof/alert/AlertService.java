package me.maris.marisspoof.alert;

import java.util.Collection;
import java.util.LinkedHashSet;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import net.kyori.adventure.text.Component;
import me.maris.marisspoof.MarisSpoofPlugin;
import me.maris.marisspoof.PluginConfig;
import me.maris.marisspoof.config.Messages;
import me.maris.marisspoof.platform.ClientInfo;
import me.maris.marisspoof.webhook.DetectionWebhookService;
import org.bukkit.Bukkit;
import org.bukkit.command.CommandSender;
import org.bukkit.entity.Player;

public final class AlertService {
    private final MarisSpoofPlugin plugin;
    private final Messages messages;
    private final PluginConfig config;
    private final DetectionWebhookService detectionWebhookService;
    private final Set<UUID> alertsDisabled = ConcurrentHashMap.newKeySet();
    private final Set<UUID> announcedBrands = ConcurrentHashMap.newKeySet();

    public AlertService(MarisSpoofPlugin plugin, Messages messages, PluginConfig config, DetectionWebhookService detectionWebhookService) {
        this.plugin = plugin;
        this.messages = messages;
        this.config = config;
        this.detectionWebhookService = detectionWebhookService;
    }

    public void sendCheckSummary(CommandSender viewer, String playerName, Collection<String> mods, boolean negativeWithSound) {
        if (mods.isEmpty()) {
            viewer.sendMessage(this.messages.format(this.messages.noModsFound(), "%player%", playerName));
            if (negativeWithSound && viewer instanceof Player player) {
                player.playSound(player.getLocation(), this.config.noModsFoundSound(), 1F, 1F);
            }
            return;
        }
        viewer.sendMessage(this.messages.format(this.messages.modsAlertLine(), "%player%", playerName, "%mods%", joinUnique(mods)));
        if (viewer instanceof Player player) {
            player.playSound(player.getLocation(), this.config.alertSound(), 1F, 1F);
        }
    }

    public void broadcastModAlert(Player target, Collection<String> mods) {
        if (mods.isEmpty()) {
            return;
        }
        String message = joinUnique(mods);
        Bukkit.getConsoleSender().sendMessage(this.messages.format(this.messages.modsAlertLine(), "%player%", target.getName(), "%mods%", message));
        for (Player player : Bukkit.getOnlinePlayers()) {
            if (!canReceiveAlerts(player)) {
                continue;
            }
            player.sendMessage(this.messages.format(this.messages.modsAlertLine(), "%player%", target.getName(), "%mods%", message));
            player.playSound(player.getLocation(), this.config.alertSound(), 1F, 1F);
        }
        this.detectionWebhookService.sendDetection(target, mods, this.plugin.clientPlatformResolver().resolve(target), "Detected Mods");
    }

    public boolean broadcastBrandAlert(Player target) {
        if (!this.announcedBrands.add(target.getUniqueId())) {
            return true;
        }
        ClientInfo clientInfo = this.plugin.clientPlatformResolver().resolve(target);
        String brands = clientInfo.brands();
        if (brands.isBlank()) {
            this.announcedBrands.remove(target.getUniqueId());
            return false;
        }
        String version = clientInfo.version().isBlank() ? Bukkit.getMinecraftVersion() : clientInfo.version();
        Bukkit.getConsoleSender().sendMessage(this.messages.format(this.messages.brandAlertLine(), "%player%", target.getName(), "%brands%", brands, "%version%", version));
        for (Player player : Bukkit.getOnlinePlayers()) {
            if (!canReceiveAlerts(player)) {
                continue;
            }
            player.sendMessage(this.messages.format(this.messages.brandAlertLine(), "%player%", target.getName(), "%brands%", brands, "%version%", version));
            player.playSound(player.getLocation(), this.config.alertSound(), 1F, 1F);
        }
        return true;
    }

    public void broadcastBrandSpoofAlert(Player target, ClientInfo clientInfo, String reason) {
        String brand = clientInfo.rawBrand().isBlank() ? "unknown" : clientInfo.rawBrand();
        Bukkit.getConsoleSender().sendMessage(this.messages.format(
                this.messages.brandSpoofAlertLine(),
                "%player%", target.getName(),
                "%brand%", brand,
                "%reason%", reason
        ));
        for (Player player : Bukkit.getOnlinePlayers()) {
            if (!canReceiveAlerts(player)) {
                continue;
            }
            player.sendMessage(this.messages.format(
                    this.messages.brandSpoofAlertLine(),
                    "%player%", target.getName(),
                    "%brand%", brand,
                    "%reason%", reason
            ));
            player.playSound(player.getLocation(), this.config.alertSound(), 1F, 1F);
        }
    }

    public void clearBrandAnnouncement(UUID playerId) {
        this.announcedBrands.remove(playerId);
    }


    public boolean toggleAlerts(Player player) {
        UUID uuid = player.getUniqueId();
        boolean enabled;
        if (this.alertsDisabled.remove(uuid)) {
            enabled = true;
        } else {
            this.alertsDisabled.add(uuid);
            enabled = false;
        }
        String raw = enabled ? this.messages.alertsEnabled() : this.messages.alertsDisabled();
        Component component = this.messages.format(raw);
        player.sendMessage(component);
        player.sendActionBar(component);
        player.playSound(player.getLocation(), enabled ? this.config.alertsEnabledSound() : this.config.alertsDisabledSound(), 1F, 1F);
        return enabled;
    }

    public void sendTranslateSent(Player sender, String targetName) {
        Component component = this.messages.format(this.messages.translateSent(), "%player%", targetName);
        sender.sendMessage(component);
        sender.sendActionBar(component);
        sender.playSound(sender.getLocation(), this.config.translateSentSound(), 1F, 1F);
    }

    private boolean canReceiveAlerts(Player player) {
        return player.hasPermission("marisspoof.alerts") && !this.alertsDisabled.contains(player.getUniqueId());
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

    public void sendDetectionWebhook(Player target, Collection<String> mods, String detectionType) {
        this.detectionWebhookService.sendDetection(target, mods, this.plugin.clientPlatformResolver().resolve(target), detectionType);
    }
}
