package me.maris.marisspoof.listener;

import me.maris.marisspoof.MarisSpoofPlugin;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.Listener;
import org.bukkit.event.player.PlayerJoinEvent;
import org.bukkit.event.player.PlayerQuitEvent;

public final class JoinListener implements Listener {
    private final MarisSpoofPlugin plugin;

    public JoinListener(MarisSpoofPlugin plugin) {
        this.plugin = plugin;
    }

    @EventHandler
    public void onJoin(PlayerJoinEvent event) {
        if (event.getPlayer().hasPermission("marisspoof.bypass")) {
            return;
        }
        this.plugin.alertService().clearBrandAnnouncement(event.getPlayer().getUniqueId());
        announceBrandWhenAvailable(event.getPlayer(), 0);
        this.plugin.brandSpoofService().clear(event.getPlayer().getUniqueId());
        this.plugin.brandSpoofService().scheduleJoinCheck(event.getPlayer());
        this.plugin.probeService().checkOnJoin(event.getPlayer());
    }

    @EventHandler
    public void onQuit(PlayerQuitEvent event) {
        this.plugin.alertService().clearBrandAnnouncement(event.getPlayer().getUniqueId());
        this.plugin.brandSpoofService().clear(event.getPlayer().getUniqueId());
    }

    private void announceBrandWhenAvailable(Player player, int attempt) {
        player.getScheduler().runDelayed(this.plugin, task -> {
            if (!player.isOnline()) {
                return;
            }
            if (this.plugin.alertService().broadcastBrandAlert(player)) {
                return;
            }
            if (attempt < 10) {
                announceBrandWhenAvailable(player, attempt + 1);
            }
        }, null, attempt == 0 ? 1L : 2L);
    }
}
