package org.endstone.proxy.maintenance;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * Which backends are in maintenance right now, changeable while the proxy runs.
 *
 * <p>Unlike {@code adminOnly}, a backend in maintenance stays in every list and every command menu;
 * it only refuses players who are neither administrators nor in {@code maintenance.allow}, with a
 * message saying so. The state is kept in {@code maintenance-servers.tsv} so a proxy restart does not
 * quietly reopen a server that is being worked on.</p>
 */
public final class BackendMaintenance {
    public static final String DEFAULT_MESSAGE = "%server% is under maintenance. Please try again later.";

    private static volatile BackendMaintenance current = new BackendMaintenance(null, DEFAULT_MESSAGE);

    private final Path file;
    private final String defaultMessage;
    private final Map<String, String> messages = new LinkedHashMap<>();

    public BackendMaintenance(Path file, String defaultMessage) {
        this.file = file;
        this.defaultMessage = defaultMessage == null || defaultMessage.isBlank() ? DEFAULT_MESSAGE : defaultMessage;
        load();
    }

    public static BackendMaintenance current() {
        return current;
    }

    public static void install(BackendMaintenance maintenance) {
        current = maintenance == null ? new BackendMaintenance(null, DEFAULT_MESSAGE) : maintenance;
    }

    private volatile java.util.function.BiPredicate<String, String> bypass = (xuid, name) -> false;

    /** Who may enter a backend in maintenance: administrators and {@code maintenance.allow}. */
    public void bypass(java.util.function.BiPredicate<String, String> bypass) {
        this.bypass = bypass == null ? (xuid, name) -> false : bypass;
    }

    public boolean mayEnter(org.endstone.proxy.backend.ProxyConnection connection, String backend) {
        if (!isUnderMaintenance(backend)) {
            return true;
        }
        var auth = connection.clientLogin().authData();
        return bypass.test(auth.authorizationId(), auth.displayName())
                || bypass.test(auth.xuid(), auth.displayName());
    }

    public boolean mayEnter(String xuid, String name, String backend) {
        return !isUnderMaintenance(backend) || bypass.test(xuid, name);
    }

    public synchronized boolean isUnderMaintenance(String backend) {
        return backend != null && messages.containsKey(key(backend));
    }

    /** What a refused player reads. Empty when the backend is not in maintenance. */
    public synchronized String messageFor(String backend) {
        String custom = messages.get(key(backend));
        if (custom == null) {
            return "";
        }
        String text = custom.isBlank() ? defaultMessage : custom;
        return text.replace("%server%", backend);
    }

    public synchronized void enable(String backend, String message) {
        messages.put(key(backend), message == null ? "" : message.trim());
        save();
    }

    public synchronized boolean disable(String backend) {
        boolean removed = messages.remove(key(backend)) != null;
        if (removed) {
            save();
        }
        return removed;
    }

    public synchronized List<String> backends() {
        return List.copyOf(messages.keySet());
    }

    private static String key(String backend) {
        return backend.trim().toLowerCase(Locale.ROOT);
    }

    private void load() {
        if (file == null || !Files.isRegularFile(file)) {
            return;
        }
        try {
            for (String line : Files.readAllLines(file, StandardCharsets.UTF_8)) {
                if (line.isBlank() || line.startsWith("#")) {
                    continue;
                }
                String[] parts = line.split("\t", 2);
                messages.put(parts[0], parts.length > 1 ? parts[1].replace("\\n", "\n") : "");
            }
        } catch (IOException exception) {
            System.out.printf("Could not read %s: %s%n", file, exception);
        }
    }

    private void save() {
        if (file == null) {
            return;
        }
        List<String> lines = new ArrayList<>();
        lines.add("# backend, message (empty = default)");
        messages.forEach((name, message) -> lines.add(name + "\t" + message.replace("\n", "\\n")));
        try {
            Path parent = file.toAbsolutePath().getParent();
            if (parent != null) {
                Files.createDirectories(parent);
            }
            Path temp = file.resolveSibling(file.getFileName() + ".tmp");
            Files.write(temp, lines, StandardCharsets.UTF_8);
            Files.move(temp, file, StandardCopyOption.REPLACE_EXISTING);
        } catch (IOException exception) {
            System.out.printf("Could not save %s: %s%n", file, exception);
        }
    }
}
