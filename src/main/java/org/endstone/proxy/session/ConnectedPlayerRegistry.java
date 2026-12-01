package org.endstone.proxy.session;

import org.endstone.proxy.backend.ProxyConnection;

import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;

public final class ConnectedPlayerRegistry {
    public enum RegistrationResult {
        ACCEPTED,
        DUPLICATE_XUID,
        DUPLICATE_NAME,
        FULL,
        DUPLICATE_IDENTITY
    }

    private final int maxPlayers;
    private final Map<String, ProxyConnection> connectionsByPrincipal = new HashMap<>();
    private final Map<String, ProxyConnection> connectionsByName = new HashMap<>();

    public ConnectedPlayerRegistry(int maxPlayers) {
        if (maxPlayers < 1) {
            throw new IllegalArgumentException("maxPlayers must be positive");
        }
        this.maxPlayers = maxPlayers;
    }

    public synchronized RegistrationResult register(ProxyConnection connection) {
        if (connection == null) {
            throw new IllegalArgumentException("connection cannot be null");
        }

        String principalKey = key(connection.clientLogin().authData().principalId());
        if (connectionsByPrincipal.containsKey(principalKey)) {
            return connection.clientLogin().authData().xuid().isEmpty()
                    ? RegistrationResult.DUPLICATE_IDENTITY
                    : RegistrationResult.DUPLICATE_XUID;
        }
        String nameKey = key(connection.clientLogin().authData().displayName());
        if (connectionsByName.containsKey(nameKey)) {
            return RegistrationResult.DUPLICATE_NAME;
        }
        if (connectionsByPrincipal.size() >= maxPlayers) {
            return RegistrationResult.FULL;
        }

        connectionsByPrincipal.put(principalKey, connection);
        connectionsByName.put(nameKey, connection);
        return RegistrationResult.ACCEPTED;
    }

    public synchronized void unregister(ProxyConnection connection) {
        if (connection == null) {
            return;
        }
        connectionsByPrincipal.remove(key(connection.clientLogin().authData().principalId()), connection);
        if (connectionsByName.remove(key(connection.clientLogin().authData().displayName()), connection)) {
            org.endstone.proxy.plugin.PluginHooks.left(connection);
        }
    }

    public synchronized int size() {
        return connectionsByPrincipal.size();
    }

    /**
     * A snapshot of everyone currently connected. Copied rather than exposed live: the callers are
     * commands that message each player in turn, and holding the registry's lock while writing to a
     * Netty channel is a good way to stall every other login.
     */
    public synchronized List<ProxyConnection> connections() {
        return List.copyOf(connectionsByPrincipal.values());
    }

    /** Finds a connected player by its globally unique, case-insensitive backend-facing name. */
    public synchronized Optional<ProxyConnection> findByName(String name) {
        if (name == null || name.isBlank()) {
            return Optional.empty();
        }
        return Optional.ofNullable(connectionsByName.get(key(name.trim())));
    }

    /**
     * Returns the genuine backend XUID for a currently-connected player matched by display name, or
     * an empty string if the player is offline or authenticated by a non-Xbox direct frontend. Used
     * by the backend relay to inject XUIDs into outgoing PlayerListPacket entries. BDS in offline mode
     * (1.26.10+) leaves those blank because it does not trust self-signed
     * xid claims, breaking the client-side friends tab.
     */
    public synchronized String xuidByName(String name) {
        if (name == null || name.isEmpty()) {
            return "";
        }
        ProxyConnection connection = connectionsByName.get(key(name));
        return connection == null ? "" : connection.clientLogin().authData().xuid();
    }

    private static String key(String identity) {
        return identity.toLowerCase(Locale.ROOT);
    }
}
