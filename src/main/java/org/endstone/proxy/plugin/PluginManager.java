package org.endstone.proxy.plugin;

import org.cloudburstmc.protocol.bedrock.codec.BedrockCodec;
import org.endstone.proxy.config.ProxyConfig;
import org.endstone.proxy.frontend.FrontendAcceptor;
import org.endstone.proxy.frontend.FrontendDescriptor;
import org.endstone.proxy.frontend.FrontendOpenRequest;
import org.endstone.proxy.frontend.FrontendOpenResult;
import org.endstone.proxy.frontend.FrontendService;
import org.endstone.proxy.frontend.FrontendTransport;
import org.endstone.proxy.protocol.CanonicalProtocol;
import org.endstone.proxy.protocol.PacketTranslator;

import java.io.IOException;
import java.io.InputStream;
import java.net.URL;
import java.net.URLClassLoader;
import java.nio.file.DirectoryStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.IdentityHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Properties;
import java.util.Set;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.jar.JarFile;

/**
 * Finds, enables and shuts down the addons in {@code plugins/}.
 *
 * <p>An addon is any jar with an {@code endlink-plugin.properties} at its root naming a {@code name}
 * and a {@code main}. There is no registry, no versioning and no dependency resolution: drop the jar
 * in, it runs; take it out, it does not. That is the entire contract, and it is what makes
 * "{@code java -jar Endlink.jar} with an empty {@code plugins/}" a plain Bedrock proxy rather than a
 * proxy with its Java support switched off.</p>
 *
 * <p><b>Failures are contained.</b> A jar that cannot be read, an addon whose class will not load, or
 * one that throws while enabling is reported and skipped. Bedrock players must not lose their server
 * because an optional addon is broken, which is the same reason the bridge has always been
 * allowed to fail without taking the proxy with it.</p>
 */
public final class PluginManager {
    private static final String DESCRIPTOR = "endlink-plugin.properties";

    private final Path pluginsDirectory;
    private volatile ProxyConfig proxyConfig;
    private final List<LoadedPlugin> plugins = new ArrayList<>();
    private final List<ProtocolUpgrade> protocolUpgrades = new ArrayList<>();
    private final List<TrustedListenerSpec> trustedListeners = new ArrayList<>();
    private final List<NamedLoginCheck> loginChecks = new ArrayList<>();
    private final List<NamedAccountLinker> accountLinkers = new ArrayList<>();
    private final List<NamedJoinListener> joinListeners = new ArrayList<>();
    private final List<NamedPacketListener> packetListeners = new ArrayList<>();
    private final List<NamedPlayerListener> playerListeners = new ArrayList<>();
    private final List<NamedTrafficListener> trafficListeners = new ArrayList<>();
    private final List<NamedPingListener> pingListeners = new ArrayList<>();
    private final List<NamedCommand> commands = new ArrayList<>();
    private final Map<LoadedPlugin, ScopedPluginRuntime> pluginRuntimes = new IdentityHashMap<>();
    private PluginRuntime readyRuntime;
    private volatile org.endstone.proxy.protocol.ProtocolRegistry liveRegistry;
    private java.util.concurrent.ScheduledExecutorService leakChecks;

    public record ProtocolUpgrade(CanonicalProtocol older, CanonicalProtocol newer, PacketTranslator translator,
                                  String pluginName) {
    }

    public record NamedLoginCheck(String pluginName, LoginCheck check) {
    }

    public record NamedAccountLinker(String pluginName, AccountLinker linker) {
    }

    public record NamedJoinListener(String pluginName, PlayerJoinListener listener) {
    }

    public record NamedPacketListener(String pluginName, PacketListener listener) {
    }

    public record NamedPlayerListener(String pluginName, PlayerListener listener) {
    }

    public record NamedTrafficListener(String pluginName, TrafficListener listener) {
    }

    public record NamedPingListener(String pluginName, PingListener listener) {
    }

    public record NamedCommand(String pluginName, PluginCommand command) {
    }

    private record LoadedPlugin(String name, EndlinkPlugin plugin, URLClassLoader classLoader, Path jar) {
    }

