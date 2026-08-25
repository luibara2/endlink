package org.endstone.proxy.command;

import org.endstone.proxy.backend.ProxyConnection;

/**
 * Whoever ran a command, and where its output goes.
 *
 * <p>Exists so {@code /glist}, {@code /alert}, {@code /send} and {@code /perm} have one
 * implementation each rather than one for chat and one for the console. The console is deliberately
 * not a special case inside those commands — it is a sender that happens to be an administrator and
 * prints to stdout.</p>
 */
public interface CommandSender {
    String name();

    /** The sender's genuine Xbox XUID, or empty for a non-Xbox frontend or the console. */
    String xuid();

    /** The stable subject used for permission checks. Existing Xbox senders retain their XUID. */
    default String authorizationId() {
        return xuid();
    }

    /** The console answers true and bypasses every permission check. */
    boolean isConsole();

    void sendMessage(String message);

    /** The player who ran the command, or null for the console. */
    default ProxyConnection connection() {
        return null;
    }

    static CommandSender console() {
        return ConsoleSender.INSTANCE;
    }

    static CommandSender of(ProxyConnection connection) {
        return new PlayerCommandSender(connection);
    }
}
