// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.fixture.sparkuser;

import me.lucko.spark.api.Spark;
import me.lucko.spark.api.SparkProvider;
import org.bukkit.plugin.RegisteredServiceProvider;
import org.bukkit.plugin.java.JavaPlugin;

/** Declares {@code depend: [spark]} and reports what it can reach of the spark API. */
public final class SparkUserPlugin extends JavaPlugin {

    @Override
    public void onEnable() {
        RegisteredServiceProvider<Spark> registration =
                getServer().getServicesManager().getRegistration(Spark.class);
        Spark viaProvider = SparkProvider.get();
        boolean same = registration != null && registration.getProvider() == viaProvider;
        getLogger()
                .info(
                        "SPARKUSER service="
                                + (registration != null)
                                + " same="
                                + same
                                + " tps="
                                + (viaProvider.tps() != null)
                                + " spark="
                                + (getServer().getPluginManager().getPlugin("spark") != null));
    }
}
