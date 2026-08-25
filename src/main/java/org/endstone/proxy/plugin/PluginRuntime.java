package org.endstone.proxy.plugin;

import org.endstone.proxy.frontend.FrontendService;

/**
 * Services that become available only after Endlink has finished starting.
 *
 * <p>A runtime is scoped to one addon. Endlink closes everything registered through it if startup
 * fails and before that addon's classloader is closed.</p>
 */
public interface PluginRuntime {
    FrontendService frontends();
}
