package org.endstone.proxy.config;

import java.io.IOException;
import java.io.InputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.LinkedHashSet;
import java.util.Locale;
import java.util.Properties;
import java.util.Set;

public record MaintenanceConfig(boolean enabled, String message, Set<String> allowed, boolean allowAdmins) {
    public static final String DEFAULT_MESSAGE = "The server is under maintenance. Please come back later.";

    public MaintenanceConfig {
        message = message == null || message.isBlank() ? DEFAULT_MESSAGE : message;
        Set<String> normalized = new LinkedHashSet<>();
        if (allowed != null) {
            for (String entry : allowed) {
                if (entry != null && !entry.isBlank()) {
                    normalized.add(entry.trim().toLowerCase(Locale.ROOT));
                }
            }
        }
        allowed = Set.copyOf(normalized);
    }

    public static MaintenanceConfig disabled() {
        return new MaintenanceConfig(false, DEFAULT_MESSAGE, Set.of(), true);
    }

    public static MaintenanceConfig from(Properties properties) {
        String enabled = properties.getProperty("maintenance.enabled");
        String allowAdmins = properties.getProperty("maintenance.allowAdmins");
        String message = properties.getProperty("maintenance.message");
        return new MaintenanceConfig(
                enabled != null && Boolean.parseBoolean(ConfigValues.stripInlineComment(enabled)),
                message == null ? null : message.trim().replace("\\n", "\n"),
                new LinkedHashSet<>(ConfigValues.commaList(properties.getProperty("maintenance.allow"), "maintenance.allow")),
                allowAdmins == null || Boolean.parseBoolean(ConfigValues.stripInlineComment(allowAdmins))
        );
    }

    public static MaintenanceConfig load(Path configPath) throws IOException {
        if (configPath == null || !Files.isRegularFile(configPath)) {
            return disabled();
        }
        Properties properties = new Properties();
        try (InputStream in = Files.newInputStream(configPath)) {
            properties.load(new java.io.InputStreamReader(in, java.nio.charset.StandardCharsets.UTF_8));
        }
        return from(properties);
    }

    public boolean allows(String xuid, String name) {
        return (xuid != null && !xuid.isBlank() && allowed.contains(xuid.trim().toLowerCase(Locale.ROOT)))
                || (name != null && !name.isBlank() && allowed.contains(name.trim().toLowerCase(Locale.ROOT)));
    }
}
