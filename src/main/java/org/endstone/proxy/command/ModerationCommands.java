package org.endstone.proxy.command;

import org.endstone.proxy.backend.ProxyConnection;
import org.endstone.proxy.moderation.ProxyModeration;
import org.endstone.proxy.permission.ProxyPermissions;
import org.endstone.proxy.plugin.Moderation;
import org.endstone.proxy.session.ConnectedPlayerRegistry;

import java.util.List;
import java.util.Locale;
import java.util.Set;

/**
 * {@code gban}, {@code gunban}, {@code gkick}, {@code gmute}, {@code gunmute} and {@code gbans}:
 * punishments that apply to the whole proxy rather than to one backend.
 *
 * <p>Prefixed with {@code g} so they never shadow a backend's own {@code /ban} and {@code /kick},
 * which keep working for one-server punishments. The console also accepts the plain names.</p>
 */
public final class ModerationCommands {
    public static final Set<String> NAMES = Set.of("gban", "gunban", "gkick", "gmute", "gunmute", "gbans");

    private final ConnectedPlayerRegistry connectedPlayers;
    private final ProxyPermissions permissions;

    public ModerationCommands(ConnectedPlayerRegistry connectedPlayers, ProxyPermissions permissions) {
        this.connectedPlayers = connectedPlayers;
        this.permissions = permissions;
        ProxyModeration.current().onBan(this::removeBanned);
    }

    private record Target(String xuid, String name, ProxyConnection online) {
    }

    public void run(CommandSender sender, String command, List<String> arguments) {
        switch (command) {
            case "gban" -> ban(sender, arguments, true);
            case "gmute" -> ban(sender, arguments, false);
            case "gunban" -> unban(sender, arguments, true);
            case "gunmute" -> unban(sender, arguments, false);
            case "gkick" -> kick(sender, arguments);
            case "gbans" -> list(sender, arguments);
            default -> sender.sendMessage("Unknown command: " + command);
        }
    }

    private void ban(CommandSender sender, List<String> arguments, boolean ban) {
        String command = ban ? "gban" : "gmute";
        if (arguments.isEmpty()) {
            sender.sendMessage("Usage: /" + command + " <player|xuid:123...> [duration like 5h, 7d, perm] [reason]");
            return;
        }
        Target target = resolve(arguments.get(0));
        if (!sender.isConsole() && permissions.isAdmin(target.xuid(), target.name())) {
            sender.sendMessage("You cannot " + (ban ? "ban" : "mute") + " an administrator.");
            return;
        }
        long duration = 0;
        int reasonFrom = 1;
        if (arguments.size() > 1) {
            Long parsed = Moderation.parseDuration(arguments.get(1));
            if (parsed != null) {
                duration = parsed;
                reasonFrom = 2;
            }
        }
        String reason = String.join(" ", arguments.subList(Math.min(reasonFrom, arguments.size()), arguments.size()));
        ProxyModeration moderation = ProxyModeration.current();
        Moderation.Entry entry = ban
                ? moderation.ban(target.xuid(), target.name(), reason, sender.name(), duration)
                : moderation.mute(target.xuid(), target.name(), reason, sender.name(), duration);
        String who = target.name().isEmpty() ? target.xuid() : target.name();
        String length = entry.permanent() ? "permanently" : "for " + Moderation.formatDuration(duration);
        System.out.printf("%s %s %s %s: %s%n", sender.name(), ban ? "banned" : "muted", who, length, reason);
        sender.sendMessage((ban ? "Banned " : "Muted ") + who + " " + length + ".");
        if (!ban && target.online() != null) {
            notify(target.online(), entry.describe(System.currentTimeMillis()));
        }
    }

