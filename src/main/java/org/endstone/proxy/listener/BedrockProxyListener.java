package org.endstone.proxy.listener;

import io.netty.bootstrap.ServerBootstrap;
import io.netty.channel.Channel;
import io.netty.channel.ChannelFuture;
import io.netty.channel.nio.NioEventLoopGroup;
import io.netty.channel.socket.nio.NioDatagramChannel;
import org.cloudburstmc.netty.channel.nethernet.NetherNetChannelFactory;
import org.cloudburstmc.netty.channel.nethernet.config.NetherChannelOption;
import org.cloudburstmc.netty.channel.nethernet.signaling.NetherNetHTTPServerSignaling;
import org.cloudburstmc.netty.channel.nethernet.signaling.PongData;
import org.cloudburstmc.netty.channel.raknet.RakChannelFactory;
import org.cloudburstmc.netty.channel.raknet.config.RakChannelOption;
import org.cloudburstmc.netty.handler.codec.raknet.server.RakServerRateLimiter;
import org.cloudburstmc.netty.util.nethernet.OperatorIdentity;
import org.cloudburstmc.netty.util.nethernet.TokenTrust;
import org.endstone.proxy.config.NetherNetConfig;
import org.cloudburstmc.protocol.bedrock.BedrockPeer;
import org.cloudburstmc.protocol.bedrock.BedrockPong;
import org.cloudburstmc.protocol.bedrock.codec.BedrockCodec;
import org.cloudburstmc.protocol.bedrock.netty.codec.batch.BedrockBatchDecoder;
import org.cloudburstmc.protocol.bedrock.netty.initializer.BedrockServerInitializer;
import org.endstone.proxy.auth.ClientLoginAuthenticator;
import org.endstone.proxy.auth.OfflineLoginForge;
import org.endstone.proxy.backend.BackendDirectory;
import org.endstone.proxy.backend.BackendConnector;
import org.endstone.proxy.command.NetworkCommands;
import org.endstone.proxy.command.ProxyCommandRegistry;
import org.endstone.proxy.command.ProxyConsole;
import org.endstone.proxy.command.ProxyPlayerEnum;
import org.endstone.proxy.permission.ProxyPermissions;
import org.endstone.proxy.plugin.PluginManager;
import org.endstone.proxy.plugin.TrustedListenerSpec;
import org.endstone.proxy.config.BackendConfig;
import org.endstone.proxy.config.BackendVerificationConfig;
import org.endstone.proxy.config.ProxyConfig;
import org.endstone.proxy.config.SecurityConfig;
import org.endstone.proxy.network.LoggingExceptionHandler;
import org.endstone.proxy.network.UdpSocketBuffers;
import org.endstone.proxy.security.ConnectionThrottle;
import org.endstone.proxy.security.PreAuthBatchLimiter;
import org.endstone.proxy.security.RateLimitReporter;
import org.endstone.proxy.protocol.CanonicalProtocol;
import org.endstone.proxy.protocol.ProtocolNegotiator;
import org.endstone.proxy.protocol.ProtocolRegistry;
import org.endstone.proxy.palette.BackendPaletteStore;
import org.endstone.proxy.resource.BackendPackCache;
import org.endstone.proxy.resource.ProxyResourcePackRegistry;
import org.endstone.proxy.session.ConnectedPlayerRegistry;
import org.endstone.proxy.verification.BackendVerificationServer;
import org.endstone.proxy.verification.PendingJoinRegistry;

import java.io.IOException;
import java.net.InetSocketAddress;
import java.time.Clock;
import java.util.List;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ThreadLocalRandom;

public final class BedrockProxyListener {
    /**
     * Below this, a pending join can expire while the player is still downloading resource packs.
     * Not a hard floor - an install with no packs is fine far below it - but low enough that anything
     * under it is worth saying out loud.
     */
    private static final long SHORT_PENDING_JOIN_TTL_MILLIS = 60_000L;

    private final ProxyConfig config;
    private final ProtocolRegistry protocolRegistry;
    private final NioEventLoopGroup eventLoopGroup = new NioEventLoopGroup(
            0, org.endstone.proxy.util.ProxyThreads.netty("nioEventLoopGroup"));
    private final ConcurrentHashMap.KeySetView<ListenerSession, Boolean> sessions = ConcurrentHashMap.newKeySet();
    private final CountDownLatch stopped = new CountDownLatch(1);
    private final PendingJoinRegistry pendingJoins;
    private final BackendVerificationServer backendVerificationServer;
    private final ProxyCommandRegistry commandRegistry = ProxyCommandRegistry.defaults();
    private final long serverId = ThreadLocalRandom.current().nextLong();
    private final ConnectedPlayerRegistry connectedPlayers;
    private final ConnectionThrottle connectionThrottle;
    private final ProxyPlayerEnum playerEnum;
    private final ProxyPermissions permissions;
    private ProxyConsole console;
    private Channel channel;
    private Channel netherNetChannel;
    private BackendPaletteStore backendPaletteStore = BackendPaletteStore.disabled();
    private BackendPackCache backendPackCache = BackendPackCache.disabled();
    private final java.util.List<Channel> trustedChannels = new java.util.ArrayList<>();
    private final PluginManager pluginManager;
    private volatile org.endstone.proxy.login.LoginGate loginGate = org.endstone.proxy.login.LoginGate.open();
    private NetworkCommands networkCommandsRef;
    private DirectFrontendService frontendService;
    private volatile BackendDirectory runtimeBackendDirectory;
    private BackendConnector runtimeBackendConnector;
    private java.nio.file.Path configPath;
    private ProxyConfig appliedConfig;

    private final class ListenerRuntime implements org.endstone.proxy.plugin.PluginRuntime {
        @Override
        public org.endstone.proxy.frontend.FrontendService frontends() {
            return frontendService;
        }

