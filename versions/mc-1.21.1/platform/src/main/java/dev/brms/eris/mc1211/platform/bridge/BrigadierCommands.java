// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.platform.bridge;

import com.mojang.brigadier.CommandDispatcher;
import com.mojang.brigadier.StringReader;
import com.mojang.brigadier.arguments.StringArgumentType;
import com.mojang.brigadier.context.CommandContext;
import com.mojang.brigadier.exceptions.CommandSyntaxException;
import com.mojang.brigadier.suggestion.Suggestions;
import com.mojang.brigadier.suggestion.SuggestionsBuilder;
import com.mojang.brigadier.tree.CommandNode;
import dev.brms.eris.bridge.CommandBridge;
import dev.brms.eris.bridge.CommandCompletionRequest;
import dev.brms.eris.bridge.CommandHandler;
import dev.brms.eris.bridge.CommandOwner;
import dev.brms.eris.bridge.CommandSenderBridge;
import dev.brms.eris.bridge.EntityBridge;
import dev.brms.eris.bridge.HookPoint;
import dev.brms.eris.bridge.LocationRecord;
import dev.brms.eris.bridge.ServerCommand;
import dev.brms.eris.bridge.Subscription;
import dev.brms.eris.bridge.UnknownCommand;
import dev.brms.eris.mc1211.platform.Slf4jSystemLogger;
import dev.brms.eris.mc1211.platform.command.CommandPolicy;
import dev.brms.eris.mc1211.platform.command.ErisRootNode;
import dev.brms.eris.mc1211.platform.command.PluginRequirement;
import dev.brms.eris.meta.config.ErisConfigFile;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.WeakHashMap;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.TimeUnit;
import java.util.function.Consumer;
import java.util.function.Function;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.commands.Commands;
import net.minecraft.commands.arguments.EntityArgument;
import net.minecraft.commands.arguments.selector.EntitySelector;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.vehicle.MinecartCommandBlock;
import net.minecraft.world.phys.Vec2;
import net.minecraft.world.phys.Vec3;
import net.neoforged.bus.api.EventPriority;
import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.neoforge.event.OnDatapackSyncEvent;
import net.neoforged.neoforge.event.RegisterCommandsEvent;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * Plugin commands in the server's Brigadier dispatcher.
 *
 * <p>Timing (verified in NeoForge 21.1.268): {@code RegisterCommandsEvent} fires from the {@code
 * Commands} constructor ({@code EventHooks.onCommandRegister}), which {@code
 * ReloadableServerResources} runs while the world is being loaded, before the server object exists
 * and therefore before {@code ServerAboutToStartEvent} (posted from {@code
 * DedicatedServer.initServer}). Plugins enable after the dispatcher is built, so commands are added
 * to the live dispatcher here, and {@code /reload} (a new {@code Commands}, a new dispatcher, the
 * event fires again) is handled by registering every live command again from the event.
 *
 * <p>Brigadier has no node removal and reflection on it is not allowed, so each label gets one
 * permanent node that delegates to {@link #live}: unregistering removes the entry, after which the
 * node's {@code requires} is false (hidden from the client tree and not executable). A label that
 * the dispatcher already holds for another command (vanilla or a mod) is never replaced: Brigadier
 * would overwrite its executor. The plugin command stays reachable as {@code plugin:label}.
 *
 * <p>This class exists only with plugins, and while it does the overlay also holds {@code
 * minecraft:<label>} for every label Minecraft registered, as Paper's tree does (ADR-023, amendment
 * A).
 */
final class BrigadierCommands implements CommandBridge {

    /** The game's level for using selectors. */
    private static final int SELECTOR_LEVEL = 2;

    private static final Logger LOGGER = LoggerFactory.getLogger("eris");

    /**
     * {@code namespace} is the plugin's name as {@code plugin:label} spells it; null if unknown.
     */
    private record Registration(CommandHandler handler, String namespace) {}

    /**
     * A plugin node shown in place of a command that is still registered underneath. {@code
     * modAlias} is the {@code mod:<label>} way in when a mod's command was replaced, else null.
     */
    private record Overlaid(
            CommandNode<CommandSourceStack> node,
            String modAliasName,
            CommandNode<CommandSourceStack> modAlias) {}

