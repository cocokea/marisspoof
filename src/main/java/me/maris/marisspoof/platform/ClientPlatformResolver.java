package me.maris.marisspoof.platform;

import com.github.retrooper.packetevents.PacketEvents;
import java.lang.reflect.Method;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.UUID;
import org.bukkit.Bukkit;
import org.bukkit.entity.Player;

public final class ClientPlatformResolver {
    public String rawBrand(Player player) {
        try {
            Method method = player.getClass().getMethod("getClientBrandName");
            Object value = method.invoke(player);
            return value == null ? "" : value.toString();
        } catch (ReflectiveOperationException ignored) {
            return "";
        }
    }

    public ClientInfo resolve(Player player) {
        String rawBrand = rawBrand(player);
        boolean verifiedBedrock = isFloodgatePlayer(player.getUniqueId()) || isGeyserPlayer(player.getUniqueId());
        boolean claimedBedrock = looksLikeGeyserBrand(rawBrand);
        boolean bedrock = verifiedBedrock || claimedBedrock;
        Set<String> brands = new LinkedHashSet<>();
        if (bedrock) {
            brands.add("geyser");
        }
        addBrandsFromJavaBrand(brands, rawBrand);
        return new ClientInfo(
                bedrock,
                String.join(", ", brands),
                resolveVersion(player),
                rawBrand,
                verifiedBedrock,
                claimedBedrock,
                resolvePluginChannels(player)
        );
    }

    private String resolveVersion(Player player) {
        String viaVersion = resolveViaVersion(player.getUniqueId());
        if (!viaVersion.isBlank()) {
            return viaVersion;
        }
        String packetEventsVersion = resolvePacketEventsVersion(player);
        if (!packetEventsVersion.isBlank()) {
            return packetEventsVersion;
        }
        return Bukkit.getMinecraftVersion();
    }

    private String resolveViaVersion(UUID playerId) {
        try {
            Class<?> viaClass = Class.forName("com.viaversion.viaversion.api.Via");
            Object viaApi = viaClass.getMethod("getAPI").invoke(null);
            if (viaApi == null) {
                return "";
            }
            Object protocolIdObject = viaApi.getClass().getMethod("getPlayerVersion", UUID.class).invoke(viaApi, playerId);
            if (!(protocolIdObject instanceof Integer protocolId)) {
                return "";
            }
            Class<?> protocolVersionClass = Class.forName("com.viaversion.viaversion.api.protocol.version.ProtocolVersion");
            Object protocolVersion = protocolVersionClass.getMethod("getProtocol", int.class).invoke(null, protocolId);
            if (protocolVersion == null) {
                return Integer.toString(protocolId);
            }
            Object name = protocolVersion.getClass().getMethod("getName").invoke(protocolVersion);
            return name == null ? Integer.toString(protocolId) : name.toString();
        } catch (Throwable ignored) {
            return "";
        }
    }

    private String resolvePacketEventsVersion(Player player) {
        try {
            Object api = PacketEvents.getAPI();
            if (api == null) {
                return "";
            }
            Object playerManager = api.getClass().getMethod("getPlayerManager").invoke(api);
            if (playerManager == null) {
                return "";
            }
            Object clientVersion = playerManager.getClass().getMethod("getClientVersion", Player.class).invoke(playerManager, player);
            return clientVersion == null ? "" : clientVersion.toString();
        } catch (Throwable ignored) {
            return "";
        }
    }

    private boolean isFloodgatePlayer(UUID playerId) {
        try {
            Class<?> floodgateApiClass = Class.forName("org.geysermc.floodgate.api.FloodgateApi");
            Object api = floodgateApiClass.getMethod("getInstance").invoke(null);
            if (api == null) {
                return false;
            }
            Object result = api.getClass().getMethod("isFloodgatePlayer", UUID.class).invoke(api, playerId);
            return result instanceof Boolean bool && bool;
        } catch (Throwable ignored) {
            return isGeyserPlayer(playerId);
        }
    }

    private boolean isGeyserPlayer(UUID playerId) {
        try {
            Class<?> geyserApiClass = Class.forName("org.geysermc.geyser.api.GeyserApi");
            Object api = geyserApiClass.getMethod("api").invoke(null);
            if (api == null) {
                return false;
            }
            Object result = api.getClass().getMethod("isBedrockPlayer", UUID.class).invoke(api, playerId);
            return result instanceof Boolean bool && bool;
        } catch (Throwable ignored) {
            return false;
        }
    }

    private boolean looksLikeGeyserBrand(String brand) {
        if (brand == null || brand.isBlank()) {
            return false;
        }
        String lower = brand.toLowerCase(Locale.ROOT);
        return lower.contains("geyser") || lower.contains("floodgate") || lower.contains("bedrock");
    }

    private List<String> resolvePluginChannels(Player player) {
        try {
            Set<String> listeningChannels = player.getListeningPluginChannels();
            if (listeningChannels == null || listeningChannels.isEmpty()) {
                return List.of();
            }
            List<String> normalized = new ArrayList<>(listeningChannels.size());
            for (String channel : listeningChannels) {
                if (channel == null || channel.isBlank()) {
                    continue;
                }
                normalized.add(channel.toLowerCase(Locale.ROOT));
            }
            return List.copyOf(normalized);
        } catch (Throwable ignored) {
            return List.of();
        }
    }

    private void addBrandsFromJavaBrand(Set<String> brands, String rawBrand) {
        if (rawBrand == null || rawBrand.isBlank()) {
            return;
        }
        String lower = rawBrand.toLowerCase(Locale.ROOT);
        addBrandIfPresent(brands, lower, "fabric");
        addBrandIfPresent(brands, lower, "forge");
        addBrandIfPresent(brands, lower, "neoforge");
        addBrandIfPresent(brands, lower, "quilt");
        addBrandIfPresent(brands, lower, "liteloader");
        addBrandIfPresent(brands, lower, "fml");
        if (brands.isEmpty() && !lower.equals("vanilla") && !lower.equals("unknown")) {
            brands.add(rawBrand.trim());
        }
    }

    private void addBrandIfPresent(Set<String> brands, String lower, String token) {
        if (lower.contains(token)) {
            brands.add(token);
        }
    }
}