        @Override
        public java.util.Collection<org.endstone.proxy.plugin.ProxyPlayer> players() {
            java.util.List<org.endstone.proxy.plugin.ProxyPlayer> players = new java.util.ArrayList<>();
            for (org.endstone.proxy.backend.ProxyConnection connection : connectedPlayers.connections()) {
                players.add(connection.pluginPlayer());
            }
            return java.util.Collections.unmodifiableList(players);
        }

        @Override
        public java.util.Optional<org.endstone.proxy.plugin.ProxyPlayer> player(String name) {
            return connectedPlayers.findByName(name).map(org.endstone.proxy.backend.ProxyConnection::pluginPlayer);
        }

        @Override
        public java.util.List<String> backends() {
            BackendDirectory directory = runtimeBackendDirectory;
            return directory == null ? java.util.List.of() : java.util.List.copyOf(directory.backendNames());
        }

        @Override
        public void broadcast(String message) {
            for (org.endstone.proxy.backend.ProxyConnection connection : connectedPlayers.connections()) {
                if (connection.clientSession().isConnected() && connection.hasClientJoinedWorld()) {
                    org.endstone.proxy.backend.BackendSwitcher.sendMessage(connection, message);
                }
            }
        }

        @Override
        public org.endstone.proxy.plugin.Moderation moderation() {
            return org.endstone.proxy.moderation.ProxyModeration.current();
        }

        @Override
        public boolean kick(String name, String reason) {
            return connectedPlayers.findByName(name).map(connection -> {
                connection.clientSession().disconnect(reason == null || reason.isBlank()
                        ? "You were kicked from the network." : reason);
                return true;
            }).orElse(false);
        }

        @Override
        public void setServerMaintenance(String backend, boolean enabled, String message) {
            BackendDirectory directory = runtimeBackendDirectory;
            if (directory == null || directory.find(backend).isEmpty()) {
                throw new IllegalArgumentException("unknown backend: " + backend);
            }
            String name = directory.find(backend).orElseThrow().name();
            if (enabled) {
                org.endstone.proxy.maintenance.BackendMaintenance.current().enable(name, message);
            } else {
                org.endstone.proxy.maintenance.BackendMaintenance.current().disable(name);
            }
        }

        @Override
        public boolean isServerMaintenance(String backend) {
            return org.endstone.proxy.maintenance.BackendMaintenance.current().isUnderMaintenance(backend);
        }
    }

    public BedrockProxyListener(ProxyConfig config) {
        this(config, ProtocolRegistry.createDefault());
    }

    public BedrockProxyListener(ProxyConfig config, ProtocolRegistry protocolRegistry) {
        this(config, protocolRegistry, ProxyPermissions.inMemory(config.permissions()));
    }

    public BedrockProxyListener(ProxyConfig config, ProxyPermissions permissions) {
        this(config, ProtocolRegistry.createDefault(), permissions);
    }

    /**
     * The constructor {@code Endlink.main} uses.
     *
     * <p>The registry is built from the addons' contributions rather than from a flag, which is what
     * lets the proxy know nothing about a bridged edition. Every constructor above builds a plain default
     * registry; only this one can gain edges, and only from an addon that asked for them.</p>
     */
    public BedrockProxyListener(ProxyConfig config, ProxyPermissions permissions, PluginManager pluginManager) {
        this(config, registryWith(pluginManager), permissions, pluginManager);
    }

    private static ProtocolRegistry registryWith(PluginManager pluginManager) {
        ProtocolRegistry.Builder builder = ProtocolRegistry.defaultBuilder();
        if (pluginManager != null) {
            for (PluginManager.ProtocolUpgrade upgrade : pluginManager.protocolUpgrades()) {
                builder.upgradeEdge(upgrade.older(), upgrade.newer(), upgrade.translator());
            }
            ProtocolRegistry registry = builder.build();
            pluginManager.attachLiveRegistry(registry);
            return registry;
        }
        return builder.build();
    }

    public BedrockProxyListener(
            ProxyConfig config,
            ProtocolRegistry protocolRegistry,
            ProxyPermissions permissions
    ) {
        this(config, protocolRegistry, permissions, null);
    }

    public BedrockProxyListener(
            ProxyConfig config,
            ProtocolRegistry protocolRegistry,
            ProxyPermissions permissions,
            PluginManager pluginManager
    ) {
        this.pluginManager = pluginManager;
        if (config == null) {
            throw new IllegalArgumentException("config cannot be null");
        }
        if (protocolRegistry == null) {
            throw new IllegalArgumentException("protocolRegistry cannot be null");
        }
        this.config = config;
        this.protocolRegistry = protocolRegistry;
        this.permissions = permissions == null ? ProxyPermissions.inMemory(config.permissions()) : permissions;
        this.connectedPlayers = new ConnectedPlayerRegistry(config.maxPlayers());
        this.connectionThrottle = new ConnectionThrottle(config.security());
        this.playerEnum = new ProxyPlayerEnum(connectedPlayers, this.permissions);
        this.pendingJoins = new PendingJoinRegistry(Clock.systemUTC(), config.backendVerification().pendingJoinTtlMillis());
        this.backendVerificationServer = new BackendVerificationServer(
                config.backendVerification(),
                pendingJoins,
                Clock.systemUTC()
        );
    }

    public void setLoginGate(org.endstone.proxy.login.LoginGate loginGate) {
        this.loginGate = loginGate != null ? loginGate : org.endstone.proxy.login.LoginGate.open();
        if (frontendService != null) {
            frontendService.setLoginGate(this.loginGate);
        }
        if (networkCommandsRef != null) {
            networkCommandsRef.setLoginGate(this.loginGate);
        }
    }

    public void setConfigPath(java.nio.file.Path configPath) {
        this.configPath = configPath;
    }

