package org.endstone.proxy.listener;

import io.netty.util.ReferenceCountUtil;
import io.netty.util.concurrent.EventExecutor;
import org.cloudburstmc.protocol.bedrock.codec.BedrockCodec;
import org.cloudburstmc.protocol.bedrock.codec.BedrockCodecHelper;
import org.cloudburstmc.protocol.bedrock.packet.BedrockPacket;
import org.cloudburstmc.protocol.bedrock.packet.BedrockPacketHandler;
import org.endstone.proxy.backend.ProxyConnection;
import org.endstone.proxy.codec.CodecDefinitionState;
import org.endstone.proxy.frontend.AuthenticatedFrontendIdentity;
import org.endstone.proxy.frontend.FrontendConnection;
import org.endstone.proxy.frontend.FrontendDescriptor;
import org.endstone.proxy.frontend.FrontendOpenRequest;
import org.endstone.proxy.frontend.FrontendTransport;
import org.endstone.proxy.session.ProxyClientSession;
import org.endstone.proxy.session.ProxySessionProfile;

import java.net.InetSocketAddress;
import java.net.SocketAddress;
import java.util.ArrayDeque;
import java.util.Optional;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.Consumer;

/** In-process client leg used by one registered direct frontend connection. */
final class DirectFrontendSession implements ProxyClientSession, FrontendConnection {
    private static final int DEFAULT_MAX_PENDING_INBOUND =
            Math.max(32, Integer.getInteger("proxy.frontend.maxPendingInboundPackets", 256));
    // A backend switch replays up to ProxyConnection's 8192 deferred world-state packets in one pass
    // on the executor that drains this queue, so none drain until the replay ends; a whole-chunk
    // backend streaming beside it (PowerNukkitX) overflowed 512 on every switch. This leaves room
    // for a full replay plus the live stream, and matches the translation queue a frontend keeps.
    private static final int DEFAULT_MAX_PENDING_OUTBOUND =
            Math.max(32, Integer.getInteger("proxy.frontend.maxPendingOutboundPackets", 16_384));

    private final FrontendDescriptor descriptor;
    private final FrontendOpenRequest request;
    private final FrontendTransport transport;
    private final EventExecutor executor;
    private final BedrockCodec codec;
    private final BedrockCodecHelper codecHelper;
    private final Consumer<DirectFrontendSession> closeListener;
    private final long connectionId = org.endstone.proxy.plugin.PluginHooks.nextConnectionId();
    private final int maxPendingInbound;
    private final int maxPendingOutbound;
    private final AtomicBoolean open = new AtomicBoolean(true);
    private final AtomicBoolean closeFinished = new AtomicBoolean();
    private final AtomicInteger pendingInbound = new AtomicInteger();
    private final AtomicInteger pendingOutbound = new AtomicInteger();
    private final ArrayDeque<BedrockPacket> preHandlerInbound = new ArrayDeque<>();
    private final CompletableFuture<Void> closeCompletion = new CompletableFuture<>();
    private volatile BedrockPacketHandler packetHandler;
    private volatile ProxySessionProfile sessionProfile;
    private volatile ProxyConnection proxyConnection;
    private volatile CharSequence disconnectReason = "Disconnected";

    DirectFrontendSession(
            FrontendDescriptor descriptor,
            FrontendOpenRequest request,
            FrontendTransport transport,
            EventExecutor executor,
            Consumer<DirectFrontendSession> closeListener
    ) {
        this(
                descriptor,
                request,
                transport,
                executor,
                closeListener,
                DEFAULT_MAX_PENDING_INBOUND,
                DEFAULT_MAX_PENDING_OUTBOUND
        );
    }

    DirectFrontendSession(
            FrontendDescriptor descriptor,
            FrontendOpenRequest request,
            FrontendTransport transport,
            EventExecutor executor,
            Consumer<DirectFrontendSession> closeListener,
            int maxPendingInbound,
            int maxPendingOutbound
    ) {
        this.descriptor = descriptor;
        this.request = request;
        this.transport = transport;
        this.executor = executor;
        this.closeListener = closeListener;
        this.codec = descriptor.canonicalProtocol().codec();
        this.codecHelper = codec.createHelper();
        this.maxPendingInbound = maxPendingInbound;
        this.maxPendingOutbound = maxPendingOutbound;
        codecHelper.setBlockDefinitions(CodecDefinitionState.unknownBlockDefinitions());
        codecHelper.setItemDefinitions(CodecDefinitionState.unknownItemDefinitions());
    }

