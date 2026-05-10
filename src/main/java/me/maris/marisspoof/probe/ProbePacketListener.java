package me.maris.marisspoof.probe;

import com.github.retrooper.packetevents.event.PacketListenerPriority;
import com.github.retrooper.packetevents.event.SimplePacketListenerAbstract;
import com.github.retrooper.packetevents.event.simple.PacketPlayReceiveEvent;
import com.github.retrooper.packetevents.protocol.packettype.PacketType;
import com.github.retrooper.packetevents.wrapper.play.client.WrapperPlayClientPong;
import com.github.retrooper.packetevents.wrapper.play.client.WrapperPlayClientUpdateSign;

public final class ProbePacketListener extends SimplePacketListenerAbstract {
    private final ProbeService probeService;

    public ProbePacketListener(ProbeService probeService) {
        super(PacketListenerPriority.NORMAL);
        this.probeService = probeService;
    }

    @Override
    public void onPacketPlayReceive(PacketPlayReceiveEvent event) {
        if (event.getPacketType() == PacketType.Play.Client.UPDATE_SIGN) {
            if (event.getPlayer() instanceof org.bukkit.entity.Player player
                    && this.probeService.hasActiveRawSignProbe(player.getUniqueId())) {
                // Oversized probe replies are handled by NettySignPacketInterceptor before vanilla decode. Do not let
                // PacketEvents wrap/log them, because its wrapper applies the normal 384-char sign string limit.
                return;
            }
            try {
                WrapperPlayClientUpdateSign packet = new WrapperPlayClientUpdateSign(event);
                this.probeService.handleSignResponse(event.getPlayer(), packet.getBlockPosition(), packet.getTextLines());
            } catch (RuntimeException exception) {
                this.probeService.handleSignDecodeFailure(event.getPlayer(), exception);
            }
            return;
        }
        if (event.getPacketType() == PacketType.Play.Client.PONG) {
            WrapperPlayClientPong packet = new WrapperPlayClientPong(event);
            this.probeService.handlePong(event.getPlayer(), packet.getId());
        }
    }
}