    public synchronized String reloadBackends() {
        BackendDirectory directory = runtimeBackendDirectory;
        BackendConnector connector = runtimeBackendConnector;
        if (configPath == null || directory == null || connector == null) {
            return "Reload is not available on this proxy.";
        }
        ProxyConfig previous = appliedConfig;
        ProxyConfig next;
        ProxyConfig applied;
        try {
            next = ProxyConfig.load(configPath);
            applied = previous.withBackendSettings(next);
            new BackendDirectory(applied.backends(), applied.backend().name(), applied.hubBackendName());
        } catch (IOException | RuntimeException exception) {
            return "Reload failed, nothing changed: " + exception.getMessage();
        }
        directory.replace(applied.backends(), applied.backend().name(), applied.hubBackendName());
        permissions.reconfigure(applied.permissions());
        connector.reconfigure(applied.policy(), applied.backendProtocol());
        appliedConfig = applied;
        if (pluginManager != null) {
            pluginManager.updateProxyConfig(applied);
        }
        return describeReload(previous, applied, config.settingsNeedingRestart(next));
    }

    private static String describeReload(ProxyConfig before, ProxyConfig after, List<String> needRestart) {
        List<String> added = new java.util.ArrayList<>();
        List<String> changed = new java.util.ArrayList<>();
        List<String> removed = new java.util.ArrayList<>();
        after.backends().forEach((key, backend) -> {
            BackendConfig old = before.backends().get(key);
            if (old == null) {
                added.add(backend.name());
            } else if (!old.equals(backend)) {
                changed.add(backend.name());
            }
        });
        before.backends().forEach((key, backend) -> {
            if (!after.backends().containsKey(key)) {
                removed.add(backend.name());
            }
        });
        StringBuilder result = new StringBuilder("Reloaded ")
                .append(after.backends().size())
                .append(" backend(s).");
        if (!added.isEmpty()) {
            result.append(" Added: ").append(String.join(", ", added)).append('.');
        }
        if (!changed.isEmpty()) {
            result.append(" Changed: ").append(String.join(", ", changed)).append('.');
        }
        if (!removed.isEmpty()) {
            result.append(" Removed: ").append(String.join(", ", removed)).append('.');
        }
        if (!needRestart.isEmpty()) {
            result.append(" Also changed but needs a restart: ")
                    .append(String.join(", ", needRestart))
                    .append('.');
        }
        return result.toString();
    }