    public void updateProxyConfig(ProxyConfig next) {
        this.proxyConfig = next;
    }

    public PluginManager(Path pluginsDirectory, ProxyConfig proxyConfig) {
        this.pluginsDirectory = pluginsDirectory;
        this.proxyConfig = proxyConfig;
    }

    public List<ProtocolUpgrade> protocolUpgrades() {
        return List.copyOf(protocolUpgrades);
    }

    /**
     * Hands the manager the live protocol registry, called once the listener has built it. From then
     * on, an addon's {@code addProtocolUpgrade} registers its edge in the running graph at once, and
     * unloading the addon removes it again - which is what makes protocol-contributing addons
     * hot-reloadable instead of restart-only.
     */
    public void attachLiveRegistry(org.endstone.proxy.protocol.ProtocolRegistry registry) {
        synchronized (this) {
            for (ProtocolUpgrade upgrade : protocolUpgrades) {
                registry.addEdge(upgrade.older().protocolVersion(), upgrade.newer().protocolVersion(),
                        upgrade.translator());
            }
        }
        this.liveRegistry = registry;
    }

    public synchronized List<NamedAccountLinker> accountLinkers() {
        return List.copyOf(accountLinkers);
    }

    public synchronized List<NamedLoginCheck> loginChecks() {
        return List.copyOf(loginChecks);
    }

    public synchronized List<NamedJoinListener> joinListeners() {
        return List.copyOf(joinListeners);
    }

    public synchronized List<NamedPacketListener> packetListeners() {
        return List.copyOf(packetListeners);
    }

    public synchronized List<NamedPlayerListener> playerListeners() {
        return List.copyOf(playerListeners);
    }

    public synchronized List<NamedPingListener> pingListeners() {
        return List.copyOf(pingListeners);
    }

    public synchronized List<NamedTrafficListener> trafficListeners() {
        return List.copyOf(trafficListeners);
    }

    public synchronized List<NamedCommand> commands() {
        return List.copyOf(commands);
    }

    public List<TrustedListenerSpec> trustedListeners() {
        return List.copyOf(trustedListeners);
    }

    /** Discovers and enables every addon. Contributions are collected but nothing is bound yet. */
    public synchronized void enableAll() {
        if (pluginsDirectory == null) {
            return;
        }
        // Create it even when there is nothing to load. An operator who has been told "drop the addon
        // in plugins/" should find the folder already there, exactly as they would on Paper or
        // Velocity — being asked to create it themselves invites creating it in the wrong place.
        if (!Files.isDirectory(pluginsDirectory)) {
            try {
                Files.createDirectories(pluginsDirectory);
            } catch (IOException exception) {
                System.out.printf("Could not create the plugins directory %s: %s. Addons will not load.%n",
                        pluginsDirectory, exception);
                return;
            }
        }
        List<Path> jars = new ArrayList<>();
        try (DirectoryStream<Path> entries = Files.newDirectoryStream(pluginsDirectory, "*.jar")) {
            entries.forEach(jars::add);
        } catch (IOException exception) {
            System.out.printf("Could not read the plugins directory %s: %s.%n", pluginsDirectory, exception);
            return;
        }
        jars.sort(Path::compareTo);

        for (Path jar : jars) {
            try {
                load(jar);
            } catch (Throwable throwable) {
                System.out.printf("Addon %s failed to load and was skipped: %s.%n", jar.getFileName(), throwable);
            }
        }
    }

