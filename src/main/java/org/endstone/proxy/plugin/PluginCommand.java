package org.endstone.proxy.plugin;

import java.util.List;
import java.util.Locale;

/**
 * A command an addon adds to the proxy. Players see it in autocomplete with an optional free-text
 * argument; it also works from the console and with the {@code commands.qualifier} prefix (by
 * default {@code /proxy:name}), exactly like the built-in commands.
 *
 * @param adminOnly when true, only proxy administrators and the console may run it
 */
public record PluginCommand(String name, String description, boolean adminOnly, Handler handler) {

    @FunctionalInterface
    public interface Handler {
        /** {@code arguments} are the words after the command name. */
        void execute(CommandSource source, List<String> arguments) throws Exception;
    }

    public PluginCommand {
        if (name == null || name.isBlank() || name.startsWith("/") || name.contains(" ")) {
            throw new IllegalArgumentException("command name must be one word without a slash");
        }
        if (handler == null) {
            throw new IllegalArgumentException("handler cannot be null");
        }
        name = name.toLowerCase(Locale.ROOT);
        description = description == null || description.isBlank() ? name : description;
    }
}