    @Override
    public String frontendId() {
        return descriptor.id();
    }

    @Override
    public AuthenticatedFrontendIdentity identity() {
        return request.identity();
    }

    @Override
    public InetSocketAddress clientAddress() {
        return request.clientAddress();
    }

    @Override
    public boolean sendToProxy(BedrockPacket packet) {
        if (packet == null) {
            throw new IllegalArgumentException("packet cannot be null");
        }
        if (!open.get()) {
            ReferenceCountUtil.safeRelease(packet);
            return false;
        }
        int queued = pendingInbound.incrementAndGet();
        if (queued > maxPendingInbound) {
            pendingInbound.decrementAndGet();
            ReferenceCountUtil.safeRelease(packet);
            disconnect("Direct frontend inbound queue overflow");
            return false;
        }
        try {
            executor.execute(() -> handleInbound(packet));
            return true;
        } catch (RuntimeException exception) {
            pendingInbound.decrementAndGet();
            ReferenceCountUtil.safeRelease(packet);
            disconnect("Direct frontend executor rejected an inbound packet");
            return false;
        }
    }

    private void handleInbound(BedrockPacket packet) {
        pendingInbound.decrementAndGet();
        if (!open.get()) {
            ReferenceCountUtil.safeRelease(packet);
            return;
        }
        BedrockPacketHandler handler = packetHandler;
        if (handler == null) {
            synchronized (preHandlerInbound) {
                if (packetHandler == null && open.get() && preHandlerInbound.size() < maxPendingInbound) {
                    preHandlerInbound.addLast(packet);
                    return;
                }
                handler = packetHandler;
            }
            if (handler == null) {
                ReferenceCountUtil.safeRelease(packet);
                disconnect("Direct frontend pre-handler queue overflow");
                return;
            }
        }
        dispatchInbound(handler, packet);
    }

    private void dispatchInbound(BedrockPacketHandler handler, BedrockPacket packet) {
        Throwable failure = null;
        try {
            FrontendItemIds.translate(packet, codecHelper.getItemDefinitions());
            handler.handlePacket(packet);
        } catch (Throwable throwable) {
            failure = throwable;
            System.err.printf(
                    "Direct frontend %s failed to handle %s from %s: %s.%n",
                    descriptor.id(),
                    packet.getClass().getSimpleName(),
                    request.clientAddress(),
                    throwable
            );
        } finally {
            ReferenceCountUtil.safeRelease(packet);
        }
        if (failure != null) {
            // After the release, so a frontend told the session closed never finds the packet that
            // closed it still held.
            disconnect("Unable to handle a frontend packet");
        }
    }

    @Override
    public SocketAddress getSocketAddress() {
        return request.clientAddress();
    }

    @Override
    public BedrockCodec clientCodec() {
        return codec;
    }

    @Override
    public BedrockCodecHelper codecHelper() {
        return codecHelper;
    }

    @Override
    public EventExecutor executor() {
        return executor;
    }

    @Override
    public boolean isConnected() {
        return open.get();
    }

    @Override
    public void sendPacket(BedrockPacket packet) {
        enqueueOutbound(packet);
    }

    @Override
    public void sendPacketImmediately(BedrockPacket packet) {
        enqueueOutbound(packet);
    }

    private void enqueueOutbound(BedrockPacket packet) {
        if (packet == null) {
            throw new IllegalArgumentException("packet cannot be null");
        }
        if (!open.get()) {
            ReferenceCountUtil.safeRelease(packet);
            return;
        }
        int queued = pendingOutbound.incrementAndGet();
        if (queued > maxPendingOutbound) {
            pendingOutbound.decrementAndGet();
            ReferenceCountUtil.safeRelease(packet);
            disconnect("Direct frontend outbound queue overflow");
            return;
        }
        try {
            executor.execute(() -> handleOutbound(packet));
        } catch (RuntimeException exception) {
            pendingOutbound.decrementAndGet();
            ReferenceCountUtil.safeRelease(packet);
            disconnect("Direct frontend executor rejected an outbound packet");
        }
    }