    private LoadedPlugin load(Path jar) throws Exception {
        String name;
        String mainClass;
        try (JarFile jarFile = new JarFile(jar.toFile())) {
            var entry = jarFile.getEntry(DESCRIPTOR);
            if (entry == null) {
                // Not an addon. Someone's unrelated jar in the folder is not an error.
                return null;
            }
            Properties descriptor = new Properties();
            try (InputStream input = jarFile.getInputStream(entry)) {
                descriptor.load(input);
            }
            name = descriptor.getProperty("name", "").trim();
            mainClass = descriptor.getProperty("main", "").trim();
        }
        if (name.isEmpty() || mainClass.isEmpty()) {
            System.out.printf("Addon %s has an %s without both 'name' and 'main'; skipped.%n",
                    jar.getFileName(), DESCRIPTOR);
            return null;
        }
        if (find(name) != null) {
            System.out.printf("Addon %s from %s is already loaded; skipped.%n", name, jar.getFileName());
            return null;
        }

        // Parent is this classloader on purpose: an addon is written against the proxy's API and has
        // to see it. The proxy never sees the addon, which is the direction that matters.
        URLClassLoader classLoader = new URLClassLoader(
                name,
                new URL[]{jar.toUri().toURL()},
                PluginManager.class.getClassLoader()
        );
        Object instance = Class.forName(mainClass, true, classLoader).getDeclaredConstructor().newInstance();
        if (!(instance instanceof EndlinkPlugin plugin)) {
            classLoader.close();
            System.out.printf("Addon %s: %s does not implement EndlinkPlugin; skipped.%n", name, mainClass);
            return null;
        }

        Path dataFolder = pluginsDirectory.resolve(name);
        Files.createDirectories(dataFolder);
        int protocolUpgradeCount = protocolUpgrades.size();
        int trustedListenerCount = trustedListeners.size();
        int loginCheckCount = loginChecks.size();
        int accountLinkerCount = accountLinkers.size();
        int joinListenerCount = joinListeners.size();
        int packetListenerCount = packetListeners.size();
        int playerListenerCount = playerListeners.size();
        int trafficListenerCount = trafficListeners.size();
        int pingListenerCount = pingListeners.size();
        int commandCount = commands.size();
        try {
            plugin.onEnable(new Context(name, dataFolder));
        } catch (Throwable throwable) {
            protocolUpgrades.subList(protocolUpgradeCount, protocolUpgrades.size()).clear();
            trustedListeners.subList(trustedListenerCount, trustedListeners.size()).clear();
            loginChecks.subList(loginCheckCount, loginChecks.size()).clear();
            accountLinkers.subList(accountLinkerCount, accountLinkers.size()).clear();
            joinListeners.subList(joinListenerCount, joinListeners.size()).clear();
            packetListeners.subList(packetListenerCount, packetListeners.size()).clear();
            playerListeners.subList(playerListenerCount, playerListeners.size()).clear();
            trafficListeners.subList(trafficListenerCount, trafficListeners.size()).clear();
            pingListeners.subList(pingListenerCount, pingListeners.size()).clear();
            commands.subList(commandCount, commands.size()).clear();
            try {
                classLoader.close();
            } catch (IOException closeFailure) {
                throwable.addSuppressed(closeFailure);
            }
            if (throwable instanceof Exception exception) {
                throw exception;
            }
            if (throwable instanceof Error error) {
                throw error;
            }
            throw new IllegalStateException(throwable);
        }
        // Every addon is reloadable: protocol edges are swapped in the live registry (see
        // attachLiveRegistry), listeners and commands are removed on unload, and a frontend is
        // closed by runtime.close() and re-registered on the next enable. What a reload cannot do
        // is keep the addon's connected players - they are dropped with the old classloader - which
        // is inherent to reloading and is said in the reload result, not used to refuse it.
        LoadedPlugin loaded = new LoadedPlugin(name, plugin, classLoader, jar);
        plugins.add(loaded);
        System.out.printf("Enabled addon %s.%n", name);
        return loaded;
    }

    private LoadedPlugin find(String name) {
        for (LoadedPlugin loaded : plugins) {
            if (loaded.name().equalsIgnoreCase(name)) {
                return loaded;
            }
        }
        return null;
    }

    public synchronized List<String> describe() {
        List<String> lines = new ArrayList<>();
        for (LoadedPlugin loaded : plugins) {
            lines.add(loaded.name() + " (" + loaded.jar().getFileName() + ", reloadable)");
        }
        return lines;
    }

