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
import java.util.function.Consumer;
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
        if (!this.config.checkOnJoin() || shouldBypass(player)) {
            return;
        }
        long delayTicks = Math.max(0L, this.config.delaySeconds()) * 20L;
        this.plugin.platformScheduler().runPlayerLater(player, delayTicks, new BeginJoinCheck(this, player));
    }

    public void check(CommandSender sender, Player target) {
        if (shouldBypass(target)) {
            return;
        }
        beginCheck(target, sender, false);
    }

    public void checkKey(CommandSender sender, Player target, String key) {
        if (shouldBypass(target)) {
            return;
        }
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
        String mark = randomToken();
        String baseline = this.config.baselineText();
        CheckSession session = new CheckSession(player.getUniqueId(), alertMode, baseline, mark, payload);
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
                + " keys in 1 oversized raw-netty sign packet. baseline='" + baseline + "' token='" + mark + "'");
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
        this.plugin.platformScheduler().runPlayerLater(player, 1L, new SendSingleProbe(this, player, session));
        long finishDelay = Math.max((this.config.signResponseTimeoutTicks() * this.config.signMaxAttempts()) + 40L, 80L);
        this.plugin.platformScheduler().runPlayerLater(player, finishDelay, new CompletePendingProbe(this, player));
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
            this.plugin.platformScheduler().runPlayerLater(player, 10L, new CompletePendingProbe(this, player));
            return;
        }
        if (!session.isComplete()) {
            debug("Delaying probe finish for " + player.getName() + " because the single sign response is not complete");
            this.plugin.platformScheduler().runPlayerLater(player, 10L, new CompletePendingProbe(this, player));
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

    private boolean shouldBypass(Player player) {
        return player != null && player.hasPermission("marisspoof.bypass");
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
        this.plugin.alertService().broadcastBrandAlert(player);
        this.plugin.brandSpoofService().scheduleProbeCheck(player);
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
                    session.mark(),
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
        long closeDelay = Math.max(0L, this.config.closeDelayTicks());
        debug("Scheduling fake sign cleanup in " + closeDelay + " ticks for " + player.getName());
        if (closeDelay == 0L) {
            this.plugin.platformScheduler().runPlayer(player, new RestoreProbeBlock(this, player, position));
        } else {
            this.plugin.platformScheduler().runPlayerLater(player, closeDelay, new RestoreProbeBlock(this, player, position));
        }
        this.plugin.platformScheduler().runPlayerLater(player, this.config.signResponseTimeoutTicks(), new SignAttemptTimeout(this, player, payload, positionKey, position));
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
        this.plugin.platformScheduler().runPlayerLater(player, this.config.signRetryDelayTicks(), new RetrySignProbe(this, player, payload));
    }

    private NBTCompound signNbt(Vector3i position, ProbePayload payload, CheckSession session) {
        NBTCompound compound = new NBTCompound();
        compound.setTag("id", new NBTString("minecraft:sign"));
        compound.setTag("x", new NBTInt(position.getX()));
        compound.setTag("y", new NBTInt(position.getY()));
        compound.setTag("z", new NBTInt(position.getZ()));

        NBTList<NBTString> messages = NBTList.createStringList();
        for (List<ModKeyDefinition> definitions : partitionDefinitions(payload.definitions())) {
            messages.addTag(signLineComponent(definitions, session));
        }
        while (messages.size() < SIGN_LINE_COUNT) {
            messages.addTag(plainTextComponent(session.baseline() + " " + session.mark()));
        }
        compound.setTag("front_text", frontText(messages));
        compound.setTag("back_text", frontText(messages));
        compound.setTag("is_waxed", new NBTByte((byte) 0));
        return compound;
    }

    private NBTCompound frontText(NBTList<NBTString> messages) {
        NBTCompound front = new NBTCompound();
        front.setTag("messages", messages.copy());
        front.setTag("filtered_messages", messages.copy());
        front.setTag("color", new NBTString("black"));
        front.setTag("has_glowing_text", new NBTByte((byte) 0));
        return front;
    }

    private NBTString plainTextComponent(String text) {
        return new NBTString("{\"text\":\"" + escapeJson(text) + "\"}");
    }

    private String translatableComponent(String key) {
        return "{\"translate\":\"" + escapeJson(key) + "\",\"fallback\":\"" + escapeJson(key) + "\"}";
    }

    private NBTString signLineComponent(List<ModKeyDefinition> definitions, CheckSession session) {
        StringBuilder json = new StringBuilder();
        json.append("{\"text\":\"")
                .append(escapeJson(session.baseline() + " " + session.mark() + " | "))
                .append("\",\"extra\":[");
        for (int i = 0; i < definitions.size(); i++) {
            if (i > 0) {
                json.append(",{\"text\":\" | \"},");
            }
            json.append(translatableComponent(definitions.get(i).translationKey()));
        }
        json.append("]}");
        return new NBTString(json.toString());
    }

    private String escapeJson(String input) {
        return input
                .replace("\\", "\\\\")
                .replace("\"", "\\\"");
    }

    private Vector3i probePosition(Player player) {
        int baseX = player.getLocation().getBlockX();
        int baseY = Math.max(player.getWorld().getMinHeight() + 1, player.getLocation().getBlockY() + 5);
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
    this.punishmentStorage.recordViolation(uuid, labels, new PunishmentDecisionHandler(this, player, session, uuid, playerName, labels));
}

    private void kickForClientSpoofer(Player player, CheckSession session) {
        session.markKicked();
        this.plugin.alertService().sendDetectionWebhook(player, session.detectedMods(), "ClientSpoofer");
        this.sessions.remove(player.getUniqueId());
        this.initiators.remove(player.getUniqueId());
        this.signPacketInterceptor.uninject(player);
        Component reason = this.plugin.messages().format(this.plugin.messages().clientSpooferKick());
        this.plugin.platformScheduler().runPlayer(player, new KickPlayerAction(player, reason));
    }

    private void kickForOpsecShield(Player player, CheckSession session) {
        session.markKicked();
        this.plugin.alertService().sendDetectionWebhook(player, session.detectedMods(), "OpSec");
        this.sessions.remove(player.getUniqueId());
        this.initiators.remove(player.getUniqueId());
        this.signPacketInterceptor.uninject(player);
        Component reason = this.plugin.messages().format(this.plugin.messages().opsecKick());
        this.plugin.platformScheduler().runPlayer(player, new KickPlayerAction(player, reason));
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

    private void handlePunishmentDecision(Player player, CheckSession session, UUID uuid, String playerName, String labels, me.maris.marisspoof.storage.PunishmentStorage.PunishmentDecision decision) {
        if (decision.tempBan()) {
            session.markKicked();
            this.sessions.remove(uuid);
            this.initiators.remove(uuid);
            this.signPacketInterceptor.uninject(player);
            this.plugin.platformScheduler().runGlobal(new DispatchPunishCommand(this, playerName, labels));
            return;
        }
        this.plugin.platformScheduler().runPlayer(player, new KickUnauthorizedMod(this, player, session, uuid, labels));
    }

    private static final class BeginJoinCheck implements Runnable {
        private final ProbeService owner;
        private final Player player;
        private BeginJoinCheck(ProbeService owner, Player player) { this.owner = owner; this.player = player; }
        @Override public void run() { this.owner.beginCheck(this.player, null, true); }
    }

    private static final class SendSingleProbe implements Runnable {
        private final ProbeService owner;
        private final Player player;
        private final CheckSession session;
        private SendSingleProbe(ProbeService owner, Player player, CheckSession session) { this.owner = owner; this.player = player; this.session = session; }
        @Override public void run() { this.owner.sendSingleProbe(this.player, this.session); }
    }

    private static final class CompletePendingProbe implements Runnable {
        private final ProbeService owner;
        private final Player player;
        private CompletePendingProbe(ProbeService owner, Player player) { this.owner = owner; this.player = player; }
        @Override public void run() { this.owner.completeIfPending(this.player); }
    }

    private static final class SignAttemptTimeout implements Runnable {
        private final ProbeService owner;
        private final Player player;
        private final ProbePayload payload;
        private final String positionKey;
        private final Vector3i position;
        private SignAttemptTimeout(ProbeService owner, Player player, ProbePayload payload, String positionKey, Vector3i position) {
            this.owner = owner; this.player = player; this.payload = payload; this.positionKey = positionKey; this.position = position;
        }
        @Override public void run() { this.owner.onSignAttemptTimeout(this.player, this.payload, this.positionKey, this.position); }
    }

    private static final class RetrySignProbe implements Runnable {
        private final ProbeService owner;
        private final Player player;
        private final ProbePayload payload;
        private RetrySignProbe(ProbeService owner, Player player, ProbePayload payload) { this.owner = owner; this.player = player; this.payload = payload; }
        @Override public void run() {
            CheckSession current = this.owner.sessions.get(this.player.getUniqueId());
            if (current == null || current.kicked() || !this.player.isOnline()) {
                return;
            }
            this.owner.sendSignProbe(this.player, current, this.payload);
        }
    }

    private static final class RestoreProbeBlock implements Runnable {
        private final ProbeService owner;
        private final Player player;
        private final Vector3i position;
        private RestoreProbeBlock(ProbeService owner, Player player, Vector3i position) {
            this.owner = owner; this.player = player; this.position = position;
        }
        @Override public void run() { this.owner.restoreProbeBlock(this.player, this.position); }
    }

    private static final class PunishmentDecisionHandler implements Consumer<me.maris.marisspoof.storage.PunishmentStorage.PunishmentDecision> {
        private final ProbeService owner;
        private final Player player;
        private final CheckSession session;
        private final UUID uuid;
        private final String playerName;
        private final String labels;
        private PunishmentDecisionHandler(ProbeService owner, Player player, CheckSession session, UUID uuid, String playerName, String labels) {
            this.owner = owner; this.player = player; this.session = session; this.uuid = uuid; this.playerName = playerName; this.labels = labels;
        }
        @Override public void accept(me.maris.marisspoof.storage.PunishmentStorage.PunishmentDecision decision) {
            this.owner.handlePunishmentDecision(this.player, this.session, this.uuid, this.playerName, this.labels, decision);
        }
    }

    private static final class DispatchPunishCommand implements Runnable {
        private final ProbeService owner;
        private final String playerName;
        private final String labels;
        private DispatchPunishCommand(ProbeService owner, String playerName, String labels) { this.owner = owner; this.playerName = playerName; this.labels = labels; }
        @Override public void run() {
            String command = this.owner.config.punishCommand().replace("%player%", this.playerName).replace("%labels%", this.labels);
            Bukkit.dispatchCommand(Bukkit.getConsoleSender(), command);
        }
    }

    private static final class KickUnauthorizedMod implements Runnable {
        private final ProbeService owner;
        private final Player player;
        private final CheckSession session;
        private final UUID uuid;
        private final String labels;
        private KickUnauthorizedMod(ProbeService owner, Player player, CheckSession session, UUID uuid, String labels) {
            this.owner = owner; this.player = player; this.session = session; this.uuid = uuid; this.labels = labels;
        }
        @Override public void run() {
            if (!this.player.isOnline()) {
                return;
            }
            this.session.markKicked();
            this.owner.sessions.remove(this.uuid);
            this.owner.initiators.remove(this.uuid);
            this.owner.signPacketInterceptor.uninject(this.player);
            Component reason = this.owner.plugin.messages().format(this.owner.plugin.messages().unauthorizedModKick(), "%labels%", this.labels);
            this.player.kick(reason, null);
        }
    }

    private static final class KickPlayerAction implements Runnable {
        private final Player player;
        private final Component reason;
        private KickPlayerAction(Player player, Component reason) { this.player = player; this.reason = reason; }
        @Override public void run() { this.player.kick(this.reason, null); }
    }
}

