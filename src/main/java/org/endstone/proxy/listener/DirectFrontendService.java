package org.endstone.proxy.listener;

import io.netty.util.concurrent.DefaultEventExecutorGroup;
import io.netty.util.concurrent.EventExecutor;
import io.netty.util.concurrent.EventExecutorGroup;
import org.endstone.proxy.auth.AuthData;
import org.endstone.proxy.auth.ClientLogin;
import org.endstone.proxy.auth.OfflineLoginForge;
import org.endstone.proxy.backend.ProxyConnection;
import org.endstone.proxy.crypto.BedrockCrypto;
import org.endstone.proxy.frontend.FrontendAcceptor;
import org.endstone.proxy.frontend.FrontendDescriptor;
import org.endstone.proxy.frontend.FrontendOpenRequest;
import org.endstone.proxy.frontend.FrontendOpenResult;
import org.endstone.proxy.frontend.FrontendService;
import org.endstone.proxy.frontend.FrontendTransport;
import org.endstone.proxy.palette.BackendPaletteStore;
import org.endstone.proxy.protocol.IdentityTranslator898;
import org.endstone.proxy.protocol.ProtocolRegistry;
import org.endstone.proxy.resource.BackendPackCache;
import org.endstone.proxy.resource.ProxyResourcePackRegistry;
import org.endstone.proxy.session.ConnectedPlayerRegistry;
import org.endstone.proxy.session.ProxySessionProfile;

import java.security.KeyPair;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ArrayBlockingQueue;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.ThreadPoolExecutor;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.Consumer;

/** Runtime implementation of the public direct-frontend service. */
final class DirectFrontendService implements FrontendService, AutoCloseable {
    private static final int CONNECT_THREADS = Math.max(1, Integer.getInteger("proxy.frontend.connectThreads", 4));
    private static final int MAX_PENDING_CONNECTS =
            Math.max(16, Integer.getInteger("proxy.frontend.maxPendingConnects", 128));
    private static final int FRONTEND_THREADS =
            Math.max(1, Integer.getInteger("proxy.frontend.eventThreads", 2));

    private final EventExecutorGroup frontendExecutors;
    private final ProtocolRegistry protocolRegistry;
    private final Consumer<ProxyConnection> backendConnect;
    private final OfflineLoginForge offlineLoginForge;
    private final ConnectedPlayerRegistry connectedPlayers;
    private volatile org.endstone.proxy.login.LoginGate loginGate = org.endstone.proxy.login.LoginGate.open();
    private final Runnable playerCountChanged;
    private final ProxyResourcePackRegistry resourcePackRegistry;
    private final BackendPaletteStore backendPaletteStore;
    private final BackendPackCache backendPackCache;
    private final ExecutorService connectExecutor;
    private final Map<String, Acceptor> acceptors = new LinkedHashMap<>();
    private final Set<DirectFrontendSession> activeSessions = ConcurrentHashMap.newKeySet();
    private final CompletableFuture<Void> closeCompletion = new CompletableFuture<>();
    private boolean closed;

    DirectFrontendService(
            ProtocolRegistry protocolRegistry,
            Consumer<ProxyConnection> backendConnect,
            OfflineLoginForge offlineLoginForge,
            ConnectedPlayerRegistry connectedPlayers,
            Runnable playerCountChanged,
            ProxyResourcePackRegistry resourcePackRegistry,
            BackendPaletteStore backendPaletteStore,
            BackendPackCache backendPackCache
    ) {
        this.protocolRegistry = protocolRegistry;
        this.backendConnect = backendConnect;
        this.offlineLoginForge = offlineLoginForge;
        this.connectedPlayers = connectedPlayers;
        this.playerCountChanged = playerCountChanged;
        this.resourcePackRegistry = resourcePackRegistry;
        this.backendPaletteStore = backendPaletteStore;
        this.backendPackCache = backendPackCache;
        AtomicInteger eventThreadNumber = new AtomicInteger();
        this.frontendExecutors = new DefaultEventExecutorGroup(
                FRONTEND_THREADS,
                org.endstone.proxy.util.ProxyThreads.factory(runnable -> {
                    Thread thread = new Thread(
                            runnable,
                            "endlink-frontend-event-" + eventThreadNumber.incrementAndGet()
                    );
                    thread.setDaemon(true);
                    return thread;
                })
        );
        AtomicInteger threadNumber = new AtomicInteger();
        ThreadPoolExecutor executor = new ThreadPoolExecutor(
                CONNECT_THREADS,
                CONNECT_THREADS,
                30,
                TimeUnit.SECONDS,
                new ArrayBlockingQueue<>(MAX_PENDING_CONNECTS),
                org.endstone.proxy.util.ProxyThreads.factory(runnable -> {
                    Thread thread = new Thread(
                            runnable,
                            "endlink-frontend-connect-" + threadNumber.incrementAndGet()
                    );
                    thread.setDaemon(true);
                    return thread;
                }),
                new ThreadPoolExecutor.AbortPolicy()
        );
        executor.allowCoreThreadTimeOut(true);
        this.connectExecutor = executor;
    }