    public synchronized String unload(String name) {
        LoadedPlugin loaded = find(name);
        if (loaded == null) {
            return "No addon named " + name + " is loaded.";
        }
        ScopedPluginRuntime runtime = pluginRuntimes.remove(loaded);
        if (runtime != null) {
            runtime.close();
        }
        try {
            loaded.plugin().onDisable();
        } catch (Throwable throwable) {
            System.out.printf("Addon %s failed while disabling: %s.%n", loaded.name(), throwable);
        }
        String pluginName = loaded.name();
        loginChecks.removeIf(entry -> entry.pluginName().equals(pluginName));
        accountLinkers.removeIf(entry -> entry.pluginName().equals(pluginName));
        joinListeners.removeIf(entry -> entry.pluginName().equals(pluginName));
        packetListeners.removeIf(entry -> entry.pluginName().equals(pluginName));
        playerListeners.removeIf(entry -> entry.pluginName().equals(pluginName));
        trafficListeners.removeIf(entry -> entry.pluginName().equals(pluginName));
        pingListeners.removeIf(entry -> entry.pluginName().equals(pluginName));
        commands.removeIf(entry -> entry.pluginName().equals(pluginName));
        // The addon's protocol edges leave the live graph with it; a reloaded jar registers its own
        // again through addProtocolUpgrade.
        org.endstone.proxy.protocol.ProtocolRegistry registry = liveRegistry;
        for (ProtocolUpgrade upgrade : protocolUpgrades) {
            if (upgrade.pluginName().equals(loaded.name()) && registry != null) {
                registry.removeEdge(upgrade.older().protocolVersion(), upgrade.newer().protocolVersion(),
                        upgrade.translator());
            }
        }
        protocolUpgrades.removeIf(upgrade -> upgrade.pluginName().equals(loaded.name()));
        trustedListeners.removeIf(spec -> spec.getClass().getClassLoader() == loaded.classLoader());
        plugins.remove(loaded);
        PluginHooks.install(this);
        try {
            loaded.classLoader().close();
        } catch (IOException ignored) {
        }
        watchForLeak(pluginName, loaded.classLoader());
        System.out.printf("Disabled addon %s.%n", pluginName);
        return "Unloaded " + pluginName + ".";
    }

    public synchronized String loadFile(String fileName) {
        if (pluginsDirectory == null) {
            return "There is no plugins directory.";
        }
        if (fileName == null || fileName.isBlank() || fileName.contains("/") || fileName.contains("\\")
                || fileName.contains("..") || !fileName.toLowerCase(java.util.Locale.ROOT).endsWith(".jar")) {
            return "Give the file name of a .jar in plugins/, for example MyAddon.jar.";
        }
        Path jar = pluginsDirectory.resolve(fileName);
        if (!Files.isRegularFile(jar)) {
            return "There is no plugins/" + fileName + ".";
        }
        return enableAtRuntime(jar);
    }

    public synchronized String reload(String name) {
        LoadedPlugin loaded = find(name);
        if (loaded == null) {
            return "No addon named " + name + " is loaded.";
        }
        Path jar = loaded.jar();
        String unloaded = unload(loaded.name());
        if (!Files.isRegularFile(jar)) {
            return unloaded + " Its jar " + jar.getFileName() + " is gone, so nothing was loaded again.";
        }
        // Reloading drops the addon's connected players with the old classloader; everything it
        // registered - protocol edges, listeners, commands, its frontend - is swapped for the new
        // jar's, and sessions already in flight keep the translator they were bound with.
        return enableAtRuntime(jar) + " (players connected through " + name + " were disconnected)";
    }

    private String enableAtRuntime(Path jar) {
        LoadedPlugin loaded;
        try {
            loaded = load(jar);
        } catch (Throwable throwable) {
            PluginHooks.install(this);
            return "Could not load " + jar.getFileName() + ": " + throwable;
        }
        if (loaded == null) {
            return jar.getFileName() + " was not loaded (not an addon, or an addon with that name is already loaded).";
        }
        PluginHooks.install(this);
        if (readyRuntime != null) {
            ScopedPluginRuntime scopedRuntime = new ScopedPluginRuntime(readyRuntime, loaded.name());
            pluginRuntimes.put(loaded, scopedRuntime);
            try {
                loaded.plugin().onProxyReady(scopedRuntime);
            } catch (Throwable throwable) {
                System.out.printf("Addon %s failed to start: %s.%n", loaded.name(), throwable);
                unload(loaded.name());
                return "Loaded " + loaded.name() + " but it failed to start and was unloaded again: " + throwable;
            }
        }
        return "Loaded " + loaded.name() + " from " + jar.getFileName() + ".";
    }