    public void start() throws IOException {
        InetSocketAddress listen = config.listenAddress();
        backendVerificationServer.start();
        BackendDirectory backendDirectory = new BackendDirectory(
                config.backends(),
                config.backend().name(),
                config.hubBackendName()
        );
        ProxyResourcePackRegistry resourcePackRegistry = config.cacheBackendPacks()
                ? ProxyResourcePackRegistry.load(config.resourcePacksDir(), config.backendPackCacheDir())
                : ProxyResourcePackRegistry.load(config.resourcePacksDir());
        backendPackCache = config.cacheBackendPacks()
                ? BackendPackCache.of(config.backendPackCacheDir(), resourcePackRegistry)
                : BackendPackCache.disabled();
        if (!resourcePackRegistry.isEmpty()) {
            System.out.printf("Proxy resource pack registry: %d pack(s) loaded.%n",
                    resourcePackRegistry.packs().size());
        }
        backendPaletteStore = config.crossBackendPalette()
                ? BackendPaletteStore.load(config.crossBackendPaletteCacheFile())
                : BackendPaletteStore.disabled();
        if (config.crossBackendPalette()) {
            System.out.printf("Cross-backend item and entity registries on (%s).%n", backendPaletteStore.describe());
            // A backend nobody has visited yet contributes nothing to a joining client's registries,
            // so its custom content is wrong for anyone who switches there before it is learned.
            List<String> unlearned = config.backends().keySet().stream()
                    .filter(name -> !backendPaletteStore.knownBackends().contains(name))
                    .sorted()
                    .toList();
            if (!unlearned.isEmpty()) {
                System.out.printf(
                        "Backends not learned yet: %s. Their custom items and entities render correctly only "
                                + "for players who log in after someone has been there once.%n",
                        String.join(", ", unlearned)
                );
            }
        }
        OfflineLoginForge offlineLoginForge = new OfflineLoginForge();
        BackendConnector backendConnector = new BackendConnector(
                eventLoopGroup,
                backendDirectory,
                commandRegistry,
                pendingJoins,
                protocolRegistry,
                config.backendProtocol(),
                config.backendVerification().enabled(),
                offlineLoginForge,
                connectedPlayers::xuidByName,
                config.policy(),
                connectedPlayers,
                permissions,
                playerEnum,
                backendPaletteStore,
                config.udpBuffers(),
                config.publicAddress(),
                listen.getPort()
        );
        NetworkCommands networkCommands = new NetworkCommands(
                connectedPlayers,
                backendDirectory,
                backendConnector.switcher(),
                permissions,
                commandRegistry,
                playerEnum::broadcast
        );
        networkCommands.setLoginGate(loginGate);
        networkCommands.setPluginManager(pluginManager);
        networkCommandsRef = networkCommands;
        runtimeBackendConnector = backendConnector;
        appliedConfig = config;
        networkCommands.setReloader(this::reloadBackends);
        org.endstone.proxy.plugin.PluginHooks.bind(backendDirectory, backendConnector.switcher(), permissions);
        runtimeBackendDirectory = backendDirectory;
        console = new ProxyConsole(networkCommands, this::stop);
        backendConnector.setNetworkCommands(networkCommands);
        frontendService = new DirectFrontendService(
                protocolRegistry,
                backendConnector::connect,
                offlineLoginForge,
                connectedPlayers,
                this::onPlayerRosterChanged,
                resourcePackRegistry,
                backendPaletteStore,
                backendPackCache
        );
        frontendService.setLoginGate(loginGate);
        SecurityConfig security = config.security();
        ChannelFuture future = bindListener(
                listen,
                null,
                backendConnector,
                offlineLoginForge,
                resourcePackRegistry,
                security
        );

        if (!future.isSuccess()) {
            backendVerificationServer.close();
            eventLoopGroup.shutdownGracefully();
            throw new IOException("Failed to bind Bedrock proxy listener to " + listen, future.cause());
        }

        channel = future.channel();
        bindNetherNet(backendConnector, offlineLoginForge, resourcePackRegistry, security);
        bindTrustedListeners(backendConnector, offlineLoginForge, resourcePackRegistry, security);
        // The limiter used to be removed here unconditionally, which left the unconnected-ping path
        // — a classic UDP amplification target — unmetered on a public address. It stays installed
        // unless someone deliberately turns it off.
        //
        // packetLimit=0 has to remove it rather than just set the limit: RakNet installs the
        // handler from its own default before this option is applied, and the handler blocks an
        // address as soon as its count exceeds the limit — so a limit of zero blocks everyone on
        // their first datagram. Removing it drops the global limit with it; they share a handler.
        boolean rateLimiting = security.rateLimitEnabled() && security.packetLimit() > 0;
        if (!rateLimiting && channel.pipeline().get(RakServerRateLimiter.NAME) != null) {
            channel.pipeline().remove(RakServerRateLimiter.NAME);
            System.out.printf(
                    "WARNING: RakNet server packet rate limiter disabled (security.rateLimit.enabled=%s,"
                            + " security.rateLimit.packetLimit=%d). The proxy is exposed to UDP floods.%n",
                    security.rateLimitEnabled(),
                    security.packetLimit()
            );
        }
        System.out.printf(
                "Security: rateLimiter=%s packetLimit=%d globalPacketLimit=%d connectionCookie=%s "
                        + "maxConnectionsPerAddress=%d "
                        + "maxConnectionAttempts=%d/%dms requireXuid=%s commandCooldownMillis=%d.%n",
                rateLimiting ? "on" : "OFF",
                security.packetLimit(),
                security.globalPacketLimit(),
                security.sendConnectionCookie() ? "on" : "OFF",
                security.maxConnectionsPerAddress(),
                security.maxConnectionAttempts(),
                security.connectionAttemptWindowMillis(),
                security.requireXuid(),
                security.commandCooldownMillis()
        );
        warnAboutAShortPendingJoinTtl();
        warnAboutAStalePinnedBackendRelease();
        // A diagnostic you cannot tell is running is not a diagnostic. A capture was once taken to
        // answer whether the outbound verifier found anything, and the answer — no output — was
        // indistinguishable from "the flag was never passed", so the run proved nothing and had to be
        // repeated. Print the posture whether or not anything is enabled.
        System.out.printf(
                "Diagnostics: verifyReencode=%s verifyEncode=%s%s strictEncode=%s maxBatchBytes=%d traceBatches=%s logPackets=%s traceMillis=%d forceChunkRadius=%d %s %s.%n",
                Boolean.getBoolean("bedrock.verifyReencode") ? "on" : "off",
                Boolean.getBoolean("bedrock.verifyEncode") ? "on" : "off",
                Boolean.getBoolean("bedrock.verifyEncode")
                        ? " (maxBytes=" + Integer.getInteger("bedrock.verifyEncodeMaxBytes", 65536) + ")"
                        : "",
                Boolean.getBoolean("bedrock.strictEncode") ? "on" : "off",
                Integer.getInteger("bedrock.maxBatchBytes", 0),
                Boolean.getBoolean("bedrock.traceBatches") ? "on" : "off",
                org.endstone.proxy.backend.ProxyConnection.isContinuousPacketTracingConfigured() ? "on" : "off",
                org.endstone.proxy.backend.ProxyConnection.configuredPacketTraceMillis(),
                Integer.getInteger("proxy.forceChunkRadius", 0),
                // Both were previously announced only from BackendRelayPacketHandler's static
                // initialiser, which does not run until the first backend connects and prints nothing
                // when the set is empty — so a run with a mistyped flag looked exactly like a control.
                org.endstone.proxy.backend.BackendRelayPacketHandler.diagnosticSuppressionSummary(),
                org.endstone.proxy.backend.ClientRelayPacketHandler.movementSampleSummary()
        );
        if (config.commands().enabled() && config.permissions().admins().isEmpty()) {
            System.out.println("No proxy administrators configured; /"
                    + String.join(", /", new java.util.TreeSet<>(config.permissions().adminCommands()))
                    + " are unavailable to everyone. Set permissions.admins to your XUID to use them.");
        }
        if (!config.forcedHosts().isEmpty()) {
            config.forcedHosts().byHostname().forEach((hostname, backend) ->
                    System.out.printf("Forced host %s -> backend %s.%n", hostname, backend));
        }
        // A command the proxy has given away answers differently depending on where the player is
        // standing, which is impossible to diagnose from a bug report. Say so once at startup.
        if (!config.commands().enabled()) {
            System.out.println("Proxy commands are disabled; Endlink will neither advertise nor handle them.");
        } else if (!config.commands().isEmpty()) {
            for (String backendName : config.backends().values().stream()
                    .map(org.endstone.proxy.config.BackendConfig::name)
                    .toList()) {
                java.util.Set<String> passthrough = config.commands().passthroughFor(backendName);
                if (!passthrough.isEmpty()) {
                    System.out.printf(
                            "Backend %s handles /%s itself; the proxy forwards them there and does not"
                                    + " advertise its own. Use /%s<name> to reach the proxy's anywhere.%n",
                            backendName,
                            String.join(", /", new java.util.TreeSet<>(passthrough)),
                            config.commands().qualifier()
                    );
                }
            }
        }
        console.start();
        System.out.printf(
                "Endlink %s listening on %s:%d as '%s' for Bedrock %s (protocol %d), backend protocol %s. Backend placeholder: %s %s.%n",
                org.endstone.proxy.ProxyVersion.version(),
                listen.getHostString(),
                listen.getPort(),
                config.motd(),
                protocolRegistry.advertisedClientCodec().getMinecraftVersion(),
                protocolRegistry.advertisedClientCodec().getProtocolVersion(),
                backendProtocolDescription(),
                config.backend().name(),
                config.backend().address()
        );
        // Everything is bound, so an addon that needs to connect into the proxy can now do so. This is
        // deliberately the last thing start() does.
        if (pluginManager != null) {
            pluginManager.proxyReady(new ListenerRuntime());
        }
    }

