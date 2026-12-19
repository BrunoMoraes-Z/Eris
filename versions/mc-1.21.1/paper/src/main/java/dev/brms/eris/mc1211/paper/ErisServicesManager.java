// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.paper;

import dev.brms.eris.bridge.PermissionProvider;
import org.bukkit.plugin.Plugin;
import org.bukkit.plugin.ServicePriority;
import org.bukkit.plugin.SimpleServicesManager;

/**
 * The API's {@link SimpleServicesManager} (the full {@code ServicesManager}, including {@code
 * ServiceRegisterEvent} and {@code ServiceUnregisterEvent}), plus one hook: a registered {@link
 * PermissionProvider} joins the permission bridge as a PLUGIN provider (ADR-014), and leaves it
 * when unregistered.
 */
final class ErisServicesManager extends SimpleServicesManager {

    private final ErisServer server;

    ErisServicesManager(ErisServer server) {
        this.server = server;
    }

    @Override
    public <T> void register(
            Class<T> service, T provider, Plugin plugin, ServicePriority priority) {
        super.register(service, provider, plugin, priority);
        changed(service);
    }

    @Override
    public void unregisterAll(Plugin plugin) {
        super.unregisterAll(plugin);
        server.permissions().servicesChanged();
    }

    @Override
    public void unregister(Class<?> service, Object provider) {
        super.unregister(service, provider);
        changed(service);
    }

    @Override
    public void unregister(Object provider) {
        super.unregister(provider);
        server.permissions().servicesChanged();
    }

    private void changed(Class<?> service) {
        if (service == PermissionProvider.class) {
            server.permissions().servicesChanged();
        }
    }
}
