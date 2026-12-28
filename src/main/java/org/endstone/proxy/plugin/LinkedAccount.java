package org.endstone.proxy.plugin;

import java.util.UUID;

public record LinkedAccount(String name, UUID identity, String xuid) {
    public LinkedAccount {
        if (name == null || name.isBlank()) {
            throw new IllegalArgumentException("name cannot be blank");
        }
        if (identity == null) {
            throw new IllegalArgumentException("identity cannot be null");
        }
        if (xuid == null || !xuid.matches("[0-9]{1,20}")) {
            throw new IllegalArgumentException("xuid must be a number");
        }
    }
}
