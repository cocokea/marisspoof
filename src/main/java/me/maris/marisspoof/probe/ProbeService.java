package me.maris.marisspoof.probe;

import com.github.retrooper.packetevents.PacketEvents;
import com.github.retrooper.packetevents.protocol.nbt.NBTByte;
import com.github.retrooper.packetevents.protocol.nbt.NBTCompound;
import com.github.retrooper.packetevents.protocol.nbt.NBTInt;
import com.github.retrooper.packetevents.protocol.nbt.NBTList;
import com.github.retrooper.packetevents.protocol.nbt.NBTString;
import com.github.retrooper.packetevents.protocol.world.blockentity.BlockEntityTypes;
import com.github.retrooper.packetevents.protocol.world.states.WrappedBlockState;
import com.github.retrooper.packetevents.util.Vector3i;
import com.github.retrooper.packetevents.wrapper.play.server.WrapperPlayServerBlockChange;
import com.github.retrooper.packetevents.wrapper.play.server.WrapperPlayServerBlockEntityData;
import com.github.retrooper.packetevents.wrapper.play.server.WrapperPlayServerOpenSignEditor;
import com.github.retrooper.packetevents.wrapper.play.server.WrapperPlayServerPing;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ThreadLocalRandom;
import me.maris.marisspoof.MarisSpoofPlugin;
import me.maris.marisspoof.PluginConfig;
import me.maris.marisspoof.alert.AlertService;
import me.maris.marisspoof.config.ModCheckMethod;
import me.maris.marisspoof.config.ModKeyDefinition;
import me.maris.marisspoof.config.ModKeyRegistry;
import me.maris.marisspoof.engine.AnalysisResult;
import me.maris.marisspoof.engine.DetectionType;
import me.maris.marisspoof.engine.ProbeAnalyzer;
import me.maris.marisspoof.engine.ProbeDefinition;
import me.maris.marisspoof.engine.RawProbeResponse;
import me.maris.marisspoof.platform.ClientInfo;
import me.maris.marisspoof.storage.PunishmentStorage;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.serializer.legacy.LegacyComponentSerializer;
import org.bukkit.Bukkit;
import org.bukkit.command.CommandSender;
import org.bukkit.entity.Player;

public final class ProbeService {
    private static final String PROTOCOL_DISCONNECT_REASON = "Network Protocol Disconnect";
    private static final int SIGN_LINE_COUNT = 4;
    private static final String OPSEC_TRANSLATION_SHIELD_LABEL = "OpSec / Key Translation Spoofer";
    private static final String CLIENT_SPOOFER_LABEL = "ClientSpoofer";
    private static final String OPSEC_KICK_MESSAGE = "&fPlease delete &#FCFF00Opsec &fbefore joining the server.";
    private static final String CLIENT_SPOOFER_KICK_MESSAGE = "&fPlease delete &#FFD900ClientSpoofer &fbefore accessing the server.";
    private static final String UNAUTHORIZED_MOD_KICK_MESSAGE = String.join("\n",
            "&#FF0000Unauthorized mod detected",
            "",
            "&fDetected mod: &7%labels%",
            "",
            "&fPlease remove the mod before joining the server.",
            "",
            "&7Contact support at",
            "&#008DFFdiscord.gg/example");
    private static final LegacyComponentSerializer LEGACY_SERIALIZER = LegacyComponentSerializer.builder()
            .character('&')
            .hexColors()
            .useUnusualXRepeatedCharacterHexFormat()
            .build();
    private final MarisSpoofPlugin plugin;
    private final PluginConfig config;
    private final ModKeyRegistry registry;
    private final AlertService alertService;
    private final PunishmentStorage punishmentStorage;
    private final ProbeAnalyzer probeAnalyzer;
    private final Map<UUID, CheckSession> sessions = new ConcurrentHashMap<>();
    private final Map<UUID, CommandSender> initiators = new ConcurrentHashMap<>();
    private final NettySignPacketInterceptor signPacketInterceptor;

    public ProbeService(MarisSpoofPlugin plugin, PluginConfig config, me.maris.marisspoof.config.Messages messages, ModKeyRegistry registry, AlertService alertService, PunishmentStorage punishmentStorage, ProbeAnalyzer probeAnalyzer) {
        this.plugin = plugin;
        this.config = config;
        this.registry = registry;
        this.alertService = alertService;
        this.punishmentStorage = punishmentStorage;
        this.probeAnalyzer = probeAnalyzer;
        this.signPacketInterceptor = new NettySignPacketInterceptor(plugin, this);
    }