    /** What this class installed in one dispatcher. */
    private static final class Installed {
        // Labels handled: added as real children or shown through the overlay.
        final Set<String> labels = new HashSet<>();
        // Holds nodes, which reach their dispatcher through its commands: see onReloaded.
        final Map<String, Overlaid> overlaid = new LinkedHashMap<>();
    }

    private final MinecraftServer server;
    private final Function<CommandSourceStack, CommandSenderBridge> senders;
    private final Consumer<RegisterCommandsEvent> listener = this::onRegisterCommands;
    private final Consumer<OnDatapackSyncEvent> reloadListener = this::onReloaded;
    private final Map<String, Registration> live = new ConcurrentHashMap<>();
    // Labels this class added to each dispatcher. Guarded by `lock`: after /reload the event that
    // announces the new dispatcher fires on a worker thread (ReloadableServerResources builds
    // Commands inside a CompletableFuture continuation), while plugins register on the main thread.
    private final Map<CommandDispatcher<CommandSourceStack>, Installed> installed =
            new WeakHashMap<>();
    private final Object lock = new Object();
    private final ServerCommands serverCommands;
    private final UnknownCommands unknownCommands;
    private Function<Entity, EntityBridge> entities;
    // Set by close(): nothing is published after the overlay was withdrawn.
    private volatile boolean closed;
    private final CommandPolicy policy;
    // One INFO line per label and run, not one per /reload.
    private final Set<String> reported = ConcurrentHashMap.newKeySet();

    BrigadierCommands(
            MinecraftServer server, Function<CommandSourceStack, CommandSenderBridge> senders) {
        this(
                server,
                senders,
                CommandPolicy.load(
                        server.getServerDirectory().resolve(ErisConfigFile.FILE_NAME), LOGGER));
    }

    BrigadierCommands(
            MinecraftServer server,
            Function<CommandSourceStack, CommandSenderBridge> senders,
            CommandPolicy policy) {
        this.server = server;
        this.senders = senders;
        this.serverCommands = new ServerCommands(senders, new Slf4jSystemLogger("eris"));
        this.unknownCommands = new UnknownCommands(senders, new Slf4jSystemLogger("eris"));
        this.policy = policy;
        // LOWEST: Brigadier merges a node onto an existing one of the same name and keeps the
        // existing `requires`, so Eris must see every mod's literal first and then leave it alone.
        NeoForge.EVENT_BUS.addListener(EventPriority.LOWEST, listener);
        NeoForge.EVENT_BUS.addListener(reloadListener);
    }

    /**
     * Shows the {@code minecraft:<label>} names in the current dispatcher. Called once the bridge
     * is complete; a {@code /reload} shows them again through {@link #applyOverlays}, never from
     * the registration event, so the functions of the data packs compile against the plain tree.
     */
    void publishMinecraftNames() {
        onServerThread(() -> {
            // The bridge is already complete here: a failure must not leave its hooks behind.
            try {
                publish(server.getCommands().getDispatcher());
            } catch (RuntimeException | LinkageError e) {
                LOGGER.error("Eris could not add the minecraft: command names", e);
            }
        });
    }

    @Override
    public Subscription register(String name, List<String> aliases, CommandHandler handler) {
        String lowerName = name.toLowerCase(Locale.ROOT);
        Registration registration = new Registration(handler, namespaceOf(lowerName, aliases));
        List<String> labels = new ArrayList<>();
        labels.add(lowerName);
        for (String alias : aliases) {
            String label = alias.toLowerCase(Locale.ROOT);
            if (!labels.contains(label)) {
                labels.add(label);
            }
        }
        for (String label : labels) {
            live.putIfAbsent(label, registration);
        }
        onServerThread(() -> {
            for (String label : labels) {
                install(label, server.getCommands().getDispatcher(), false);
            }
            publish(server.getCommands().getDispatcher());
            resend();
        });
        return () -> {
            for (String label : labels) {
                live.remove(label, registration);
            }
            onServerThread(this::refreshAndResend);
        };
    }

    // ---- dispatch (ADR-034) ----------------------------------------------------------------

    private static final String MINECRAFT_PREFIX = "minecraft:";

