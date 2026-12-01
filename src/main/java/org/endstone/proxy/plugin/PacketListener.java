package org.endstone.proxy.plugin;

/**
 * Sees every packet of every player who has a backend.
 *
 * <p>Runs on the network thread of that player's connection, for every packet, so it must be quick
 * and must never block. Hand slow work to {@link PluginRuntime#scheduler()}. An exception is logged
 * and the packet goes on as if the listener were absent.</p>
 */
public interface PacketListener {

    /** Client to backend. */
    default void serverbound(PacketEvent event) throws Exception {
    }

    /** Backend to client. */
    default void clientbound(PacketEvent event) throws Exception {
    }
}
