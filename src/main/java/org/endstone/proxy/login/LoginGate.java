package org.endstone.proxy.login;

import org.endstone.proxy.config.MaintenanceConfig;
import org.endstone.proxy.permission.ProxyPermissions;
import org.endstone.proxy.plugin.AccountLogin;
import org.endstone.proxy.plugin.LinkedAccount;
import org.endstone.proxy.plugin.LoginAttempt;
import org.endstone.proxy.plugin.LoginDecision;
import org.endstone.proxy.plugin.PlayerJoin;
import org.endstone.proxy.plugin.PluginManager;

import java.util.List;
import java.util.Optional;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.RejectedExecutionException;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.function.BiPredicate;

public final class LoginGate {
    private static final LoginGate OPEN = new LoginGate(MaintenanceConfig.disabled(), List.of(), (xuid, name) -> false);

    private final MaintenanceConfig maintenance;
    private final AtomicBoolean maintenanceEnabled;
    private final java.util.function.Supplier<List<PluginManager.NamedLoginCheck>> checks;
    private final BiPredicate<String, String> isAdmin;
    private final java.util.function.Supplier<List<PluginManager.NamedJoinListener>> joinListeners;
    private volatile java.util.function.Supplier<List<PluginManager.NamedAccountLinker>> accountLinkers = List::of;
    private ExecutorService joinExecutor;

    public LoginGate(MaintenanceConfig maintenance, List<PluginManager.NamedLoginCheck> checks, BiPredicate<String, String> isAdmin) {
        this(maintenance, checks, isAdmin, List.of());
    }

    public LoginGate(
            MaintenanceConfig maintenance,
            List<PluginManager.NamedLoginCheck> checks,
            BiPredicate<String, String> isAdmin,
            List<PluginManager.NamedJoinListener> joinListeners
    ) {
        this(maintenance, fixed(checks), isAdmin, fixed(joinListeners), true);
    }

    private LoginGate(
            MaintenanceConfig maintenance,
            java.util.function.Supplier<List<PluginManager.NamedLoginCheck>> checks,
            BiPredicate<String, String> isAdmin,
            java.util.function.Supplier<List<PluginManager.NamedJoinListener>> joinListeners,
            boolean ignored
    ) {
        this.joinListeners = joinListeners;
        this.maintenance = maintenance == null ? MaintenanceConfig.disabled() : maintenance;
        this.maintenanceEnabled = new AtomicBoolean(this.maintenance.enabled());
        this.checks = checks;
        this.isAdmin = isAdmin == null ? (xuid, name) -> false : isAdmin;
    }

    private static <T> java.util.function.Supplier<List<T>> fixed(List<T> list) {
        List<T> copy = list == null ? List.of() : List.copyOf(list);
        return () -> copy;
    }

    private synchronized ExecutorService joinExecutor() {
        if (joinExecutor == null) {
            joinExecutor = Executors.newSingleThreadExecutor(org.endstone.proxy.util.ProxyThreads.factory(runnable -> {
                Thread thread = new Thread(runnable, "endlink-addon-joins");
                thread.setDaemon(true);
                return thread;
            }));
        }
        return joinExecutor;
    }

    public static LoginGate open() {
        return OPEN;
    }

    public static LoginGate of(MaintenanceConfig maintenance, PluginManager plugins, ProxyPermissions permissions) {
        if (plugins == null) {
            return new LoginGate(maintenance, List.of(), permissions == null ? null : permissions::isAdmin, List.of());
        }
        LoginGate gate = new LoginGate(
                maintenance,
                plugins::loginChecks,
                permissions == null ? null : permissions::isAdmin,
                plugins::joinListeners,
                true
        );
        gate.accountLinkers = plugins::accountLinkers;
        return gate;
    }

    public LoginGate linkingWith(List<PluginManager.NamedAccountLinker> linkers) {
        accountLinkers = fixed(linkers);
        return this;
    }

    public Optional<LinkedAccount> linkedAccount(AccountLogin login) {
        for (PluginManager.NamedAccountLinker named : accountLinkers.get()) {
            Optional<LinkedAccount> linked;
            try {
                linked = named.linker().linkedTo(login);
            } catch (Exception | LinkageError exception) {
                throw new IllegalStateException(
                        named.pluginName() + " could not look up the linked account of " + login.name(), exception);
            }
            if (linked != null && linked.isPresent()) {
                return linked;
            }
        }
        return Optional.empty();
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

    public void joined(PlayerJoin join) {
        if (join == null) {
            return;
        }
        List<PluginManager.NamedJoinListener> listeners = joinListeners.get();
        if (listeners.isEmpty()) {
            return;
        }
        try {
            joinExecutor().execute(() -> {
                for (PluginManager.NamedJoinListener named : listeners) {
                    try {
                        named.listener().joined(join);
                    } catch (Exception | LinkageError exception) {
                        System.out.printf("[%s] join listener failed for %s: %s%n",
                                named.pluginName(), join.name(), exception);
                    }
                }
            });
        } catch (RejectedExecutionException ignored) {
        }
    }

    public Optional<String> refusal(LoginAttempt attempt) {
        Optional<org.endstone.proxy.plugin.Moderation.Entry> ban =
                org.endstone.proxy.moderation.ProxyModeration.current().banOf(attempt.xuid(), attempt.name());
        if (ban.isPresent()) {
            System.out.printf("Refused banned player %s (%s).%n", attempt.name(), attempt.xuid());
            return Optional.of(ban.get().describe(System.currentTimeMillis()));
        }
        if (maintenanceEnabled.get() && !mayJoinDuringMaintenance(attempt.xuid(), attempt.name())) {
            return Optional.of(maintenance.message());
        }
        for (PluginManager.NamedLoginCheck named : checks.get()) {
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
