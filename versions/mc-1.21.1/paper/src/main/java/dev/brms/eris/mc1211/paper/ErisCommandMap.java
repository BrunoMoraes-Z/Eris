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

    private final ErisServer server;
    // Null while the superclass constructor registers Bukkit's own commands: those have no
    // handler in the game and stay out of the dispatcher, as before.
    private final Map<Command, Subscription> bridged;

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
            bridge(command);
        }
        return registered;
    }

    private void bridge(Command command) {
        String name;
        List<String> aliases = new ArrayList<>();
        synchronized (this) {
            if (bridged.containsKey(command)) {
                return;
            }
            name = command.getName().toLowerCase(Locale.ROOT);
            for (Map.Entry<String, Command> entry : knownCommands.entrySet()) {
                if (entry.getValue() == command && !entry.getKey().equals(name)) {
                    aliases.add(entry.getKey());
                }
            }
            bridged.put(command, null); // claimed; the subscription follows on the main thread
        }
        final String root = name;
        server.mainQueue()
                .execute(() -> {
                    Subscription subscription =
                            server.bridge().commands().register(root, aliases, handler(command));
                    synchronized (this) {
                        if (bridged.containsKey(command)) {
                            bridged.put(command, subscription);
                        } else {
                            subscription.close(); // unregistered while it was queued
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
    private static Plugin ownerOf(Command command) {
        if (command instanceof PluginIdentifiableCommand owned) {
            return owned.getPlugin();
        }
        if (command.getClass().getClassLoader() instanceof PaperPluginClassLoader loader) {
            return loader.getPlugin();
        }
        return null;
    }

    /**
     * Removes the commands a plugin registered at run time, from the dispatcher and from the map.
     * Called when the plugin is disabled; main thread.
     */
    void unregisterOf(Plugin plugin) {
        List<Subscription> closing = new ArrayList<>();
        synchronized (this) {
            var iterator = bridged.entrySet().iterator();
            while (iterator.hasNext()) {
                Map.Entry<Command, Subscription> entry = iterator.next();
                Command command = entry.getKey();
                if (command instanceof PluginIdentifiableCommand owned
                        && owned.getPlugin() == plugin) {
                    Subscription subscription = entry.getValue();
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
