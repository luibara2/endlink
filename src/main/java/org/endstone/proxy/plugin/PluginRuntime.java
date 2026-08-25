package org.endstone.proxy.plugin;

import org.endstone.proxy.frontend.FrontendService;

/** Services that become available only after Endlink has finished starting. */
public interface PluginRuntime {
    FrontendService frontends();
}
