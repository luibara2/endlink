package org.endstone.proxy.plugin;

import org.endstone.proxy.command.CommandSender;
import org.endstone.proxy.command.ProxyCommand;
import org.endstone.proxy.command.ProxyCommandRegistry;
import org.endstone.proxy.config.ProxyConfig;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Properties;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicReference;
import java.util.jar.JarEntry;
import java.util.jar.JarOutputStream;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** The addon API beyond protocol edges: packet and player listeners, commands and the scheduler. */
class PluginApiTest {

    @AfterEach
    void forgetAddons() {
        PluginHooks.clear();
    }

    @Test
    void listenersAndCommandsAreCollectedAndReachTheProxy() throws Exception {
        Path plugins = Files.createTempDirectory("endlink-plugins");
        writeAddonJar(plugins.resolve("Api.jar"), "Api", ApiPlugin.class);
        PluginManager manager = new PluginManager(plugins, ProxyConfig.from(new Properties()));
        manager.enableAll();

        assertEquals(1, manager.packetListeners().size());
        assertEquals(1, manager.playerListeners().size());
        assertEquals(1, manager.commands().size());
        assertEquals("Api", manager.commands().get(0).pluginName());

        PluginHooks.install(manager);
        assertTrue(PluginHooks.hasPacketListeners());
        assertTrue(PluginHooks.isPluginCommand("Hello"));
        assertTrue(ProxyCommandRegistry.defaults().commands().stream()
                .map(ProxyCommand::name)
                .anyMatch("hello"::equals), "addon commands are advertised like built-in ones");

        assertTrue(PluginHooks.runCommand(CommandSender.console(), "hello", "hello big world"));
        assertEquals(List.of("big", "world"), ApiPlugin.lastArguments.get());
        assertFalse(PluginHooks.runCommand(CommandSender.console(), "nope", "nope"));

        manager.disableAll();
        assertFalse(PluginHooks.hasPacketListeners(), "disabling the addons removes their hooks");
        assertFalse(PluginHooks.isPluginCommand("hello"));
    }

    @Test
    void anAddonTakingABuiltInCommandNameIsSkippedWithItsListeners() throws Exception {
        Path plugins = Files.createTempDirectory("endlink-plugins");
        writeAddonJar(plugins.resolve("Clash.jar"), "Clash", ClashingPlugin.class);
        PluginManager manager = new PluginManager(plugins, ProxyConfig.from(new Properties()));
        manager.enableAll();

        assertTrue(manager.isEmpty());
        assertTrue(manager.packetListeners().isEmpty(), "a failed enable rolls back what it registered");
        assertTrue(manager.commands().isEmpty());
    }

    @Test
    void theSchedulerRunsTasksAndStopsWithTheAddon() throws Exception {
        Path plugins = Files.createTempDirectory("endlink-plugins");
        writeAddonJar(plugins.resolve("Sched.jar"), "Sched", SchedulingPlugin.class);
        PluginManager manager = new PluginManager(plugins, ProxyConfig.from(new Properties()));
        manager.enableAll();
        manager.proxyReady(new PluginRuntime() {
            @Override
            public org.endstone.proxy.frontend.FrontendService frontends() {
                return descriptor -> null;
            }
        });

        assertTrue(SchedulingPlugin.ran.await(5, TimeUnit.SECONDS));
        ScheduledExecutorService scheduler = SchedulingPlugin.scheduler.get();
        manager.disableAll();
        assertTrue(scheduler.isShutdown());
    }

    @Test
    void anAddonCanBeUnloadedLoadedAndReloadedWhileRunning() throws Exception {
        Path plugins = Files.createTempDirectory("endlink-plugins");
        writeAddonJar(plugins.resolve("Api.jar"), "Api", ApiPlugin.class);
        PluginManager manager = new PluginManager(plugins, ProxyConfig.from(new Properties()));
        manager.enableAll();
        PluginHooks.install(manager);
        manager.proxyReady(new PluginRuntime() {
            @Override
            public org.endstone.proxy.frontend.FrontendService frontends() {
                return descriptor -> null;
            }
        });
        assertTrue(PluginHooks.isPluginCommand("hello"));
        assertTrue(manager.describe().get(0).contains("reloadable"));

        assertTrue(manager.unload("api").startsWith("Unloaded"));
        assertFalse(PluginHooks.isPluginCommand("hello"), "an unloaded addon's commands are gone");
        assertTrue(manager.packetListeners().isEmpty());
        assertTrue(ProxyCommandRegistry.defaults().find("hello").isEmpty());

        assertTrue(manager.loadFile("Api.jar").startsWith("Loaded Api"));
        assertTrue(PluginHooks.isPluginCommand("hello"));
        assertTrue(ProxyCommandRegistry.defaults().find("hello").isPresent(), "a loaded addon's command is routed at once");

        assertTrue(manager.reload("Api").startsWith("Loaded Api"));
        assertEquals(1, manager.commands().size(), "a reload does not leave the old registrations behind");
        assertEquals(1, manager.packetListeners().size());

        assertTrue(manager.loadFile("../evil.jar").startsWith("Give the file name"));
        assertTrue(manager.loadFile("Api.jar").contains("was not loaded"), "the same addon cannot be loaded twice");
        manager.disableAll();
    }