    private void watchForLeak(String name, ClassLoader loader) {
        java.lang.ref.WeakReference<ClassLoader> reference = new java.lang.ref.WeakReference<>(loader);
        if (leakChecks == null) {
            leakChecks = java.util.concurrent.Executors.newSingleThreadScheduledExecutor(org.endstone.proxy.util.ProxyThreads.factory(runnable -> {
                Thread thread = new Thread(runnable, "endlink-addon-leak-check");
                thread.setDaemon(true);
                return thread;
            }));
        }
        leakChecks.schedule(() -> {
            if (reference.get() != null) {
                System.out.printf("Note: the old version of addon %s may still be in memory 5 minutes after unloading"
                        + " (a thread or reference it left behind). A proxy restart frees it.%n", name);
            }
        }, 5, java.util.concurrent.TimeUnit.MINUTES);
    }

    /** Tells every enabled addon that the listeners are up. */
    public void proxyReady() {
        for (LoadedPlugin loaded : plugins) {
            try {
                loaded.plugin().onProxyReady();
            } catch (Throwable throwable) {
                System.out.printf("Addon %s failed to start: %s.%n", loaded.name(), throwable);
            }
        }
    }

    /** Tells every enabled addon that listeners and direct runtime services are ready. */
    public synchronized void proxyReady(PluginRuntime runtime) {
        if (runtime == null) {
            throw new IllegalArgumentException("runtime cannot be null");
        }
        readyRuntime = runtime;
        for (LoadedPlugin loaded : plugins) {
            ScopedPluginRuntime previous = pluginRuntimes.remove(loaded);
            if (previous != null) {
                previous.close();
            }
            ScopedPluginRuntime scopedRuntime = null;
            try {
                scopedRuntime = new ScopedPluginRuntime(runtime, loaded.name());
                pluginRuntimes.put(loaded, scopedRuntime);
                loaded.plugin().onProxyReady(scopedRuntime);
            } catch (Throwable throwable) {
                if (scopedRuntime != null) {
                    pluginRuntimes.remove(loaded, scopedRuntime);
                    scopedRuntime.close();
                }
                System.out.printf("Addon %s failed to start: %s.%n", loaded.name(), throwable);
            }
        }
    }

    /** Disables addons in reverse enable order. Never throws. */
    public synchronized void disableAll() {
        for (int i = plugins.size() - 1; i >= 0; i--) {
            LoadedPlugin loaded = plugins.get(i);
            ScopedPluginRuntime runtime = pluginRuntimes.remove(loaded);
            if (runtime != null) {
                runtime.close();
            }
            try {
                loaded.plugin().onDisable();
            } catch (Throwable ignored) {
                // Shutting down; a misbehaving addon must not stop the rest from shutting down.
            }
            try {
                loaded.classLoader().close();
            } catch (IOException ignored) {
                // as above
            }
        }
        plugins.clear();
        pluginRuntimes.clear();
        PluginHooks.clear();
        if (leakChecks != null) {
            leakChecks.shutdownNow();
            leakChecks = null;
        }
    }

    public boolean isEmpty() {
        return plugins.isEmpty();
    }

    private final class Context implements PluginContext {
        private final String name;
        private final Path dataFolder;

        private Context(String name, Path dataFolder) {
            this.name = name;
            this.dataFolder = dataFolder;
        }

        @Override
        public Path dataFolder() {
            return dataFolder;
        }

        @Override
        public ProxyConfig proxyConfig() {
            return proxyConfig;
        }

