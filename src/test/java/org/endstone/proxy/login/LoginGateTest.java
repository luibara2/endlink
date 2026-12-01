package org.endstone.proxy.login;

import org.endstone.proxy.config.MaintenanceConfig;
import org.endstone.proxy.plugin.LoginAttempt;
import org.endstone.proxy.plugin.LoginDecision;
import org.endstone.proxy.plugin.PlayerJoin;
import org.endstone.proxy.plugin.PluginManager;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.Properties;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class LoginGateTest {
    private static LoginAttempt attempt(String name, String xuid) {
        return new LoginAttempt(name, xuid, "1.2.3.4:5", "1.26.60", false);
    }

    @Test
    void openGateLetsEveryoneIn() {
        assertTrue(LoginGate.open().refusal(attempt("Steve", "1")).isEmpty());
    }

    @Test
    void maintenanceRefusesEveryoneButAllowedAndAdmins() {
        MaintenanceConfig config = new MaintenanceConfig(true, "Closed for S5", Set.of("luibara2", "123"), true);
        LoginGate gate = new LoginGate(config, List.of(), (xuid, name) -> "Admin Guy".equalsIgnoreCase(name));

        assertEquals("Closed for S5", gate.refusal(attempt("Steve", "9")).orElseThrow());
        assertTrue(gate.refusal(attempt("LUIBARA2", "9")).isEmpty());
        assertTrue(gate.refusal(attempt("Someone", "123")).isEmpty());
        assertTrue(gate.refusal(attempt("Admin Guy", "7")).isEmpty());
    }

    @Test
    void adminsCanBeExcluded() {
        MaintenanceConfig config = new MaintenanceConfig(true, "x", Set.of(), false);
        LoginGate gate = new LoginGate(config, List.of(), (xuid, name) -> true);
        assertFalse(gate.refusal(attempt("Admin", "1")).isEmpty());
    }

    @Test
    void maintenanceCanBeToggledAtRuntime() {
        LoginGate gate = new LoginGate(MaintenanceConfig.disabled(), List.of(), null);
        assertTrue(gate.refusal(attempt("Steve", "1")).isEmpty());
        gate.setMaintenance(true);
        assertEquals(MaintenanceConfig.DEFAULT_MESSAGE, gate.refusal(attempt("Steve", "1")).orElseThrow());
        gate.setMaintenance(false);
        assertTrue(gate.refusal(attempt("Steve", "1")).isEmpty());
    }

    @Test
    void addonChecksRunInOrderAndAFailingCheckDoesNotLockAnyoneOut() {
        List<PluginManager.NamedLoginCheck> checks = List.of(
                new PluginManager.NamedLoginCheck("broken", a -> {
                    throw new IllegalStateException("boom");
                }),
                new PluginManager.NamedLoginCheck("names", a -> a.name().startsWith("bad")
                        ? LoginDecision.deny("No bad names")
                        : LoginDecision.allow())
        );
        LoginGate gate = new LoginGate(MaintenanceConfig.disabled(), checks, null);
        assertEquals("No bad names", gate.refusal(attempt("badguy", "1")).orElseThrow());
        assertTrue(gate.refusal(attempt("goodguy", "2")).isEmpty());
    }

    @Test
    void configReadsAllSettings() {
        Properties properties = new Properties();
        properties.setProperty("maintenance.enabled", "true");
        properties.setProperty("maintenance.message", "Line one\\nLine two");
        properties.setProperty("maintenance.allow", "luibara2, 2535459084817261");
        properties.setProperty("maintenance.allowAdmins", "false");
        MaintenanceConfig config = MaintenanceConfig.from(properties);
        assertTrue(config.enabled());
        assertEquals("Line one\nLine two", config.message());
        assertTrue(config.allows("", "Luibara2"));
        assertTrue(config.allows("2535459084817261", "x"));
        assertFalse(config.allowAdmins());
    }

    @Test
    void joinListenersGetClientDataOffTheCallerThreadAndAFailingOneDoesNotStopTheRest() throws Exception {
        List<String> seen = new CopyOnWriteArrayList<>();
        CountDownLatch done = new CountDownLatch(1);
        Thread caller = Thread.currentThread();
        List<PluginManager.NamedJoinListener> listeners = List.of(
                new PluginManager.NamedJoinListener("broken", j -> {
                    throw new IllegalStateException("boom");
                }),
                new PluginManager.NamedJoinListener("log", j -> {
                    if (Thread.currentThread() != caller) {
                        seen.add(j.name() + "|" + j.string("DeviceModel") + "|" + j.string("Missing"));
                    }
                    done.countDown();
                })
        );
        LoginGate gate = new LoginGate(MaintenanceConfig.disabled(), List.of(), null, listeners);
        gate.joined(new PlayerJoin("Steve", "1", UUID.randomUUID(), "1.2.3.4:5", "1.26.65", 2225, false,
                Map.of("DeviceModel", "Pixel 9", "DeviceOS", 1)));
        assertTrue(done.await(5, TimeUnit.SECONDS));
        assertEquals(List.of("Steve|Pixel 9|"), seen);
    }

    @Test
    void joinedWithoutListenersDoesNothing() {
        LoginGate.open().joined(new PlayerJoin("Steve", "1", UUID.randomUUID(), "", "", 0, false, null));
    }
}
