package org.endstone.proxy.frontend;

import org.cloudburstmc.protocol.bedrock.packet.BedrockPacket;

import java.net.InetSocketAddress;
import java.util.Optional;

/** The frontend's handle to one live connection inside Endlink. */
public interface FrontendConnection {
    String frontendId();

    AuthenticatedFrontendIdentity identity();

    InetSocketAddress clientAddress();

    /**
     * Transfers one canonical serverbound packet to Endlink.
     *
     * <p>Ownership transfers on entry, including when this method returns {@code false}. The caller
     * must not retain or release the packet afterwards.</p>
     *
     * @return false when the connection was already closed or its bounded inbound queue overflowed
     */
    boolean sendToProxy(BedrockPacket packet);

    boolean isOpen();

    /** Empty until a backend has accepted the player. */
    Optional<String> backendName();

    /** Closes the connection from the frontend side. Idempotent. */
    void close(CharSequence reason);
}