    /**
     * Paper's order: null checks, the thread check, the label lookup (an unknown label is false
     * even for a sender that could not be mapped), then the sender mapping and the run. The line is
     * parsed as given and run by {@code Commands#performCommand}, so ADR-023 shadowing and ADR-014
     * permissions apply exactly as for a typed line. Not {@code performPrefixedCommand}: it drops a
     * leading slash, and a mod's {@code /wand} would run {@code wand}.
     */
    @Override
    public boolean dispatch(CommandSenderBridge sender, String commandLine) {
        Objects.requireNonNull(sender, "sender");
        Objects.requireNonNull(commandLine, "commandLine");
        if (!server.isSameThread()) {
            throw new IllegalStateException(
                    "Asynchronous Command Dispatched Async: " + commandLine + "!");
        }
        int space = commandLine.indexOf(' ');
        String label =
                (space < 0 ? commandLine : commandLine.substring(0, space))
                        .toLowerCase(Locale.ROOT);
        CommandOwner owner = ownerOf(label);
        if (owner == CommandOwner.NONE) {
            if (unknownCommands.listening()) {
                // As Paper's CraftServer#dispatchCommand: the game is still asked, so that
                // UnknownCommandEvent fires and the sender is told (ADR-070).
                perform(SenderSources.stackOf(sender), commandLine, label);
            }
            return false;
        }
        CommandSourceStack source = SenderSources.stackOf(sender);
        String line = label + (space < 0 ? "" : commandLine.substring(space));
        if (owner != CommandOwner.PLUGIN
                && label.startsWith(MINECRAFT_PREFIX)
                && server.getCommands().getDispatcher().getRoot().getChild(label) == null) {
            // Between the registration event and the end of a /reload the new dispatcher has no
            // minecraft:<label> node yet; the command itself is the bare label then.
            line = label.substring(MINECRAFT_PREFIX.length()) + line.substring(label.length());
        }
        perform(source, line, label);
        return true;
    }

    private void perform(CommandSourceStack source, String line, String label) {
        try {
            var commands = server.getCommands();
            commands.performCommand(commands.getDispatcher().parse(line, source), line);
        } catch (VirtualMachineError e) {
            throw e;
        } catch (Throwable t) {
            // The game reports a failing command itself; this is a listener of CommandEvent or a
            // mod's hook that threw. Never reaches the caller (ADR-034 decision 2).
            // The label only: the arguments may hold a password.
            LOGGER.error("Command '{}' threw while being dispatched; isolated", label, t);
        }
    }

    /** How {@link #selectEntities} wraps what it found; set by the game bridge. */
    void entities(Function<Entity, EntityBridge> entities) {
        this.entities = entities;
    }

    /**
     * Paper's {@code CraftServer#selectEntities}: it parses with selectors allowed and without the
     * permission check of the sender. NeoForge's {@code EntitySelector} checks the source it is
     * given, so it gets a copy at the level that passes; position, level and entity stay.
     */
    @Override
    public List<EntityBridge> selectEntities(CommandSenderBridge sender, String selector) {
        Objects.requireNonNull(selector, "selector");
        Objects.requireNonNull(sender, "sender");
        if (!server.isSameThread()) {
            throw new IllegalStateException("Asynchronous entity selection!");
        }
        StringReader reader = new StringReader(selector);
        List<? extends Entity> found;
        try {
            EntitySelector parsed = EntityArgument.entities().parse(reader);
            found =
                    parsed.findEntities(
                            SenderSources.stackOf(sender).withMaximumPermission(SELECTOR_LEVEL));
        } catch (CommandSyntaxException e) {
            throw new IllegalArgumentException("Could not parse selector: " + selector, e);
        }
        if (reader.canRead()) {
            throw new IllegalArgumentException("Spurious trailing data in selector: " + selector);
        }
        List<EntityBridge> wrapped = new ArrayList<>(found.size());
        for (Entity entity : found) {
            wrapped.add(entities.apply(entity));
        }
        return wrapped;
    }

