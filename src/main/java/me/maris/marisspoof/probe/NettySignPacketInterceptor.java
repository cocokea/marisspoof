package me.maris.marisspoof.probe;

import com.github.retrooper.packetevents.util.Vector3i;
import io.netty.buffer.ByteBuf;
import io.netty.channel.Channel;
import io.netty.channel.ChannelDuplexHandler;
import io.netty.channel.ChannelHandler;
import io.netty.channel.ChannelHandlerContext;
import io.netty.handler.codec.ByteToMessageDecoder;
import io.netty.util.ReferenceCountUtil;
import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.zip.DataFormatException;
import java.util.zip.Inflater;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import me.maris.marisspoof.MarisSpoofPlugin;
import me.maris.marisspoof.nms.PlayerChannelAccessor;
import org.bukkit.entity.Player;

/**
 * Intercepts raw inbound sign update packets before Minecraft's packet decoder.
 *
 * <p>Minecraft limits UPDATE_SIGN strings to 384 chars during packet decode. The probe can intentionally send a
 * virtual sign with a much longer translatable-component result, so the answer must be read from the raw ByteBuf before
 * the vanilla decoder sees it. When the packet matches an active probe position we consume it and dispatch the result
 * back onto the player's Folia scheduler.</p>
 */
public final class NettySignPacketInterceptor {
    private static final String FRAME_HANDLER_NAME = "marispoof_sign_probe_frame_raw";
    private static final String DECODED_HANDLER_NAME = "marispoof_sign_probe_decoded_raw";
    private final MarisSpoofPlugin plugin;
    private final ProbeService probeService;
    private final PlayerChannelAccessor playerChannelAccessor;
    private final Map<UUID, Channel> injectedChannels = new ConcurrentHashMap<>();

    public NettySignPacketInterceptor(MarisSpoofPlugin plugin, ProbeService probeService) {
        this.plugin = plugin;
        this.probeService = probeService;
        this.playerChannelAccessor = plugin.playerChannelAccessor();
    }

    public void inject(Player player) {
        Channel channel = findChannel(player);
        if (channel == null) {
            debug("Unable to inject raw sign interceptor for " + player.getName() + ": channel not found");
            return;
        }
        UUID uuid = player.getUniqueId();
        this.injectedChannels.put(uuid, channel);
        channel.eventLoop().execute(() -> injectOnEventLoop(player, channel, 0));
    }

    private void injectOnEventLoop(Player player, Channel channel, int pass) {
        if (!channel.isOpen()) {
            return;
        }
        if (channel.pipeline().get(FRAME_HANDLER_NAME) == null) {
            ChannelHandler frameHandler = new RawSignFrameDecoder(this.plugin, this.probeService, player);
            String frameAnchor = firstExisting(channel, "splitter", "packet_splitter", "legacy_query");
            if (frameAnchor != null) {
                channel.pipeline().addBefore(frameAnchor, FRAME_HANDLER_NAME, frameHandler);
            }
        }
        if (channel.pipeline().get(DECODED_HANDLER_NAME) == null) {
            ChannelHandler decodedHandler = new RawSignUpdateHandler(this.plugin, this.probeService, player);
            String decodedAnchor = firstExisting(channel, "decoder", "packet_decoder", "decompress", "decompressor", "packet_handler");
            if (decodedAnchor != null) {
                channel.pipeline().addBefore(decodedAnchor, DECODED_HANDLER_NAME, decodedHandler);
            } else {
                channel.pipeline().addLast(DECODED_HANDLER_NAME, decodedHandler);
            }
        }
        if (pass < 5 && channel.pipeline().get(FRAME_HANDLER_NAME) == null) {
            channel.eventLoop().schedule(() -> injectOnEventLoop(player, channel, pass + 1), 50L, java.util.concurrent.TimeUnit.MILLISECONDS);
        }
        debug("Injected raw sign interceptor for " + player.getName());
    }

    private String firstExisting(Channel channel, String... names) {
        for (String name : names) {
            if (channel.pipeline().get(name) != null) {
                return name;
            }
        }
        return null;
    }

    public void uninject(Player player) {
        Channel channel = this.injectedChannels.remove(player.getUniqueId());
        if (channel == null) {
            channel = findChannel(player);
        }
        if (channel == null) {
            return;
        }
        Channel finalChannel = channel;
        finalChannel.eventLoop().execute(() -> {
            if (finalChannel.pipeline().get(DECODED_HANDLER_NAME) != null) {
                finalChannel.pipeline().remove(DECODED_HANDLER_NAME);
            }
            if (finalChannel.pipeline().get(FRAME_HANDLER_NAME) != null) {
                finalChannel.pipeline().remove(FRAME_HANDLER_NAME);
            }
            debug("Removed raw sign interceptor for " + player.getName());
        });
    }

