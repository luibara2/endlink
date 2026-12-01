package org.endstone.proxy.config;

import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;

/**
 * Kick texts that mean "this server is going away", not "you are being removed".
 *
 * <p>{@link BackendKickAction#AUTO} tells a restart from a ban by the {@code messageSkipped} flag, but
 * not every backend leaves the message out when it shuts down: PowerNukkitX writes "Server closed",
 * and plugins often write their own restart notice. Those kicks name no player and decide nothing
 * about anyone, so a kick whose whole text is one of these phrases is treated like a host-level
 * disconnect and its player is failed over.</p>
 *
 * <p>Matching is on the whole message, after colour codes, case, surrounding whitespace and trailing
 * punctuation are dropped, never on a substring: a ban that happens to mention a restart still
 * carries text written for that player and must keep standing.</p>
 */
public record ShutdownKickMessages(List<String> phrases) {
    public static final List<String> DEFAULTS = List.of(
            "Server closed",
            "Server closing",
            "Server restarting",
            "Server is restarting",
            "Server restart",
            "Server shutting down",
            "Server is shutting down",
            "Server shutdown",
            "Server stopped",
            "Server stopping",
            "disconnectionScreen.serverShutdown",
            "%disconnectionScreen.serverShutdown",
            "disconnect.closed",
            "%disconnect.closed"
    );

    public ShutdownKickMessages {
        Set<String> unique = new LinkedHashSet<>();
        if (phrases != null) {
            for (String phrase : phrases) {
                String normalized = normalize(phrase);
                if (!normalized.isEmpty()) {
                    unique.add(normalized);
                }
            }
        }
        phrases = Collections.unmodifiableList(new ArrayList<>(unique));
    }

    public static ShutdownKickMessages defaults() {
        return new ShutdownKickMessages(DEFAULTS);
    }

    public static ShutdownKickMessages none() {
        return new ShutdownKickMessages(List.of());
    }

    /**
     * Absent means the defaults; present but blank means none at all. Only a {@code #} comment is
     * stripped, because kick texts may well contain {@code !} or {@code ;}.
     */
    public static ShutdownKickMessages parse(String value) {
        if (value == null) {
            return defaults();
        }
        int comment = value.indexOf('#');
        String uncommented = comment >= 0 ? value.substring(0, comment) : value;
        if (uncommented.isBlank()) {
            return none();
        }
        return new ShutdownKickMessages(List.of(uncommented.split(",")));
    }

    public boolean matches(CharSequence message) {
        if (message == null) {
            return false;
        }
        String normalized = normalize(message.toString());
        return !normalized.isEmpty() && phrases.contains(normalized);
    }

    static String normalize(String text) {
        if (text == null) {
            return "";
        }
        String plain = text.replaceAll("§.", "").replaceAll("\\s+", " ").trim().toLowerCase(Locale.ROOT);
        int end = plain.length();
        while (end > 0 && ".!?…".indexOf(plain.charAt(end - 1)) >= 0) {
            end--;
        }
        return plain.substring(0, end).trim();
    }
}
