package org.endstone.proxy.plugin;

import java.util.Optional;

/** Whoever ran an addon command: a player or the proxy console. */
public interface CommandSource {

    String name();

    boolean isConsole();

    /** The console is always an administrator. */
    boolean isAdmin();

    void sendMessage(String message);

    /** The player, or empty for the console. */
    Optional<ProxyPlayer> player();
}