    /**
     * Binds one RakNet listener.
     *
     * @param trusted null for the public listener, or the addon's spec for a loopback one. Three
     *                things differ for a trusted listener, and all three matter.
     *                <p>Self-signed logins are accepted, because a translator has no Xbox account to
     *                sign with. That is an authentication bypass, survivable only because the spec
     *                refuses to bind anything but loopback and because the login must carry the
     *                addon's secret — see {@link ClientLoginAuthenticator}.</p>
     *                <p>The per-address throttle is skipped. It counts by IP, and every player from an
     *                addon arrives from 127.0.0.1, so leaving it on would cap that whole edition at
     *                {@code security.maxConnectionsPerAddress} and present as "the sixth bridged player
     *                cannot join" long after anyone remembers why.</p>
     *                <p>So is the RakNet packet limit, for the same reason and more sharply: a single
     *                Bedrock login is a burst of MTU-sized fragments that can spend the budget alone.</p>
     */
    private ChannelFuture bindListener(
            InetSocketAddress address,
            TrustedListenerSpec trusted,
            BackendConnector backendConnector,
            OfflineLoginForge offlineLoginForge,
            ProxyResourcePackRegistry resourcePackRegistry,
            SecurityConfig security
    ) {
        ServerBootstrap bootstrap = new ServerBootstrap();
        if (trusted == null) {
            bootstrap.option(RakChannelOption.RAK_HANDLE_PING, true).handler(new io.netty.channel.ChannelInitializer<io.netty.channel.Channel>() {
                @Override
                protected void initChannel(io.netty.channel.Channel serverChannel) {
                    serverChannel.pipeline().addAfter(
                            org.cloudburstmc.netty.handler.codec.raknet.server.RakServerOfflineHandler.NAME,
                            "endlink-ping-responder",
                            new RakPingResponder()
                    );
                }
            });
        }
        return bootstrap
                .group(eventLoopGroup)
                .channelFactory(RakChannelFactory.server(
                        NioDatagramChannel.class,
                        channel -> UdpSocketBuffers.configure(
                                channel,
                                config.udpBuffers().listenerReceiveBytes(),
                                config.udpBuffers().sendBytes(),
                                "player listener"
                        )
                ))
                .option(RakChannelOption.RAK_GUID, ThreadLocalRandom.current().nextLong())
                .option(RakChannelOption.RAK_ADVERTISEMENT, advertisement(trusted).toByteBuf())
                .option(RakChannelOption.RAK_MAX_CONNECTIONS, config.maxPlayers())
                .option(RakChannelOption.RAK_PACKET_LIMIT,
                        trusted != null ? Integer.MAX_VALUE : security.packetLimit())
                .option(RakChannelOption.RAK_GLOBAL_PACKET_LIMIT,
                        trusted != null ? Integer.MAX_VALUE : security.globalPacketLimit())
                // The limiter's own log line says neither which setting blocked the address nor that
                // the block lasts ten seconds, which is long enough to turn a join into a timeout.
                .option(RakChannelOption.RAK_SERVER_METRICS, new RateLimitReporter(security.packetLimit()))
                // Off by default in this RakNet build. With it on, the handshake proves the client
                // can receive at its claimed address, which is what makes a spoofed source IP
                // useless for opening sessions.
                .option(RakChannelOption.RAK_SEND_COOKIE, security.sendConnectionCookie())
                .childHandler(serverInitializer(trusted, backendConnector, offlineLoginForge,
                        resourcePackRegistry, security))
                .bind(address)
                .awaitUninterruptibly();
    }

