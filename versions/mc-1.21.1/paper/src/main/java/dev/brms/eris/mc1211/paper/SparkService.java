// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.paper;

import java.lang.reflect.Proxy;
import me.lucko.spark.api.Spark;
import me.lucko.spark.api.SparkProvider;
import org.bukkit.plugin.Plugin;
import org.bukkit.plugin.ServicePriority;
import org.bukkit.plugin.ServicesManager;

/**
 * Publishes the spark API in the {@link ServicesManager} when the server has a spark mod (ADR-021),
 * as the spark Bukkit plugin does ({@code BukkitSparkPlugin.registerApi}), so a plugin that
 * declares {@code depend: [spark]} finds it with {@code getServicesManager().load(Spark.class)}.
 *
 * <p>{@code me.lucko.spark.api.*} comes from the game layer through the plugin-layer gate, so
 * {@link SparkProvider} here is the class the spark mod registered its instance in. Nothing in this
 * class runs unless the platform reported spark as built in.
 */
final class SparkService {

    private final ServicesManager services;
    private final System.Logger log;
    private Spark registered;

    /**
     * The owner the services manager needs: {@code unregisterAll(plugin)} of any other plugin
     * compares against every registration's plugin, so it can never be null. spark is not a plugin
     * here (as on Paper), so this is a stand-in that answers what code walking the registrations
     * asks of a provider's plugin: its name, description and meta, logger, server, data folder and
     * state. Everything else returns null or zero.
     */
    private static final org.bukkit.plugin.PluginDescriptionFile DESCRIPTION =
            new org.bukkit.plugin.PluginDescriptionFile(
                    "spark", "built-in", "me.lucko.spark.bukkit.BukkitSparkPlugin");

    private static final java.util.logging.Logger LOGGER =
            java.util.logging.Logger.getLogger("spark");

    private static final Plugin OWNER =
            (Plugin)
                    Proxy.newProxyInstance(
                            Plugin.class.getClassLoader(),
                            new Class<?>[] {Plugin.class},
                            (proxy, method, args) ->
                                    switch (method.getName()) {
                                        case "getName" -> "spark";
                                        case "getDescription", "getPluginMeta" -> DESCRIPTION;
                                        case "getLogger" -> LOGGER;
                                        case "getServer" -> org.bukkit.Bukkit.getServer();
                                        case "getDataFolder" -> new java.io.File("config", "spark");
                                        case "isNaggable" -> Boolean.FALSE;
                                        case "isEnabled" -> Boolean.TRUE;
                                        case "equals" -> proxy == args[0];
                                        case "hashCode" -> System.identityHashCode(proxy);
                                        case "toString" -> "spark (built in)";
                                        default -> defaultValue(method.getReturnType());
                                    });

    private static Object defaultValue(Class<?> type) {
        if (type == boolean.class) {
            return Boolean.FALSE;
        } else if (type == int.class) {
            return 0;
        } else if (type == long.class) {
            return 0L;
        } else if (type == double.class) {
            return 0D;
        }
        return null;
    }

    SparkService(ServicesManager services, System.Logger log) {
        this.services = services;
        this.log = log;
    }

    /** Registers the instance; a spark that is not up yet is logged and skipped, never fatal. */
    void register() {
        try {
            Spark spark = SparkProvider.get();
            services.register(Spark.class, spark, OWNER, ServicePriority.Normal);
            registered = spark;
        } catch (IllegalStateException | LinkageError e) {
            log.log(System.Logger.Level.WARNING, "The spark API is not available to plugins: " + e);
        }
    }

    void unregister() {
        Spark spark = registered;
        registered = null;
        if (spark != null) {
            services.unregister(Spark.class, spark);
        }
    }
}