    public void checkOnJoin(Player player) {
        if (!this.config.checkOnJoin()) {
            return;
        }
        long delayTicks = Math.max(0L, this.config.delaySeconds()) * 20L;
        player.getScheduler().runDelayed(this.plugin, task -> beginCheck(player, null, true), null, delayTicks);
    }

    public void check(CommandSender sender, Player target) {
        beginCheck(target, sender, false);
    }

    public void checkKey(CommandSender sender, Player target, String key) {
        String normalizedKey = key == null ? "" : key.trim();
        if (normalizedKey.isEmpty()) {
            return;
        }
        ModKeyDefinition definition = new ModKeyDefinition(normalizedKey, normalizedKey, true, false, ModCheckMethod.SIGN);
        beginCheck(target, sender, false, new ProbePayload(List.of(definition)));
    }

    private void beginCheck(Player player, CommandSender initiator, boolean alertMode) {
        ProbePayload payload = buildPayload();
        beginCheck(player, initiator, alertMode, payload);
    }

    private void beginCheck(Player player, CommandSender initiator, boolean alertMode, ProbePayload payload) {
        ClientInfo clientInfo = this.plugin.clientPlatformResolver().resolve(player);
        if (clientInfo.geyserOrFloodgate()) {
            debug("Skipped translatable probe for " + player.getName() + " because the player is using Geyser/Floodgate.");
            return;
        }
        ProbeAnalyzer analyzer = this.probeAnalyzer != null ? this.probeAnalyzer : this.plugin.probeAnalyzer();
        if (analyzer == null) {
            debug("Skipped translatable probe for " + player.getName() + " because the remote analyzer is unavailable.");
            return;
        }
        String token = randomToken();
        String baseline = this.config.baselineText();
        CheckSession session = new CheckSession(player.getUniqueId(), alertMode, baseline, token, payload);
        this.sessions.put(player.getUniqueId(), session);
        this.signPacketInterceptor.inject(player);
        if (initiator != null) {
            this.initiators.put(player.getUniqueId(), initiator);
        } else {
            this.initiators.remove(player.getUniqueId());
        }

        debug("Loaded methods for probe: " + this.registry.definitions().stream()
                .map(definition -> definition.translationKey() + "=" + definition.method().name())
                .toList());
        debug("Starting translatable probe for " + player.getName() + " with " + this.registry.definitions().size()
                + " keys in 1 oversized raw-netty sign packet. baseline='" + baseline + "' token='" + token + "'");
        scheduleProbe(player, session);
    }

    private ProbePayload buildPayload() {
        List<ModKeyDefinition> signDefinitions = this.registry.definitions().stream()
                .filter(definition -> definition.method() == ModCheckMethod.SIGN)
                .toList();
        if (signDefinitions.isEmpty()) {
            return new ProbePayload(List.of());
        }

        List<ModKeyDefinition> probeDefinitions = new ArrayList<>(signDefinitions);
        probeDefinitions.add(new ModKeyDefinition("clientspoofer.options.title", CLIENT_SPOOFER_LABEL, true, false, ModCheckMethod.SIGN));
        probeDefinitions.add(new ModKeyDefinition("clientspoofer.toast.server_attempted_reading_mods", CLIENT_SPOOFER_LABEL, true, false, ModCheckMethod.SIGN));
        return new ProbePayload(probeDefinitions);
    }

    private void scheduleProbe(Player player, CheckSession session) {
        if (session.payload().definitions().isEmpty()) {
            return;
        }
        player.getScheduler().runDelayed(this.plugin, task -> sendSingleProbe(player, session), null, 1L);
        long finishDelay = Math.max((this.config.signResponseTimeoutTicks() * this.config.signMaxAttempts()) + 40L, 80L);
        player.getScheduler().runDelayed(this.plugin, task -> completeIfPending(player), null, finishDelay);
    }