    BedrockServerInitializer serverInitializer(
            TrustedListenerSpec trusted,
            BackendConnector backendConnector,
            OfflineLoginForge offlineLoginForge,
            ProxyResourcePackRegistry resourcePackRegistry,
            SecurityConfig security
    ) {
        return new BedrockServerInitializer() {
            @Override
            public ListenerSession createSession0(BedrockPeer peer, int subClientId) {
                return new ListenerSession(peer, subClientId, BedrockProxyListener.this::onSessionClosed);
            }

            @Override
            protected void initSession(org.cloudburstmc.protocol.bedrock.BedrockServerSession session) {
                ListenerSession listenerSession = (ListenerSession) session;
                ClientLoginAuthenticator authenticator = new ClientLoginAuthenticator(
                        security.requireXuid(),
                        trusted != null,
                        trusted != null ? trusted.loginSecret() : null,
                        trusted != null ? trusted.namePrefix() : ""
                );
                if (session.isSubClient()) {
                    ListenerSession host = sessions.stream()
                            .filter(other -> other.getPeer() == session.getPeer() && !other.isSubClient())
                            .findFirst()
                            .orElse(null);
                    listenerSession.setThrottled(false);
                    if (host != null) {
                        listenerSession.setClientCodec(host.clientCodec());
                    }
                    sessions.add(listenerSession);
                    listenerSession.setPacketHandler(new SplitScreenLogin(listenerSession, host,
                            new SplitScreenLogin.Services(
                                    config.policy().join().splitScreen(),
                                    authenticator,
                                    offlineLoginForge,
                                    backendConnector,
                                    () -> runtimeBackendDirectory,
                                    connectedPlayers,
                                    BedrockProxyListener.this::onPlayerRosterChanged,
                                    BedrockProxyListener.this.loginGate,
                                    resourcePackRegistry,
                                    backendPaletteStore,
                                    backendPackCache
                            )));
                    return;
                }
                // Before anything else: RAK_MAX_CONNECTIONS is one pool shared by every
                // address, so an unthrottled host can hold all of it. Closing the channel
                // rather than sending a disconnect is deliberate — no codec has been
                // negotiated yet, so there is nothing to encode a kick message with.
                if (trusted == null && !connectionThrottle.accept(listenerSession.getSocketAddress())) {
                    listenerSession.getPeer().getChannel().close();
                    return;
                }
                listenerSession.setThrottled(trusted == null);
                // Bound what an anonymous peer can make the proxy allocate. Sits between the
                // compression codec and the batch decoder so it sees the decompressed size,
                // which is the number every downstream consumer scales its work off. Lifts
                // as soon as the login succeeds and setProxyConnection runs.
                listenerSession.getPeer().getChannel().pipeline().addBefore(
                        BedrockBatchDecoder.NAME,
                        PreAuthBatchLimiter.NAME,
                        new PreAuthBatchLimiter(() -> listenerSession.proxyConnection() != null)
                );
                // Every packet from here on, login included, reaches traffic listeners — a client
                // that never gets a backend is exactly the one a packet log most needs to cover.
                org.endstone.proxy.plugin.TrafficTap.installClient(listenerSession);
                listenerSession.getPeer().getChannel().pipeline().addLast(
                        "endstone-client-exception-logger",
                        new LoggingExceptionHandler("client")
                );
                sessions.add(listenerSession);
                listenerSession.setPacketHandler(new InitialClientPacketHandler(
                        listenerSession,
                        new org.endstone.proxy.network.NetworkSettingsNegotiator(
                                new ProtocolNegotiator(protocolRegistry),
                                config.compressionAlgorithm(),
                                config.compressionThreshold()
                        ),
                        backendConnector,
                        authenticator,
                        offlineLoginForge,
                        connectedPlayers,
                        BedrockProxyListener.this::onPlayerRosterChanged,
                        resourcePackRegistry,
                        backendPaletteStore,
                        backendPackCache,
                        BedrockProxyListener.this.loginGate
                ));
                updateAdvertisement();
            }
        };
    }

    private void bindNetherNet(
            BackendConnector backendConnector,
            OfflineLoginForge offlineLoginForge,
            ProxyResourcePackRegistry resourcePackRegistry,
            SecurityConfig security
    ) {
        NetherNetConfig nethernet = config.nethernet();
        if (!nethernet.enabled()) {
            System.out.println("NetherNet is disabled; clients from 1.26.60 on that no longer use RakNet cannot join.");
            return;
        }
        InetSocketAddress signalingAddress = new InetSocketAddress(nethernet.signalingHost(), nethernet.signalingPort());
        InetSocketAddress iceAddress = new InetSocketAddress(nethernet.iceHost(), nethernet.icePort());
        try {
            OperatorIdentity identity = OperatorIdentity.fromPemOrCreate(
                    nethernet.identityFile().toFile(), nethernet.identityDomain());
            NetherNetHTTPServerSignaling.Builder builder = new NetherNetHTTPServerSignaling.Builder()
                    .setIdentity(identity)
                    .setTokenTrust(TokenTrust.MINECRAFT_AUTH)
                    .setIceOnLocalPort(false)
                    .setMaxConnectionsPerAddress(Math.max(1, security.maxConnectionsPerAddress()))
                    .setMaxPendingJoins(nethernet.maxPendingJoins())
                    .setAdvertisedAddresses(nethernet.advertisedAddresses())
                    .setRequiresTls(nethernet.requireTls())
                    .setMotdProvider((host, remoteAddress, client) -> netherNetMotd(remoteAddress));
            if (nethernet.https()) {
                builder.setHttpsPem(nethernet.httpsCertificate().toFile(), nethernet.httpsPrivateKey().toFile());
            }
            ChannelFuture future = new ServerBootstrap()
                    .group(eventLoopGroup)
                    .channelFactory(NetherNetChannelFactory.server(builder.build()))
                    .option(NetherChannelOption.NETHER_SERVER_ICE_ADDRESS, iceAddress)
                    .childHandler(serverInitializer(null, backendConnector, offlineLoginForge,
                            resourcePackRegistry, security))
                    .bind(signalingAddress)
                    .awaitUninterruptibly();
            if (!future.isSuccess()) {
                throw new IOException(String.valueOf(future.cause()), future.cause());
            }
            netherNetChannel = future.channel();
            System.out.printf(
                    "NetherNet listening for %s signaling on TCP %s:%d, media on UDP %s:%d, operator key %s (%s).%n",
                    nethernet.https() ? "HTTPS and HTTP" : "HTTP",
                    signalingAddress.getHostString(),
                    signalingAddress.getPort(),
                    iceAddress.getHostString(),
                    iceAddress.getPort(),
                    nethernet.identityFile().getFileName(),
                    nethernet.identityDomain()
            );
        } catch (Throwable e) {
            System.out.printf(
                    "WARNING: NetherNet could not start on TCP %s:%d / UDP %s:%d (%s). Only RakNet clients can join.%n",
                    signalingAddress.getHostString(),
                    signalingAddress.getPort(),
                    iceAddress.getHostString(),
                    iceAddress.getPort(),
                    e
            );
        }
    }

