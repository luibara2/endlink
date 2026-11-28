package org.endstone.proxy.backend;

import io.netty.channel.ChannelFactory;
import org.cloudburstmc.netty.channel.nethernet.NetherNetChannelFactory;
import org.cloudburstmc.netty.channel.nethernet.NetherNetClientChannel;
import org.cloudburstmc.netty.channel.nethernet.signaling.HttpSignalingSettings;
import org.cloudburstmc.netty.channel.nethernet.signaling.NetherNetHTTPClientSignaling;
import org.cloudburstmc.netty.channel.nethernet.signaling.PongData;
import org.cloudburstmc.netty.util.nethernet.OperatorIdentity;
import org.jose4j.lang.JoseException;

import java.io.IOException;
import java.net.InetSocketAddress;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;

public class NetherNetBackendDialer {
    static final String IDENTITY_DOMAIN = "endlink";
    static final long PROBE_TIMEOUT_MILLIS = 3_000;

    private final HttpSignalingSettings settings;
    private volatile OperatorIdentity identity;

    public NetherNetBackendDialer() {
        this(HttpSignalingSettings.DEFAULT);
    }

    NetherNetBackendDialer(HttpSignalingSettings settings) {
        this.settings = settings;
    }

    public ChannelFactory<NetherNetClientChannel> channelFactory() {
        return NetherNetChannelFactory.client(() -> new NetherNetHTTPClientSignaling(settings));
    }

    public OperatorIdentity identityFor(String xuid, String displayName) {
        try {
            return operatorIdentity().forPlayer(xuid == null ? "" : xuid, displayName == null ? "" : displayName);
        } catch (JoseException exception) {
            throw new IllegalStateException("Unable to sign the NetherNet offer for " + displayName, exception);
        }
    }

    public PongData probe(InetSocketAddress address) throws IOException {
        CompletableFuture<NetherNetHTTPClientSignaling.Probe> probe = NetherNetHTTPClientSignaling.probe(address, settings);
        try {
            return probe.get(PROBE_TIMEOUT_MILLIS, TimeUnit.MILLISECONDS).motd();
        } catch (TimeoutException exception) {
            probe.cancel(true);
            throw new IOException("NetherNet probe of " + address + " timed out", exception);
        } catch (ExecutionException exception) {
            Throwable cause = exception.getCause() == null ? exception : exception.getCause();
            throw new IOException(cause.getMessage() == null ? cause.toString() : cause.getMessage(), cause);
        } catch (InterruptedException exception) {
            Thread.currentThread().interrupt();
            throw new IOException("Interrupted while probing " + address, exception);
        }
    }

    public boolean answers(InetSocketAddress address) {
        try {
            probe(address);
            return true;
        } catch (IOException exception) {
            return false;
        }
    }

    private OperatorIdentity operatorIdentity() throws JoseException {
        OperatorIdentity current = identity;
        if (current != null) {
            return current;
        }
        synchronized (this) {
            if (identity == null) {
                identity = OperatorIdentity.generate(IDENTITY_DOMAIN);
            }
            return identity;
        }
    }
}