    @Test
    void anAddonWithAProtocolContributionReloadsAndSwapsItsEdgeLive() throws Exception {
        Path plugins = Files.createTempDirectory("endlink-plugins");
        writeAddonJar(plugins.resolve("Edge.jar"), "Edge", PluginManagerTest.ContributingPlugin.class);
        PluginManager manager = new PluginManager(plugins, ProxyConfig.from(new Properties()));
        manager.enableAll();
        org.endstone.proxy.protocol.ProtocolRegistry registry = org.endstone.proxy.protocol.ProtocolRegistry.createDefault();
        manager.attachLiveRegistry(registry);

        // The startup-registered edge is in the live graph now.
        assertTrue(registry.findPath(1001, 2168).isPresent(), "addon edge must be live after attach");

        String reloadResult = manager.reload("Edge");
        assertTrue(reloadResult.startsWith("Loaded Edge"), "reload returned: " + reloadResult);
        assertTrue(registry.findPath(1001, 2168).isPresent(), "reloading must re-register the addon's edge");
        assertTrue(manager.describe().get(0).contains("reloadable"));

        String unloadResult = manager.unload("Edge");
        assertTrue(unloadResult.startsWith("Unloaded"), "unload returned: " + unloadResult);
        assertTrue(registry.findPath(1001, 2168).isEmpty(), "unloading must remove the addon's edge from the live graph");
        manager.disableAll();
    }

    @Test
    void aCancelledPacketEventStaysCancelled() {
        PacketEvent event = new PacketEvent(null, null, "hub");
        assertFalse(event.isCancelled());
        event.cancel();
        assertTrue(event.isCancelled());
        assertEquals("hub", event.backend());
    }

    @Test
    void commandNamesMustBeOneWord() {
        assertThrows(IllegalArgumentException.class,
                () -> new PluginCommand("/afk", "x", false, (source, arguments) -> {
                }));
        assertThrows(IllegalArgumentException.class,
                () -> new PluginCommand("two words", "x", false, (source, arguments) -> {
                }));
        assertEquals("afk", new PluginCommand("AFK", null, false, (source, arguments) -> {
        }).name());
    }

    private static void writeAddonJar(Path jarPath, String name, Class<?> pluginClass) throws IOException {
        String classResource = pluginClass.getName().replace('.', '/') + ".class";
        try (JarOutputStream jar = new JarOutputStream(Files.newOutputStream(jarPath))) {
            jar.putNextEntry(new JarEntry("endlink-plugin.properties"));
            jar.write(("name=" + name + "\nmain=" + pluginClass.getName() + "\n").getBytes(StandardCharsets.UTF_8));
            jar.closeEntry();
            jar.putNextEntry(new JarEntry(classResource));
            try (InputStream input = pluginClass.getClassLoader().getResourceAsStream(classResource)) {
                if (input == null) {
                    throw new IOException("Could not read " + classResource);
                }
                input.transferTo(jar);
            }
            jar.closeEntry();
        }
    }

    public static final class ApiPlugin implements EndlinkPlugin {
        static final AtomicReference<List<String>> lastArguments = new AtomicReference<>();

        @Override
        public void onEnable(PluginContext context) {
            context.addPacketListener(new PacketListener() {
            });
            context.addPlayerListener(new PlayerListener() {
            });
            context.addCommand(new PluginCommand("hello", "Say hello", false,
                    (source, arguments) -> lastArguments.set(arguments)));
        }
    }

    public static final class ClashingPlugin implements EndlinkPlugin {
        @Override
        public void onEnable(PluginContext context) {
            context.addPacketListener(new PacketListener() {
            });
            context.addCommand(new PluginCommand("send", "Steals /send", false, (source, arguments) -> {
            }));
        }
    }

    public static final class SchedulingPlugin implements EndlinkPlugin {
        static final CountDownLatch ran = new CountDownLatch(1);
        static final AtomicReference<ScheduledExecutorService> scheduler = new AtomicReference<>();

        @Override
        public void onEnable(PluginContext context) {
        }

        @Override
        public void onProxyReady(PluginRuntime runtime) {
            scheduler.set(runtime.scheduler());
            runtime.scheduler().schedule(ran::countDown, 10, TimeUnit.MILLISECONDS);
        }
    }
}