        @Override
        public void info(String message) {
            System.out.printf("[%s] %s%n", name, message);
        }

        @Override
        public void addProtocolUpgrade(CanonicalProtocol older, CanonicalProtocol newer, PacketTranslator translator) {
            protocolUpgrades.add(new ProtocolUpgrade(older, newer, translator, name));
            // Once the proxy is up, the edge goes into the live graph at once so a hot-loaded or
            // reloaded addon's translation applies to the next join without a restart.
            org.endstone.proxy.protocol.ProtocolRegistry registry = liveRegistry;
            if (registry != null) {
                registry.addEdge(older.protocolVersion(), newer.protocolVersion(), translator);
            }
        }

        @Override
        public void addTrustedListener(TrustedListenerSpec spec) {
            trustedListeners.add(spec);
        }

        @Override
        public void addLoginCheck(LoginCheck check) {
            if (check == null) {
                throw new IllegalArgumentException("check cannot be null");
            }
            loginChecks.add(new NamedLoginCheck(name, check));
        }

        @Override
        public void addAccountLinker(AccountLinker linker) {
            if (linker == null) {
                throw new IllegalArgumentException("linker cannot be null");
            }
            accountLinkers.add(new NamedAccountLinker(name, linker));
        }

        @Override
        public void addJoinListener(PlayerJoinListener listener) {
            if (listener == null) {
                throw new IllegalArgumentException("listener cannot be null");
            }
            joinListeners.add(new NamedJoinListener(name, listener));
        }

        @Override
        public void addPacketListener(PacketListener listener) {
            if (listener == null) {
                throw new IllegalArgumentException("listener cannot be null");
            }
            packetListeners.add(new NamedPacketListener(name, listener));
        }

        @Override
        public void addPlayerListener(PlayerListener listener) {
            if (listener == null) {
                throw new IllegalArgumentException("listener cannot be null");
            }
            playerListeners.add(new NamedPlayerListener(name, listener));
        }

        @Override
        public void addPingListener(PingListener listener) {
            if (listener == null) {
                throw new IllegalArgumentException("listener cannot be null");
            }
            pingListeners.add(new NamedPingListener(name, listener));
        }

        @Override
        public void addTrafficListener(TrafficListener listener) {
            if (listener == null) {
                throw new IllegalArgumentException("listener cannot be null");
            }
            trafficListeners.add(new NamedTrafficListener(name, listener));
        }

        @Override
        public void addCommand(PluginCommand command) {
            if (command == null) {
                throw new IllegalArgumentException("command cannot be null");
            }
            boolean builtIn = org.endstone.proxy.command.ProxyCommands.defaults().stream()
                    .anyMatch(existing -> existing.name().equalsIgnoreCase(command.name()));
            boolean taken = commands.stream().anyMatch(existing -> existing.command().name().equals(command.name()));
            boolean consoleWord = List.of("help", "?", "stop", "end", "list", "say", "permission")
                    .contains(command.name());
            if (builtIn || taken || consoleWord) {
                throw new IllegalArgumentException("the command /" + command.name() + " already exists");
            }
            commands.add(new NamedCommand(name, command));
        }

        @Override
        public String name() {
            return name;
        }
    }

    /** Gives one addon ownership only of the frontend acceptors it registered. */
    private static final class ScopedPluginRuntime implements PluginRuntime, AutoCloseable {
        private final PluginRuntime delegate;
        private final ScopedFrontendService frontends;
        private final String pluginName;
        private java.util.concurrent.ScheduledExecutorService scheduler;
        private boolean closed;

        private ScopedPluginRuntime(PluginRuntime delegate, String pluginName) {
            this.delegate = delegate;
            this.pluginName = pluginName;
            this.frontends = new ScopedFrontendService(delegate.frontends());
        }

        @Override
        public FrontendService frontends() {
            return frontends;
        }

        @Override
        public java.util.Collection<ProxyPlayer> players() {
            return delegate.players();
        }

        @Override
        public java.util.Optional<ProxyPlayer> player(String name) {
            return delegate.player(name);
        }

