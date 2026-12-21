// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.paper;

import dev.brms.eris.bridge.CommandHandler;
import dev.brms.eris.bridge.CommandSenderBridge;
import dev.brms.eris.bridge.Subscription;
import dev.brms.eris.plugin.boundary.FailureBoundary;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.function.Function;
import org.bukkit.command.Command;
import org.bukkit.command.PluginIdentifiableCommand;
import org.bukkit.command.SimpleCommandMap;
import org.bukkit.plugin.IllegalPluginAccessException;
import org.bukkit.plugin.Plugin;

/**
 * Bukkit's own {@link SimpleCommandMap} that also puts every command registered at run time into
 * the game's command dispatcher. Commands declared in {@code plugin.yml} are bridged by {@link
 * PaperPluginInstance}; every other command a plugin puts in the map (the Cloud and ACF command
 * frameworks, SkinsRestorer's {@code /skin}, any plugin that calls {@code
 * Server#getCommandMap().register} from {@code onEnable}) is bridged here, the way Paper's {@code
 * CraftServer.syncCommands} builds Brigadier nodes for the whole map.
 *
 * <p>Known differences from Paper: the nodes are the same shape as those of {@code plugin.yml}
 * commands (a root literal with a greedy argument; not one node per Brigadier-native command); a
 * command registered off the main thread reaches the dispatcher on the next tick; a command that is
 * removed from {@code getKnownCommands()} directly (a framework that edits the map) stays in the
 * dispatcher until its plugin is disabled.
 */
final class ErisCommandMap extends SimpleCommandMap {

    /** Set while {@link PaperPluginInstance} registers the commands of {@code plugin.yml}. */
    private static final ThreadLocal<Boolean> BRIDGED_ELSEWHERE = new ThreadLocal<>();

    /** What the dispatcher was given for one command; guarded by the map's monitor. */
    private static final class Registration {
        String root;
        Set<String> aliases;
        Subscription subscription;

        Registration(String root, Set<String> aliases) {
            this.root = root;
            this.aliases = aliases;
        }
    }

    private final ErisServer server;
    // Null while the superclass constructor registers Bukkit's own commands: those have no
    // handler in the game and stay out of the dispatcher, as before.
    private final Map<Command, Registration> bridged;

    ErisCommandMap(ErisServer server) {
        super(server, new HashMap<>());
        this.server = server;
        this.bridged = new IdentityHashMap<>();
    }

    /** Runs {@code registration} without bridging what it registers. */
    void withoutBridge(Runnable registration) {
        BRIDGED_ELSEWHERE.set(Boolean.TRUE);
        try {
            registration.run();
        } finally {
            BRIDGED_ELSEWHERE.remove();
        }
    }

    @Override
    public boolean register(String label, String fallbackPrefix, Command command) {
        boolean registered = super.register(label, fallbackPrefix, command);
        if (bridged != null && BRIDGED_ELSEWHERE.get() == null) {
            bridge(label, fallbackPrefix, command);
        }
        return registered;
    }

    /**
     * Gives the dispatcher the command under the label it was registered under (not {@code
     * command.getName()}): the bare label when the map gave it to this command, else {@code
     * prefix:label}. Every other name the map holds for the command (the {@code prefix:label} twin,
     * the aliases) is an alias, so ADR-023's namespacing keeps working. Registering the same
     * command again (a different label, or aliases set in between) re-registers it with the names
     * it has now.
     */
    private void bridge(String label, String fallbackPrefix, Command command) {
        Registration registration;
        String root;
        Set<String> aliases = new java.util.TreeSet<>();
        synchronized (this) {
            String bare = label.toLowerCase(Locale.ROOT).trim();
            root =
                    knownCommands.get(bare) == command
                            ? bare
                            : fallbackPrefix.toLowerCase(Locale.ROOT).trim() + ":" + bare;
            for (Map.Entry<String, Command> entry : knownCommands.entrySet()) {
                if (entry.getValue() == command && !entry.getKey().equals(root)) {
                    aliases.add(entry.getKey());
                }
            }
            registration = bridged.get(command);
            if (registration != null
                    && registration.root.equals(root)
                    && registration.aliases.equals(aliases)) {
                return;
            }
            if (registration == null) {
                registration = new Registration(root, aliases);
                bridged.put(command, registration);
            } else {
                registration.root = root;
                registration.aliases = aliases;
            }
        }
        Registration current = registration;
        String names = root;
        List<String> others = List.copyOf(aliases);
        server.mainQueue()
                .execute(() -> {
                    Subscription old;
                    synchronized (this) {
                        old = current.subscription;
                        current.subscription = null;
                    }
                    if (old != null) {
                        old.close();
                    }
                    Subscription subscription =
                            server.bridge().commands().register(names, others, handler(command));
                    synchronized (this) {
                        if (bridged.get(command) == current && current.root.equals(names)) {
                            current.subscription = subscription;
                        } else {
                            subscription.close(); // unregistered or replaced while queued
                        }
                    }
                });
    }

