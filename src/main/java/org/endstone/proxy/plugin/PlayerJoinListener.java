package org.endstone.proxy.plugin;

@FunctionalInterface
public interface PlayerJoinListener {
    void joined(PlayerJoin join) throws Exception;
}