    private PongData netherNetMotd(InetSocketAddress remote) {
        org.endstone.proxy.plugin.PingEvent event =
                pingEvent(remote, true, protocolRegistry.advertisedClientCodec(), true);
        return new PongData.Builder()
                .setServerName(event.motd())
                .setLevelName(event.subMotd())
                .setProtocol(event.protocol())
                .setVersion(event.version())
                .setGameType(gameTypeId(event.gameType()))
                .setPlayerCount(event.onlinePlayers())
                .setMaxPlayerCount(event.maxPlayers())
                .setOnlineAuth(true)
                .build();
    }

    private static int gameTypeId(String gameType) {
        return switch (gameType.trim().toLowerCase(java.util.Locale.ROOT)) {
            case "creative", "1" -> 1;
            case "adventure", "2" -> 2;
            default -> 0;
        };
    }

    /**
     * Binds the loopback listeners the addons asked for.
     *
     * <p>Every failure here is logged and swallowed. Addons are optional and secondary; a Bedrock
     * server losing its Bedrock players because an optional addon would not bind is a far worse
     * outcome than that addon's players not being able to join.</p>
     */
    private void bindTrustedListeners(
            BackendConnector backendConnector,
            OfflineLoginForge offlineLoginForge,
            ProxyResourcePackRegistry resourcePackRegistry,
            SecurityConfig security
    ) {
        if (pluginManager == null) {
            return;
        }
        for (TrustedListenerSpec spec : pluginManager.trustedListeners()) {
            ChannelFuture future = bindListener(
                    spec.address(), spec, backendConnector, offlineLoginForge, resourcePackRegistry, security);
            if (!future.isSuccess()) {
                System.out.printf("Could not bind the trusted listener on %s:%d (%s). The addon that asked "
                                + "for it will not receive players.%n",
                        spec.address().getHostString(), spec.address().getPort(), future.cause());
                continue;
            }
            Channel channel = future.channel();
            // Setting RAK_PACKET_LIMIT is not enough: RakNet installs the limiter from its own default
            // before the option is applied, so the handler keeps the default limit — the same trap the
            // public listener's packetLimit=0 path documents. It has to be removed.
            //
            // It must go, not merely be raised. The limiter counts datagrams per source address, and
            // every player from an addon is 127.0.0.1, so one login's worth of MTU-sized fragments
            // blocks the address for that whole edition. It presents as a client connecting, the addon
            // reporting "connection closed" a moment later, and this proxy logging nothing at all —
            // because the datagrams never reach a session.
            if (channel.pipeline().get(RakServerRateLimiter.NAME) != null) {
                channel.pipeline().remove(RakServerRateLimiter.NAME);
            }
            trustedChannels.add(channel);
            System.out.printf("Trusted listener on %s:%d advertising Bedrock %s (protocol %d)%s.%n",
                    spec.address().getHostString(),
                    spec.address().getPort(),
                    spec.advertisedCodec().getMinecraftVersion(),
                    spec.advertisedCodec().getProtocolVersion(),
                    spec.namePrefix().isEmpty() ? "" : ", name prefix '" + spec.namePrefix() + "'");
        }
    }

    /** Everyone currently past login. Exposed so an end-to-end test can observe a join without parsing logs. */
    public ConnectedPlayerRegistry connectedPlayers() {
        return connectedPlayers;
    }

    public void awaitShutdown() throws InterruptedException {
        stopped.await();
    }

    public void stop() {
        try {
            if (console != null) {
                console.stop();
            }
            if (frontendService != null) {
                frontendService.close();
            }
            if (pluginManager != null) {
                pluginManager.disableAll();
            }
            for (Channel trusted : trustedChannels) {
                trusted.close().awaitUninterruptibly();
            }
            trustedChannels.clear();
            if (netherNetChannel != null) {
                netherNetChannel.close().awaitUninterruptibly();
            }
            if (channel != null) {
                channel.close().awaitUninterruptibly();
            }
        } finally {
            // The palette cache is written a beat after it is learned, so the last thing a session
            // taught the proxy is still only in memory at this point.
            backendPaletteStore.flush();
            backendVerificationServer.close();
            eventLoopGroup.shutdownGracefully();
            stopped.countDown();
        }
    }

    private void onSessionClosed(ListenerSession session) {
        // Only sessions that got past the throttle were counted, and a refused one still reaches
        // here when its channel closes — releasing that would hand its address a free slot.
        if (sessions.remove(session) && session.isThrottled()) {
            connectionThrottle.release(session.getSocketAddress());
        }
        connectedPlayers.unregister(session.proxyConnection());
        onPlayerRosterChanged();
    }

    /**
     * Someone joined or left: refresh the server-list count and push the new roster to the clients
     * that autocomplete against it.
     *
     * <p>The command tree is only sent once, when a player joins, so without this {@code /send}
     * would autocomplete whoever happened to be online at that moment and nobody since.</p>
     */
    private void onPlayerRosterChanged() {
        updateAdvertisement();
        if (playerEnum != null) {
            playerEnum.broadcast();
        }
    }

    private void updateAdvertisement() {
        if (channel != null) {
            channel.config().setOption(RakChannelOption.RAK_ADVERTISEMENT, advertisement().toByteBuf());
        }
    }

    private BedrockPong advertisement() {
        return advertisement(null);
    }

    /**
     * @param trusted when set, advertise the version that addon's translator speaks rather than the
     *                newest the proxy supports. A translator pings before it connects and generally
     *                speaks one Bedrock version, so a pong naming another describes a server it cannot
     *                talk to. The public listener always advertises the newest version.
     */
    private BedrockPong advertisement(TrustedListenerSpec trusted) {
        BedrockCodec advertisedCodec = trusted != null
                ? trusted.advertisedCodec()
                : protocolRegistry.advertisedClientCodec();
        org.endstone.proxy.plugin.PingEvent event = pingEvent(null, false, advertisedCodec, trusted == null);
        return pong(event);
    }