    private void handleOutbound(BedrockPacket packet) {
        pendingOutbound.decrementAndGet();
        if (!open.get()) {
            ReferenceCountUtil.safeRelease(packet);
            return;
        }
        try {
            transport.sendToFrontend(packet);
        } catch (Throwable throwable) {
            ReferenceCountUtil.safeRelease(packet);
            System.err.printf(
                    "Direct frontend %s failed to accept %s for %s: %s.%n",
                    descriptor.id(),
                    packet.getClass().getSimpleName(),
                    request.clientAddress(),
                    throwable
            );
            disconnect("Frontend transport failed");
        }
    }

    @Override
    public void disconnect(CharSequence reason) {
        String normalizedReason = reason == null || reason.toString().isBlank()
                ? "Disconnected"
                : reason.toString();
        if (!open.compareAndSet(true, false)) {
            return;
        }
        disconnectReason = normalizedReason;
        if (executor.inEventLoop()) {
            finishClose();
            return;
        }
        try {
            executor.execute(this::finishClose);
        } catch (RuntimeException exception) {
            finishClose();
        }
    }

    @Override
    public void close(CharSequence reason) {
        disconnect(reason);
    }

    /** Marks a rejected, never-exposed session closed without invoking its unused transport. */
    void reject() {
        open.set(false);
        closeFinished.set(true);
        releasePreHandlerPackets();
        closeCompletion.complete(null);
    }

    private void finishClose() {
        if (!closeFinished.compareAndSet(false, true)) {
            return;
        }
        try {
            releasePreHandlerPackets();
            BedrockPacketHandler handler = packetHandler;
            if (handler != null) {
                try {
                    handler.onDisconnect(disconnectReason);
                } catch (Throwable throwable) {
                    System.err.printf("Direct frontend %s disconnect handler failed: %s.%n", descriptor.id(), throwable);
                }
            }
            ProxyConnection connection = proxyConnection;
            if (connection != null) {
                connection.closeBackend(disconnectReason);
            }
            try {
                transport.disconnectFrontend(disconnectReason);
            } catch (Throwable throwable) {
                System.err.printf("Direct frontend %s close callback failed: %s.%n", descriptor.id(), throwable);
            }
            try {
                closeListener.accept(this);
            } catch (Throwable throwable) {
                System.err.printf("Direct frontend %s close listener failed: %s.%n", descriptor.id(), throwable);
            }
        } finally {
            closeCompletion.complete(null);
        }
    }

    private void releasePreHandlerPackets() {
        synchronized (preHandlerInbound) {
            BedrockPacket packet;
            while ((packet = preHandlerInbound.pollFirst()) != null) {
                ReferenceCountUtil.safeRelease(packet);
            }
        }
    }

    CompletableFuture<Void> closeCompletion() {
        return closeCompletion;
    }

    @Override
    public void setPacketHandler(BedrockPacketHandler packetHandler) {
        if (packetHandler == null) {
            throw new IllegalArgumentException("packetHandler cannot be null");
        }
        if (!open.get()) {
            return;
        }
        Runnable install = () -> installPacketHandler(packetHandler);
        if (executor.inEventLoop()) {
            install.run();
            return;
        }
        try {
            executor.execute(install);
        } catch (RuntimeException exception) {
            disconnect("Direct frontend executor rejected its packet handler");
        }
    }

    private void installPacketHandler(BedrockPacketHandler packetHandler) {
        if (!open.get()) {
            return;
        }
        this.packetHandler = packetHandler;
        while (open.get()) {
            BedrockPacket packet;
            synchronized (preHandlerInbound) {
                packet = preHandlerInbound.pollFirst();
            }
            if (packet == null) {
                return;
            }
            dispatchInbound(packetHandler, packet);
        }
    }

    @Override
    public ProxySessionProfile sessionProfile() {
        return sessionProfile;
    }

    @Override
    public void setSessionProfile(ProxySessionProfile sessionProfile) {
        if (sessionProfile == null) {
            throw new IllegalArgumentException("sessionProfile cannot be null");
        }
        this.sessionProfile = sessionProfile;
    }

    @Override
    public long connectionId() {
        return connectionId;
    }

    @Override
    public ProxyConnection proxyConnection() {
        return proxyConnection;
    }

    @Override
    public void setProxyConnection(ProxyConnection proxyConnection) {
        this.proxyConnection = proxyConnection;
    }

    @Override
    public boolean isOpen() {
        return open.get();
    }

    @Override
    public Optional<String> backendName() {
        ProxyConnection connection = proxyConnection;
        return connection == null ? Optional.empty() : Optional.ofNullable(connection.backendName());
    }
}
