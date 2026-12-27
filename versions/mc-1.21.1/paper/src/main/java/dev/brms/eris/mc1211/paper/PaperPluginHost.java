// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.paper;

import com.destroystokyo.paper.utils.PaperPluginLogger;
import dev.brms.eris.plugin.LoadedPlugin;
import dev.brms.eris.plugin.PluginHost;
import dev.brms.eris.plugin.PluginInstance;
import dev.brms.eris.plugin.descriptor.DescriptorFormat;
import dev.brms.eris.plugin.descriptor.PluginDependency;
import dev.brms.eris.plugin.descriptor.YamlTreeParser;
import dev.brms.eris.plugin.loader.PluginClassLoader;
import dev.brms.eris.plugin.loader.PluginClassTransformer;
import io.papermc.paper.plugin.configuration.PluginMeta;
import java.io.IOException;
import java.io.InputStream;
import java.lang.reflect.InvocationTargetException;
import java.util.List;
import java.util.Map;
import java.util.function.Function;
import java.util.logging.Logger;
import java.util.zip.ZipEntry;
import java.util.zip.ZipFile;
import org.bukkit.plugin.InvalidDescriptionException;
import org.bukkit.plugin.PluginDescriptionFile;
import org.bukkit.plugin.java.JavaPlugin;
import org.yaml.snakeyaml.LoaderOptions;
import org.yaml.snakeyaml.Yaml;
import org.yaml.snakeyaml.constructor.SafeConstructor;

/** Builds Paper plugin class loaders and instances for {@code plugin-runtime}. */
final class PaperPluginHost implements PluginHost {

    private final ErisServer server;
    private final System.Logger log;

    private final boolean legacyRewrite;

    private final boolean reflectionRemap;

    /** The Spigot remap stage (ADR-017); null when it does not apply. */
    private dev.brms.eris.plugin.remap.SpigotRemapStage remap;

    /** Whether a plugin holds the NMS grant (ADR-013); only a granted plugin gets the NMS shims. */
    private java.util.function.Predicate<String> nmsGranted = name -> false;

    /** Whether {@code nms-plugins} gave the grant, not the compatibility database or scan. */
    private java.util.function.Predicate<String> nmsForced = name -> true;

    void nmsForced(java.util.function.Predicate<String> forced) {
        this.nmsForced = forced;
    }

    void remapStage(dev.brms.eris.plugin.remap.SpigotRemapStage stage) {
        this.remap = stage;
    }

    /** The shims follow the grant alone: a Mojang-mapped plugin needs them without any remap. */
    void nmsGrants(java.util.function.Predicate<String> granted) {
        this.nmsGranted = granted;
    }

    /** Drops what the stage holds once every plugin has been prepared. */
    void releaseRemap() {
        if (remap != null) {
            remap.release();
        }
    }

    PaperPluginHost(
            ErisServer server, System.Logger log, boolean legacyRewrite, boolean reflectionRemap) {
        this.server = server;
        this.log = log;
        this.legacyRewrite = legacyRewrite;
        this.reflectionRemap = reflectionRemap;
    }

    @Override
    public YamlTreeParser yaml() {
        return yamlParser();
    }

    /** The descriptor parser, also used by the compatibility pass (ADR-036). */
    static YamlTreeParser yamlParser() {
        return in -> {
            Yaml yaml = new Yaml(new SafeConstructor(new LoaderOptions()));
            Object tree = yaml.load(in);
            if (tree instanceof Map<?, ?> map) {
                @SuppressWarnings("unchecked")
                Map<String, Object> typed = (Map<String, Object>) map;
                return typed;
            }
            throw new IOException("The descriptor root must be a mapping");
        };
    }