    private void sendSingleProbe(Player player, CheckSession session) {
        if (!player.isOnline() || !this.sessions.containsKey(player.getUniqueId()) || session.kicked()) {
            return;
        }
        if (session.dispatched() || session.activeSignPayloadCount() > 0 || session.pendingPingCount() > 0) {
            return;
        }
        session.markDispatched();
        debug("Sending single oversized sign probe to " + player.getName()
                + " with " + session.payload().definitions().size() + " keys");
        sendSignProbe(player, session, session.payload());
    }

    private void completeIfPending(Player player) {
        CheckSession session = this.sessions.get(player.getUniqueId());
        if (session == null) {
            return;
        }
        if (session.kicked()) {
            return;
        }
        if (session.activeSignPayloadCount() > 0 || session.pendingPingCount() > 0) {
            debug("Delaying probe finish for " + player.getName() + " because activeSignPayloads=" + session.activeSignPayloadCount()
                    + ", pendingPings=" + session.pendingPingCount());
            player.getScheduler().runDelayed(this.plugin, task -> completeIfPending(player), null, 10L);
            return;
        }
        if (!session.isComplete()) {
            debug("Delaying probe finish for " + player.getName() + " because the single sign response is not complete");
            player.getScheduler().runDelayed(this.plugin, task -> completeIfPending(player), null, 10L);
            return;
        }
        if (session.responseCount() == 0) {
            debug("Probe finished for " + player.getName() + " with no client responses");
        }
        debug("Probe finished for " + player.getName());
        finish(player, session);
    }

    private void finish(Player player, CheckSession session) {
        this.sessions.remove(player.getUniqueId());
        this.signPacketInterceptor.uninject(player);
        CommandSender initiator = this.initiators.remove(player.getUniqueId());
        if (initiator != null) {
            this.alertService.sendCheckSummary(initiator, player.getName(), session.detectedMods(), true);
        }
        if (session.alertMode() && !session.detectedMods().isEmpty()) {
            this.alertService.broadcastModAlert(player, session.detectedMods());
        }
        if (!session.punishableMods().isEmpty()) {
            processPunishableDetection(player, session);
        }
    }

    public boolean isExpectedSignResponse(UUID playerId, Vector3i position) {
        CheckSession session = this.sessions.get(playerId);
        return session != null && !session.kicked() && session.hasSignPayload(positionKey(position));
    }

    public boolean isExpiredSignResponse(UUID playerId, Vector3i position) {
        CheckSession session = this.sessions.get(playerId);
        return session != null && !session.kicked() && session.hasExpiredSignPayload(positionKey(position));
    }

    public boolean hasRawSignSession(UUID playerId) {
        CheckSession session = this.sessions.get(playerId);
        return session != null && !session.kicked();
    }

    public boolean hasActiveRawSignProbe(UUID playerId) {
        CheckSession session = this.sessions.get(playerId);
        return session != null && !session.kicked() && session.activeSignPayloadCount() > 0;
    }

    public void shutdownRawInterceptor() {
        this.signPacketInterceptor.uninjectAll();
    }

    public void handleSignResponse(Object packetPlayer, Vector3i position, String[] lines) {
        if (!(packetPlayer instanceof Player player)) {
            return;
        }
        CheckSession session = this.sessions.get(player.getUniqueId());
        if (session == null) {
            debug("Ignored sign response from " + player.getName() + " because no session is active");
            return;
        }
        ProbePayload payload = session.removeSignPayload(positionKey(position));
        if (payload == null) {
            debug("Ignored sign response from " + player.getName() + " because no payload matched position " + position);
            return;
        }

        session.markResponse();
        session.clearPings();
        session.clearExpiredSignPayloads();
        session.markFinished();
        debug("Received sign response from " + player.getName() + " single oversized sign: " + Arrays.toString(lines));

        AnalysisResult result = analyzeResponse(player, session, payload, lines);
        applyAnalysis(session, payload, result);

        if (result.type() == DetectionType.CLIENT_SPOOFER) {
            kickForClientSpoofer(player, session);
        } else if (result.type() == DetectionType.OPSEC) {
            kickForOpsecShield(player, session);
        }
    }

    public void handlePong(Object packetPlayer, int pingId) {
        if (!(packetPlayer instanceof Player player)) {
            return;
        }
        CheckSession session = this.sessions.get(player.getUniqueId());
        if (session == null || session.kicked()) {
            return;
        }
        String positionKey = session.removePing(pingId);
        if (positionKey == null) {
            return;
        }
        debug("Received pong " + pingId + " from " + player.getName());
    }

