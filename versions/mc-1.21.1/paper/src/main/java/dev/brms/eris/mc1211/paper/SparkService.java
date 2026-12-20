// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.paper;

import me.lucko.spark.api.Spark;
import me.lucko.spark.api.SparkProvider;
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

    SparkService(ServicesManager services, System.Logger log) {
        this.services = services;
        this.log = log;
    }

    /** Registers the instance; a spark that is not up yet is logged and skipped, never fatal. */
    void register() {
        try {
            Spark spark = SparkProvider.get();
            // No plugin owns the service: spark is not a plugin here (as on Paper).
            services.register(Spark.class, spark, null, ServicePriority.Normal);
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
