package org.endstone.proxy.login;

import org.endstone.proxy.config.MaintenanceConfig;
import org.endstone.proxy.permission.ProxyPermissions;
import org.endstone.proxy.plugin.LoginAttempt;
import org.endstone.proxy.plugin.LoginDecision;
import org.endstone.proxy.plugin.PluginManager;

import java.util.List;
import java.util.Optional;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.function.BiPredicate;

public final class LoginGate {
    private static final LoginGate OPEN = new LoginGate(MaintenanceConfig.disabled(), List.of(), (xuid, name) -> false);

    private final MaintenanceConfig maintenance;
    private final AtomicBoolean maintenanceEnabled;
    private final List<PluginManager.NamedLoginCheck> checks;
    private final BiPredicate<String, String> isAdmin;

    public LoginGate(MaintenanceConfig maintenance, List<PluginManager.NamedLoginCheck> checks, BiPredicate<String, String> isAdmin) {
        this.maintenance = maintenance == null ? MaintenanceConfig.disabled() : maintenance;
        this.maintenanceEnabled = new AtomicBoolean(this.maintenance.enabled());
        this.checks = checks == null ? List.of() : List.copyOf(checks);
        this.isAdmin = isAdmin == null ? (xuid, name) -> false : isAdmin;
    }

    public static LoginGate open() {
        return OPEN;
    }

    public static LoginGate of(MaintenanceConfig maintenance, PluginManager plugins, ProxyPermissions permissions) {
        return new LoginGate(
                maintenance,
                plugins == null ? List.of() : plugins.loginChecks(),
                permissions == null ? null : permissions::isAdmin
        );
    }

    public boolean maintenanceEnabled() {
        return maintenanceEnabled.get();
    }

    public void setMaintenance(boolean enabled) {
        maintenanceEnabled.set(enabled);
    }

    public String maintenanceMessage() {
        return maintenance.message();
    }

    public boolean mayJoinDuringMaintenance(String xuid, String name) {
        if (maintenance.allows(xuid, name)) {
            return true;
        }
        return maintenance.allowAdmins() && isAdmin.test(xuid, name);
    }

    public Optional<String> refusal(LoginAttempt attempt) {
        if (maintenanceEnabled.get() && !mayJoinDuringMaintenance(attempt.xuid(), attempt.name())) {
            return Optional.of(maintenance.message());
        }
        for (PluginManager.NamedLoginCheck named : checks) {
            LoginDecision decision;
            try {
                decision = named.check().check(attempt);
            } catch (Exception | LinkageError exception) {
                System.out.printf("[%s] login check failed for %s, letting them in: %s%n",
                        named.pluginName(), attempt.name(), exception);
                continue;
            }
            if (decision != null && !decision.allowed()) {
                return Optional.of(decision.message());
            }
        }
        return Optional.empty();
    }
}
