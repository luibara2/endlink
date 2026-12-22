package org.endstone.proxy.util;

import org.junit.jupiter.api.Test;

import java.net.URL;
import java.net.URLClassLoader;

import static org.junit.jupiter.api.Assertions.assertSame;

final class ProxyThreadsTest {
    @Test
    void aSharedThreadDoesNotKeepTheClassLoaderOfWhoeverStartedIt() throws Exception {
        ClassLoader before = Thread.currentThread().getContextClassLoader();
        try (URLClassLoader addon = new URLClassLoader(new URL[0], before)) {
            Thread.currentThread().setContextClassLoader(addon);
            Thread thread = ProxyThreads.factory(Thread::new).newThread(() -> { });
            assertSame(ProxyThreads.class.getClassLoader(), thread.getContextClassLoader());
            assertSame(addon, Thread.currentThread().getContextClassLoader());
        } finally {
            Thread.currentThread().setContextClassLoader(before);
        }
    }
}
