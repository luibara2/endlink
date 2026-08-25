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
        FULL
    }

    private final int maxPlayers;
    private final Map<String, ProxyConnection> connectionsByXuid = new HashMap<>();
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

        String xuidKey = key(connection.clientLogin().authData().xuid());
        if (connectionsByXuid.containsKey(xuidKey)) {
            return RegistrationResult.DUPLICATE_XUID;
        }
        String nameKey = key(connection.clientLogin().authData().displayName());
        if (connectionsByName.containsKey(nameKey)) {
            return RegistrationResult.DUPLICATE_NAME;
        }
        if (connectionsByXuid.size() >= maxPlayers) {
            return RegistrationResult.FULL;
        }

        connectionsByXuid.put(xuidKey, connection);
        connectionsByName.put(nameKey, connection);
        return RegistrationResult.ACCEPTED;
    }

    public synchronized void unregister(ProxyConnection connection) {
        if (connection == null) {
            return;
        }
        connectionsByXuid.remove(key(connection.clientLogin().authData().xuid()), connection);
        connectionsByName.remove(key(connection.clientLogin().authData().displayName()), connection);
    }

    public synchronized int size() {
        return connectionsByXuid.size();
    }

    /**
     * A snapshot of everyone currently connected. Copied rather than exposed live: the callers are
     * commands that message each player in turn, and holding the registry's lock while writing to a
     * Netty channel is a good way to stall every other login.
     */
    public synchronized List<ProxyConnection> connections() {
        return List.copyOf(connectionsByXuid.values());
    }

    /** Finds a connected player by its globally unique, case-insensitive backend-facing name. */
    public synchronized Optional<ProxyConnection> findByName(String name) {
        if (name == null || name.isBlank()) {
            return Optional.empty();
        }
        return Optional.ofNullable(connectionsByName.get(key(name.trim())));
    }

    /**
     * Returns the stable backend XUID for a currently-connected player matched by display name, or
     * an empty string if no such player is online. For a Bedrock player this is the real XUID from
     * the Mojang-signed chain; a direct frontend supplies a namespaced synthetic XUID. Used by the
     * backend relay to inject XUIDs into outgoing PlayerListPacket entries — BDS in offline mode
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

    private static String key(String xuid) {
        return xuid.toLowerCase(Locale.ROOT);
    }
}