    @Override
    public PluginClassLoader createClassLoader(
            LoadedPlugin plugin, ClassLoader parent, Function<String, PluginClassLoader> registry)
            throws IOException {
        PluginDescriptionFile description;
        PluginMeta meta;
        if (plugin.descriptor().format() == DescriptorFormat.BUKKIT) {
            try (ZipFile zip = new ZipFile(plugin.jar().toFile())) {
                ZipEntry entry = zip.getEntry(DescriptorFormat.BUKKIT.fileName());
                try (InputStream in = zip.getInputStream(entry)) {
                    description = new PluginDescriptionFile(in);
                }
            } catch (InvalidDescriptionException e) {
                throw new IOException(e);
            }
            meta = description;
        } else {
            description =
                    new PluginDescriptionFile(
                            plugin.name(),
                            plugin.descriptor().version(),
                            plugin.descriptor().main());
            meta = new ErisPluginMeta(plugin.descriptor());
        }
        List<String> visible =
                plugin.descriptor().dependencies().stream()
                        .filter(PluginDependency::joinClasspath)
                        .map(PluginDependency::name)
                        .toList();
        Logger logger = PaperPluginLogger.getLogger(meta);
        // The plugin logger hangs off the root logger: route it to the server log like Paper does.
        String prefix = meta.getLoggerPrefix() == null ? meta.getName() : meta.getLoggerPrefix();
        JulBridge.install(logger, log, "[" + prefix + "] ");
        // ADR-017: a Spigot-mapped plugin that holds the NMS grant loads from its remapped copy.
        java.nio.file.Path jar =
                remap == null ? plugin.jar() : remap.prepare(plugin.name(), plugin.jar());
        return new PaperPluginClassLoader(
                server,
                description,
                meta,
                plugin.dataFolder(),
                jar,
                logger,
                parent,
                visible,
                registry,
                transformers(plugin.name(), description.getName(), jar));
    }

    /**
     * The transformers of one loader, with the edits of a granted WorldEdit (ADR-059 decision 6,
     * ADR-029 A6) last.
     */
    PluginClassTransformer transformers(
            String name, String descriptionName, java.nio.file.Path jar) {
        PluginClassTransformer base = shimmed(name, descriptionName, jar);
        if (!name.equals(WorldEditLazyStates.PLUGIN) || !nmsGranted.test(name)) {
            return base;
        }
        PluginClassTransformer lazy = WorldEditLazyStates.forPlugin(jar, nmsForced.test(name), log);
        // Before the lazy states, which may replace the adapter with an empty class.
        PluginClassTransformer regen = WorldEditRegen.forPlugin(jar, base, log);
        return (className, bytes) ->
                lazy.transform(
                        className, regen.transform(className, base.transform(className, bytes)));
    }

    /** The class transformers of one plugin's loader. */
    PluginClassTransformer transformers(String name, String descriptionName) {
        return shimmed(name, descriptionName, null);
    }

    private PluginClassTransformer shimmed(
            String name, String descriptionName, java.nio.file.Path jar) {
        return PluginTransformers.forPlugin(
                descriptionName, legacyRewrite, reflectionRemap, nmsGranted.test(name), jar, log);
    }

    /** Whether a remap stage exists. */
    boolean remapping() {
        return remap != null;
    }

    /**
     * Paper's loader class of the plugin ({@code loader:}, {@code paper-plugin-loader:}), run once
     * at load with the temporary loader over the plugin jar and the plugin layer as parent.
     */
    @Override
    public List<java.nio.file.Path> classpathLibraries(LoadedPlugin plugin) throws Exception {
        String loaderClass = plugin.descriptor().loader();
        if (loaderClass.isEmpty()) {
            return List.of();
        }
        PluginMeta meta;
        if (plugin.descriptor().format() == DescriptorFormat.BUKKIT) {
            try (ZipFile zip = new ZipFile(plugin.jar().toFile());
                    InputStream in =
                            zip.getInputStream(zip.getEntry(DescriptorFormat.BUKKIT.fileName()))) {
                meta = new PluginDescriptionFile(in);
            }
        } else {
            meta = new ErisPluginMeta(plugin.descriptor());
        }
        ClassLoader layer = plugin.classLoader().getParent();
        return PluginLoaderRunner.run(
                loaderClass,
                plugin.jar(),
                layer,
                PluginLoaderRunner.context(meta, plugin.dataFolder(), plugin.jar()));
    }

    @Override
    public PluginInstance instantiate(LoadedPlugin plugin) throws Exception {
        PaperPluginClassLoader loader = (PaperPluginClassLoader) plugin.classLoader();
        Class<?> main = loader.loadClass(plugin.descriptor().main());
        if (!JavaPlugin.class.isAssignableFrom(main)) {
            throw new IllegalStateException(
                    "main class " + main.getName() + " does not extend JavaPlugin");
        }
        try {
            JavaPlugin instance = (JavaPlugin) main.getDeclaredConstructor().newInstance();
            if (loader.getPlugin() != instance) {
                throw new IllegalStateException("Plugin was not initialised by its class loader");
            }
            // Declared permissions are known to the bridge from load time on, which is before the
            // NeoForge permission gather event (ADR-014).
            server.erisPluginManager()
                    .addPluginPermissions(instance, instance.getPluginMeta().getPermissions());
            return new PaperPluginInstance(server, plugin, instance);
        } catch (InvocationTargetException e) {
            throw e.getCause() instanceof Exception cause ? cause : e;
        }
    }
}
