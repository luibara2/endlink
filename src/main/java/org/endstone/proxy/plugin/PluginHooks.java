package org.endstone.proxy.plugin;

import org.cloudburstmc.protocol.bedrock.codec.BedrockCodec;
import org.cloudburstmc.protocol.bedrock.netty.BedrockPacketWrapper;
import org.cloudburstmc.protocol.bedrock.packet.BedrockPacket;
import org.endstone.proxy.backend.BackendDirectory;
import org.endstone.proxy.backend.BackendSwitcher;
import org.endstone.proxy.backend.ProxyConnection;
import org.endstone.proxy.session.ProxySessionProfile;
import org.endstone.proxy.command.CommandArguments;
import org.endstone.proxy.command.CommandSender;
import org.endstone.proxy.command.ProxyCommandRegistry;
import org.endstone.proxy.permission.ProxyPermissions;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

public final class PluginHooks {
    private PluginHooks() {
    }

    record Services(BackendDirectory directory, BackendSwitcher switcher, ProxyPermissions permissions) {
    }

    private static volatile List<PluginManager.NamedPacketListener> packetListeners = List.of();
    private static volatile List<PluginManager.NamedPlayerListener> playerListeners = List.of();
    private static volatile List<PluginManager.NamedTrafficListener> trafficListeners = List.of();
    private static volatile List<PluginManager.NamedPingListener> pingListeners = List.of();
    private static final java.util.concurrent.atomic.AtomicLong connectionIds = new java.util.concurrent.atomic.AtomicLong();
    private static volatile Map<String, PluginManager.NamedCommand> commands = Map.of();
    private static volatile Services services;
    private static volatile ExecutorService events;

    public static synchronized void install(PluginManager manager) {
        packetListeners = List.copyOf(manager.packetListeners());
        playerListeners = List.copyOf(manager.playerListeners());
        trafficListeners = List.copyOf(manager.trafficListeners());
        pingListeners = List.copyOf(manager.pingListeners());
        Map<String, PluginManager.NamedCommand> byName = new LinkedHashMap<>();
        for (PluginManager.NamedCommand command : manager.commands()) {
            byName.put(command.command().name(), command);
        }
        commands = Map.copyOf(byName);
        if (!playerListeners.isEmpty() && events == null) {
            events = Executors.newSingleThreadExecutor(org.endstone.proxy.util.ProxyThreads.factory(runnable -> {
                Thread thread = new Thread(runnable, "endlink-plugin-events");
                thread.setDaemon(true);
                return thread;
            }));
        }
    }

    public static synchronized void clear() {
        packetListeners = List.of();
        playerListeners = List.of();
        trafficListeners = List.of();
        pingListeners = List.of();
        commands = Map.of();
        if (events != null) {
            events.shutdown();
            events = null;
        }
    }

    public static void bind(BackendDirectory directory, BackendSwitcher switcher, ProxyPermissions permissions) {
        services = new Services(directory, switcher, permissions);
    }

    static Services services() {
        return services;
    }


    public static boolean hasPacketListeners() {
        return !packetListeners.isEmpty();
    }

    public static boolean serverbound(ProxyConnection connection, String backend, BedrockPacket packet) {
        return dispatchPacket(connection, backend, packet, true);
    }

    public static boolean clientbound(ProxyConnection connection, String backend, BedrockPacket packet) {
        return dispatchPacket(connection, backend, packet, false);
    }

    private static boolean dispatchPacket(ProxyConnection connection, String backend, BedrockPacket packet,
                                          boolean serverbound) {
        List<PluginManager.NamedPacketListener> listeners = packetListeners;
        if (listeners.isEmpty()) {
            return false;
        }
        PacketEvent event = new PacketEvent(connection.pluginPlayer(), packet, backend,
                currentWrapper(connection, serverbound), currentProtocol(connection, serverbound));
        for (PluginManager.NamedPacketListener named : listeners) {
            try {
                if (serverbound) {
                    named.listener().serverbound(event);
                } else {
                    named.listener().clientbound(event);
                }
            } catch (Throwable throwable) {
                System.out.printf("[%s] packet listener failed on %s: %s%n",
                        named.pluginName(), packet.getClass().getSimpleName(), throwable);
            }
        }
        return event.isCancelled();
    }

    private static BedrockPacketWrapper currentWrapper(ProxyConnection connection, boolean serverbound) {
        if (serverbound) {
            return connection.clientSession().currentInboundPacket();
        }
        org.endstone.proxy.backend.BackendSession backend = connection.backend();
        return backend != null ? backend.currentInboundPacket() : null;
    }

    private static int currentProtocol(ProxyConnection connection, boolean serverbound) {
        if (serverbound) {
            BedrockCodec codec = connection.clientSession().clientCodec();
            return codec != null ? codec.getProtocolVersion() : -1;
        }
        ProxySessionProfile profile = connection.sessionProfile();
        return profile != null ? profile.backendCodec().getProtocolVersion() : -1;
    }

    /** A new id for a client connection, unique for the life of the process. See {@link TrafficEvent#connectionId()}. */
    public static long nextConnectionId() {
        return connectionIds.incrementAndGet();
    }

