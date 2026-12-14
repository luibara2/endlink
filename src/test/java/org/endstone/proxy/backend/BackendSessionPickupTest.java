package org.endstone.proxy.backend;

import io.netty.channel.DefaultEventLoop;
import io.netty.util.concurrent.DefaultPromise;
import io.netty.util.concurrent.Promise;
import org.junit.jupiter.api.Test;

import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicReference;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

class BackendSessionPickupTest {
    @Test
    void waitsForTheSessionToFinishRegisteringAfterTheConnectSucceeds() throws Exception {
        DefaultEventLoop eventLoop = new DefaultEventLoop();
        try {
            Promise<Void> connected = new DefaultPromise<>(eventLoop);
            AtomicReference<String> created = new AtomicReference<>();
            AtomicBoolean registered = new AtomicBoolean();
            eventLoop.execute(() -> {
                connected.setSuccess(null);
                created.set("session");
                try {
                    Thread.sleep(200);
                } catch (InterruptedException exception) {
                    Thread.currentThread().interrupt();
                }
                registered.set(true);
            });
            assertTrue(connected.await(5, TimeUnit.SECONDS));

            assertEquals("session", BackendConnector.settledSession(eventLoop, created));
            assertTrue(registered.get());
        } finally {
            eventLoop.shutdownGracefully(0, 0, TimeUnit.SECONDS);
        }
    }

    @Test
    void reportsEveryCauseBehindAFailedConnect() {
        String chain = BackendConnector.causeChain(
                new IllegalStateException("outer", new java.io.IOException("inner")));

        assertEquals("java.lang.IllegalStateException: outer <- java.io.IOException: inner", chain);
    }
}
