package org.endstone.proxy.plugin;

import org.endstone.proxy.frontend.FrontendService;

import java.util.Collection;
import java.util.List;
import java.util.Optional;
import java.util.concurrent.ScheduledExecutorService;

/**
 * Services that become available only after Endlink has finished starting.
 *
 * <p>A runtime is scoped to one addon. Endlink closes everything registered through it, including the
 * addon's scheduler, if startup fails and before that addon's classloader is closed.</p>
 */
public interface PluginRuntime {
    FrontendService frontends();

    /** Everyone connected to the proxy right now, including players still joining. */
    default Collection<ProxyPlayer> players() {
        return List.of();
    }

    /** A connected player by name, ignoring case. */
    default Optional<ProxyPlayer> player(String name) {
        return Optional.empty();
    }

    /** The configured backend names, in config order. */
    default List<String> backends() {
        return List.of();
    }

    /** Sends a chat message to every in-game player. */
    default void broadcast(String message) {
    }

    /** Proxy-wide bans and mutes. */
    default Moderation moderation() {
        throw new UnsupportedOperationException("this proxy does not provide moderation");
    }

    /**
     * Removes a connected player from the whole proxy, showing them {@code reason}.
     *
     * @return false when nobody by that name is online
     */
    default boolean kick(String name, String reason) {
        return false;
    }

    /**
     * Opens or closes one backend to everyone but administrators and {@code maintenance.allow}. The
     * backend stays listed; a refused player is told it is in maintenance, with {@code message} or the
     * configured default when that is blank. Players already on it are not moved.
     */
    default void setServerMaintenance(String backend, boolean enabled, String message) {
        throw new UnsupportedOperationException("this proxy does not support per-server maintenance");
    }

    default boolean isServerMaintenance(String backend) {
        return false;
    }

    /**
     * This addon's own scheduler, shut down when the addon is disabled, so the addon need not track
     * its tasks itself.
     */
    default ScheduledExecutorService scheduler() {
        throw new UnsupportedOperationException("this proxy does not provide a scheduler");
    }
}