    public void uninjectAll() {
        for (Channel channel : this.injectedChannels.values()) {
            channel.eventLoop().execute(() -> {
                if (channel.pipeline().get(DECODED_HANDLER_NAME) != null) {
                    channel.pipeline().remove(DECODED_HANDLER_NAME);
                }
                if (channel.pipeline().get(FRAME_HANDLER_NAME) != null) {
                    channel.pipeline().remove(FRAME_HANDLER_NAME);
                }
            });
        }
        this.injectedChannels.clear();
    }

    private Channel findChannel(Player player) {
        try {
            Object channel = this.playerChannelAccessor.findChannel(player);
            return channel instanceof Channel nettyChannel ? nettyChannel : null;
        } catch (ReflectiveOperationException exception) {
            debug("Channel reflection failed for " + player.getName() + ": " + exception.getMessage());
            return null;
        }
    }

    private void debug(String message) {
        if (this.plugin.pluginConfig() != null && this.plugin.pluginConfig().debug()) {
            this.plugin.getLogger().info("[Debug] " + message);
        }
    }


    /**
     * Runs before Minecraft's frame splitter. This is the important guard for very large sign responses: when a
     * translated line is longer than the vanilla encoded-string limit, the packet decoder would kick before the older
     * ByteBuf handler gets a chance on some forks. This decoder consumes the complete raw frame first.
     */
    private static final class RawSignFrameDecoder extends ByteToMessageDecoder {
        private static final int MAX_FRAME_LENGTH = 2 * 1024 * 1024;
        private final MarisSpoofPlugin plugin;
        private final ProbeService probeService;
        private final Player player;

        private RawSignFrameDecoder(MarisSpoofPlugin plugin, ProbeService probeService, Player player) {
            this.plugin = plugin;
            this.probeService = probeService;
            this.player = player;
        }

        @Override
        protected void decode(ChannelHandlerContext context, ByteBuf in, List<Object> out) throws Exception {
            while (in.isReadable()) {
                int frameStartIndex = in.readerIndex();
                VarIntResult lengthResult = tryReadVarInt(in);
                if (lengthResult == null) {
                    in.readerIndex(frameStartIndex);
                    return;
                }
                int frameLength = lengthResult.value();
                if (frameLength < 0 || frameLength > MAX_FRAME_LENGTH) {
                    in.readerIndex(frameStartIndex);
                    out.add(in.readRetainedSlice(in.readableBytes()));
                    return;
                }
                if (in.readableBytes() < frameLength) {
                    in.readerIndex(frameStartIndex);
                    return;
                }

                int framePayloadIndex = in.readerIndex();
                int totalFrameLength = lengthResult.bytesRead() + frameLength;
                ByteBuf originalFrame = in.retainedSlice(frameStartIndex, totalFrameLength);
                ByteBuf framePayload = in.slice(framePayloadIndex, frameLength);

                RawSignUpdate signUpdate = tryReadFramedSignUpdate(framePayload);
                if (signUpdate != null) {
                    if (this.probeService.isExpectedSignResponse(this.player.getUniqueId(), signUpdate.position())) {
                        debug("Consumed framed raw UPDATE_SIGN from " + this.player.getName() + " at " + signUpdate.position());
                        ReferenceCountUtil.release(originalFrame);
                        in.skipBytes(frameLength);
                        this.player.getScheduler().run(this.plugin, task -> {
                            if (this.player.isOnline()) {
                                this.probeService.handleSignResponse(this.player, signUpdate.position(), signUpdate.lines());
                            }
                        }, null);
                        continue;
                    }
                    if (this.probeService.isExpiredSignResponse(this.player.getUniqueId(), signUpdate.position())
                            || (this.probeService.hasRawSignSession(this.player.getUniqueId()) && hasOversizedLine(signUpdate.lines()))) {
                        debug("Consumed late/oversized raw UPDATE_SIGN from " + this.player.getName() + " at " + signUpdate.position());
                        ReferenceCountUtil.release(originalFrame);
                        in.skipBytes(frameLength);
                        continue;
                    }
                }

                out.add(originalFrame);
                in.skipBytes(frameLength);
            }
        }

