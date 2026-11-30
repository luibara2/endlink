package org.endstone.proxy.plugin;

public record LoginAttempt(String name, String xuid, String address, String gameVersion, boolean bridged) {
    public LoginAttempt {
        name = name == null ? "" : name;
        xuid = xuid == null ? "" : xuid;
        address = address == null ? "" : address;
        gameVersion = gameVersion == null ? "" : gameVersion;
    }
}