    private void unban(CommandSender sender, List<String> arguments, boolean ban) {
        if (arguments.isEmpty()) {
            sender.sendMessage("Usage: /" + (ban ? "gunban" : "gunmute") + " <player|xuid:123...>");
            return;
        }
        String subject = arguments.get(0).startsWith("xuid:") ? arguments.get(0).substring(5) : arguments.get(0);
        ProxyModeration moderation = ProxyModeration.current();
        boolean removed = ban ? moderation.unban(subject) : moderation.unmute(subject);
        if (!removed) {
            sender.sendMessage(subject + " is not " + (ban ? "banned." : "muted."));
            return;
        }
        System.out.printf("%s %s %s.%n", sender.name(), ban ? "unbanned" : "unmuted", subject);
        sender.sendMessage((ban ? "Unbanned " : "Unmuted ") + subject + ".");
        if (!ban) {
            connectedPlayers.findByName(subject).ifPresent(player -> notify(player, "You are no longer muted."));
        }
    }

    private void kick(CommandSender sender, List<String> arguments) {
        if (arguments.isEmpty()) {
            sender.sendMessage("Usage: /gkick <player> [reason]");
            return;
        }
        ProxyConnection player = connectedPlayers.findByName(arguments.get(0)).orElse(null);
        if (player == null) {
            sender.sendMessage("No player named '" + arguments.get(0) + "' is online.");
            return;
        }
        String name = player.clientLogin().authData().displayName();
        if (!sender.isConsole() && permissions.isAdmin(player.clientLogin().authData().authorizationId(), name)) {
            sender.sendMessage("You cannot kick an administrator.");
            return;
        }
        String reason = String.join(" ", arguments.subList(1, arguments.size()));
        player.clientSession().disconnect("You were kicked from the network."
                + (reason.isBlank() ? "" : "\nReason: " + reason));
        System.out.printf("%s kicked %s: %s%n", sender.name(), name, reason);
        sender.sendMessage("Kicked " + name + ".");
    }

    private void list(CommandSender sender, List<String> arguments) {
        boolean mutes = !arguments.isEmpty() && arguments.get(0).toLowerCase(Locale.ROOT).startsWith("mute");
        List<Moderation.Entry> entries = mutes ? ProxyModeration.current().mutes() : ProxyModeration.current().bans();
        if (entries.isEmpty()) {
            sender.sendMessage(mutes ? "Nobody is muted." : "Nobody is banned.");
            return;
        }
        long now = System.currentTimeMillis();
        for (Moderation.Entry entry : entries) {
            sender.sendMessage(String.format("%s%s - %s - %s - by %s",
                    entry.name().isEmpty() ? "" : entry.name(),
                    entry.xuid().isEmpty() ? "" : " (xuid:" + entry.xuid() + ")",
                    entry.permanent() ? "permanent" : Moderation.formatDuration(entry.remainingMillis(now)) + " left",
                    entry.reason().isBlank() ? "no reason" : entry.reason(),
                    entry.issuedBy().isBlank() ? "unknown" : entry.issuedBy()));
        }
        sender.sendMessage((mutes ? "Use /gbans for bans." : "Use /gbans mutes for mutes."));
    }

    private Target resolve(String argument) {
        ProxyConnection online = connectedPlayers.findByName(argument).orElse(null);
        if (online != null) {
            return new Target(online.clientLogin().authData().xuid(),
                    online.clientLogin().authData().displayName(), online);
        }
        if (argument.startsWith("xuid:")) {
            return new Target(argument.substring(5), "", null);
        }
        if (argument.length() >= 10 && argument.chars().allMatch(Character::isDigit)) {
            return new Target(argument, "", null);
        }
        return new Target("", argument, null);
    }

    private void removeBanned(Moderation.Entry entry) {
        if (connectedPlayers == null) {
            return;
        }
        for (ProxyConnection connection : connectedPlayers.connections()) {
            String xuid = connection.clientLogin().authData().xuid();
            String name = connection.clientLogin().authData().displayName();
            boolean sameXuid = !entry.xuid().isEmpty() && entry.xuid().equals(xuid);
            boolean sameName = !entry.name().isEmpty() && entry.name().equalsIgnoreCase(name);
            if (sameXuid || sameName) {
                connection.clientSession().disconnect(entry.describe(System.currentTimeMillis()));
            }
        }
    }

    private static void notify(ProxyConnection connection, String message) {
        org.endstone.proxy.backend.BackendSwitcher.sendMessage(connection, message);
    }
}
