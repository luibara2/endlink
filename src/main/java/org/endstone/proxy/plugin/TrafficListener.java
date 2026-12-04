package org.endstone.proxy.plugin;

/**
 * Sees every packet on every connection the proxy holds, read-only.
 *
 * <p>Unlike {@link PacketListener}, which only sees packets the relay forwards once a player has a
 * backend, this sits on the connection itself: it sees a client from its very first packet
 * (network settings, login, handshake) whether or not it ever logs in or reaches a backend, every
 * packet the proxy sends the client on its own (handshake, resource packs, kicks), and both legs of
 * every backend connection, including logins a backend rejects. A relayed packet is therefore seen
 * twice — once arriving, once leaving — exactly as it was on each wire.</p>
 *
 * <p>Runs on the network thread of the connection, for every packet, so it must be quick and must
 * never block. An exception is logged and the packet goes on as if the listener were absent.</p>
 */
public interface TrafficListener {

    void packet(TrafficEvent event) throws Exception;

    /**
     * The client connection {@code connectionId} closed. Every packet of that connection has been
     * delivered by now.
     *
     * @param player the player, or null when the client never finished logging in
     * @param reason the disconnect reason, possibly empty
     */
    default void closed(long connectionId, String clientAddress, ProxyPlayer player, String reason) throws Exception {
    }
}
