package org.endstone.proxy.plugin;

/** Changes what a server-list ping sees. See {@link PingEvent}. */
@FunctionalInterface
public interface PingListener {
    void onPing(PingEvent event);
}
