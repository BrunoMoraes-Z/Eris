// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.plugin;

import dev.brms.eris.plugin.boundary.FailureBoundary;
import dev.brms.eris.plugin.descriptor.PluginDescriptor;
import dev.brms.eris.plugin.loader.PluginClassLoader;
import java.nio.file.Path;

/** A plugin the runtime knows about: descriptor, jar, boundary, class loader, instance, state. */
public final class LoadedPlugin {

    private final PluginDescriptor descriptor;
    private final Path jar;
    private final Path dataFolder;
    private final FailureBoundary boundary;
    private volatile PluginState state = PluginState.LOADED;
    private volatile String failure = "";
    private volatile PluginClassLoader classLoader;
    private volatile PluginInstance instance;

    LoadedPlugin(PluginDescriptor descriptor, Path jar, Path dataFolder, FailureBoundary boundary) {
        this.descriptor = descriptor;
        this.jar = jar;
        this.dataFolder = dataFolder;
        this.boundary = boundary;
    }

    public PluginDescriptor descriptor() {
        return descriptor;
    }

    public String name() {
        return descriptor.name();
    }

    public Path jar() {
        return jar;
    }

    public Path dataFolder() {
        return dataFolder;
    }

    /** Every call into this plugin goes through this boundary. */
    public FailureBoundary boundary() {
        return boundary;
    }

    public PluginState state() {
        return state;
    }

    /** Why the plugin failed, or an empty string. */
    public String failure() {
        return failure;
    }

    /** The class loader, or null before it is created and after the plugin is unloaded. */
    public PluginClassLoader classLoader() {
        return classLoader;
    }

    /** The binding's instance handle, or null before construction. */
    public PluginInstance instance() {
        return instance;
    }

    void state(PluginState state) {
        this.state = state;
    }

    void fail(String reason) {
        this.failure = reason;
        this.state = PluginState.FAILED;
    }

    void classLoader(PluginClassLoader classLoader) {
        this.classLoader = classLoader;
    }

    void instance(PluginInstance instance) {
        this.instance = instance;
    }
}
