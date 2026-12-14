package org.endstone.proxy;

import org.endstone.proxy.config.ProxyConfig;
import org.endstone.proxy.listener.BedrockProxyListener;
import org.endstone.proxy.logging.ProxyLogFile;
import org.endstone.proxy.permission.ProxyPermissions;
import org.endstone.proxy.plugin.PluginManager;

import java.nio.file.Path;

/**
 * Endlink: a Velocity-style proxy for Minecraft Bedrock with Endstone/BDS backends.
 *
 * <p>Run it with nothing beside it and it is exactly that — a Bedrock proxy. Drop an addon into
 * {@code plugins/} and it gains whatever that addon adds; an addon adds whatever that addon provides. There is no flag for this and no setting in {@code config.properties}: the addon is either
 * there or it is not.</p>
 *
 * <p>Addons are enabled <em>before</em> the protocol registry is built and the listeners are bound,
 * because that is when they contribute what they need. See {@link PluginManager}.</p>
 */
public final class Endlink {
    private Endlink() {
    }

    public static void main(String[] args) throws Exception {
        Path configPath = args.length > 0 ? Path.of(args[0]) : Path.of("config.properties");
        ProxyLogFile.install(configPath);
        // First line after the log header, and before anything that can fail. A startup that dies on
        // a bad config still says which build died, which is the question a report starts from.
        System.out.printf("%s starting.%n", ProxyVersion.describe());
        ProxyConfig config = ProxyConfig.loadOrCreate(configPath);
        Path configDirectory = configPath.toAbsolutePath().getParent();
        // Runtime grants live beside the config they extend, so a deployment copies one directory.
        Path permissionsPath = configPath.toAbsolutePath().resolveSibling("permissions.properties");

        PluginManager pluginManager = new PluginManager(
                configDirectory == null ? Path.of("plugins") : configDirectory.resolve("plugins"),
                config
        );
        pluginManager.enableAll();
        org.endstone.proxy.plugin.PluginHooks.install(pluginManager);

        ProxyPermissions permissions = ProxyPermissions.load(config.permissions(), permissionsPath);
        BedrockProxyListener listener = new BedrockProxyListener(config, permissions, pluginManager);
        org.endstone.proxy.config.MaintenanceConfig maintenance =
                org.endstone.proxy.config.MaintenanceConfig.load(configPath);
        org.endstone.proxy.login.LoginGate loginGate =
                org.endstone.proxy.login.LoginGate.of(maintenance, pluginManager, permissions);
        listener.setLoginGate(loginGate);
        listener.setConfigPath(configPath);

        java.util.Properties raw = new java.util.Properties();
        try (java.io.Reader reader = java.nio.file.Files.newBufferedReader(configPath)) {
            raw.load(reader);
        } catch (java.io.IOException ignored) {
        }
        org.endstone.proxy.moderation.ProxyModeration moderation = new org.endstone.proxy.moderation.ProxyModeration(
                configPath.toAbsolutePath().resolveSibling("moderation.tsv"));
        if (raw.containsKey("moderation.mutedCommands")) {
            moderation.mutedCommands(new java.util.LinkedHashSet<>(org.endstone.proxy.config.ConfigValues
                    .commaList(raw.getProperty("moderation.mutedCommands"), "moderation.mutedCommands")));
        }
        org.endstone.proxy.moderation.ProxyModeration.install(moderation);
        org.endstone.proxy.maintenance.BackendMaintenance serverMaintenance =
                new org.endstone.proxy.maintenance.BackendMaintenance(
                        configPath.toAbsolutePath().resolveSibling("maintenance-servers.tsv"),
                        raw.getProperty("maintenance.serverMessage"));
        serverMaintenance.bypass(loginGate::mayJoinDuringMaintenance);
        org.endstone.proxy.maintenance.BackendMaintenance.install(serverMaintenance);
        if (!serverMaintenance.backends().isEmpty()) {
            System.out.println("Servers in maintenance: " + String.join(", ", serverMaintenance.backends()));
        }
        if (maintenance.enabled()) {
            System.out.println("Maintenance mode is ON: only maintenance.allow players and admins can join.");
        }

        Runtime.getRuntime().addShutdownHook(new Thread(listener::stop, "endlink-shutdown"));
        listener.start();
        listener.awaitShutdown();
    }
}