        @Override
        public List<String> backends() {
            return delegate.backends();
        }

        @Override
        public void broadcast(String message) {
            delegate.broadcast(message);
        }

        @Override
        public Moderation moderation() {
            return delegate.moderation();
        }

        @Override
        public boolean kick(String name, String reason) {
            return delegate.kick(name, reason);
        }

        @Override
        public void setServerMaintenance(String backend, boolean enabled, String message) {
            delegate.setServerMaintenance(backend, enabled, message);
        }

        @Override
        public boolean isServerMaintenance(String backend) {
            return delegate.isServerMaintenance(backend);
        }

        @Override
        public synchronized java.util.concurrent.ScheduledExecutorService scheduler() {
            if (closed) {
                throw new IllegalStateException("the addon runtime is closed");
            }
            if (scheduler == null) {
                scheduler = java.util.concurrent.Executors.newSingleThreadScheduledExecutor(runnable -> {
                    Thread thread = new Thread(runnable, "endlink-addon-" + pluginName);
                    thread.setDaemon(true);
                    return thread;
                });
            }
            return scheduler;
        }

        @Override
        public void close() {
            synchronized (this) {
                closed = true;
                if (scheduler != null) {
                    scheduler.shutdownNow();
                    scheduler = null;
                }
            }
            frontends.close();
        }
    }

    private static final class ScopedFrontendService implements FrontendService, AutoCloseable {
        private final FrontendService delegate;
        private final Set<TrackedFrontendAcceptor> acceptors = new LinkedHashSet<>();
        private boolean closed;

        synchronized boolean hasAcceptors() {
            return !acceptors.isEmpty();
        }

        private ScopedFrontendService(FrontendService delegate) {
            if (delegate == null) {
                throw new IllegalArgumentException("frontend service cannot be null");
            }
            this.delegate = delegate;
        }

        @Override
        public synchronized FrontendAcceptor register(FrontendDescriptor descriptor) {
            if (closed) {
                throw new IllegalStateException("the addon runtime is closed");
            }
            TrackedFrontendAcceptor acceptor = new TrackedFrontendAcceptor(delegate.register(descriptor));
            acceptors.add(acceptor);
            return acceptor;
        }

        @Override
        public void close() {
            List<TrackedFrontendAcceptor> toClose;
            synchronized (this) {
                if (closed) {
                    return;
                }
                closed = true;
                toClose = List.copyOf(acceptors);
                acceptors.clear();
            }
            for (TrackedFrontendAcceptor acceptor : toClose) {
                try {
                    acceptor.close();
                } catch (Throwable throwable) {
                    System.err.printf("Could not close an addon-owned direct frontend: %s.%n", throwable);
                }
            }
        }
    }

    private static final class TrackedFrontendAcceptor implements FrontendAcceptor {
        private final FrontendAcceptor delegate;
        private final AtomicBoolean open = new AtomicBoolean(true);

        private TrackedFrontendAcceptor(FrontendAcceptor delegate) {
            if (delegate == null) {
                throw new IllegalStateException("frontend service returned a null acceptor");
            }
            this.delegate = delegate;
        }

        @Override
        public FrontendDescriptor descriptor() {
            return delegate.descriptor();
        }

        @Override
        public FrontendOpenResult open(FrontendOpenRequest request, FrontendTransport transport) {
            if (!open.get()) {
                return new FrontendOpenResult.Rejected(
                        FrontendOpenResult.RejectionCode.FRONTEND_CLOSED,
                        "Frontend is closed"
                );
            }
            return delegate.open(request, transport);
        }

        @Override
        public void close() {
            open.set(false);
            // Keep the wrapper tracked for the add-on's whole lifetime. A reentrant first close may
            // return before its own callback does; scope shutdown calls the idempotent delegate again
            // from outside that callback and therefore waits before closing the add-on classloader.
            delegate.close();
        }
    }

    /** Exposed so the listener can describe what it is about to bind. */
    public static BedrockCodec advertisedCodecOf(TrustedListenerSpec spec) {
        return spec.advertisedCodec();
    }
}
