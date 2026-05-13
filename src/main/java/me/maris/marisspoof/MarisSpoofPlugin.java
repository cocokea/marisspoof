package me.maris.marisspoof;

import com.github.retrooper.packetevents.PacketEvents;
import io.github.retrooper.packetevents.factory.spigot.SpigotPacketEventsBuilder;
import me.maris.marisspoof.alert.AlertService;
import me.maris.marisspoof.brand.BrandSpoofService;
import me.maris.marisspoof.command.MarisSpoofCommand;
import me.maris.marisspoof.config.BundledDataFiles;
import me.maris.marisspoof.config.Messages;
import me.maris.marisspoof.config.ModKeyRegistry;
import me.maris.marisspoof.config.WebhookConfig;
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
import me.maris.marisspoof.webhook.DetectionWebhookService;
import org.bukkit.command.PluginCommand;
import org.bukkit.plugin.java.JavaPlugin;

public final class MarisSpoofPlugin extends JavaPlugin {
    private static final String ANSI_RESET = "\u001B[0m";
    private static final String ANSI_GOLD = "\u001B[38;2;255;217;0m";
    private static final String ANSI_WHITE = "\u001B[97m";
    private static final String ANSI_GRAY = "\u001B[38;2;170;170;170m";
    private static final String VERIFIED_MESSAGE = "\u001B[32mVerified. You can now use the plugin's functionality.\u001B[0m";

    private PlayerChannelAccessor playerChannelAccessor;
    private ClientPlatformResolver clientPlatformResolver;
    private PlatformScheduler platformScheduler;
    private LicenseGate gateBridge;
    private PluginConfig pluginConfig;
    private Messages messages;
    private ModKeyRegistry modKeyRegistry;
    private AlertService alertService;
    private BrandSpoofService brandSpoofService;
    private PunishmentStorage punishmentStorage;
    private ProbeService probeService;
    private ProbePacketListener probePacketListener;
    private ProbeAnalyzer probeAnalyzer;
    private DetectionWebhookService detectionWebhookService;

    @Override
    public void onLoad() {
        this.playerChannelAccessor = NmsAccessors.createPlayerChannelAccessor();
        this.clientPlatformResolver = new ClientPlatformResolver();
        this.platformScheduler = new PlatformScheduler(this);
        this.gateBridge = new LicenseGate(this);
        PacketEvents.setAPI(SpigotPacketEventsBuilder.build(this));
        PacketEvents.getAPI().load();
    }

    @Override
    public void onEnable() {
        if (!this.gateBridge.ensureVerified()) {
            getServer().getPluginManager().disablePlugin(this);
            return;
        }
        this.probeAnalyzer = this.gateBridge.loadProbeAnalyzer();
        loadPluginState();

        PacketEvents.getAPI().init();
        this.probePacketListener = new ProbePacketListener(this);
        PacketEvents.getAPI().getEventManager().registerListener(this.probePacketListener);

        getServer().getPluginManager().registerEvents(new JoinListener(this), this);

        PluginCommand command = getCommand("marisspoof");
        if (command != null) {
            MarisSpoofCommand marisSpoofCommand = new MarisSpoofCommand(this);
            command.setExecutor(marisSpoofCommand);
            command.setTabCompleter(marisSpoofCommand);
        }

        printStartupBanner();
        getLogger().info("");
        getLogger().info(VERIFIED_MESSAGE);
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
        this.probeAnalyzer = this.gateBridge.reloadProbeAnalyzer();
        loadPluginState();
    }

    private void loadPluginState() {
        BundledDataFiles.ensureWritten(getDataFolder());
        reloadConfig();

        this.pluginConfig = PluginConfig.load(this);
        this.messages = Messages.load(this);
        this.modKeyRegistry = ModKeyRegistry.load(this);
        WebhookConfig webhookConfig = WebhookConfig.load(this);
        this.detectionWebhookService = new DetectionWebhookService(this, webhookConfig);
        this.alertService = new AlertService(this, this.messages, this.pluginConfig, this.detectionWebhookService);
        this.brandSpoofService = new BrandSpoofService(this, this.pluginConfig, this.alertService);
        this.punishmentStorage = new PunishmentStorage(this, this.pluginConfig);
        this.punishmentStorage.initAsync();
        this.probeService = new ProbeService(this, this.pluginConfig, this.messages, this.modKeyRegistry, this.alertService, this.punishmentStorage, this.probeAnalyzer);
    }

    private void printStartupBanner() {
        getLogger().info(ANSI_GOLD + "  ███╗   ███╗ █████╗ ██████╗ ██╗███████╗███████╗ ██████╗  ██████╗ ███████╗" + ANSI_RESET);
        getLogger().info(ANSI_GOLD + "  ████╗ ████║██╔══██╗██╔══██╗██║██╔════╝██╔════╝██╔═══██╗██╔═══██╗██╔════╝" + ANSI_RESET);
        getLogger().info(ANSI_GOLD + "  ██╔████╔██║███████║██████╔╝██║███████╗███████╗██║   ██║██║   ██║█████╗  " + ANSI_RESET);
        getLogger().info(ANSI_GOLD + "  ██║╚██╔╝██║██╔══██║██╔══██╗██║╚════██║╚════██║██║   ██║██║   ██║██╔══╝  " + ANSI_RESET);
        getLogger().info(ANSI_GOLD + "  ██║ ╚═╝ ██║██║  ██║██║  ██║██║███████║███████║╚██████╔╝╚██████╔╝██║     " + ANSI_RESET);
        getLogger().info(ANSI_GOLD + "  ╚═╝     ╚═╝╚═╝  ╚═╝╚═╝  ╚═╝╚═╝╚══════╝╚══════╝ ╚═════╝  ╚═════╝ ╚═╝     " + ANSI_RESET);
        getLogger().info(ANSI_GRAY + "» " + ANSI_WHITE + "Buyer: " + ANSI_GOLD + safeValue(this.gateBridge.verifiedBuyerName()) + ANSI_RESET);
        getLogger().info(ANSI_GRAY + "» " + ANSI_WHITE + "Software: " + ANSI_GOLD + safeValue(getServer().getName()) + ANSI_RESET);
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

    public BrandSpoofService brandSpoofService() {
        return this.brandSpoofService;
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

    public ProbeService probeService() {
        return this.probeService;
    }

    public ProbeAnalyzer probeAnalyzer() {
        if (this.probeAnalyzer == null && this.gateBridge != null) {
            this.probeAnalyzer = this.gateBridge.reloadProbeAnalyzer();
        }
        return this.probeAnalyzer;
    }

    public void invalidateProbeAnalyzer() {
        this.probeAnalyzer = null;
    }
}
