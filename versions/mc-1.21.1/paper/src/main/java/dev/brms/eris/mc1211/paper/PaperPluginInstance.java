// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.paper;

import dev.brms.eris.bridge.CommandCompletionRequest;
import dev.brms.eris.bridge.CommandHandler;
import dev.brms.eris.bridge.CommandSenderBridge;
import dev.brms.eris.bridge.Subscription;
import dev.brms.eris.plugin.LoadedPlugin;
import dev.brms.eris.plugin.PluginInstance;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import org.bukkit.command.Command;
import org.bukkit.command.PluginCommandYamlParser;
import org.bukkit.event.server.PluginDisableEvent;
import org.bukkit.event.server.PluginEnableEvent;
import org.bukkit.plugin.java.JavaPlugin;

/**
 * Drives one {@link JavaPlugin}: {@code onLoad}, command registration plus {@code onEnable}, and
 * {@code onDisable} plus command removal. Mirrors {@code PaperPluginInstanceManager.enablePlugin}:
 * commands from {@code plugin.yml} are registered before {@code setEnabled(true)}.
 */
final class PaperPluginInstance implements PluginInstance {

    private final ErisServer server;
    private final LoadedPlugin loaded;
    private final JavaPlugin plugin;
    private final List<Command> commands = new ArrayList<>();
    private final List<Subscription> bridgeCommands = new ArrayList<>();

    PaperPluginInstance(ErisServer server, LoadedPlugin loaded, JavaPlugin plugin) {
        this.server = server;
        this.loaded = loaded;
        this.plugin = plugin;
    }

    JavaPlugin plugin() {
        return plugin;
    }

    @Override
    public void load() {
        // Bukkit registers the commands of plugin.yml when the plugin is loaded, before onLoad: the
        // platform registers the permission nodes of commands before the worlds exist, and enables
        // the plugin once they do (PluginBinding#enable).
        registerCommands();
        // Paper's PluginInstanceManager logs this line, under the plugin's own logger prefix.
        plugin.getLogger().info("Loading server plugin " + plugin.getPluginMeta().getDisplayName());
        plugin.onLoad();
    }

    @Override
    public void enable() {
        // The line JavaPluginLoader#enablePlugin logs, which scripts and admins look for.
        plugin.getLogger().info("Enabling " + plugin.getPluginMeta().getDisplayName());
        try {
            plugin.setEnabled(true);
        } catch (Throwable t) {
            server.erisPluginManager().exceptions().enableFailed(plugin, "enabling", t);
            throw t;
        }
        // JavaPluginLoader fires the event after onEnable returned; a listener failure must not
        // undo an enabled plugin.
        if (plugin.isEnabled()) {
            EssentialsKitNbt.afterEnable(server, plugin);
            fire(new PluginEnableEvent(plugin));
        }
    }

    @Override
    public void discard() {
        try {
            unregisterCommands();
        } finally {
            server.releasePlugin(plugin);
        }
    }

    @Override
    public void disable() {
        try {
            if (plugin.isEnabled()) {
                // Before onDisable, as in JavaPluginLoader#disablePlugin.
                fire(new PluginDisableEvent(plugin));
                try {
                    plugin.setEnabled(false);
                } catch (Throwable t) {
                    server.erisPluginManager().exceptions().enableFailed(plugin, "disabling", t);
                    throw t;
                }
            }
        } finally {
            try {
                unregisterCommands();
            } finally {
                server.releasePlugin(plugin);
            }
        }
    }

    private void fire(org.bukkit.event.server.PluginEvent event) {
        ErisPluginManager manager = server.erisPluginManager();
        if (manager.hasListeners(event.getClass())) {
            try {
                manager.callEvent(event);
            } catch (RuntimeException e) {
                server.getLogger()
                        .log(
                                java.util.logging.Level.SEVERE,
                                "Could not pass " + event.getEventName(),
                                e);
            }
        }
    }

    private void registerCommands() {
        // Only plugin.yml declares commands; paper-plugin.yml plugins register them in code.
        if (loaded.descriptor().format()
                != dev.brms.eris.plugin.descriptor.DescriptorFormat.BUKKIT) {
            return;
        }
        List<Command> parsed = PluginCommandYamlParser.parse(plugin);
        String prefix = plugin.getName().toLowerCase(Locale.ROOT);
        server.simpleCommandMap()
                .withoutBridge(() -> server.simpleCommandMap().registerAll(prefix, parsed));
        for (Command command : parsed) {
            commands.add(command);
            // Like Bukkit's registerAll: every label also exists as "plugin:label", which stays
            // usable when the bare label belongs to a vanilla or mod command.
            List<String> labels = new java.util.ArrayList<>();
            labels.add(command.getName());
            labels.add(prefix + ":" + command.getName());
            for (String alias : command.getAliases()) {
                labels.add(alias);
                labels.add(prefix + ":" + alias);
            }
            // The built-ins keep the names the map did not give this command.
            labels.removeIf(label -> !server.simpleCommandMap().mayBridge(label, command));
            // A bare name leads when there is one: the platform takes the plugin's namespace from
            // the "plugin:label" twin of the first name.
            String primary =
                    labels.stream()
                            .filter(label -> label.indexOf(':') < 0)
                            .findFirst()
                            .orElse(labels.get(0));
            labels.remove(primary);
            bridgeCommands.add(
                    server.bridge()
                            .commands()
                            .register(
                                    primary,
                                    labels,
                                    MachineGate.guard(
                                            server,
                                            new CommandHandler() {
                                                @Override
                                                public boolean execute(
                                                        CommandSenderBridge sender,
                                                        String label,
                                                        String[] args) {
                                                    loaded.boundary()
                                                            .guarded(
                                                                    "command /" + label,
                                                                    () ->
                                                                            ErisCommandMap.execute(
                                                                                    server, command,
                                                                                    sender, label,
                                                                                    args));
                                                    return true;
                                                }

                                                @Override
                                                public boolean testPermissionSilent(
                                                        CommandSenderBridge sender) {
                                                    // Like Paper's BukkitCommandNode requirement; a
                                                    // failing plugin leaves the command visible.
                                                    try {
                                                        return command.testPermissionSilent(
                                                                server.objects().sender(sender));
                                                    } catch (VirtualMachineError e) {
                                                        throw e;
                                                    } catch (Throwable e) {
                                                        return true;
                                                    }
                                                }

                                                @Override
                                                public List<String> complete(
                                                        CommandSenderBridge sender,
                                                        CommandCompletionRequest request) {
                                                    return CommandCompletion.complete(
                                                            server,
                                                            command,
                                                            loaded.boundary(),
                                                            sender,
                                                            request);
                                                }
                                            })));
        }
    }

    private void unregisterCommands() {
        bridgeCommands.forEach(Subscription::close);
        bridgeCommands.clear();
        server.simpleCommandMap().unregisterOf(plugin);
        var known = server.simpleCommandMap().rawKnown();
        for (Command command : commands) {
            command.unregister(server.simpleCommandMap());
            known.values().removeIf(c -> c == command);
        }
        commands.clear();
    }
}