    public void handleSignDecodeFailure(Object packetPlayer, RuntimeException exception) {
        if (packetPlayer instanceof Player player) {
            if (hasActiveRawSignProbe(player.getUniqueId())) {
                return;
            }
            debug("Failed to decode UPDATE_SIGN from " + player.getName() + ": " + exception.getMessage());
        } else {
            debug("Failed to decode UPDATE_SIGN: " + exception.getMessage());
        }
    }

    private AnalysisResult analyzeResponse(Player player, CheckSession session, ProbePayload payload, String[] lines) {
        try {
            RawProbeResponse response = new RawProbeResponse(
                    lines,
                    session.baseline(),
                    session.token(),
                    this.plugin.clientPlatformResolver().rawBrand(player),
                    toProbeDefinitions(payload.definitions()),
                    this.config.opsecDetector(),
                    this.config.clientSpooferGuard()
            );
            ProbeAnalyzer analyzer = this.probeAnalyzer != null ? this.probeAnalyzer : this.plugin.probeAnalyzer();
            if (analyzer == null) {
                return new AnalysisResult(List.of(), DetectionType.NONE);
            }
            AnalysisResult result = analyzer.analyze(response);
            if (result == null) {
                return new AnalysisResult(List.of(), DetectionType.NONE);
            }
            return result;
        } catch (Throwable throwable) {
            this.plugin.invalidateProbeAnalyzer();
            debug("Remote analyzer failed for " + player.getName() + ": " + throwable.getClass().getSimpleName());
            return new AnalysisResult(List.of(), DetectionType.NONE);
        }
    }

    private List<ProbeDefinition> toProbeDefinitions(List<ModKeyDefinition> definitions) {
        List<ProbeDefinition> out = new ArrayList<>(definitions.size());
        for (ModKeyDefinition definition : definitions) {
            out.add(new ProbeDefinition(
                    definition.translationKey(),
                    definition.label(),
                    definition.alert(),
                    definition.punish(),
                    definition.method().name()
            ));
        }
        return out;
    }

    private void applyAnalysis(CheckSession session, ProbePayload payload, AnalysisResult result) {
        if (result == null || result.detectedLabels() == null || result.detectedLabels().isEmpty()) {
            return;
        }
        Map<String, ModKeyDefinition> byLabel = new LinkedHashMap<>();
        for (ModKeyDefinition definition : payload.definitions()) {
            byLabel.putIfAbsent(definition.label(), definition);
        }
        Set<String> seen = new LinkedHashSet<>(result.detectedLabels());
        for (String label : seen) {
            if (label == null || label.isBlank()) {
                continue;
            }
            ModKeyDefinition definition = byLabel.get(label);
            if (definition == null) {
                if (CLIENT_SPOOFER_LABEL.equalsIgnoreCase(label)) {
                    definition = new ModKeyDefinition("__maris.clientspoofer", CLIENT_SPOOFER_LABEL, true, false, ModCheckMethod.SIGN);
                } else if (OPSEC_TRANSLATION_SHIELD_LABEL.equalsIgnoreCase(label)) {
                    definition = new ModKeyDefinition("__maris.opsec.translation_shield", OPSEC_TRANSLATION_SHIELD_LABEL, true, false, ModCheckMethod.SIGN);
                } else {
                    definition = new ModKeyDefinition("__maris.detected." + sanitizeLabel(label), label, true, false, ModCheckMethod.SIGN);
                }
            }
            session.detect(definition);
        }
    }

    private String sanitizeLabel(String label) {
        return label.toLowerCase().replaceAll("[^a-z0-9]+", "_");
    }

