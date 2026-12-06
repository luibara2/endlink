package org.endstone.proxy.backend;

import org.cloudburstmc.protocol.bedrock.packet.DisconnectPacket;
import org.cloudburstmc.protocol.bedrock.packet.PlayStatusPacket;

import java.util.Locale;
import java.util.Map;

/**
 * Turns what a backend said when it refused a player into text for the chat.
 *
 * <p>Backends send either free text (a ban notice with its time remaining) or a client-side
 * translation key such as {@code disconnectionScreen.invalidSkin}. The key means nothing in a chat
 * line, so the common ones are spelled out.</p>
 */
final class RefusalText {
    private static final Map<String, String> KEYS = Map.ofEntries(
            Map.entry("disconnectionscreen.invalidskin", "Your skin data was rejected as invalid."),
            Map.entry("disconnectionscreen.notauthenticated", "You are not authenticated with Xbox Live."),
            Map.entry("disconnectionscreen.serverfull", "The server is full."),
            Map.entry("disconnectionscreen.outdatedclient", "Your game is too old for this server."),
            Map.entry("disconnectionscreen.outdatedserver", "That server is running an older version than your game."),
            Map.entry("disconnectionscreen.invalidname", "Your name is not allowed on that server."),
            Map.entry("disconnectionscreen.invalidplayer", "That server did not accept your player data."),
            Map.entry("disconnectionscreen.loggedinotherlocation", "You are already logged in on that server."),
            Map.entry("disconnectionscreen.timeout", "The connection timed out."),
            Map.entry("disconnectionscreen.disconnected", "You were disconnected."),
            Map.entry("disconnectionscreen.noreason", "The server closed the connection without a reason."),
            Map.entry("disconnectionscreen.whitelisted", "You are not on that server's whitelist."),
            Map.entry("disconnectionscreen.banned", "You are banned from that server."),
            Map.entry("disconnectionscreen.editionmismatch", "Your game edition does not match that server."),
            Map.entry("disconnectionscreen.resourcepack", "A resource pack problem stopped you joining."),
            Map.entry("disconnectionscreen.badpacket", "The server received a packet it could not read.")
    );

    private RefusalText() {
    }

    static String of(DisconnectPacket packet) {
        String message = packet.getKickMessage();
        if (message != null && !message.isBlank()) {
            return clean(message);
        }
        return "The server closed the connection (" + String.valueOf(packet.getReason()).toLowerCase(Locale.ROOT)
                .replace('_', ' ') + ").";
    }

    static boolean isShutdown(DisconnectPacket packet) {
        return packet.getReason() == org.cloudburstmc.protocol.bedrock.data.DisconnectFailReason.SHUTDOWN
                || org.endstone.proxy.config.ShutdownKickMessages.defaults().matches(packet.getKickMessage());
    }

    static String of(PlayStatusPacket.Status status) {
        String name = String.valueOf(status);
        return switch (name) {
            case "LOGIN_FAILED_CLIENT_OLD" -> "Your game is too old for that server.";
            case "LOGIN_FAILED_SERVER_OLD" -> "That server is running an older version than your game.";
            case "LOGIN_FAILED_SERVER_FULL" -> "The server is full.";
            case "LOGIN_FAILED_INVALID_TENANT" -> "The server refused your account type.";
            default -> "The server refused the login (" + name.toLowerCase(Locale.ROOT).replace('_', ' ') + ").";
        };
    }

    static String clean(String text) {
        String trimmed = text.trim();
        String known = KEYS.get(trimmed.toLowerCase(Locale.ROOT));
        return known != null ? known : trimmed;
    }
}
