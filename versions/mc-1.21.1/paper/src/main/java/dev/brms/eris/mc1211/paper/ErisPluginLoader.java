// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.paper;

import java.io.File;
import java.util.Map;
import java.util.Set;
import java.util.regex.Pattern;
import org.bukkit.event.Event;
import org.bukkit.event.Listener;
import org.bukkit.plugin.InvalidDescriptionException;
import org.bukkit.plugin.InvalidPluginException;
import org.bukkit.plugin.Plugin;
import org.bukkit.plugin.PluginDescriptionFile;
import org.bukkit.plugin.PluginLoader;
import org.bukkit.plugin.RegisteredListener;
import org.bukkit.plugin.UnknownDependencyException;

/**
 * The service {@code JavaPlugin} looks up when it is initialised ({@code
 * JavaPlugin.DummyPluginLoaderImplHolder}). Eris loads plugins through {@code plugin-runtime}, so
 * every operation of this legacy interface is unsupported.
 */
@SuppressWarnings({"deprecation", "removal"})
public final class ErisPluginLoader implements PluginLoader {

    @Override
    public Plugin loadPlugin(File file) throws InvalidPluginException, UnknownDependencyException {
        throw Unsupported.method("PluginLoader#loadPlugin(File)");
    }

    @Override
    public PluginDescriptionFile getPluginDescription(File file)
            throws InvalidDescriptionException {
        throw Unsupported.method("PluginLoader#getPluginDescription(File)");
    }

    @Override
    public Pattern[] getPluginFileFilters() {
        return new Pattern[] {Pattern.compile("\\.jar$")};
    }

    @Override
    public Map<Class<? extends Event>, Set<RegisteredListener>> createRegisteredListeners(
            Listener listener, Plugin plugin) {
        throw Unsupported.method("PluginLoader#createRegisteredListeners(Listener, Plugin)");
    }

    @Override
    public void enablePlugin(Plugin plugin) {
        throw Unsupported.method("PluginLoader#enablePlugin(Plugin)");
    }

    @Override
    public void disablePlugin(Plugin plugin) {
        throw Unsupported.method("PluginLoader#disablePlugin(Plugin)");
    }
}
