package org.endstone.proxy.plugin;

/**
 * Player lifecycle events. Delivered in order on one thread shared by all addons, never on a
 * network thread, so a listener may take a moment but holds up the others while it does.
 */
public interface PlayerListener {

    /** The player finished joining and has a world loaded. */
    default void joined(ProxyPlayer player) throws Exception {
    }

    /**
     * The player is now on {@code to}. Fires on every switch, failover and internal transfer, not on
     * the first backend of a join.
     */
    default void switched(ProxyPlayer player, String from, String to) throws Exception {
    }

    /** The player left the proxy. */
    default void left(ProxyPlayer player) throws Exception {
    }
}
