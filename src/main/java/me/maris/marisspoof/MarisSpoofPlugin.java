package me.maris.marisspoof;

import com.github.retrooper.packetevents.PacketEvents;
import io.github.retrooper.packetevents.factory.spigot.SpigotPacketEventsBuilder;
import me.maris.marisspoof.alert.AlertService;
import me.maris.marisspoof.command.MarisSpoofCommand;
import me.maris.marisspoof.config.BundledDataFiles;
import me.maris.marisspoof.config.Messages;
import me.maris.marisspoof.config.ModKeyRegistry;
import me.maris.marisspoof.engine.ProbeAnalyzer;
import me.maris.marisspoof.license.LicenseGate;
import me.maris.marisspoof.listener.JoinListener;
import me.maris.marisspoof.nms.NmsAccessors;
import me.maris.marisspoof.nms.PlayerChannelAccessor;
import me.maris.marisspoof.platform.ClientPlatformResolver;
import me.maris.marisspoof.platform.PlatformScheduler;
import me.maris.marisspoof.probe.ProbePacketListener;
import me.maris.marisspoof.probe.ProbeService;
import me.maris.marisspoof.storage.PunishmentStorage;
import org.bukkit.command.PluginCommand;
import org.bukkit.plugin.java.JavaPlugin;

public final class MarisSpoofPlugin extends JavaPlugin {
    private static final String ANSI_RESET = "\u001B[0m";
    private static final String ANSI_GOLD = "\u001B[38;2;255;217;0m";
    private static final String ANSI_WHITE = "\u001B[97m";
    private static final String ANSI_GRAY = "\u001B[38;2;170;170;170m";
    private static final String ANSI_AQUA = "\u001B[38;2;0;224;255m";
    private PlayerChannelAccessor playerChannelAccessor;
    private ClientPlatformResolver clientPlatformResolver;
    private PlatformScheduler platformScheduler;
    private LicenseGate licenseGate;
    private PluginConfig pluginConfig;
    private Messages messages;
    private ModKeyRegistry modKeyRegistry;
    private AlertService alertService;
    private PunishmentStorage punishmentStorage;
    private ProbeService probeService;
    private ProbePacketListener probePacketListener;
    private ProbeAnalyzer probeAnalyzer;

    @Override
    public void onLoad() {
        this.playerChannelAccessor = NmsAccessors.createPlayerChannelAccessor();
        this.clientPlatformResolver = new ClientPlatformResolver();
        this.platformScheduler = new PlatformScheduler(this);
        this.licenseGate = new LicenseGate(this);
        PacketEvents.setAPI(SpigotPacketEventsBuilder.build(this));
        PacketEvents.getAPI().load();
    }

    @Override
    public void onEnable() {
        if (!this.licenseGate.ensureVerified()) {
            getServer().getPluginManager().disablePlugin(this);
            return;
        }
        this.probeAnalyzer = this.licenseGate.loadProbeAnalyzer();
        loadPluginState();

        PacketEvents.getAPI().init();
        this.probePacketListener = new ProbePacketListener(this.probeService);
        PacketEvents.getAPI().getEventManager().registerListener(this.probePacketListener);

        getServer().getPluginManager().registerEvents(new JoinListener(this, this.probeService), this);

        PluginCommand command = getCommand("marisspoof");
        if (command != null) {
            MarisSpoofCommand marisSpoofCommand = new MarisSpoofCommand(this, this.probeService);
            command.setExecutor(marisSpoofCommand);
            command.setTabCompleter(marisSpoofCommand);
        }

        printStartupBanner();
    }

    @Override
    public void onDisable() {
        if (this.probeService != null) {
            this.probeService.shutdownRawInterceptor();
        }
        if (PacketEvents.getAPI() != null && PacketEvents.getAPI().isInitialized()) {
            PacketEvents.getAPI().terminate();
        }
    }

    public void reloadPlugin() {
        if (this.probeService != null) {
            this.probeService.shutdownRawInterceptor();
        }
        loadPluginState();
    }

    private void loadPluginState() {
        BundledDataFiles.ensureWritten(getDataFolder());
        reloadConfig();

        this.pluginConfig = PluginConfig.load(this);
        this.messages = Messages.load(this);
        this.modKeyRegistry = ModKeyRegistry.load(this);
        this.alertService = new AlertService(this, this.messages, this.pluginConfig);
        this.punishmentStorage = new PunishmentStorage(this, this.pluginConfig);
        this.punishmentStorage.initAsync();
        this.probeService = new ProbeService(this, this.pluginConfig, this.messages, this.modKeyRegistry, this.alertService, this.punishmentStorage, this.probeAnalyzer);
    }

    private void printStartupBanner() {
        getLogger().info(ANSI_GOLD + "  __  __           _     _____                  __" + ANSI_RESET);
        getLogger().info(ANSI_AQUA + " |  \\/  | __ _ _ __(_)___/ ____|_ __   ___   ___ / _|" + ANSI_RESET);
        getLogger().info(ANSI_GRAY + " | |\\/| |/ _` | '__| / __| (___| '_ \\ / _ \\ / _ \\ |_ " + ANSI_RESET);
        getLogger().info(ANSI_GRAY + " | |  | | (_| | |  | \\__ \\\\___ \\ |_) | (_) | (_) |  _|" + ANSI_RESET);
        getLogger().info(ANSI_GOLD + " |_|  |_|\\__,_|_|  |_|___/_____/ .__/ \\___/ \\___/|_|  " + ANSI_RESET);
        getLogger().info(ANSI_GOLD + "                                |_|                     " + ANSI_RESET);
        getLogger().info(ANSI_GRAY + "\u00BB " + ANSI_WHITE + "Buyer: " + ANSI_GOLD + safeValue(this.licenseGate.verifiedBuyerName()) + ANSI_RESET);
        getLogger().info(ANSI_GRAY + "\u00BB " + ANSI_WHITE + "Software: " + ANSI_GOLD + safeValue(getServer().getName()) + ANSI_RESET);
    }

    private String safeValue(String input) {
        return (input == null || input.isBlank()) ? "Unknown" : input;
    }

    public PluginConfig pluginConfig() {
        return this.pluginConfig;
    }

    public Messages messages() {
        return this.messages;
    }

    public AlertService alertService() {
        return this.alertService;
    }

    public PunishmentStorage punishmentStorage() {
        return this.punishmentStorage;
    }

    public PlayerChannelAccessor playerChannelAccessor() {
        return this.playerChannelAccessor;
    }

    public ClientPlatformResolver clientPlatformResolver() {
        return this.clientPlatformResolver;
    }

    public PlatformScheduler platformScheduler() {
        return this.platformScheduler;
    }

    public ProbeAnalyzer probeAnalyzer() {
        if (this.probeAnalyzer == null && this.licenseGate != null) {
            this.probeAnalyzer = this.licenseGate.reloadProbeAnalyzer();
        }
        return this.probeAnalyzer;
    }

    public void invalidateProbeAnalyzer() {
        this.probeAnalyzer = null;
    }
}
