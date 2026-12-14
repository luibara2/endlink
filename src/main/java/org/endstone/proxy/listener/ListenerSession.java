package org.endstone.proxy.listener;

import io.netty.util.concurrent.EventExecutor;
import org.cloudburstmc.protocol.bedrock.BedrockPeer;
import org.cloudburstmc.protocol.bedrock.BedrockServerSession;
import org.cloudburstmc.protocol.bedrock.codec.BedrockCodec;
import org.cloudburstmc.protocol.bedrock.codec.BedrockCodecHelper;
import org.cloudburstmc.protocol.bedrock.netty.BedrockPacketWrapper;
import org.cloudburstmc.protocol.bedrock.packet.DisconnectPacket;
import org.endstone.proxy.backend.ProxyConnection;
import org.endstone.proxy.session.ProxyClientSession;
import org.endstone.proxy.session.ProxySessionProfile;

import java.util.function.Consumer;

public final class ListenerSession extends BedrockServerSession implements ProxyClientSession {
    private final Consumer<ListenerSession> closeListener;
    private final long connectionId = org.endstone.proxy.plugin.PluginHooks.nextConnectionId();
    private BedrockCodec clientCodec;
    private ProxySessionProfile sessionProfile;
    private ProxyConnection proxyConnection;
    private BedrockPacketWrapper currentInboundPacket;
    private boolean throttled = true;

    public ListenerSession(BedrockPeer peer, int subClientId, Consumer<ListenerSession> closeListener) {
        super(peer, subClientId);
        this.closeListener = closeListener;
    }

    @Override
    public ProxySessionProfile sessionProfile() {
        return sessionProfile;
    }

    @Override
    public void setSessionProfile(ProxySessionProfile sessionProfile) {
        this.sessionProfile = sessionProfile;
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
    public long connectionId() {
        return connectionId;
    }

    @Override
    public BedrockPacketWrapper currentInboundPacket() {
        return currentInboundPacket;
    }

    /**
     * Whether this session claimed a slot from the per-address connection throttle, and so must return
     * one when it closes. False for bridge sessions, which never took one — releasing a slot that
     * was not claimed would hand 127.0.0.1 a growing free allowance.
     */
    public boolean isThrottled() {
        return throttled;
    }

    public void setThrottled(boolean throttled) {
        this.throttled = throttled;
    }

    @Override
    public BedrockCodec clientCodec() {
        return clientCodec;
    }

    public void setClientCodec(BedrockCodec clientCodec) {
        this.clientCodec = clientCodec;
    }

    @Override
    public BedrockCodecHelper codecHelper() {
        return getPeer().getCodecHelper();
    }

    @Override
    public EventExecutor executor() {
        return getPeer().getChannel().eventLoop();
    }

    @Override
    public void disconnect(CharSequence reason, boolean hideReason) {
        super.disconnect(reason, hideReason);
        if (isSubClient()) {
            executor().execute(() -> leave(reason == null ? "disconnect.disconnected" : reason));
        }
    }

    @Override
    public void close(CharSequence reason) {
        if (isSubClient()) {
            leave(reason);
        } else {
            super.close(reason);
        }
    }

    private void leave(CharSequence reason) {
        if (isConnected()) {
            setDisconnectReason(reason);
            onClose();
        }
    }

    @Override
    protected void onPacket(BedrockPacketWrapper wrapper) {
        if (isSubClient() && wrapper.getPacket() instanceof DisconnectPacket) {
            leave("disconnect.quit");
            return;
        }
        currentInboundPacket = wrapper;
        try {
            super.onPacket(wrapper);
        } finally {
            currentInboundPacket = null;
        }
    }

    @Override
    protected void onClose() {
        if (proxyConnection == null) {
            System.out.printf("Client %s disconnected before login: %s.%n", getSocketAddress(), getDisconnectReason());
        } else {
            org.endstone.proxy.diagnostics.PacketTraceDump.dump(getPeer().getChannel(),
                    proxyConnection.clientLogin().authData().displayName(),
                    "Player " + proxyConnection.clientLogin().authData().displayName() + " left from " + proxyConnection.clientAddress()
                            + " (backend " + proxyConnection.backendName() + "): " + getDisconnectReason());
            System.out.printf(
                    "Player %s (XUID %s) left the proxy from %s (backend %s): %s.%n",
                    proxyConnection.clientLogin().authData().displayName(),
                    proxyConnection.clientLogin().authData().xuid(),
                    // Not getSocketAddress(): a bridged player's socket is the bridge's loopback one, so this line reported 127.0.0.1 while the join line reported the real
                    // address — the same player appearing to arrive and leave from two places.
                    proxyConnection.clientAddress(),
                    proxyConnection.backendName(),
                    getDisconnectReason()
            );
        }
        super.onClose();
        if (proxyConnection != null) {
            proxyConnection.leaveSplitScreen();
            proxyConnection.closeBackend(getDisconnectReason());
        }
        closeListener.accept(this);
    }
}
