// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.paper;

import dev.brms.eris.mc1211.paper.generated.UnsupportedUnsafeValues;
import java.util.function.BooleanSupplier;
import org.bukkit.plugin.java.JavaPlugin;

/** {@code UnsafeValues}: only what {@code JavaPlugin} needs while it is constructed. */
@SuppressWarnings({"rawtypes", "unchecked"})
final class ErisUnsafeValues extends UnsupportedUnsafeValues {

    @Override
    public io.papermc.paper.plugin.lifecycle.event.LifecycleEventManager
            createPluginLifecycleEventManager(
                    JavaPlugin plugin, BooleanSupplier registrationCheck) {
        return new ErisLifecycleEventManager();
    }
}