    /**
     * ADR-034 Amendment B. A player is its own sender (the same object the join path holds); any
     * other entity gets a new {@link McSender} over a stack built now, so position, level and
     * permission level are current. {@code createCommandSourceStack()} has no removed-entity check
     * in 1.21.1, so a removed, dead or unloaded entity still works, at its last position.
     */
    @Override
    public CommandSenderBridge senderOf(EntityBridge entity) {
        Objects.requireNonNull(entity, "entity");
        if (!server.isSameThread()) {
            throw new IllegalStateException("Asynchronous command sender creation!");
        }
        if (entity instanceof McPlayer player) {
            return player;
        }
        if (entity instanceof McMachine machine) {
            return machine;
        }
        if (!(entity instanceof McEntity mapped) || mapped.handle() == null) {
            throw new IllegalArgumentException(
                    "Unsupported entity: " + entity.uuid() + " is not backed by a game entity");
        }
        Entity handle = mapped.handle();
        if (handle instanceof MinecartCommandBlock cart) {
            // Paper's getListener maps a command minecart through its command block, whose
            // stack has the block as source and the minecart as executor.
            return senders.apply(cart.getCommandBlock().createCommandSourceStack());
        }
        return senders.apply(handle.createCommandSourceStack());
    }

    @Override
    public java.util.Optional<CommandSenderBridge> feedbackSender(
            java.util.function.Consumer<String> receiver) {
        Objects.requireNonNull(receiver, "receiver");
        return java.util.Optional.of(new McFeedbackSender(server, receiver));
    }

    @Override
    public String permissionTarget(String label) {
        String name = label.toLowerCase(Locale.ROOT);
        if (name.startsWith(MINECRAFT_PREFIX)) {
            name = name.substring(MINECRAFT_PREFIX.length());
        }
        if (server.getCommands().getDispatcher().getRoot() instanceof ErisRootNode root) {
            String target = root.redirectTarget(name);
            if (target != null) {
                return target;
            }
        }
        return name;
    }

    @Override
    public CommandOwner ownerOf(String label) {
        String name = label.toLowerCase(Locale.ROOT);
        CommandDispatcher<CommandSourceStack> dispatcher = server.getCommands().getDispatcher();
        if (!(dispatcher.getRoot() instanceof ErisRootNode root)) {
            return dispatcher.getRoot().getChild(name) == null
                    ? CommandOwner.NONE
                    : CommandOwner.MOD;
        }
        synchronized (lock) {
            Installed state = installed.get(dispatcher);
            if (state != null && state.labels.contains(name)) {
                // Ours: a plugin node (raw child or overlay). Once unregistered the node stays in
                // the tree with a false requirement, and the label belongs to nobody, unless it is
                // a minecraft: name, which goes back to the command it stands for.
                if (live.containsKey(name)) {
                    return CommandOwner.PLUGIN;
                }
                String bare = vanillaBareName(root, name);
                return bare == null ? CommandOwner.NONE : fromRoot(root.ownerOf(bare));
            }
            if (state != null) {
                for (Overlaid overlaid : state.overlaid.values()) {
                    if (name.equals(overlaid.modAliasName()) && overlaid.modAlias() != null) {
                        // mod:<label> stands for the command it shadows.
                        return fromRoot(root.ownerOf(overlaid.node().getName()));
                    }
                }
            }
        }
        CommandOwner direct = fromRoot(root.ownerOf(name));
        if (direct != CommandOwner.NONE) {
            return direct;
        }
        // minecraft:<label> leads to <label>: a mod's when a mod extended it.
        String bare = vanillaBareName(root, name);
        return bare == null ? CommandOwner.NONE : fromRoot(root.ownerOf(bare));
    }

    /** {@code x} when {@code name} is {@code minecraft:x} and Minecraft registered x, else null. */
    private static String vanillaBareName(ErisRootNode root, String name) {
        if (!name.startsWith(MINECRAFT_PREFIX)) {
            return null;
        }
        String bare = name.substring(MINECRAFT_PREFIX.length());
        return root.vanillaLabels().contains(bare) ? bare : null;
    }

    private static CommandOwner fromRoot(ErisRootNode.Owner owner) {
        return switch (owner) {
            case NONE -> CommandOwner.NONE;
            case VANILLA -> CommandOwner.VANILLA;
            case MOD -> CommandOwner.MOD;
        };
    }

