package org.endstone.proxy.plugin;

import java.util.List;
import java.util.Optional;

/**
 * Proxy-wide bans and mutes, as an addon sees them.
 *
 * <p>A ban stops a player joining the proxy at all and removes them if they are online. A mute stops
 * their chat (and the commands in {@code moderation.mutedCommands}) on every backend. Both survive a
 * proxy restart and may expire. A player is matched by XUID first and by name second, so a ban placed
 * on a name before the player was ever seen still catches them.</p>
 *
 * <p>Safe to call from any thread.</p>
 */
public interface Moderation {

    enum Kind {
        BAN,
        MUTE
    }

    /**
     * One ban or mute.
     *
     * @param xuid            may be empty when the player was punished by name before being seen
     * @param expiresAtMillis epoch milliseconds, or 0 for a permanent entry
     */
    record Entry(Kind kind, String xuid, String name, String reason, String issuedBy,
                 long issuedAtMillis, long expiresAtMillis) {

        public boolean permanent() {
            return expiresAtMillis <= 0;
        }

        public boolean expired(long nowMillis) {
            return !permanent() && nowMillis >= expiresAtMillis;
        }

        /** Milliseconds left, or -1 for a permanent entry. */
        public long remainingMillis(long nowMillis) {
            return permanent() ? -1 : Math.max(0, expiresAtMillis - nowMillis);
        }

        /** What the player is told: the reason and how long is left. */
        public String describe(long nowMillis) {
            String head = kind == Kind.BAN ? "You are banned from this network." : "You are muted on this network.";
            String time = permanent() ? "Permanent" : formatDuration(remainingMillis(nowMillis));
            return head + "\nReason: " + (reason == null || reason.isBlank() ? "No reason given" : reason)
                    + "\nTime remaining: " + time;
        }
    }

    /**
     * Bans a player.
     *
     * @param xuid           the player's XUID, or null/empty when only the name is known
     * @param name           the player's name, or null/empty when only the XUID is known
     * @param durationMillis how long it lasts; 0 or less is permanent
     * @return the stored entry
     */
    Entry ban(String xuid, String name, String reason, String issuedBy, long durationMillis);

    /** Removes every ban matching the XUID or the name. */
    boolean unban(String xuidOrName);

    /** The live ban matching this player, if any. */
    Optional<Entry> banOf(String xuid, String name);

    Entry mute(String xuid, String name, String reason, String issuedBy, long durationMillis);

    boolean unmute(String xuidOrName);

    Optional<Entry> muteOf(String xuid, String name);

    /** Live entries only, oldest first. */
    List<Entry> bans();

    List<Entry> mutes();

    /** {@code 90m}, {@code 5h}, {@code 7d}, {@code 1d12h}, or {@code perm}; null if unreadable. */
    static Long parseDuration(String text) {
        if (text == null) {
            return null;
        }
        String value = text.trim().toLowerCase(java.util.Locale.ROOT);
        if (value.equals("perm") || value.equals("permanent") || value.equals("forever")) {
            return 0L;
        }
        long total = 0;
        int index = 0;
        boolean any = false;
        while (index < value.length()) {
            int start = index;
            while (index < value.length() && Character.isDigit(value.charAt(index))) {
                index++;
            }
            if (start == index || index >= value.length()) {
                return null;
            }
            long amount;
            try {
                amount = Long.parseLong(value.substring(start, index));
            } catch (NumberFormatException exception) {
                return null;
            }
            long unit = switch (value.charAt(index)) {
                case 's' -> 1_000L;
                case 'm' -> 60_000L;
                case 'h' -> 3_600_000L;
                case 'd' -> 86_400_000L;
                case 'w' -> 7 * 86_400_000L;
                default -> -1L;
            };
            if (unit < 0) {
                return null;
            }
            total += amount * unit;
            index++;
            any = true;
        }
        return any ? total : null;
    }

    static String formatDuration(long millis) {
        long seconds = Math.max(0, millis) / 1000;
        long days = seconds / 86_400;
        long hours = seconds % 86_400 / 3_600;
        long minutes = seconds % 3_600 / 60;
        StringBuilder out = new StringBuilder();
        if (days > 0) {
            out.append(days).append("d ");
        }
        if (hours > 0) {
            out.append(hours).append("h ");
        }
        if (minutes > 0) {
            out.append(minutes).append("m ");
        }
        if (out.length() == 0) {
            return seconds > 0 ? "less than a minute" : "0m";
        }
        return out.toString().trim();
    }
}
