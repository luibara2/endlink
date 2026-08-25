package org.endstone.proxy.frontend;

import org.cloudburstmc.protocol.bedrock.packet.BedrockPacket;

/** Callbacks implemented by a direct frontend for one connection. */
public interface FrontendTransport {
    /**
     * Receives one canonical clientbound packet from Endlink.
     *
     * <p>Ownership transfers to the transport on entry. It must release any reference-counted packet
     * after translating or discarding it. Implementations must return quickly and move blocking work
     * to their own executor.</p>
     */
    void sendToFrontend(BedrockPacket packet);

    /** Endlink has closed this connection. Must be idempotent and must not block. */
    void disconnectFrontend(CharSequence reason);
}