    private void sendSignProbe(Player player, CheckSession session, ProbePayload payload) {
        int attempt = session.incrementSignAttempts();
        Vector3i position = probePosition(player);
        String positionKey = positionKey(position);
        session.bindSignPayload(positionKey, payload);
        int pingId = randomPingId();
        session.bindPing(pingId, positionKey);

        WrappedBlockState signState = WrappedBlockState.getByString("minecraft:oak_sign[rotation=0,waterlogged=false]");
        debug("Using sign probe position " + position + " for " + player.getName() + " single oversized sign attempt " + attempt + "/" + this.config.signMaxAttempts());
        PacketEvents.getAPI().getPlayerManager().sendPacket(player, new WrapperPlayServerBlockChange(position, signState));
        PacketEvents.getAPI().getPlayerManager().sendPacket(player, new WrapperPlayServerBlockEntityData(position, BlockEntityTypes.SIGN, signNbt(position, payload, session)));
        PacketEvents.getAPI().getPlayerManager().sendPacket(player, new WrapperPlayServerOpenSignEditor(position, true));
        PacketEvents.getAPI().getPlayerManager().sendPacket(player, new WrapperPlayServerPing(pingId));
        debug("Closing fake packet-only sign immediately for " + player.getName());
        restoreProbeBlock(player, position);
        player.getScheduler().runDelayed(this.plugin, task -> onSignAttemptTimeout(player, payload, positionKey, position), null, this.config.signResponseTimeoutTicks());
    }

    private void onSignAttemptTimeout(Player player, ProbePayload payload, String positionKey, Vector3i position) {
        CheckSession session = this.sessions.get(player.getUniqueId());
        if (session == null || session.kicked()) {
            restoreProbeBlock(player, position);
            return;
        }
        ProbePayload active = session.removeSignPayload(positionKey);
        session.markExpiredSignPayload(positionKey);
        session.clearPings();
        restoreProbeBlock(player, position);
        if (active == null) {
            return;
        }
        if (session.signAttempts() >= this.config.signMaxAttempts()) {
            debug("Single oversized sign probe failed after " + this.config.signMaxAttempts() + " attempts for " + player.getName() + ". Kicking for protocol disconnect.");
            kickForProtocolDisconnect(player, session);
            return;
        }
        debug("No sign response for " + player.getName() + ". Retrying single oversized sign attempt " + (session.signAttempts() + 1) + "/" + this.config.signMaxAttempts());
        player.getScheduler().runDelayed(this.plugin, task -> {
            CheckSession current = this.sessions.get(player.getUniqueId());
            if (current == null || current.kicked() || !player.isOnline()) {
                return;
            }
            sendSignProbe(player, current, payload);
        }, null, this.config.signRetryDelayTicks());
    }

    private NBTCompound signNbt(Vector3i position, ProbePayload payload, CheckSession session) {
        NBTCompound compound = new NBTCompound();
        compound.setTag("id", new NBTString("minecraft:sign"));
        compound.setTag("x", new NBTInt(position.getX()));
        compound.setTag("y", new NBTInt(position.getY()));
        compound.setTag("z", new NBTInt(position.getZ()));

        NBTList<NBTCompound> messages = NBTList.createCompoundList();
        for (List<ModKeyDefinition> definitions : partitionDefinitions(payload.definitions())) {
            messages.addTag(signLineComponent(definitions, session));
        }
        while (messages.size() < SIGN_LINE_COUNT) {
            messages.addTag(plainTextComponent(session.baseline() + " " + session.token()));
        }
        compound.setTag("front_text", frontText(messages));
        compound.setTag("back_text", frontText(messages));
        compound.setTag("is_waxed", new NBTByte((byte) 0));
        return compound;
    }

    private NBTCompound frontText(NBTList<NBTCompound> messages) {
        NBTCompound front = new NBTCompound();
        front.setTag("messages", messages.copy());
        front.setTag("filtered_messages", messages.copy());
        front.setTag("color", new NBTString("black"));
        front.setTag("has_glowing_text", new NBTByte((byte) 0));
        return front;
    }

    private NBTCompound plainTextComponent(String text) {
        NBTCompound component = new NBTCompound();
        component.setTag("text", new NBTString(text));
        return component;
    }

    private NBTCompound translatableComponent(String key) {
        NBTCompound component = new NBTCompound();
        component.setTag("translate", new NBTString(key));
        component.setTag("fallback", new NBTString(key));
        return component;
    }

    private NBTCompound signLineComponent(List<ModKeyDefinition> definitions, CheckSession session) {
        NBTCompound root = plainTextComponent(session.baseline() + " " + session.token() + " | ");
        NBTList<NBTCompound> extra = NBTList.createCompoundList();
        for (int i = 0; i < definitions.size(); i++) {
            if (i > 0) {
                extra.addTag(plainTextComponent(" | "));
            }
            extra.addTag(translatableComponent(definitions.get(i).translationKey()));
        }
        root.setTag("extra", extra);
        return root;
    }

