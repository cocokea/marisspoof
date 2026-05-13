package me.maris.marisspoof.probe;

import com.github.retrooper.packetevents.event.PacketListenerPriority;
import com.github.retrooper.packetevents.event.SimplePacketListenerAbstract;
import com.github.retrooper.packetevents.event.simple.PacketPlayReceiveEvent;
import com.github.retrooper.packetevents.protocol.packettype.PacketType;
import com.github.retrooper.packetevents.wrapper.play.client.WrapperPlayClientPong;
import com.github.retrooper.packetevents.wrapper.play.client.WrapperPlayClientUpdateSign;
import me.maris.marisspoof.MarisSpoofPlugin;

public final class ProbePacketListener extends SimplePacketListenerAbstract {
    private final MarisSpoofPlugin plugin;

    public ProbePacketListener(MarisSpoofPlugin plugin) {
        super(PacketListenerPriority.NORMAL);
        this.plugin = plugin;
    }

    @Override
    public void onPacketPlayReceive(PacketPlayReceiveEvent event) {
        ProbeService probeService = this.plugin.probeService();
        if (probeService == null) {
            return;
        }
        if (event.getPacketType() == PacketType.Play.Client.UPDATE_SIGN) {
            if (event.getPlayer() instanceof org.bukkit.entity.Player player
                    && probeService.hasActiveRawSignProbe(player.getUniqueId())) {
                // Oversized probe replies are handled by NettySignPacketInterceptor before vanilla decode. Do not let
                // PacketEvents wrap/log them, because its wrapper applies the normal 384-char sign string limit.
                return;
            }
            try {
                WrapperPlayClientUpdateSign packet = new WrapperPlayClientUpdateSign(event);
                probeService.handleSignResponse(event.getPlayer(), packet.getBlockPosition(), packet.getTextLines());
            } catch (RuntimeException exception) {
                probeService.handleSignDecodeFailure(event.getPlayer(), exception);
            }
            return;
        }
        if (event.getPacketType() == PacketType.Play.Client.PONG) {
            WrapperPlayClientPong packet = new WrapperPlayClientPong(event);
            probeService.handlePong(event.getPlayer(), packet.getId());
        }
    }
}