        private RawSignUpdate tryReadFramedSignUpdate(ByteBuf framePayload) {
            RawSignUpdate direct = RawSignUpdateHandler.tryReadSignUpdatePayloadStatic(framePayload);
            if (direct != null) {
                return direct;
            }

            ByteBuf compressedShape = framePayload.slice(framePayload.readerIndex(), framePayload.readableBytes());
            VarIntResult uncompressedLength = tryReadVarInt(compressedShape);
            if (uncompressedLength == null) {
                return null;
            }
            if (uncompressedLength.value() == 0) {
                return RawSignUpdateHandler.tryReadSignUpdatePayloadStatic(compressedShape);
            }
            if (uncompressedLength.value() < 0 || uncompressedLength.value() > MAX_FRAME_LENGTH || !compressedShape.isReadable()) {
                return null;
            }

            byte[] compressed = new byte[compressedShape.readableBytes()];
            compressedShape.getBytes(compressedShape.readerIndex(), compressed);
            byte[] inflated = new byte[uncompressedLength.value()];
            Inflater inflater = new Inflater();
            try {
                inflater.setInput(compressed);
                int inflatedBytes = inflater.inflate(inflated);
                if (inflatedBytes != inflated.length || !inflater.finished()) {
                    return null;
                }
                return RawSignUpdateHandler.tryReadSignUpdatePayloadStatic(io.netty.buffer.Unpooled.wrappedBuffer(inflated));
            } catch (DataFormatException exception) {
                return null;
            } finally {
                inflater.end();
            }
        }

        private void debug(String message) {
            if (this.plugin.pluginConfig() != null && this.plugin.pluginConfig().debug()) {
                this.plugin.getLogger().info("[Debug] " + message);
            }
        }
    }


    private static VarIntResult tryReadVarInt(ByteBuf buffer) {
        int start = buffer.readerIndex();
        int value = 0;
        int position = 0;
        int bytes = 0;
        while (buffer.isReadable()) {
            byte current = buffer.readByte();
            bytes++;
            value |= (current & 0x7F) << position;
            if ((current & 0x80) == 0) {
                return new VarIntResult(value, bytes);
            }
            position += 7;
            if (position >= 35) {
                throw new IllegalArgumentException("VarInt is too big");
            }
        }
        buffer.readerIndex(start);
        return null;
    }

    private record VarIntResult(int value, int bytesRead) {
    }

    private static final class RawSignUpdateHandler extends ChannelDuplexHandler {
        private static final int MAX_RAW_SIGN_LINE_BYTES = 262144;
        private final MarisSpoofPlugin plugin;
        private final ProbeService probeService;
        private final Player player;

        private RawSignUpdateHandler(MarisSpoofPlugin plugin, ProbeService probeService, Player player) {
            this.plugin = plugin;
            this.probeService = probeService;
            this.player = player;
        }

        @Override
        public void channelRead(ChannelHandlerContext context, Object message) throws Exception {
            if (!(message instanceof ByteBuf buffer)) {
                super.channelRead(context, message);
                return;
            }
            RawSignUpdate signUpdate = tryReadSignUpdate(buffer);
            if (signUpdate == null) {
                super.channelRead(context, message);
                return;
            }
            if (!this.probeService.isExpectedSignResponse(this.player.getUniqueId(), signUpdate.position())) {
                if (this.probeService.isExpiredSignResponse(this.player.getUniqueId(), signUpdate.position())
                        || (this.probeService.hasRawSignSession(this.player.getUniqueId()) && hasOversizedLine(signUpdate.lines()))) {
                    debug("Consumed late/oversized raw UPDATE_SIGN from " + this.player.getName() + " at " + signUpdate.position());
                    ReferenceCountUtil.release(message);
                    return;
                }
                super.channelRead(context, message);
                return;
            }

            debug("Consumed raw UPDATE_SIGN from " + this.player.getName() + " at " + signUpdate.position());
            ReferenceCountUtil.release(message);
            this.player.getScheduler().run(this.plugin, task -> {
                if (this.player.isOnline()) {
                    this.probeService.handleSignResponse(this.player, signUpdate.position(), signUpdate.lines());
                }
            }, null);
        }

        private void debug(String message) {
            if (this.plugin.pluginConfig() != null && this.plugin.pluginConfig().debug()) {
                this.plugin.getLogger().info("[Debug] " + message);
            }
        }

