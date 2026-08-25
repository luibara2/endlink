package org.endstone.proxy.frontend;

/** Runtime service through which an addon registers a direct, in-process client frontend. */
public interface FrontendService {
    /**
     * Registers a stable frontend id and returns its connection acceptor.
     *
     * @throws IllegalArgumentException if the descriptor's canonical protocol is unavailable
     * @throws IllegalStateException    if the id is already registered or the proxy is stopping
     */
    FrontendAcceptor register(FrontendDescriptor descriptor);
}