    private CommandHandler handler(Command command) {
        return new CommandHandler() {
            @Override
            public boolean execute(CommandSenderBridge sender, String label, String[] args) {
                Runnable run = () -> command.execute(server.objects().sender(sender), label, args);
                FailureBoundary boundary = boundaryOf(command);
                if (boundary != null) {
                    boundary.guarded("command /" + label, run::run);
                } else {
                    try {
                        run.run();
                    } catch (Throwable e) {
                        if (e instanceof VirtualMachineError error) {
                            throw error;
                        }
                        server.getLogger()
                                .log(
                                        java.util.logging.Level.SEVERE,
                                        "Unhandled exception executing command '" + label + "'",
                                        e);
                    }
                }
                return true;
            }

            @Override
            public boolean testPermissionSilent(CommandSenderBridge sender) {
                // Like Paper's BukkitCommandNode requirement; a failing command stays visible.
                try {
                    return command.testPermissionSilent(server.objects().sender(sender));
                } catch (VirtualMachineError e) {
                    throw e;
                } catch (Throwable e) {
                    return true;
                }
            }
        };
    }

    private FailureBoundary boundaryOf(Command command) {
        Plugin owner = ownerOf(command);
        if (owner == null) {
            return null;
        }
        try {
            return server.pluginBoundary(owner);
        } catch (IllegalPluginAccessException unknown) {
            return null;
        }
    }

    /**
     * The plugin whose code a command runs: the plugin a {@link PluginIdentifiableCommand} names,
     * else the plugin of the loader that defined the command class (a framework that shades its own
     * command class). Null for a command from the server or the game.
     */
    static Plugin ownerOf(Command command) {
        return ownerOf(
                command,
                loader -> loader instanceof PaperPluginClassLoader own ? own.getPlugin() : null);
    }

    /** {@link #ownerOf(Command)} with the loader to plugin step given (a seam for tests). */
    static Plugin ownerOf(Command command, Function<ClassLoader, Plugin> pluginOfLoader) {
        if (command instanceof PluginIdentifiableCommand owned) {
            return owned.getPlugin();
        }
        return pluginOfLoader.apply(command.getClass().getClassLoader());
    }

    /**
     * Removes the commands a plugin registered at run time, from the dispatcher and from the map.
     * "Registered by the plugin" is {@link #ownerOf(Command)}: the plugin a command names, or the
     * plugin whose loader defined its class, so a framework's own command class does not keep a
     * closed loader alive. Called when the plugin is disabled; main thread.
     */
    void unregisterOf(Plugin plugin) {
        unregisterOf(plugin, command -> ownerOf(command));
    }

    /** {@link #unregisterOf(Plugin)} with the ownership rule given (a seam for tests). */
    void unregisterOf(Plugin plugin, Function<Command, Plugin> owner) {
        List<Subscription> closing = new ArrayList<>();
        synchronized (this) {
            var iterator = bridged.entrySet().iterator();
            while (iterator.hasNext()) {
                Map.Entry<Command, Registration> entry = iterator.next();
                Command command = entry.getKey();
                if (owner.apply(command) == plugin) {
                    Subscription subscription = entry.getValue().subscription;
                    iterator.remove();
                    if (subscription != null) {
                        closing.add(subscription);
                    }
                    knownCommands.values().removeIf(known -> known == command);
                }
            }
        }
        closing.forEach(Subscription::close);
    }
}