    public static boolean hasPingListeners() {
        return !pingListeners.isEmpty();
    }

    /** Lets every addon change a ping answer. A failing listener is reported and skipped. */
    public static void ping(PingEvent event) {
        for (PluginManager.NamedPingListener named : pingListeners) {
            try {
                named.listener().onPing(event);
            } catch (Throwable throwable) {
                System.out.printf("[%s] ping listener failed: %s%n", named.pluginName(), throwable);
            }
        }
    }

    public static boolean hasTrafficListeners() {
        return !trafficListeners.isEmpty();
    }

    static void traffic(TrafficEvent event) {
        for (PluginManager.NamedTrafficListener named : trafficListeners) {
            try {
                named.listener().packet(event);
            } catch (Throwable throwable) {
                System.out.printf("[%s] traffic listener failed on %s: %s%n",
                        named.pluginName(), event.packetName(), throwable);
            }
        }
    }

    static void trafficClosed(long connectionId, String clientAddress, ProxyPlayer player, String reason) {
        for (PluginManager.NamedTrafficListener named : trafficListeners) {
            try {
                named.listener().closed(connectionId, clientAddress, player, reason);
            } catch (Throwable throwable) {
                System.out.printf("[%s] traffic close listener failed: %s%n", named.pluginName(), throwable);
            }
        }
    }


    public static void joined(ProxyConnection connection) {
        submit(() -> {
            ConnectionPlayer player = connection.pluginPlayer();
            if (!player.markJoinAnnounced()) {
                return;
            }
            for (PluginManager.NamedPlayerListener named : playerListeners) {
                try {
                    named.listener().joined(player);
                } catch (Throwable throwable) {
                    System.out.printf("[%s] join listener failed: %s%n", named.pluginName(), throwable);
                }
            }
        });
    }

    public static void switched(ProxyConnection connection, String from, String to) {
        submit(() -> {
            ConnectionPlayer player = connection.pluginPlayer();
            if (!player.joinAnnounced()) {
                return;
            }
            for (PluginManager.NamedPlayerListener named : playerListeners) {
                try {
                    named.listener().switched(player, from, to);
                } catch (Throwable throwable) {
                    System.out.printf("[%s] switch listener failed: %s%n", named.pluginName(), throwable);
                }
            }
        });
    }

    public static void left(ProxyConnection connection) {
        submit(() -> {
            ConnectionPlayer player = connection.pluginPlayer();
            if (!player.markLeaveAnnounced()) {
                return;
            }
            for (PluginManager.NamedPlayerListener named : playerListeners) {
                try {
                    named.listener().left(player);
                } catch (Throwable throwable) {
                    System.out.printf("[%s] leave listener failed: %s%n", named.pluginName(), throwable);
                }
            }
        });
    }

    private static void submit(Runnable task) {
        ExecutorService executor = events;
        if (executor == null || playerListeners.isEmpty()) {
            return;
        }
        try {
            executor.execute(task);
        } catch (RuntimeException ignored) {
        }
    }


    public static List<PluginCommand> commands() {
        List<PluginCommand> list = new ArrayList<>();
        for (PluginManager.NamedCommand named : commands.values()) {
            list.add(named.command());
        }
        return list;
    }

    public static boolean isPluginCommand(String name) {
        return name != null && commands.containsKey(name.toLowerCase(java.util.Locale.ROOT));
    }

    public static boolean runCommand(CommandSender sender, String name, String commandLine) {
        PluginManager.NamedCommand named = name == null ? null : commands.get(name.toLowerCase(java.util.Locale.ROOT));
        if (named == null) {
            return false;
        }
        CommandSource source = new Source(sender);
        if (named.command().adminOnly() && !source.isAdmin()) {
            sender.sendMessage("You do not have permission to use /" + named.command().name() + ".");
            return true;
        }
        List<String> arguments = CommandArguments.split(commandLine);
        try {
            named.command().handler().execute(source, arguments);
        } catch (Throwable throwable) {
            System.out.printf("[%s] command /%s failed: %s%n", named.pluginName(), named.command().name(), throwable);
            sender.sendMessage("That command failed. See the proxy log.");
        }
        return true;
    }

    public static String commandName(String commandLine) {
        return ProxyCommandRegistry.commandName(commandLine);
    }

    private record Source(CommandSender sender) implements CommandSource {
        @Override
        public String name() {
            return sender.name();
        }

        @Override
        public boolean isConsole() {
            return sender.isConsole();
        }

        @Override
        public boolean isAdmin() {
            if (sender.isConsole()) {
                return true;
            }
            Services current = services;
            return current != null && current.permissions().isAdmin(sender.authorizationId(), sender.name());
        }

        @Override
        public void sendMessage(String message) {
            sender.sendMessage(message);
        }

        @Override
        public Optional<ProxyPlayer> player() {
            ProxyConnection connection = sender.connection();
            return connection == null ? Optional.empty() : Optional.of(connection.pluginPlayer());
        }
    }
}