    private Vector3i probePosition(Player player) {
        int baseX = player.getLocation().getBlockX();
        int baseY = Math.max(player.getWorld().getMinHeight() + 1, player.getLocation().getBlockY() + 3);
        int baseZ = player.getLocation().getBlockZ();
        return new Vector3i(baseX, baseY, baseZ);
    }

    private String positionKey(Vector3i position) {
        return position.getX() + ":" + position.getY() + ":" + position.getZ();
    }

    private String randomToken() {
        return Integer.toHexString(ThreadLocalRandom.current().nextInt(0x10000000, Integer.MAX_VALUE));
    }

    private int randomPingId() {
        return ThreadLocalRandom.current().nextInt(1, Integer.MAX_VALUE);
    }

    private List<List<ModKeyDefinition>> partitionDefinitions(List<ModKeyDefinition> definitions) {
        List<List<ModKeyDefinition>> lines = new ArrayList<>();
        for (int i = 0; i < SIGN_LINE_COUNT; i++) {
            lines.add(new ArrayList<>());
        }
        for (int i = 0; i < definitions.size(); i++) {
            lines.get(i % SIGN_LINE_COUNT).add(definitions.get(i));
        }
        return lines;
    }

    private void processPunishableDetection(Player player, CheckSession session) {
        if (session.kicked()) {
            return;
        }
        int warningKickAmount = this.config.warningKickAmount();
        if (warningKickAmount < 0) {
            debug("Punish disabled by warning-kick-amount=-1 for " + player.getName());
            return;
        }

        String labels = String.join(", ", session.punishableMods());
        UUID uuid = player.getUniqueId();
        String playerName = player.getName();
        this.punishmentStorage.recordViolation(uuid, labels, decision -> {
            if (decision.tempBan()) {
                session.markKicked();
                this.sessions.remove(uuid);
                this.initiators.remove(uuid);
                this.signPacketInterceptor.uninject(player);
                this.plugin.platformScheduler().runGlobal(() -> {
                    String command = this.config.punishCommand()
                            .replace("%player%", playerName)
                            .replace("%labels%", labels);
                    Bukkit.dispatchCommand(Bukkit.getConsoleSender(), command);
                });
                return;
            }
            player.getScheduler().run(this.plugin, task -> {
                if (!player.isOnline()) {
                    return;
                }
                session.markKicked();
                this.sessions.remove(uuid);
                this.initiators.remove(uuid);
                this.signPacketInterceptor.uninject(player);
                Component reason = LEGACY_SERIALIZER.deserialize(UNAUTHORIZED_MOD_KICK_MESSAGE.replace("%labels%", labels));
                player.kick(reason, null);
            }, null);
        });
    }

    private void kickForClientSpoofer(Player player, CheckSession session) {
        session.markKicked();
        this.sessions.remove(player.getUniqueId());
        this.initiators.remove(player.getUniqueId());
        this.signPacketInterceptor.uninject(player);
        Component reason = LEGACY_SERIALIZER.deserialize(CLIENT_SPOOFER_KICK_MESSAGE);
        player.getScheduler().run(this.plugin, task -> player.kick(reason, null), null);
    }

    private void kickForOpsecShield(Player player, CheckSession session) {
        session.markKicked();
        this.sessions.remove(player.getUniqueId());
        this.initiators.remove(player.getUniqueId());
        this.signPacketInterceptor.uninject(player);
        Component reason = LEGACY_SERIALIZER.deserialize(OPSEC_KICK_MESSAGE);
        player.getScheduler().run(this.plugin, task -> player.kick(reason, null), null);
    }

    private void kickForProtocolDisconnect(Player player, CheckSession session) {
        session.markKicked();
        this.sessions.remove(player.getUniqueId());
        this.initiators.remove(player.getUniqueId());
        this.signPacketInterceptor.uninject(player);
        player.kick(Component.text(PROTOCOL_DISCONNECT_REASON));
    }

    private void restoreProbeBlock(Player player, Vector3i position) {
        if (position == null) {
            return;
        }
        WrappedBlockState airState = WrappedBlockState.getByString("minecraft:air");
        PacketEvents.getAPI().getPlayerManager().sendPacket(player, new WrapperPlayServerBlockChange(position, airState));
    }

    private void debug(String message) {
        if (this.config.debug()) {
            this.plugin.getLogger().info("[Debug] " + message);
        }
    }
}

