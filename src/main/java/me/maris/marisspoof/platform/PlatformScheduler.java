package me.maris.marisspoof.platform;

import io.papermc.paper.threadedregions.scheduler.ScheduledTask;
import me.maris.marisspoof.MarisSpoofPlugin;
import org.bukkit.Bukkit;
import org.bukkit.entity.Player;

public final class PlatformScheduler {
    private final MarisSpoofPlugin plugin;

    public PlatformScheduler(MarisSpoofPlugin plugin) {
        this.plugin = plugin;
    }

    public void runAsync(Runnable action) {
        Bukkit.getAsyncScheduler().runNow(this.plugin, new AsyncInvoker(action));
    }

    public void runGlobal(Runnable action) {
        Bukkit.getGlobalRegionScheduler().run(this.plugin, new GlobalInvoker(action));
    }

    public void runPlayer(Player player, Runnable action) {
        player.getScheduler().run(this.plugin, new PlayerInvoker(action), null);
    }

    public void runPlayerLater(Player player, long delayTicks, Runnable action) {
        player.getScheduler().runDelayed(this.plugin, new PlayerInvoker(action), null, delayTicks);
    }

    private static final class AsyncInvoker implements java.util.function.Consumer<ScheduledTask> {
        private final Runnable action;

        private AsyncInvoker(Runnable action) {
            this.action = action;
        }

        @Override
        public void accept(ScheduledTask task) {
            this.action.run();
        }
    }

    private static final class GlobalInvoker implements java.util.function.Consumer<ScheduledTask> {
        private final Runnable action;

        private GlobalInvoker(Runnable action) {
            this.action = action;
        }

        @Override
        public void accept(ScheduledTask task) {
            this.action.run();
        }
    }

    private static final class PlayerInvoker implements java.util.function.Consumer<ScheduledTask> {
        private final Runnable action;

        private PlayerInvoker(Runnable action) {
            this.action = action;
        }

        @Override
        public void accept(ScheduledTask task) {
            this.action.run();
        }
    }
}