    @Override
    public Set<String> rootLabels() {
        CommandDispatcher<CommandSourceStack> dispatcher = server.getCommands().getDispatcher();
        Set<String> labels = new HashSet<>();
        Iterable<CommandNode<CommandSourceStack>> children =
                dispatcher.getRoot() instanceof ErisRootNode root
                        ? root.allChildren()
                        : dispatcher.getRoot().getChildren();
        for (CommandNode<CommandSourceStack> child : children) {
            if (ownerOf(child.getName()) != CommandOwner.NONE) {
                labels.add(child.getName());
            }
        }
        if (dispatcher.getRoot() instanceof ErisRootNode root) {
            // Also without the overlay (a /reload in progress): the names still dispatch.
            for (String vanilla : root.vanillaLabels()) {
                String name = MINECRAFT_PREFIX + vanilla;
                if (ownerOf(name) != CommandOwner.NONE) {
                    labels.add(name);
                }
            }
        }
        return Set.copyOf(labels);
    }

    @Override
    public CommandSenderBridge proxied(CommandSenderBridge caller, CommandSenderBridge callee) {
        Objects.requireNonNull(caller, "caller");
        Objects.requireNonNull(callee, "callee");
        return new McProxiedSender(caller, callee);
    }

    @Override
    public HookPoint<ServerCommand> serverCommand() {
        return serverCommands.hook();
    }

    @Override
    public HookPoint<UnknownCommand> unknownCommand() {
        return unknownCommands.hook();
    }

    void close() {
        serverCommands.close();
        unknownCommands.close();
        NeoForge.EVENT_BUS.unregister(listener);
        NeoForge.EVENT_BUS.unregister(reloadListener);
        live.clear();
        closed = true;
        onServerThread(() -> {
            withdraw();
            resend();
        });
    }

    /** Every tree this class published into is the stock one again. */
    private void withdraw() {
        synchronized (lock) {
            installed.forEach((dispatcher, state) -> {
                if (dispatcher.getRoot() instanceof ErisRootNode root) {
                    root.publishOverlay(Map.of());
                }
                state.labels.removeAll(state.overlaid.keySet());
                state.overlaid.clear();
            });
        }
    }

    /** The plugin's name from its {@code plugin:label} alias, which PaperPluginInstance adds. */
    private static String namespaceOf(String name, List<String> aliases) {
        String suffix = ":" + name;
        for (String alias : aliases) {
            String lower = alias.toLowerCase(Locale.ROOT);
            if (lower.length() > suffix.length() && lower.endsWith(suffix)) {
                return lower.substring(0, lower.length() - suffix.length());
            }
        }
        return null;
    }

    /** A plugin was disabled: its overlays go, the commands they shadowed come back. */
    private void refreshAndResend() {
        dropStale(server.getCommands().getDispatcher());
        resend();
    }

    private void dropStale(CommandDispatcher<CommandSourceStack> dispatcher) {
        synchronized (lock) {
            Installed state = installed.get(dispatcher);
            if (state == null) {
                return;
            }
            for (Iterator<Map.Entry<String, Overlaid>> it = state.overlaid.entrySet().iterator();
                    it.hasNext(); ) {
                Map.Entry<String, Overlaid> entry = it.next();
                if (!live.containsKey(entry.getKey())) {
                    it.remove();
                    state.labels.remove(entry.getKey());
                }
            }
            publish(dispatcher);
        }
    }

    /**
     * The overlay of {@code dispatcher}: the plugin nodes that shadow a command, and {@code
     * minecraft:<label>} for every label sealed as vanilla's (shadowed, extended by a mod or
     * neither) that the registered tree does not hold for someone else.
     */
    private void publish(CommandDispatcher<CommandSourceStack> dispatcher) {
        synchronized (lock) {
            if (!closed && dispatcher.getRoot() instanceof ErisRootNode root) {
                root.publishOverlay(
                        view(root, installed.computeIfAbsent(dispatcher, key -> new Installed())));
            }
        }
    }

