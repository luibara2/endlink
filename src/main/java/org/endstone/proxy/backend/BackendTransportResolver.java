package org.endstone.proxy.backend;

import org.endstone.proxy.config.BackendConfig;
import org.endstone.proxy.config.BackendTransport;

import java.net.InetSocketAddress;
import java.util.Locale;
import java.util.Map;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.Predicate;

final class BackendTransportResolver {
    private final Predicate<InetSocketAddress> rakNetAnswers;
    private final Predicate<InetSocketAddress> netherNetAnswers;
    private final Map<String, BackendTransport> detected = new ConcurrentHashMap<>();

    BackendTransportResolver(Predicate<InetSocketAddress> rakNetAnswers, Predicate<InetSocketAddress> netherNetAnswers) {
        this.rakNetAnswers = rakNetAnswers;
        this.netherNetAnswers = netherNetAnswers;
    }

    BackendTransport resolve(BackendConfig backend) {
        if (backend.transport() != BackendTransport.AUTO) {
            return backend.transport();
        }
        String key = key(backend);
        BackendTransport known = detected.get(key);
        if (known != null) {
            return known;
        }
        BackendTransport found = detect(backend.address());
        if (found == null) {
            System.out.printf(
                    "Backend %s at %s answered neither a RakNet ping nor a NetherNet probe; trying RakNet.%n",
                    backend.name(),
                    backend.address()
            );
            return BackendTransport.RAKNET;
        }
        detected.put(key, found);
        System.out.printf("Backend %s at %s serves %s; using it (transport=auto).%n",
                backend.name(), backend.address(), found.configName());
        return found;
    }

    void forget(BackendConfig backend) {
        if (backend.transport() == BackendTransport.AUTO) {
            detected.remove(key(backend));
        }
    }

    private BackendTransport detect(InetSocketAddress address) {
        CompletableFuture<Boolean> rakNet = CompletableFuture.supplyAsync(() -> rakNetAnswers.test(address));
        CompletableFuture<Boolean> netherNet = CompletableFuture.supplyAsync(() -> netherNetAnswers.test(address));
        if (Boolean.TRUE.equals(rakNet.exceptionally(error -> false).join())) {
            netherNet.cancel(true);
            return BackendTransport.RAKNET;
        }
        if (Boolean.TRUE.equals(netherNet.exceptionally(error -> false).join())) {
            return BackendTransport.NETHERNET;
        }
        return null;
    }

    void forgetAll() {
        detected.clear();
    }

    private static String key(BackendConfig backend) {
        return backend.name().toLowerCase(Locale.ROOT);
    }
}
