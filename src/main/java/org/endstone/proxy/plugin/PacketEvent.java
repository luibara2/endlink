package org.endstone.proxy.plugin;

import io.netty.buffer.ByteBuf;
import org.cloudburstmc.protocol.bedrock.netty.BedrockPacketWrapper;
import org.cloudburstmc.protocol.bedrock.packet.BedrockPacket;

/**
 * One packet passing through the proxy.
 *
 * <p>Serverbound packets are in the client's protocol version, clientbound packets in the backend's;
 * both are seen before the proxy translates or rewrites them. A listener may change the packet's
 * fields or cancel it; a cancelled packet is dropped and later listeners still see it.</p>
 *
 * <p>{@link #rawPayload()} exposes the packet exactly as it arrived on the wire (header included),
 * copied on first access. The copy is only valid while the event is being dispatched — the underlying
 * buffer is recycled as soon as the packet finishes through the proxy — so a listener that wants to
 * keep the bytes past its own callback must copy {@link #rawPayload()} again.</p>
 */
public final class PacketEvent {
    private final ProxyPlayer player;
    private final BedrockPacket packet;
    private final String backend;
    private final BedrockPacketWrapper wrapper;
    private final int protocolVersion;
    private byte[] rawPayload;
    private boolean cancelled;

    public PacketEvent(ProxyPlayer player, BedrockPacket packet, String backend) {
        this(player, packet, backend, null, -1);
    }

    public PacketEvent(ProxyPlayer player, BedrockPacket packet, String backend,
                       BedrockPacketWrapper wrapper, int protocolVersion) {
        this.player = player;
        this.packet = packet;
        this.backend = backend;
        this.wrapper = wrapper;
        this.protocolVersion = protocolVersion;
    }

    public ProxyPlayer player() {
        return player;
    }

    public BedrockPacket packet() {
        return packet;
    }

    /** The backend the packet comes from or goes to. */
    public String backend() {
        return backend;
    }

    /** The packet's Bedrock header id, or -1 when the raw wrapper is not available. */
    public int packetId() {
        return wrapper != null ? wrapper.getPacketId() : -1;
    }

    /** The protocol version the packet was decoded with, or -1 when unknown. */
    public int protocolVersion() {
        return protocolVersion;
    }

    /**
     * The raw packet bytes including the header, copied once on first call. Empty when the raw
     * wrapper is not available. Only call this while the event is being dispatched.
     */
    public byte[] rawPayload() {
        if (rawPayload == null) {
            rawPayload = copyRawPayload(wrapper);
        }
        return rawPayload;
    }

    public boolean isCancelled() {
        return cancelled;
    }

    public void setCancelled(boolean cancelled) {
        this.cancelled = cancelled;
    }

    public void cancel() {
        this.cancelled = true;
    }

    private static byte[] copyRawPayload(BedrockPacketWrapper wrapper) {
        if (wrapper == null) {
            return new byte[0];
        }
        ByteBuf buffer = wrapper.getPacketBuffer();
        if (buffer == null || !buffer.isReadable()) {
            return new byte[0];
        }
        byte[] bytes = new byte[buffer.readableBytes()];
        buffer.getBytes(buffer.readerIndex(), bytes);
        return bytes;
    }
}