    public void setLoginGate(org.endstone.proxy.login.LoginGate loginGate) {
        this.loginGate = loginGate != null ? loginGate : org.endstone.proxy.login.LoginGate.open();
    }

    @Override
    public synchronized FrontendAcceptor register(FrontendDescriptor descriptor) {
        if (descriptor == null) {
            throw new IllegalArgumentException("descriptor cannot be null");
        }
        if (closed) {
            throw new IllegalStateException("the proxy is stopping");
        }
        if (protocolRegistry.findClientCodec(descriptor.canonicalProtocol().protocolVersion()).isEmpty()) {
            throw new IllegalArgumentException(
                    "canonical protocol " + descriptor.canonicalProtocol().protocolVersion() + " is unavailable"
            );
        }
        if (acceptors.containsKey(descriptor.id())) {
            throw new IllegalStateException("frontend id is already registered: " + descriptor.id());
        }
        Acceptor acceptor = new Acceptor(descriptor);
        acceptors.put(descriptor.id(), acceptor);
        System.out.printf(
                "Registered direct frontend %s using canonical Bedrock %s (protocol %d)%s.%n",
                descriptor.id(),
                descriptor.canonicalProtocol().newestRelease(),
                descriptor.canonicalProtocol().protocolVersion(),
                descriptor.namePrefix().isEmpty() ? "" : ", name prefix '" + descriptor.namePrefix() + "'"
        );
        return acceptor;
    }

    private synchronized boolean isClosed() {
        return closed;
    }

    private synchronized void unregister(Acceptor acceptor) {
        acceptors.remove(acceptor.descriptor().id(), acceptor);
    }

    @Override
    public void close() {
        boolean startClose;
        List<Acceptor> toClose;
        synchronized (this) {
            startClose = !closed;
            if (startClose) {
                closed = true;
                toClose = new ArrayList<>(acceptors.values());
                acceptors.clear();
            } else {
                toClose = List.of();
            }
        }
        if (!startClose) {
            if (!inFrontendExecutor()) {
                closeCompletion.join();
            }
            return;
        }
        connectExecutor.shutdownNow();
        for (Acceptor acceptor : toClose) {
            acceptor.closeFromService();
        }

        List<DirectFrontendSession> remainingSessions = List.copyOf(activeSessions);
        for (DirectFrontendSession session : remainingSessions) {
            session.disconnect("Proxy stopped");
        }
        CompletableFuture<Void> allSessionsClosed = CompletableFuture.allOf(
                remainingSessions.stream()
                        .map(DirectFrontendSession::closeCompletion)
                        .toArray(CompletableFuture[]::new)
        );
        allSessionsClosed.whenComplete((ignored, throwable) ->
                frontendExecutors.shutdownGracefully(0, 5, TimeUnit.SECONDS)
                        .addListener(unused -> closeCompletion.complete(null))
        );
        if (!inFrontendExecutor()) {
            closeCompletion.join();
        }
    }

    private boolean inFrontendExecutor() {
        for (EventExecutor executor : frontendExecutors) {
            if (executor.inEventLoop()) {
                return true;
            }
        }
        return false;
    }

    private final class Acceptor implements FrontendAcceptor {
        private final FrontendDescriptor descriptor;
        private final Set<DirectFrontendSession> sessions = ConcurrentHashMap.newKeySet();
        private final AtomicBoolean open = new AtomicBoolean(true);
        private final CompletableFuture<Void> closeCompletion = new CompletableFuture<>();

        private Acceptor(FrontendDescriptor descriptor) {
            this.descriptor = descriptor;
        }

        @Override
        public FrontendDescriptor descriptor() {
            return descriptor;
        }

