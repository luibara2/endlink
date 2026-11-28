package org.endstone.proxy.backend;

import org.endstone.proxy.config.BackendConfig;
import org.endstone.proxy.config.BackendTransport;
import org.junit.jupiter.api.Test;

import java.net.InetSocketAddress;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.jupiter.api.Assertions.assertEquals;

class BackendTransportResolverTest {
    private static final BackendConfig AUTO = backend(BackendTransport.AUTO);

    @Test
    void anExplicitTransportIsUsedWithoutProbing() {
        AtomicInteger probes = new AtomicInteger();
        BackendTransportResolver resolver = new BackendTransportResolver(
                address -> probes.incrementAndGet() > 0,
                address -> probes.incrementAndGet() > 0
        );

        assertEquals(BackendTransport.RAKNET, resolver.resolve(backend(BackendTransport.RAKNET)));
        assertEquals(BackendTransport.NETHERNET, resolver.resolve(backend(BackendTransport.NETHERNET)));
        assertEquals(0, probes.get());
    }

    @Test
    void rakNetWinsWhenTheBackendServesBoth() {
        BackendTransportResolver resolver = new BackendTransportResolver(address -> true, address -> true);

        assertEquals(BackendTransport.RAKNET, resolver.resolve(AUTO));
    }

    @Test
    void aBackendThatOnlyAnswersTheNetherNetProbeIsDialledOverNetherNet() {
        BackendTransportResolver resolver = new BackendTransportResolver(address -> false, address -> true);

        assertEquals(BackendTransport.NETHERNET, resolver.resolve(AUTO));
    }

    @Test
    void aSilentBackendFallsBackToRakNetAndIsAskedAgainNextTime() {
        AtomicInteger probes = new AtomicInteger();
        BackendTransportResolver resolver = new BackendTransportResolver(
                address -> {
                    probes.incrementAndGet();
                    return false;
                },
                address -> false
        );

        assertEquals(BackendTransport.RAKNET, resolver.resolve(AUTO));
        assertEquals(BackendTransport.RAKNET, resolver.resolve(AUTO));
        assertEquals(2, probes.get());
    }

    @Test
    void aDetectedTransportIsRememberedUntilAConnectFails() {
        AtomicInteger probes = new AtomicInteger();
        AtomicBoolean rakNetUp = new AtomicBoolean(false);
        BackendTransportResolver resolver = new BackendTransportResolver(
                address -> {
                    probes.incrementAndGet();
                    return rakNetUp.get();
                },
                address -> true
        );

        assertEquals(BackendTransport.NETHERNET, resolver.resolve(AUTO));
        rakNetUp.set(true);
        assertEquals(BackendTransport.NETHERNET, resolver.resolve(AUTO));
        assertEquals(1, probes.get());

        resolver.forget(AUTO);

        assertEquals(BackendTransport.RAKNET, resolver.resolve(AUTO));
        assertEquals(2, probes.get());
    }

    @Test
    void aProbeThatThrowsCountsAsNoAnswer() {
        BackendTransportResolver resolver = new BackendTransportResolver(
                address -> {
                    throw new IllegalStateException("boom");
                },
                address -> true
        );

        assertEquals(BackendTransport.NETHERNET, resolver.resolve(AUTO));
    }

    private static BackendConfig backend(BackendTransport transport) {
        return new BackendConfig("s5", InetSocketAddress.createUnresolved("127.0.0.1", 19132))
                .withTransport(transport);
    }
}
