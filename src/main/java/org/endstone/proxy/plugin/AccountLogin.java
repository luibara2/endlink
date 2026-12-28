package org.endstone.proxy.plugin;

import java.util.UUID;

public record AccountLogin(String frontend, UUID accountId, String name) {
    public AccountLogin {
        if (frontend == null || frontend.isBlank()) {
            throw new IllegalArgumentException("frontend cannot be blank");
        }
        if (accountId == null) {
            throw new IllegalArgumentException("accountId cannot be null");
        }
        name = name == null ? "" : name;
    }
}