    private Map<String, CommandNode<CommandSourceStack>> view(ErisRootNode root, Installed state) {
        Map<String, CommandNode<CommandSourceStack>> view = new LinkedHashMap<>();
        for (Map.Entry<String, Overlaid> entry : state.overlaid.entrySet()) {
            view.put(entry.getKey(), entry.getValue().node());
            if (entry.getValue().modAlias() != null) {
                view.put(entry.getValue().modAliasName(), entry.getValue().modAlias());
            }
        }
        for (String label : root.vanillaLabels()) {
            String name = MINECRAFT_PREFIX + label;
            // A mod can remove a command through the root's children: nothing to lead to then.
            CommandNode<CommandSourceStack> target = root.rawChild(label);
            // A plugin's own node of that name keeps it only while the plugin has it registered.
            if (target != null
                    && (root.rawChild(name) == null
                            || state.labels.contains(name) && !live.containsKey(name))) {
                view.put(name, root.alias(name, target));
            }
        }
        return view;
    }

    /**
     * Mutating the live dispatcher and sending command trees touch state the server thread owns
     * (the dispatcher is read by command execution, the player list by the tick). Plugins register
     * from {@code onEnable}, on the server thread, so the common path runs inline; a call from any
     * other thread (an async task, a plugin's own thread) is queued to the server thread instead of
     * touching that state concurrently. The {@code live} map is updated immediately either way, so
     * a queued install never makes a command appear later than the plugin asked for it to be gone.
     */
    private void onServerThread(Runnable action) {
        if (server.isSameThread()) {
            action.run();
        } else {
            server.execute(action);
        }
    }

    /**
     * A new dispatcher (after {@code /reload}): every live command that does not shadow another
     * goes in again. Overlays wait for {@link #applyOverlays}: the functions of the data packs
     * compile their commands while the reload runs, after this event, and a function must bind to
     * the vanilla node as it does at boot (plugins enable after the functions are compiled).
     */
    private void onRegisterCommands(RegisterCommandsEvent event) {
        for (String label : List.copyOf(live.keySet())) {
            install(label, event.getDispatcher(), true);
        }
    }

    private void onReloaded(OnDatapackSyncEvent event) {
        if (event.getPlayer() != null) {
            return;
        }
        CommandDispatcher<CommandSourceStack> current = server.getCommands().getDispatcher();
        synchronized (lock) {
            // A replaced dispatcher is reachable from its own overlay nodes, so the weak key would
            // never clear. Only states with such nodes: a newer reload may be filling its own.
            installed
                    .entrySet()
                    .removeIf(entry ->
                            entry.getKey() != current && !entry.getValue().overlaid.isEmpty());
        }
        applyOverlays(current);
    }

    /**
     * The end of a reload, on the main thread: the labels that shadow a command and the {@code
     * minecraft:} names are shown now. Vanilla does not resend the tree after a reload, so this
     * does.
     */
    void applyOverlays(CommandDispatcher<CommandSourceStack> dispatcher) {
        synchronized (lock) {
            for (String label : List.copyOf(live.keySet())) {
                install(label, dispatcher, false);
            }
            publish(dispatcher);
        }
        resend();
    }

    private void install(
            String label, CommandDispatcher<CommandSourceStack> dispatcher, boolean deferOverlay) {
        synchronized (lock) {
            Installed state = installed.computeIfAbsent(dispatcher, key -> new Installed());
            if (state.labels.contains(label)) {
                return;
            }
            // The raw child: an overlay node of ours must not hide what it shadows from this check.
            CommandNode<CommandSourceStack> existing =
                    dispatcher.getRoot() instanceof ErisRootNode eris
                            ? eris.rawChild(label)
                            : dispatcher.getRoot().getChild(label);
            if (existing == null) {
                dispatcher.register(literal(label));
                state.labels.add(label);
                return;
            }
            if (dispatcher.getRoot() instanceof ErisRootNode eris) {
                if (deferOverlay && wouldOverlay(label, eris)) {
                    return; // shown by applyOverlays
                }
                if (overlay(label, eris, state)) {
                    return; // the caller publishes
                }
            }
            reportCollision(label, dispatcher);
        }
    }

    /**
     * The label belongs to a vanilla or mod command. If the policy gives the plugin the name, shows
     * the plugin node in its place (the original stays registered and reachable as {@code
     * minecraft:label}, or {@code mod:label}, like Paper's fallback).
     */
    private boolean wouldOverlay(String label, ErisRootNode root) {
        Registration registration = live.get(label);
        if (registration == null || registration.namespace() == null) {
            return false;
        }
        return root.ownerOf(label) == ErisRootNode.Owner.VANILLA
                ? policy.pluginOverridesVanilla()
                : policy.pluginOverridesMod();
    }