        private RawSignUpdate tryReadSignUpdate(ByteBuf source) {
            ByteBuf payload = source.slice(source.readerIndex(), source.readableBytes());
            RawSignUpdate direct = tryReadSignUpdatePayload(payload);
            if (direct != null) {
                return direct;
            }

            // Some forks/placeholders can expose the buffer before the VarInt frame splitter. In that case the first
            // VarInt is the packet length and the second VarInt is the packet id. Try that shape as a safe fallback.
            ByteBuf framed = source.slice(source.readerIndex(), source.readableBytes());
            try {
                int frameLength = readVarInt(framed);
                if (frameLength <= 0 || framed.readableBytes() < frameLength) {
                    return null;
                }
                return tryReadSignUpdatePayload(framed.readSlice(frameLength));
            } catch (RuntimeException exception) {
                return null;
            }
        }

        private RawSignUpdate tryReadSignUpdatePayload(ByteBuf payload) {
            return tryReadSignUpdatePayloadStatic(payload);
        }

        private static RawSignUpdate tryReadSignUpdatePayloadStatic(ByteBuf payload) {
            RawSignUpdate modern = tryReadSignUpdatePayload(payload, true);
            if (modern != null) {
                return modern;
            }
            RawSignUpdate legacy = tryReadSignUpdatePayload(payload, false);
            if (legacy != null) {
                return legacy;
            }
            return tryReadSignUpdatePayloadWithoutPacketId(payload, true);
        }

        private static RawSignUpdate tryReadSignUpdatePayload(ByteBuf source, boolean frontFlagBeforeLines) {
            ByteBuf buffer = source.slice(source.readerIndex(), source.readableBytes());
            try {
                readVarInt(buffer); // packet id; kept version-agnostic by validating the body shape + probe position.
                if (buffer.readableBytes() < Long.BYTES) {
                    return null;
                }
                long packedPosition = buffer.readLong();
                if (frontFlagBeforeLines) {
                    if (buffer.readableBytes() < 1) {
                        return null;
                    }
                    buffer.readBoolean(); // 1.20+ ServerboundSignUpdatePacket: pos, isFrontText, four lines.
                }
                String[] lines = new String[4];
                for (int i = 0; i < lines.length; i++) {
                    lines[i] = readUtf(buffer, MAX_RAW_SIGN_LINE_BYTES);
                    if (lines[i] == null) {
                        return null;
                    }
                }
                if (!frontFlagBeforeLines) {
                    if (buffer.readableBytes() < 1) {
                        return null;
                    }
                    buffer.readBoolean(); // compatibility fallback for older/forked layouts.
                }
                return buffer.readableBytes() == 0 ? new RawSignUpdate(unpackPosition(packedPosition), lines) : null;
            } catch (RuntimeException exception) {
                return null;
            }
        }

        private static RawSignUpdate tryReadSignUpdatePayloadWithoutPacketId(ByteBuf source, boolean frontFlagBeforeLines) {
            ByteBuf buffer = source.slice(source.readerIndex(), source.readableBytes());
            try {
                if (buffer.readableBytes() < Long.BYTES) {
                    return null;
                }
                long packedPosition = buffer.readLong();
                if (frontFlagBeforeLines) {
                    if (buffer.readableBytes() < 1) {
                        return null;
                    }
                    buffer.readBoolean();
                }
                String[] lines = new String[4];
                for (int i = 0; i < lines.length; i++) {
                    lines[i] = readUtf(buffer, MAX_RAW_SIGN_LINE_BYTES);
                    if (lines[i] == null) {
                        return null;
                    }
                }
                return buffer.readableBytes() == 0 ? new RawSignUpdate(unpackPosition(packedPosition), lines) : null;
            } catch (RuntimeException exception) {
                return null;
            }
        }

        private static int readVarInt(ByteBuf buffer) {
            VarIntResult result = tryReadVarInt(buffer);
            if (result == null) {
                throw new IllegalArgumentException("Incomplete VarInt");
            }
            return result.value();
        }

        private static String readUtf(ByteBuf buffer, int maxBytes) {
            int length = readVarInt(buffer);
            if (length < 0 || length > maxBytes || buffer.readableBytes() < length) {
                return null;
            }
            String value = buffer.toString(buffer.readerIndex(), length, StandardCharsets.UTF_8);
            buffer.skipBytes(length);
            return value;
        }

        private static Vector3i unpackPosition(long value) {
            int x = (int) (value >> 38);
            int y = (int) (value << 52 >> 52);
            int z = (int) (value << 26 >> 38);
            return new Vector3i(x, y, z);
        }
    }

    private static boolean hasOversizedLine(String[] lines) {
        if (lines == null) {
            return false;
        }
        for (String line : lines) {
            if (line != null && line.getBytes(StandardCharsets.UTF_8).length > 384) {
                return true;
            }
        }
        return false;
    }

    private record RawSignUpdate(Vector3i position, String[] lines) {
    }
}
