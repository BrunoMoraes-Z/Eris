// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.paper;

import dev.brms.eris.plugin.descriptor.PluginDependency;
import dev.brms.eris.plugin.descriptor.PluginDescriptor;
import io.papermc.paper.plugin.configuration.PluginMeta;
import java.util.List;
import org.bukkit.permissions.Permission;
import org.bukkit.permissions.PermissionDefault;
import org.bukkit.plugin.PluginLoadOrder;

/** {@link PluginMeta} of a plugin described by {@code paper-plugin.yml}. */
final class ErisPluginMeta implements PluginMeta {

    private final PluginDescriptor descriptor;
    private volatile List<Permission> permissions;

    ErisPluginMeta(PluginDescriptor descriptor) {
        this.descriptor = descriptor;
    }

    @Override
    public String getName() {
        return descriptor.name();
    }

    @Override
    public String getMainClass() {
        return descriptor.main();
    }

    @Override
    public PluginLoadOrder getLoadOrder() {
        return PluginLoadOrder.valueOf(descriptor.loadStage().name());
    }

    @Override
    public String getVersion() {
        return descriptor.version();
    }

    @Override
    public String getLoggerPrefix() {
        return descriptor.prefix().isEmpty() ? null : descriptor.prefix();
    }

    @Override
    public List<String> getPluginDependencies() {
        return names(true);
    }

    @Override
    public List<String> getPluginSoftDependencies() {
        return names(false);
    }

    @Override
    public List<String> getLoadBeforePlugins() {
        return descriptor.dependencies().stream()
                .filter(d -> d.load() == dev.brms.eris.plugin.descriptor.LoadOrder.AFTER)
                .map(PluginDependency::name)
                .toList();
    }

    @Override
    public List<String> getProvidedPlugins() {
        return descriptor.provides();
    }

    @Override
    public List<String> getAuthors() {
        return descriptor.authors();
    }

    @Override
    public List<String> getContributors() {
        return List.of();
    }

    @Override
    public String getDescription() {
        return descriptor.description().isEmpty() ? null : descriptor.description();
    }

    @Override
    public String getWebsite() {
        return descriptor.website().isEmpty() ? null : descriptor.website();
    }

    @Override
    public List<Permission> getPermissions() {
        List<Permission> parsed = permissions;
        if (parsed == null) {
            parsed =
                    List.copyOf(
                            Permission.loadPermissions(
                                    descriptor.permissions(),
                                    "Permission node '%s' in paper-plugin.yml of "
                                            + descriptor.name()
                                            + " is invalid",
                                    getPermissionDefault()));
            permissions = parsed;
        }
        return parsed;
    }

    @Override
    public PermissionDefault getPermissionDefault() {
        PermissionDefault value = PermissionDefault.getByName(descriptor.permissionDefault());
        return value == null ? PermissionDefault.OP : value;
    }

    @Override
    public String getAPIVersion() {
        return descriptor.apiVersion().isEmpty() ? null : descriptor.apiVersion();
    }

    private List<String> names(boolean required) {
        return descriptor.dependencies().stream()
                .filter(d ->
                        d.required() == required
                                && d.load() != dev.brms.eris.plugin.descriptor.LoadOrder.AFTER)
                .map(PluginDependency::name)
                .toList();
    }
}