    private boolean overlay(String label, ErisRootNode root, Installed state) {
        if (!wouldOverlay(label, root)) {
            return false;
        }
        boolean vanilla = root.ownerOf(label) == ErisRootNode.Owner.VANILLA;
        Registration registration = live.get(label);
        CommandNode<CommandSourceStack> shadowed = root.rawChild(label);
        CommandNode<CommandSourceStack> node =
                root.pluginNode(literal(label).build(), registration.namespace());
        // A vanilla label has its minecraft: name from publish().
        String aliasName = "mod:" + label;
        CommandNode<CommandSourceStack> alias =
                !vanilla && root.rawChild(aliasName) == null
                        ? root.alias(aliasName, shadowed)
                        : null;
        state.overlaid.put(label, new Overlaid(node, aliasName, alias));
        state.labels.add(label);
        if (!vanilla && reported.add(label)) {
            LOGGER.info(
                    "Plugin command /{} replaces a mod command with the same name, as"
                            + " [commands] of {} asks; the mod command stays available as /{}",
                    label,
                    ErisConfigFile.FILE_NAME,
                    aliasName);
        }
        return true;
    }

    private void reportCollision(String label, CommandDispatcher<CommandSourceStack> dispatcher) {
        if (!reported.add(label)) {
            return;
        }
        Registration registration = live.get(label);
        String plugin = registration == null ? null : registration.namespace();
        boolean vanilla =
                dispatcher.getRoot() instanceof ErisRootNode eris
                        && eris.ownerOf(label) == ErisRootNode.Owner.VANILLA;
        String owner = vanilla ? "vanilla" : "mod";
        if (label.contains(":")) {
            // A namespaced label has no further way in: the other command owns exactly this name.
            LOGGER.info(
                    "Plugin command /{} collides with a {} command of the same name: the {} command"
                            + " keeps it",
                    label,
                    owner,
                    owner);
            return;
        }
        String twin = plugin == null ? twinOf(label, registration) : null;
        if (twin != null) {
            // A built-in of the server (/version, /plugins): [commands] does not apply to it.
            LOGGER.info(
                    "Command /{} of the server collides with a {} command of the same name: the {}"
                            + " command keeps /{}, the server's is available as /{}",
                    label,
                    owner,
                    owner,
                    label,
                    twin);
            return;
        }
        LOGGER.info(
                "Plugin command /{} collides with a {} command of the same name: the {} command"
                        + " keeps /{}, the plugin command is available as /{}"
                        + " ([commands] of {} decides who wins)",
                label,
                owner,
                owner,
                label,
                plugin == null ? "<plugin>:" + label : plugin + ":" + label,
                ErisConfigFile.FILE_NAME);
    }

    /**
     * The {@code namespace:label} name registered apart from {@code label} with the same handler:
     * how the plugin runtime registers the built-ins, whose bare names carry no namespace.
     */
    private String twinOf(String label, Registration registration) {
        if (registration == null) {
            return null;
        }
        String suffix = ":" + label;
        for (Map.Entry<String, Registration> entry : live.entrySet()) {
            if (entry.getKey().endsWith(suffix)
                    && entry.getValue().handler() == registration.handler()) {
                return entry.getKey();
            }
        }
        return null;
    }

    private com.mojang.brigadier.builder.LiteralArgumentBuilder<CommandSourceStack> literal(
            String label) {
        var builder =
                Commands.literal(label)
                        .requires(new PluginRequirement(source -> visible(label, source)))
                        .executes(context -> run(label, "", context))
                        .then(
                                Commands.argument("args", StringArgumentType.greedyString())
                                        // A custom provider is what makes the client ask (ADR-041).
                                        .suggests((context, suggestions) ->
                                                suggest(label, context.getSource(), suggestions))
                                        .executes(context ->
                                                run(
                                                        label,
                                                        StringArgumentType.getString(
                                                                context, "args"),
                                                        context)));
        return builder;
    }

