package org.endstone.proxy.util;

import io.netty.util.concurrent.DefaultThreadFactory;

import java.security.AccessController;
import java.security.PrivilegedAction;
import java.util.concurrent.ThreadFactory;

public final class ProxyThreads {
    private ProxyThreads() {
    }

    public static ThreadFactory factory(ThreadFactory delegate) {
        return runnable -> create(() -> delegate.newThread(runnable));
    }

    public static ThreadFactory netty(String poolName) {
        return factory(new DefaultThreadFactory(poolName));
    }

    @SuppressWarnings("removal")
    private static Thread create(PrivilegedAction<Thread> action) {
        Thread caller = Thread.currentThread();
        ClassLoader inherited = caller.getContextClassLoader();
        caller.setContextClassLoader(ProxyThreads.class.getClassLoader());
        try {
            return AccessController.doPrivileged(action);
        } finally {
            caller.setContextClassLoader(inherited);
        }
    }
}