    private BedrockPong pong(org.endstone.proxy.plugin.PingEvent event) {
        int port = config.listenAddress().getPort();
        return new BedrockPong()
                .edition("MCPE")
                .motd(event.motd())
                .protocolVersion(event.protocol())
                .version(event.version())
                .playerCount(event.onlinePlayers())
                .maximumPlayerCount(event.maxPlayers())
                .serverId(serverId)
                .subMotd(event.subMotd())
                .gameType(event.gameType())
                .nintendoLimited(false)
                .ipv4Port(port)
                .ipv6Port(port);
    }

    /**
     * The proxy's own answer to a ping, after every addon has had its say. Trusted listeners are
     * addon-internal and never run the hooks.
     */
    private org.endstone.proxy.plugin.PingEvent pingEvent(
            InetSocketAddress remote,
            boolean netherNet,
            BedrockCodec codec,
            boolean runHooks
    ) {
        org.endstone.proxy.plugin.PingEvent event = new org.endstone.proxy.plugin.PingEvent(
                remote,
                netherNet,
                config.motd(),
                config.subMotd(),
                config.gameType(),
                codec.getProtocolVersion(),
                codec.getMinecraftVersion(),
                connectedPlayers.size(),
                config.maxPlayers()
        );
        if (runHooks && org.endstone.proxy.plugin.PluginHooks.hasPingListeners()) {
            org.endstone.proxy.plugin.PluginHooks.ping(event);
        }
        return event;
    }

    /** Answers RakNet pings itself, so addons see the asker and every ping gets fresh numbers. */
    private final class RakPingResponder extends io.netty.channel.ChannelInboundHandlerAdapter {
        @Override
        public void channelRead(io.netty.channel.ChannelHandlerContext ctx, Object message) {
            if (!(message instanceof org.cloudburstmc.netty.channel.raknet.RakPing ping)) {
                ctx.fireChannelRead(message);
                return;
            }
            BedrockPong answer;
            try {
                answer = pong(pingEvent(ping.getSender(), false, protocolRegistry.advertisedClientCodec(), true));
            } catch (RuntimeException exception) {
                System.out.printf("Could not answer a ping: %s%n", exception);
                return;
            }
            ctx.writeAndFlush(ping.reply(0L, answer.toByteBuf()));
        }
    }

    /**
     * The pending-join TTL bounds how long a backend has to call back and verify a join. The verifier's
     * callback waits behind the client's resource-pack download, so the value has to cover the
     * download, not the handshake.
     *
     * <p>This warning exists because the default was raised from 15 seconds to ten minutes for exactly
     * that reason and <em>nothing on a running server noticed</em>. A generated config is written once,
     * on first start; every install made before the change kept the old value, and the only symptom is
     * a player being turned away with "Proxy verification failed." after a slow download — which reads
     * as a random kick and points at nothing. A default that quietly fails to reach the servers that
     * need it is not a fix, so the running value now has to say so itself.
     */
    private void warnAboutAShortPendingJoinTtl() {
        if (!config.backendVerification().enabled()) {
            return;
        }
        long ttlMillis = config.backendVerification().pendingJoinTtlMillis();
        if (ttlMillis >= SHORT_PENDING_JOIN_TTL_MILLIS) {
            return;
        }
        System.out.printf(
                "WARNING: backendVerification.pendingJoinTtlMillis is %dms. A backend verifies a join"
                        + " only after the player has finished downloading resource packs, so anything"
                        + " under %dms turns a slow download into \"Proxy verification failed.\" and a"
                        + " kick the player cannot explain. The shipped default is %dms; raise it in"
                        + " config.properties (a config generated before this default changed keeps the"
                        + " old value).%n",
                ttlMillis,
                SHORT_PENDING_JOIN_TTL_MILLIS,
                BackendVerificationConfig.DEFAULT_PENDING_JOIN_TTL_MILLIS
        );
    }

    /**
     * A backend pinned to a release older than the newest its protocol covers is claiming something
     * the proxy cannot check and will act on.
     *
     * <p>{@code backend.<name>.protocol} selects a codec, and operators reasonably set it once and
     * forget it. That was harmless while a protocol number meant one release. It stopped being
     * harmless at 1.26.44, which kept protocol 2168 and changed a packet layout: a backend still
     * pinned to {@code 1.26.40} now tells the proxy to write scoreboard removals in the old shape, and
     * every removal that backend broadcasts is relayed corrupt to every player on it. Nothing else
     * would report that - the protocol numbers agree, the codec loads, the join works, and players
     * drop later with no reason attached.
     *
     * <p>Not an error, because an operator genuinely running an older release wants exactly this.
     * {@code auto} is the answer for everyone else: the backend's own pong names its release, so
     * nothing has to be kept in step by hand.
     */
    private void warnAboutAStalePinnedBackendRelease() {
        for (BackendConfig backend : config.backends().values()) {
            CanonicalProtocol pinned = backend.protocol();
            String release = backend.declaredRelease();
            if (pinned == null || release == null || release.equalsIgnoreCase(pinned.newestRelease())) {
                continue;
            }
            System.out.printf(
                    "WARNING: backend.%s.protocol pins Minecraft %s, but protocol %d also covers %s."
                            + " The proxy will speak to %s as if it runs %s; if it actually runs a newer"
                            + " release, packets whose layout changed within that protocol (scoreboard"
                            + " removals, at 1.26.44) are relayed corrupt and players drop with no"
                            + " reason. Set it to auto to read the release off the backend's own pong.%n",
                    backend.name(),
                    release,
                    pinned.protocolVersion(),
                    pinned.newestRelease(),
                    backend.name(),
                    release
            );
        }
    }

    private String backendProtocolDescription() {
        return config.backendProtocol() == null
                ? "auto"
                : config.backendProtocol().minecraftVersion() + " (protocol " + config.backendProtocol().protocolVersion() + ")";
    }
}
