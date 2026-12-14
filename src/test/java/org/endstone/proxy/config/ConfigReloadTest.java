package org.endstone.proxy.config;

import org.endstone.proxy.backend.BackendDirectory;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Properties;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class ConfigReloadTest {
    private static Properties network(String... names) {
        Properties properties = new Properties();
        properties.setProperty("backends", String.join(",", names));
        properties.setProperty("hubBackend", names[0]);
        properties.setProperty("backend.name", names[0]);
        int port = 19140;
        for (String name : names) {
            properties.setProperty("backend." + name + ".host", "127.0.0.1");
            properties.setProperty("backend." + name + ".port", Integer.toString(port++));
        }
        return properties;
    }

    @Test
    void takesBackendSettingsAndKeepsTheRest() {
        Properties before = network("hub", "old");
        before.setProperty("motd", "Before");
        Properties after = network("hub", "survival");
        after.setProperty("motd", "After");
        after.setProperty("backend.survival.adminOnly", "true");
        after.setProperty("switch.retryDelayMillis", "5");

        ProxyConfig running = ProxyConfig.from(before);
        ProxyConfig next = ProxyConfig.from(after);
        ProxyConfig applied = running.withBackendSettings(next);

        assertEquals(List.of("hub", "survival"), List.copyOf(applied.backends().keySet()));
        assertTrue(applied.permissions().isAdminBackend("survival"));
        assertEquals("Before", applied.motd());
        assertEquals(running.backendSwitch(), applied.backendSwitch());
        assertEquals(List.of("switch", "motd", "nethernet"), running.settingsNeedingRestart(next));
        assertEquals(List.of(), running.settingsNeedingRestart(ProxyConfig.from(before)));
    }

    @Test
    void directorySwapsItsBackendsAndRejectsABadSet() {
        ProxyConfig running = ProxyConfig.from(network("hub", "old"));
        BackendDirectory directory =
                new BackendDirectory(running.backends(), "hub", running.hubBackendName());

        ProxyConfig next = ProxyConfig.from(network("hub", "survival"));
        directory.replace(next.backends(), "hub", "hub");

        assertTrue(directory.find("survival").isPresent());
        assertTrue(directory.find("old").isEmpty());
        assertThrows(IllegalArgumentException.class,
                () -> directory.replace(next.backends(), "hub", "missing"));
        assertTrue(directory.find("survival").isPresent());
    }
}
