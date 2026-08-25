package org.endstone.proxy.frontend;

import org.cloudburstmc.protocol.bedrock.packet.BedrockPacket;

/** Callbacks implemented by a direct frontend for one connection. */
public interface FrontendTransport {
    /**
     * Receives one canonical clientbound packet from Endlink.
     *
     * <p>Ownership transfers to the transport when this method returns normally. It must then release
     * any reference-counted packet after translating or discarding it. If the method throws, Endlink
     * releases the packet and closes the connection. Implementations must return quickly and move
     * blocking work to their own executor. Any queue owned by the transport must have both packet-count
     * and byte-size limits; Endlink cannot account for a packet after ownership transfers.</p>
     */
    void sendToFrontend(BedrockPacket packet);

    /** Endlink has closed this connection. Must be idempotent and must not block. */
    void disconnectFrontend(CharSequence reason);
}
