// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.paper;

import dev.brms.eris.bridge.CommandCompletionRequest;
import dev.brms.eris.bridge.CommandHandler;
import dev.brms.eris.bridge.CommandOwner;
import dev.brms.eris.bridge.CommandSenderBridge;
import dev.brms.eris.bridge.Subscription;
import dev.brms.eris.plugin.boundary.FailureBoundary;
import java.util.AbstractMap;
import java.util.AbstractSet;
import java.util.ArrayList;
import java.util.Collection;
import java.util.HashMap;
import java.util.IdentityHashMap;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.Function;
import org.bukkit.command.Command;
import org.bukkit.command.PluginIdentifiableCommand;
import org.bukkit.command.SimpleCommandMap;
import org.bukkit.command.defaults.PluginsCommand;
import org.bukkit.command.defaults.VersionCommand;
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
 * <p>ADR-034: the commands the game owns (vanilla, {@code minecraft:*} and mods') appear as
 * read-only {@link ErisBrigadierCommand} wrappers in {@link #getCommand} and {@link
 * #getKnownCommands}, as Paper's {@code BukkitBrigForwardingMap} shows them. A command a plugin
 * registers under the same label takes precedence (wrappers answer {@code canBeOverriden() ==
 * true}); the wrapper is what remains when it is gone. Only the main thread asks the game who owns
 * a label; any other thread sees the wrappers a main-thread call created earlier.
 *
 * <p>Of the commands Bukkit's own map holds, only {@code /version} and {@code /plugins} (with their
 * aliases) reach the dispatcher, through {@link #bridgeBuiltIns}. {@code reload} never does, so the
 * vanilla {@code /reload} stays.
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
    // Null while the superclass constructor registers Bukkit's own commands: those stay out of the
    // dispatcher until bridgeBuiltIns picks the ones that go in.
    private final Map<Command, Registration> bridged;
    private final List<Command> builtIns = new ArrayList<>();

    // Paper replaced PluginsCommand with its own command; the API class is the one Eris uses.
    @SuppressWarnings("removal")
    ErisCommandMap(ErisServer server) {
        super(server, new HashMap<>());
        this.server = server;
        // Bukkit's map has no /plugins of its own; Paper's server adds it. Registered while
        // bridged is still null, so it waits for bridgeBuiltIns like /version.
        register("bukkit", new PluginsCommand("plugins"));
        this.bridged = new IdentityHashMap<>();
    }

    /**
     * Gives the dispatcher {@code /version} and {@code /plugins}, by this explicit list. A name a
     * mod owns stays the mod's (the platform's ADR-023 rule). Main thread.
     */
    @SuppressWarnings("removal")
    void bridgeBuiltIns() {
        bridgeBuiltIn("version", ErisVersionCommand.class);
        bridgeBuiltIn("plugins", PluginsCommand.class);
    }

    private void bridgeBuiltIn(String name, Class<? extends Command> type) {
        Command command = knownCommands.get("bukkit:" + name);
        // A plugin that put its own command there had it bridged when it registered it.
        if (command != null && command.getClass() == type) {
            builtIns.add(command);
            bridge(name, "bukkit", command);
        }
    }

    /** Takes what {@link #bridgeBuiltIns} gave the dispatcher out again. */
    void releaseBuiltIns() {
        List<Subscription> closing = new ArrayList<>();
        synchronized (this) {
            for (Command command : builtIns) {
                Registration registration = bridged.remove(command);
                if (registration != null && registration.subscription != null) {
                    closing.add(registration.subscription);
                }
            }
            builtIns.clear();
        }
        closing.forEach(Subscription::close);
    }

    private final Map<String, ErisBrigadierCommand> wrappers = new ConcurrentHashMap<>();

    /** The commands of plugins only, as the registration code of Eris edits them. */
    Map<String, Command> rawKnown() {
        return knownCommands;
    }

    /** Wrapper for a label the game owns, or null. */
    private ErisBrigadierCommand wrapperOf(String label) {
        if (!server.isPrimaryThread()) {
            return wrappers.get(label);
        }
        CommandOwner owner = server.bridge().commands().ownerOf(label);
        if (owner != CommandOwner.VANILLA && owner != CommandOwner.MOD) {
            wrappers.remove(label);
            return null;
        }
        return wrappers.computeIfAbsent(label, key -> new ErisBrigadierCommand(server, key));
    }

    /** Every label the game owns, wrapped (main thread), or the wrappers seen so far. */
    private Map<String, ErisBrigadierCommand> allWrappers() {
        if (!server.isPrimaryThread()) {
            return Map.copyOf(wrappers);
        }
        Map<String, ErisBrigadierCommand> out = new LinkedHashMap<>();
        for (String label : new java.util.TreeSet<>(server.bridge().commands().rootLabels())) {
            ErisBrigadierCommand wrapper = wrapperOf(label);
            if (wrapper != null) {
                out.put(label, wrapper);
            }
        }
        wrappers.keySet().retainAll(out.keySet());
        return out;
    }

    @Override
    public Command getCommand(String name) {
        Command own = super.getCommand(name);
        if (own != null || name == null) {
            return own;
        }
        return wrapperOf(name.toLowerCase(Locale.ROOT));
    }

    @Override
    public Map<String, Command> getKnownCommands() {
        return merged;
    }

    @Override
    public Collection<Command> getCommands() {
        return merged.values();
    }

    /**
     * What a plugin sees as {@code getKnownCommands()}: its own commands (the raw map, writable)
     * plus the game's commands (read-only). A write that would add or remove a wrapper is refused
     * with one INFO line and changes nothing.
     */
    private final Map<String, Command> merged =
            new AbstractMap<>() {
                @Override
                public Command get(Object key) {
                    return key instanceof String label
                            ? ErisCommandMap.this.getCommand(label)
                            : null;
                }

                @Override
                public boolean containsKey(Object key) {
                    return get(key) != null;
                }

                @Override
                public Command put(String key, Command value) {
                    if (value instanceof ErisBrigadierCommand wrapper) {
                        wrapper.refuse("register");
                        return null;
                    }
                    return knownCommands.put(key, value);
                }

                @Override
                public Command remove(Object key) {
                    Command own = knownCommands.remove(key);
                    if (own == null && key instanceof String label) {
                        ErisBrigadierCommand wrapper = wrapperOf(label);
                        if (wrapper != null) {
                            wrapper.refuse("unregister");
                        }
                    }
                    return own;
                }

                @Override
                public boolean remove(Object key, Object value) {
                    if (value instanceof ErisBrigadierCommand wrapper) {
                        wrapper.refuse("unregister");
                        return false;
                    }
                    return knownCommands.remove(key, value);
                }

                @Override
                public void clear() {
                    knownCommands.clear();
                }

                @Override
                public Set<Entry<String, Command>> entrySet() {
                    return new AbstractSet<>() {
                        private Map<String, Command> view() {
                            Map<String, Command> all = new LinkedHashMap<>(allWrappers());
                            all.putAll(knownCommands);
                            return all;
                        }

                        @Override
                        public Iterator<Entry<String, Command>> iterator() {
                            Iterator<Entry<String, Command>> inner = view().entrySet().iterator();
                            return new Iterator<>() {
                                private Entry<String, Command> last;

                                @Override
                                public boolean hasNext() {
                                    return inner.hasNext();
                                }

                                @Override
                                public Entry<String, Command> next() {
                                    last = inner.next();
                                    return last;
                                }

                                @Override
                                public void remove() {
                                    if (last == null) {
                                        throw new IllegalStateException();
                                    }
                                    ErisCommandMap.this.merged.remove(
                                            last.getKey(), last.getValue());
                                }
                            };
                        }

                        @Override
                        public int size() {
                            return view().size();
                        }
                    };
                }
            };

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
        if (command instanceof ErisBrigadierCommand wrapper) {
            wrapper.refuse("register");
            return false;
        }
        // Only the superclass constructor registers Bukkit's VersionCommand (see the class).
        if (bridged == null && command.getClass() == VersionCommand.class) {
            command = new ErisVersionCommand();
        }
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

            @Override
            public List<String> complete(
                    CommandSenderBridge sender, CommandCompletionRequest request) {
                return CommandCompletion.complete(
                        server, command, boundaryOf(command), sender, request);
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
