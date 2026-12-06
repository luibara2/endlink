package org.endstone.proxy.moderation;

import org.endstone.proxy.plugin.Moderation;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Optional;
import java.util.Set;
import java.util.function.Consumer;
import java.util.function.LongSupplier;

/**
 * The proxy's own ban and mute list, kept in {@code moderation.tsv} next to the config so a restart
 * does not lift anything.
 *
 * <p>The file holds player names and XUIDs, which is personal data: it is never committed and never
 * logged beyond the one line an operator needs to see who did what.</p>
 */
public final class ProxyModeration implements Moderation {
    private static volatile ProxyModeration current = new ProxyModeration(null);

    private final Path file;
    private final LongSupplier clock;
    private final List<Entry> entries = new ArrayList<>();
    private volatile Consumer<Entry> onBan = entry -> {
    };
    private volatile Set<String> mutedCommands = Set.of("me", "tell", "msg", "w", "say");

    public ProxyModeration(Path file) {
        this(file, System::currentTimeMillis);
    }

    public ProxyModeration(Path file, LongSupplier clock) {
        this.file = file;
        this.clock = clock;
        load();
    }

    public static ProxyModeration current() {
        return current;
    }

    public static void install(ProxyModeration moderation) {
        current = moderation == null ? new ProxyModeration(null) : moderation;
    }

    /** Called after a ban is stored, so the proxy can remove the player if they are online. */
    public void onBan(Consumer<Entry> listener) {
        this.onBan = listener == null ? entry -> {
        } : listener;
    }

    public void mutedCommands(Set<String> commands) {
        this.mutedCommands = commands == null ? Set.of() : Set.copyOf(commands);
    }

    public boolean isMutedCommand(String commandWord) {
        return commandWord != null && mutedCommands.contains(commandWord.toLowerCase(Locale.ROOT));
    }

    @Override
    public Entry ban(String xuid, String name, String reason, String issuedBy, long durationMillis) {
        Entry entry = add(Kind.BAN, xuid, name, reason, issuedBy, durationMillis);
        try {
            onBan.accept(entry);
        } catch (RuntimeException exception) {
            System.out.printf("Could not remove banned player %s: %s%n", entry.name(), exception);
        }
        return entry;
    }

    @Override
    public boolean unban(String xuidOrName) {
        return remove(Kind.BAN, xuidOrName);
    }

    @Override
    public Optional<Entry> banOf(String xuid, String name) {
        return find(Kind.BAN, xuid, name);
    }

    @Override
    public Entry mute(String xuid, String name, String reason, String issuedBy, long durationMillis) {
        return add(Kind.MUTE, xuid, name, reason, issuedBy, durationMillis);
    }

    @Override
    public boolean unmute(String xuidOrName) {
        return remove(Kind.MUTE, xuidOrName);
    }

    @Override
    public Optional<Entry> muteOf(String xuid, String name) {
        return find(Kind.MUTE, xuid, name);
    }

    @Override
    public List<Entry> bans() {
        return list(Kind.BAN);
    }

    @Override
    public List<Entry> mutes() {
        return list(Kind.MUTE);
    }

    private synchronized Entry add(Kind kind, String xuid, String name, String reason, String issuedBy, long duration) {
        String cleanXuid = xuid == null ? "" : xuid.trim();
        String cleanName = name == null ? "" : name.trim();
        if (cleanXuid.isEmpty() && cleanName.isEmpty()) {
            throw new IllegalArgumentException("a player name or XUID is required");
        }
        long now = clock.getAsLong();
        removeMatching(kind, cleanXuid, cleanName);
        Entry entry = new Entry(
                kind,
                cleanXuid,
                cleanName,
                reason == null ? "" : reason.trim(),
                issuedBy == null ? "" : issuedBy,
                now,
                duration > 0 ? now + duration : 0
        );
        entries.add(entry);
        save();
        return entry;
    }

    private synchronized boolean remove(Kind kind, String xuidOrName) {
        if (xuidOrName == null || xuidOrName.isBlank()) {
            return false;
        }
        boolean removed = removeMatching(kind, xuidOrName.trim(), xuidOrName.trim());
        if (removed) {
            save();
        }
        return removed;
    }

    private boolean removeMatching(Kind kind, String xuid, String name) {
        return entries.removeIf(entry -> entry.kind() == kind && matches(entry, xuid, name));
    }

    private synchronized Optional<Entry> find(Kind kind, String xuid, String name) {
        long now = clock.getAsLong();
        boolean purged = entries.removeIf(entry -> entry.expired(now));
        if (purged) {
            save();
        }
        for (Entry entry : entries) {
            if (entry.kind() == kind && matches(entry, xuid, name)) {
                return Optional.of(entry);
            }
        }
        return Optional.empty();
    }

    private synchronized List<Entry> list(Kind kind) {
        long now = clock.getAsLong();
        if (entries.removeIf(entry -> entry.expired(now))) {
            save();
        }
        return entries.stream().filter(entry -> entry.kind() == kind).toList();
    }

    private static boolean matches(Entry entry, String xuid, String name) {
        if (xuid != null && !xuid.isBlank() && !entry.xuid().isEmpty() && entry.xuid().equals(xuid.trim())) {
            return true;
        }
        return name != null && !name.isBlank() && !entry.name().isEmpty()
                && entry.name().equalsIgnoreCase(name.trim());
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
                String[] parts = line.split("\t", -1);
                if (parts.length < 7) {
                    continue;
                }
                entries.add(new Entry(
                        Kind.valueOf(parts[0]),
                        parts[1],
                        parts[2],
                        unescape(parts[6]),
                        unescape(parts[5]),
                        Long.parseLong(parts[3]),
                        Long.parseLong(parts[4])
                ));
            }
        } catch (IOException | RuntimeException exception) {
            System.out.printf("Could not read %s: %s%n", file, exception);
        }
    }

    private void save() {
        if (file == null) {
            return;
        }
        List<String> lines = new ArrayList<>();
        lines.add("# kind, xuid, name, issuedAt, expiresAt (0 = permanent), issuedBy, reason");
        for (Entry entry : entries) {
            lines.add(String.join("\t",
                    entry.kind().name(),
                    entry.xuid(),
                    entry.name(),
                    Long.toString(entry.issuedAtMillis()),
                    Long.toString(entry.expiresAtMillis()),
                    escape(entry.issuedBy()),
                    escape(entry.reason())));
        }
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

    private static String escape(String value) {
        return value.replace("\\", "\\\\").replace("\t", "\\t").replace("\n", "\\n").replace("\r", "");
    }

    private static String unescape(String value) {
        StringBuilder out = new StringBuilder();
        for (int index = 0; index < value.length(); index++) {
            char c = value.charAt(index);
            if (c == '\\' && index + 1 < value.length()) {
                char next = value.charAt(++index);
                out.append(next == 't' ? '\t' : next == 'n' ? '\n' : next);
            } else {
                out.append(c);
            }
        }
        return out.toString();
    }
}
