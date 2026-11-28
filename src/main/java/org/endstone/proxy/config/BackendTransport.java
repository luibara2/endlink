package org.endstone.proxy.config;

import java.util.Locale;

public enum BackendTransport {
    RAKNET,
    NETHERNET,
    AUTO;

    public static BackendTransport fromConfig(String value) {
        if (value == null || value.isBlank()) {
            return RAKNET;
        }
        String normalized = ConfigValues.stripInlineComment(value).trim().toLowerCase(Locale.ROOT);
        return switch (normalized) {
            case "", "raknet" -> RAKNET;
            case "nethernet" -> NETHERNET;
            case "auto" -> AUTO;
            default -> throw new IllegalArgumentException(
                    "Unknown backend transport '" + value.trim() + "', expected raknet, nethernet or auto");
        };
    }

    public String configName() {
        return name().toLowerCase(Locale.ROOT);
    }
}
