package me.maris.marisspoof.platform;

import me.maris.marisspoof.MarisSpoofPlugin;
import org.bukkit.Bukkit;
import org.bukkit.entity.Player;

public final class PlatformScheduler {
    private final MarisSpoofPlugin plugin;

    public PlatformScheduler(MarisSpoofPlugin plugin) {
        this.plugin = plugin;
    }

    public void runAsync(Runnable action) {
        Bukkit.getAsyncScheduler().runNow(this.plugin, task -> action.run());
    }

    public void runGlobal(Runnable action) {
        Bukkit.getGlobalRegionScheduler().run(this.plugin, task -> action.run());
    }

    public void runPlayer(Player player, Runnable action) {
        player.getScheduler().run(this.plugin, task -> action.run(), null);
    }

    public void runPlayerLater(Player player, long delayTicks, Runnable action) {
        player.getScheduler().runDelayed(this.plugin, task -> action.run(), null, delayTicks);
    }
}
