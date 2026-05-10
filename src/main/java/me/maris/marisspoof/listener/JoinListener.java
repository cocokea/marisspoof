package me.maris.marisspoof.listener;

import me.maris.marisspoof.MarisSpoofPlugin;
import me.maris.marisspoof.probe.ProbeService;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.Listener;
import org.bukkit.event.player.PlayerJoinEvent;

public final class JoinListener implements Listener {
    private final MarisSpoofPlugin plugin;
    private final ProbeService probeService;

    public JoinListener(MarisSpoofPlugin plugin, ProbeService probeService) {
        this.plugin = plugin;
        this.probeService = probeService;
    }

    @EventHandler
    public void onJoin(PlayerJoinEvent event) {
        announceBrandWhenAvailable(event.getPlayer(), 0);
        this.probeService.checkOnJoin(event.getPlayer());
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