        @Override
        public synchronized FrontendOpenResult open(FrontendOpenRequest request, FrontendTransport transport) {
            if (request == null) {
                throw new IllegalArgumentException("request cannot be null");
            }
            if (transport == null) {
                throw new IllegalArgumentException("transport cannot be null");
            }
            if (!open.get()) {
                return rejected(FrontendOpenResult.RejectionCode.FRONTEND_CLOSED, "Frontend is closed");
            }
            if (DirectFrontendService.this.isClosed()) {
                return rejected(FrontendOpenResult.RejectionCode.PROXY_SHUTTING_DOWN, "Proxy is stopping");
            }

            FrontendIdentityData identity;
            try {
                identity = FrontendIdentityData.derive(descriptor, request.identity());
            } catch (IllegalArgumentException exception) {
                return rejected(FrontendOpenResult.RejectionCode.INVALID_IDENTITY, exception.getMessage());
            }

            java.util.Optional<String> refusal = loginGate.refusal(new org.endstone.proxy.plugin.LoginAttempt(
                    identity.displayName(),
                    String.valueOf(request.identity().accountId()),
                    String.valueOf(request.clientAddress()),
                    "",
                    true
            ));
            if (refusal.isPresent()) {
                System.out.printf("Player %s was refused at login: %s%n",
                        identity.displayName(), refusal.get().replace('\n', ' '));
                return rejected(FrontendOpenResult.RejectionCode.LOGIN_REFUSED, refusal.get());
            }

            java.util.Optional<org.endstone.proxy.plugin.LinkedAccount> linked;
            try {
                linked = loginGate.linkedAccount(new org.endstone.proxy.plugin.AccountLogin(
                        descriptor.id(), request.identity().accountId(), identity.displayName()));
            } catch (IllegalStateException exception) {
                System.err.printf("Refused %s: %s (%s).%n",
                        identity.displayName(), exception.getMessage(), exception.getCause());
                return rejected(FrontendOpenResult.RejectionCode.LOGIN_REFUSED,
                        "Your linked account could not be checked. Please try again in a minute.");
            }
            AuthData authData = linked
                    .map(account -> new AuthData(account.name(), account.identity(), account.xuid()))
                    .orElseGet(() -> new AuthData(
                            identity.displayName(),
                            request.identity().accountId(),
                            "",
                            identity.principalId()
                    ));
            if (linked.isPresent()) {
                refusal = loginGate.refusal(new org.endstone.proxy.plugin.LoginAttempt(
                        authData.displayName(), authData.xuid(), String.valueOf(request.clientAddress()), "", true));
                if (refusal.isPresent()) {
                    System.out.printf("Player %s was refused at login as %s: %s%n", identity.displayName(),
                            authData.displayName(), refusal.get().replace('\n', ' '));
                    return rejected(FrontendOpenResult.RejectionCode.LOGIN_REFUSED, refusal.get());
                }
            }

            DirectFrontendSession session = null;
            ProxyConnection connection = null;
            try {
                KeyPair keyPair = BedrockCrypto.createKeyPair();
                ClientLogin login = new ClientLogin(
                        authData,
                        FrontendClientData.create(descriptor, request, identity, authData),
                        keyPair.getPublic(),
                        request.clientAddress()
                );
                session = new DirectFrontendSession(
                        descriptor,
                        request,
                        transport,
                        frontendExecutors.next(),
                        this::onSessionClosed
                );
                ProxySessionProfile profile = new ProxySessionProfile(
                        descriptor.canonicalProtocol().codec(),
                        descriptor.canonicalProtocol().codec(),
                        descriptor.canonicalProtocol().codec(),
                        IdentityTranslator898.INSTANCE
                );
                session.setSessionProfile(profile);
                connection = new ProxyConnection(
                        session,
                        profile,
                        login,
                        keyPair,
                        offlineLoginForge.forge(
                                keyPair,
                                login,
                                descriptor.canonicalProtocol().protocolVersion(),
                                descriptor.canonicalProtocol().newestRelease()
                        ),
                        resourcePackRegistry,
                        backendPaletteStore,
                        backendPackCache
                );
                session.setProxyConnection(connection);
                if (request.skin() != null) {
                    // Registered before the backend can list the player, so the first list it sends
                    // already carries a skin Bedrock clients draw.
                    FrontendSkinTrust.register(authData.displayName(), request.skin().rgba());
                }

                ConnectedPlayerRegistry.RegistrationResult registration = connectedPlayers.register(connection);
                if (registration == ConnectedPlayerRegistry.RegistrationResult.DUPLICATE_IDENTITY
                        || registration == ConnectedPlayerRegistry.RegistrationResult.DUPLICATE_XUID) {
                    session.reject();
                    return rejected(
                            FrontendOpenResult.RejectionCode.DUPLICATE_IDENTITY,
                            linked.isPresent()
                                    ? "Your linked account " + authData.displayName()
                                            + " is online. Leave the server there first."
                                    : "This authenticated account is already connected"
                    );
                }
                if (registration == ConnectedPlayerRegistry.RegistrationResult.DUPLICATE_NAME) {
                    session.reject();
                    return rejected(
                            FrontendOpenResult.RejectionCode.DUPLICATE_IDENTITY,
                            "This player name is already connected"
                    );
                }
                if (registration == ConnectedPlayerRegistry.RegistrationResult.FULL) {
                    session.reject();
                    return rejected(FrontendOpenResult.RejectionCode.PROXY_FULL, "Proxy is full");
                }

                DirectFrontendSession acceptedSession = session;
                ProxyConnection acceptedConnection = connection;
                sessions.add(acceptedSession);
                activeSessions.add(acceptedSession);
                acceptedSession.closeCompletion()
                        .whenComplete((ignored, throwable) -> activeSessions.remove(acceptedSession));
                FrontendOpenResult.Accepted accepted = new FrontendOpenResult.Accepted(session);
                try {
                    connectExecutor.execute(() -> connect(acceptedSession, acceptedConnection));
                } catch (RuntimeException exception) {
                    sessions.remove(session);
                    connectedPlayers.unregister(connection);
                    session.reject();
                    return rejected(
                            FrontendOpenResult.RejectionCode.INTERNAL_ERROR,
                            "Proxy cannot start another backend connection"
                    );
                }

                notifyPlayerCountChanged();
                System.out.printf(
                        "Player %s%s (direct frontend %s, principal %s) joined the proxy from %s.%n",
                        authData.displayName(),
                        linked.isPresent() ? " (linked from " + identity.displayName() + ")" : "",
                        descriptor.id(),
                        identity.principalId(),
                        request.clientAddress()
                );
                loginGate.joined(new org.endstone.proxy.plugin.PlayerJoin(
                        authData.displayName(),
                        authData.xuid(),
                        authData.identity(),
                        String.valueOf(request.clientAddress()),
                        connection.clientLogin().gameVersion(),
                        descriptor.canonicalProtocol().protocolVersion(),
                        true,
                        connection.clientLogin().skinData()
                ));
                return accepted;
            } catch (Throwable throwable) {
                if (connection != null) {
                    connectedPlayers.unregister(connection);
                }
                if (session != null) {
                    sessions.remove(session);
                    session.reject();
                }
                System.err.printf("Direct frontend %s could not open a connection: %s.%n", descriptor.id(), throwable);
                return rejected(FrontendOpenResult.RejectionCode.INTERNAL_ERROR, "Unable to open frontend connection");
            }
        }

