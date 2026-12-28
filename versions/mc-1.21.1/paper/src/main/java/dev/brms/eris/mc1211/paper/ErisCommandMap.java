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
 * <p>Of the commands Bukkit's own map holds, only {@code /version} and {@code /plugins} reach the
 * dispatcher, through {@link #bridgeBuiltIns}; {@code reload} never does, also after {@link
 * #clearCommands}, so the vanilla {@code /reload} stays. A built-in holds in the dispatcher exactly
 * the labels the map gives it: it lets go of one as soon as another command or an alias takes it.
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

    /** What the dispatcher was given for one built-in; guarded by the map's monitor. */
    private static final class BuiltIn {
        Set<String> labels = Set.of();
        final List<Subscription> subscriptions = new ArrayList<>();
    }

    // Null while the superclass constructor registers Bukkit's own commands: those stay out of the
    // dispatcher until bridgeBuiltIns picks the ones that go in.
    private final Map<Command, Registration> bridged;
    private final Map<Command, BuiltIn> builtIns = new LinkedHashMap<>();
    // Set while clearCommands puts Bukkit's own commands back, which must stay out like at boot.
    private boolean restoringDefaults;

    /** The bare names {@code /version} and {@code /plugins} are registered with. */
    private static final Set<String> BUILT_IN_LABELS =
            Set.of("version", "ver", "about", "plugins", "pl");

    // Paper replaced PluginsCommand with its own command; the API class is the one Eris uses.
    @SuppressWarnings("removal")
    ErisCommandMap(ErisServer server) {
        super(server, new HashMap<>());
        this.server = server;
        // Bukkit's map has no /plugins of its own; Paper's server adds it. Registered while
        // bridged is still null, so it waits for bridgeBuiltIns like /version.
        registerPlugins();
        this.bridged = new IdentityHashMap<>();
    }

    @SuppressWarnings("removal")
    private void registerPlugins() {
        register("bukkit", new PluginsCommand("plugins"));
    }

    /** Whether {@code command} is one of the two built-ins that reach the dispatcher. */
    @SuppressWarnings("removal")
    boolean isBuiltIn(Command command) {
        return command != null
                && (command.getClass() == ErisVersionCommand.class
                        || command.getClass() == PluginsCommand.class);
    }

    /**
     * Gives the dispatcher {@code /version} and {@code /plugins}, by this explicit list. A name a
     * mod or vanilla owns stays theirs, whatever {@code [commands]} says. Main thread.
     */
    void bridgeBuiltIns() {
        synchronized (this) {
            for (String name : List.of("version", "plugins")) {
                Command command = knownCommands.get("bukkit:" + name);
                // A plugin that put its own command there had it bridged when it registered it.
                if (isBuiltIn(command)) {
                    builtIns.putIfAbsent(command, new BuiltIn());
                }
            }
        }
        syncBuiltIns();
    }

    /**
     * Whether {@link PaperPluginInstance} may give the dispatcher {@code label} for {@code
     * command}. A name of a built-in only when the map gave it to this command: {@code plugin.yml}
     * commands are bridged before the built-ins and would otherwise hold it first. Every other name
     * goes to whoever registers it first, as before.
     */
    synchronized boolean mayBridge(String label, Command command) {
        String key = label.toLowerCase(Locale.ROOT).trim();
        return !BUILT_IN_LABELS.contains(key) || knownCommands.get(key) == command;
    }

    /** Call after the map changed: the dispatcher follows the labels of the built-ins. */
    void syncBuiltIns() {
        synchronized (this) {
            if (builtIns.isEmpty()) {
                return;
            }
        }
        server.mainQueue().execute(this::applyBuiltIns);
    }

    private void applyBuiltIns() {
        Map<Command, BuiltIn> current;
        synchronized (this) {
            current = new LinkedHashMap<>(builtIns);
        }
        current.forEach(this::apply);
    }

    /** The monitor is never held while the bridge is called: that can run plugin code. */
    private void apply(Command command, BuiltIn builtIn) {
        Set<String> labels = new java.util.TreeSet<>();
        List<Subscription> old;
        synchronized (this) {
            knownCommands.forEach((label, known) -> {
                if (known == command) {
                    labels.add(label);
                }
            });
            if (builtIns.get(command) != builtIn || labels.equals(builtIn.labels)) {
                return;
            }
            old = List.copyOf(builtIn.subscriptions);
            builtIn.subscriptions.clear();
            builtIn.labels = labels;
        }
        old.forEach(Subscription::close);
        // Two registrations: a bare name next to its "bukkit:" twin reads to the platform as a
        // plugin command, which [commands] plugin-overrides-mod would let take a mod's name. One
        // handler for both, and the "bukkit:" names first: the platform names that twin when it
        // logs that a mod keeps the bare name.
        CommandHandler handler = handler(command);
        List<Subscription> given = new ArrayList<>();
        give(given, handler, labels.stream().filter(l -> l.indexOf(':') >= 0).toList());
        give(given, handler, labels.stream().filter(l -> l.indexOf(':') < 0).toList());
        synchronized (this) {
            // clearCommands on another thread may have released the built-in in between.
            if (builtIns.get(command) == builtIn) {
                builtIn.subscriptions.addAll(given);
                return;
            }
        }
        given.forEach(Subscription::close);
    }

    private void give(List<Subscription> given, CommandHandler handler, List<String> labels) {
        if (!labels.isEmpty()) {
            given.add(
                    server.bridge()
                            .commands()
                            .register(labels.get(0), labels.subList(1, labels.size()), handler));
        }
    }

    /** Takes what {@link #bridgeBuiltIns} gave the dispatcher out again. */
    void releaseBuiltIns() {
        List<Subscription> closing = new ArrayList<>();
        synchronized (this) {
            builtIns.values().forEach(builtIn -> closing.addAll(builtIn.subscriptions));
            builtIns.clear();
        }
        closing.forEach(Subscription::close);
    }

    /**
     * As Bukkit's, the map is left with its own commands, the built-ins in the dispatcher if they
     * were there; {@code reload} and {@code timings} stay out.
     */
    @Override
    public synchronized void clearCommands() {
        boolean wereBridged = !builtIns.isEmpty();
        releaseBuiltIns();
        restoringDefaults = true;
        try {
            super.clearCommands();
            registerPlugins();
        } finally {
            restoringDefaults = false;
        }
        if (wereBridged) {
            bridgeBuiltIns();
        }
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
                    Command old = knownCommands.put(key, value);
                    syncBuiltIns();
                    return old;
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
                    syncBuiltIns();
                    return own;
                }

                @Override
                public boolean remove(Object key, Object value) {
                    if (value instanceof ErisBrigadierCommand wrapper) {
                        wrapper.refuse("unregister");
                        return false;
                    }
                    boolean removed = knownCommands.remove(key, value);
                    syncBuiltIns();
                    return removed;
                }

                @Override
                public void clear() {
                    knownCommands.clear();
                    syncBuiltIns();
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
        // Only Bukkit's setDefaultCommands registers its VersionCommand (see the class).
        boolean bukkitsOwn = bridged == null || restoringDefaults;
        if (bukkitsOwn && command.getClass() == VersionCommand.class) {
            command = new ErisVersionCommand();
        }
        boolean registered = super.register(label, fallbackPrefix, command);
        if (!bukkitsOwn) {
            // First: a label this command took from a built-in must be free for it.
            syncBuiltIns();
            if (BRIDGED_ELSEWHERE.get() == null && !builtIns.containsKey(command)) {
                bridge(label, fallbackPrefix, command);
            }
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

    /** A line run through the map itself, which no bridged handler sees (ADR-040 section 6). */
    @Override
    public boolean dispatch(org.bukkit.command.CommandSender sender, String commandLine)
            throws org.bukkit.command.CommandException {
        if (MachineGate.refuses(sender)) {
            return false;
        }
        return super.dispatch(sender, commandLine);
    }

    private CommandHandler handler(Command command) {
        return MachineGate.guard(server, unguardedHandler(command));
    }

    private CommandHandler unguardedHandler(Command command) {
        return new CommandHandler() {
            @Override
            public boolean execute(CommandSenderBridge sender, String label, String[] args) {
                Runnable run = () -> ErisCommandMap.execute(server, command, sender, label, args);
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

    /**
     * Runs {@code command} as the platform asked. What a command the console or RCON typed throws
     * is reported (ADR-070): Paper dispatches those through its command map, which reports, and a
     * player's through Brigadier, which does not.
     */
    static void execute(
            ErisServer server,
            Command command,
            CommandSenderBridge from,
            String label,
            String[] args) {
        org.bukkit.command.CommandSender sender = server.objects().sender(from);
        try {
            command.execute(sender, label, args);
        } catch (Throwable t) {
            if (sender instanceof org.bukkit.command.ConsoleCommandSender
                    || sender instanceof org.bukkit.command.RemoteConsoleCommandSender) {
                String[] line = new String[args.length + 1];
                line[0] = label;
                System.arraycopy(args, 0, line, 1, args.length);
                server.erisPluginManager().exceptions().commandFailed(command, sender, line, t);
            }
            throw t;
        }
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