    /**
     * Whether the plugin command is registered and its plugin lets the source see it (Paper's
     * {@code BukkitCommandNode} requirement is {@code Command#testPermissionSilent}). Called from
     * {@code canUse}, so on the server thread while the tree is built or a line is parsed; a plugin
     * that throws leaves the command visible.
     */
    private boolean visible(String label, CommandSourceStack source) {
        Registration registration = live.get(label);
        if (registration == null) {
            return false;
        }
        try {
            return registration.handler().testPermissionSilent(senders.apply(source));
        } catch (VirtualMachineError e) {
            throw e;
        } catch (Throwable e) {
            return true;
        }
    }

    private int run(String label, String args, CommandContext<CommandSourceStack> context) {
        Registration registration = live.get(label);
        if (registration == null) {
            return 0;
        }
        try {
            CommandSourceStack source = context.getSource();
            CommandSenderBridge sender = senders.apply(source);
            String[] split = args.isEmpty() ? new String[0] : args.split(" ", -1);
            return registration.handler().execute(sender, label, split) ? 1 : 0;
        } catch (Throwable t) {
            // The binding contains plugin failures itself; this is the last line of defence.
            LOGGER.error("Plugin command /{} failed; isolated", label, t);
            return 0;
        }
    }

    // ---- argument completion (ADR-041) -----------------------------------------------------

    /** How long a caller off the server thread waits for the server thread. */
    private static final long COMPLETION_TIMEOUT_SECONDS = 5;

    /**
     * The completions of the {@code args} node. A player's request is already on the server thread
     * and is answered at once; the console, and a mod that asks off-thread, are queued, so the
     * handler always runs on the server thread. The future never fails: Brigadier never completes
     * the combined future when one provider fails, which would block the console thread for ever.
     */
    private CompletableFuture<Suggestions> suggest(
            String label, CommandSourceStack source, SuggestionsBuilder builder) {
        if (server.isSameThread()) {
            return CompletableFuture.completedFuture(completions(label, source, builder));
        }
        Suggestions none = Suggestions.empty().join();
        CompletableFuture<Suggestions> answer =
                new CompletableFuture<Suggestions>()
                        .completeOnTimeout(none, COMPLETION_TIMEOUT_SECONDS, TimeUnit.SECONDS);
        server.execute(() -> {
            if (!answer.isDone()) {
                // A stopped server runs the task on the calling thread: nothing to ask then.
                answer.complete(server.isSameThread() ? completions(label, source, builder) : none);
            }
        });
        return answer;
    }

    /** Server thread only. The label is looked up on every call, as {@link #run} does. */
    private Suggestions completions(
            String label, CommandSourceStack source, SuggestionsBuilder builder) {
        try {
            Registration registration = live.get(label);
            if (registration != null) {
                CommandCompletionRequest request =
                        new CommandCompletionRequest(
                                label,
                                builder.getRemaining(),
                                builder.getInput(),
                                locationOf(source));
                List<String> texts =
                        registration.handler().complete(senders.apply(source), request);
                SuggestionsBuilder word = builder.createOffset(request.replaceFrom());
                for (String text : texts) {
                    if (text != null) {
                        word.suggest(text);
                    }
                }
                return word.build();
            }
        } catch (Throwable t) {
            // Everything, an Error included: this runs inside the packet handler and the console's
            // completer. Only the class is logged, the message may repeat what was typed.
            LOGGER.error(
                    "Completion of plugin command /{} failed; isolated: {}",
                    label,
                    t.getClass().getName());
        }
        return Suggestions.empty().join();
    }

    private static LocationRecord locationOf(CommandSourceStack source) {
        Vec3 at = source.getPosition();
        Vec2 rotation = source.getRotation(); // x is the pitch, y the yaw
        return new LocationRecord(
                source.getLevel().dimension().location().toString(),
                at.x,
                at.y,
                at.z,
                rotation.y,
                rotation.x);
    }

    /** The client's command tree changes with registrations. */
    private void resend() {
        List<ServerPlayer> players = server.getPlayerList().getPlayers();
        if (players.isEmpty()) {
            return;
        }
        for (ServerPlayer player : List.copyOf(players)) {
            server.getCommands().sendCommands(player);
        }
    }
}