        private void connect(DirectFrontendSession session, ProxyConnection connection) {
            if (!session.isOpen()) {
                return;
            }
            try {
                backendConnect.accept(connection);
            } catch (Throwable throwable) {
                if (connection.isJoinSequenceActive() || !session.isOpen()) {
                    return;
                }
                System.err.printf(
                        "Direct frontend %s could not connect %s to a backend: %s.%n",
                        descriptor.id(),
                        connection.clientAddress(),
                        throwable
                );
                session.disconnect("Unable to connect to backend server");
            }
        }

        private void onSessionClosed(DirectFrontendSession session) {
            sessions.remove(session);
            ProxyConnection connection = session.proxyConnection();
            connectedPlayers.unregister(connection);
            notifyPlayerCountChanged();
            if (connection != null) {
                System.out.printf(
                        "Player %s left direct frontend %s from %s (backend %s).%n",
                        connection.clientLogin().authData().displayName(),
                        descriptor.id(),
                        connection.clientAddress(),
                        connection.backendName()
                );
                // Last: nothing a leave has to announce waits on it.
                FrontendSkinTrust.unregister(connection.clientLogin().authData().displayName());
            }
        }

        private void notifyPlayerCountChanged() {
            try {
                playerCountChanged.run();
            } catch (Throwable throwable) {
                System.err.printf(
                        "Direct frontend %s could not publish a player-count change: %s.%n",
                        descriptor.id(),
                        throwable
                );
            }
        }

        @Override
        public void close() {
            closeInternal(true);
        }

        private void closeFromService() {
            closeInternal(false);
        }

        private void closeInternal(boolean removeRegistration) {
            List<DirectFrontendSession> toClose;
            synchronized (this) {
                if (!open.compareAndSet(true, false)) {
                    toClose = null;
                } else {
                    toClose = List.copyOf(sessions);
                }
            }
            if (toClose != null) {
                for (DirectFrontendSession session : toClose) {
                    session.disconnect("Direct frontend stopped");
                }
                CompletableFuture<Void> allClosed = CompletableFuture.allOf(
                        toClose.stream()
                                .map(DirectFrontendSession::closeCompletion)
                                .toArray(CompletableFuture[]::new)
                );
                allClosed.whenComplete((ignored, throwable) -> closeCompletion.complete(null));
                if (removeRegistration) {
                    DirectFrontendService.this.unregister(this);
                }
            }
            if (!DirectFrontendService.this.inFrontendExecutor()) {
                closeCompletion.join();
            }
        }
    }

    private static FrontendOpenResult.Rejected rejected(
            FrontendOpenResult.RejectionCode code,
            String message
    ) {
        return new FrontendOpenResult.Rejected(code, message);
    }
}
