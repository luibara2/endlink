package org.endstone.proxy.frontend;

/** A registered direct frontend that can admit authenticated connections into Endlink. */
public interface FrontendAcceptor extends AutoCloseable {
    FrontendDescriptor descriptor();

    /**
     * Opens one authenticated connection.
     *
     * <p>The transport belongs to this connection and must not be reused. A rejected open does not
     * call it.</p>
     */
    FrontendOpenResult open(FrontendOpenRequest request, FrontendTransport transport);

    /** Stops accepting and disconnects every connection opened through this acceptor. Idempotent. */
    @Override
    void close();
}
