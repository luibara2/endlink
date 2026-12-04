package org.endstone.proxy.plugin;

import io.netty.buffer.ByteBuf;

/**
 * One packet seen by a {@link TrafficListener}.
 *
 * <p>{@link #rawPayload()} is the packet exactly as it crossed that wire, header included, after
 * decryption and decompression. It is copied on first call, and only valid to call while the event
 * is being dispatched.</p>
 */
public final class TrafficEvent {

    /** Which wire the packet crossed, seen from the proxy. */
    public enum Direction {
        /** Client to proxy. */
        CLIENT_TO_PROXY,
        /** Proxy to client: relayed backend packets and the proxy's own. */
        PROXY_TO_CLIENT,
        /** Backend to proxy. */
        BACKEND_TO_PROXY,
        /** Proxy to backend: relayed client packets and the proxy's own. */
        PROXY_TO_BACKEND;

        public boolean isClientSide() {
            return this == CLIENT_TO_PROXY || this == PROXY_TO_CLIENT;
        }
    }

    private final long connectionId;
    private final String clientAddress;
    private final ProxyPlayer player;
    private final Direction direction;
    private final String backend;
    private final int packetId;
    private final String packetName;
    private final int protocolVersion;
    private final ByteBuf buffer;
    private byte[] rawPayload;

    public TrafficEvent(long connectionId, String clientAddress, ProxyPlayer player, Direction direction,
                        String backend, int packetId, String packetName, int protocolVersion, ByteBuf buffer) {
        this.connectionId = connectionId;
        this.clientAddress = clientAddress;
        this.player = player;
        this.direction = direction;
        this.backend = backend;
        this.packetId = packetId;
        this.packetName = packetName;
        this.protocolVersion = protocolVersion;
        this.buffer = buffer;
    }

    /**
     * Identifies the client connection, unique for the life of the proxy process. Packets on a
     * backend connection carry the id of the client connection that opened it.
     */
    public long connectionId() {
        return connectionId;
    }

    /** The client's remote address as text. */
    public String clientAddress() {
        return clientAddress;
    }

    /** The player, or null while the client has not finished logging in (or never does). */
    public ProxyPlayer player() {
        return player;
    }

    public Direction direction() {
        return direction;
    }

    /** The backend of a backend-side packet, or the player's current backend (possibly null) for a client-side one. */
    public String backend() {
        return backend;
    }

    /** The packet's Bedrock header id, or -1 when the header could not be read. */
    public int packetId() {
        return packetId;
    }

    /** The packet's class simple name, or {@code Unknown<id>} when the codec does not know the id. */
    public String packetName() {
        return packetName;
    }

    /** The protocol version of the connection's codec at the time, or -1 when unknown. */
    public int protocolVersion() {
        return protocolVersion;
    }

    /** The raw packet bytes including the header, copied once on first call. */
    public byte[] rawPayload() {
        if (rawPayload == null) {
            if (buffer == null || !buffer.isReadable()) {
                rawPayload = new byte[0];
            } else {
                rawPayload = new byte[buffer.readableBytes()];
                buffer.getBytes(buffer.readerIndex(), rawPayload);
            }
        }
        return rawPayload;
    }
}
