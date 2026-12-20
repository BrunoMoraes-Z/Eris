// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.platform.bridge;

import com.mojang.brigadier.CommandDispatcher;
import com.mojang.brigadier.arguments.StringArgumentType;
import com.mojang.brigadier.context.CommandContext;
import com.mojang.brigadier.tree.CommandNode;
import dev.brms.eris.bridge.CommandBridge;
import dev.brms.eris.bridge.CommandHandler;
import dev.brms.eris.bridge.CommandSenderBridge;
import dev.brms.eris.bridge.Subscription;
import dev.brms.eris.mc1211.platform.command.CommandPolicy;
import dev.brms.eris.mc1211.platform.command.ErisRootNode;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.WeakHashMap;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.Consumer;
import java.util.function.Function;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.commands.Commands;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;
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
 */
final class BrigadierCommands implements CommandBridge {

    private static final Logger LOGGER = LoggerFactory.getLogger("eris");

    /**
     * {@code namespace} is the plugin's name as {@code plugin:label} spells it; null if unknown.
     */
    private record Registration(CommandHandler handler, String namespace) {}

    /** A plugin node shown in place of a command that is still registered underneath. */
    private record Overlaid(
            CommandNode<CommandSourceStack> node,
            String aliasName,
            CommandNode<CommandSourceStack> alias) {}

    /** What this class installed in one dispatcher. */
    private static final class Installed {
        // Labels handled: added as real children or shown through the overlay.
        final Set<String> labels = new HashSet<>();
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
    private final CommandPolicy policy;
    // One INFO line per label and run, not one per /reload.
    private final Set<String> reported = ConcurrentHashMap.newKeySet();

    BrigadierCommands(
            MinecraftServer server, Function<CommandSourceStack, CommandSenderBridge> senders) {
        this(
                server,
                senders,
                CommandPolicy.load(
                        server.getServerDirectory()
                                .resolve("config")
                                .resolve("eris")
                                .resolve(CommandPolicy.FILE),
                        LOGGER));
    }

    BrigadierCommands(
            MinecraftServer server,
            Function<CommandSourceStack, CommandSenderBridge> senders,
            CommandPolicy policy) {
        this.server = server;
        this.senders = senders;
        this.policy = policy;
        // LOWEST: Brigadier merges a node onto an existing one of the same name and keeps the
        // existing `requires`, so Eris must see every mod's literal first and then leave it alone.
        NeoForge.EVENT_BUS.addListener(EventPriority.LOWEST, listener);
        NeoForge.EVENT_BUS.addListener(reloadListener);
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
            resend();
        });
        return () -> {
            for (String label : labels) {
                live.remove(label, registration);
            }
            onServerThread(this::refreshAndResend);
        };
    }

    void close() {
        NeoForge.EVENT_BUS.unregister(listener);
        NeoForge.EVENT_BUS.unregister(reloadListener);
        live.clear();
        onServerThread(this::refreshAndResend);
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
            if (state == null || state.overlaid.isEmpty()) {
                return;
            }
            boolean changed = false;
            for (Iterator<Map.Entry<String, Overlaid>> it = state.overlaid.entrySet().iterator();
                    it.hasNext(); ) {
                Map.Entry<String, Overlaid> entry = it.next();
                if (!live.containsKey(entry.getKey())) {
                    it.remove();
                    state.labels.remove(entry.getKey());
                    changed = true;
                }
            }
            if (changed) {
                publish(dispatcher, state);
            }
        }
    }

    private static void publish(CommandDispatcher<CommandSourceStack> dispatcher, Installed state) {
        if (dispatcher.getRoot() instanceof ErisRootNode root) {
            Map<String, CommandNode<CommandSourceStack>> view = new LinkedHashMap<>();
            for (Map.Entry<String, Overlaid> entry : state.overlaid.entrySet()) {
                view.put(entry.getKey(), entry.getValue().node());
                if (entry.getValue().alias() != null) {
                    view.put(entry.getValue().aliasName(), entry.getValue().alias());
                }
            }
            root.publishOverlay(view);
        }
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
        if (event.getPlayer() == null) {
            applyOverlays(server.getCommands().getDispatcher());
        }
    }

    /** The end of a reload: the labels that shadow a command are shown now, on the main thread. */
    void applyOverlays(CommandDispatcher<CommandSourceStack> dispatcher) {
        boolean changed = false;
        synchronized (lock) {
            Installed state = installed.computeIfAbsent(dispatcher, key -> new Installed());
            int before = state.overlaid.size();
            for (String label : List.copyOf(live.keySet())) {
                install(label, dispatcher, false);
            }
            changed = state.overlaid.size() != before;
        }
        if (changed) {
            resend();
        }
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
                    publish(dispatcher, state);
                    return;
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
        String aliasName = (vanilla ? "minecraft:" : "mod:") + label;
        CommandNode<CommandSourceStack> alias =
                root.rawChild(aliasName) == null ? root.alias(aliasName, shadowed) : null;
        state.overlaid.put(label, new Overlaid(node, aliasName, alias));
        state.labels.add(label);
        if (!vanilla && reported.add(label)) {
            LOGGER.info(
                    "Plugin command /{} replaces a mod command with the same name, as"
                            + " config/eris/{} asks; the mod command stays available as /{}",
                    label,
                    CommandPolicy.FILE,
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
        LOGGER.info(
                "Plugin command /{} collides with a {} command of the same name: the {} command"
                        + " keeps /{}, the plugin command is available as /{}"
                        + " (config/eris/{} decides who wins)",
                label,
                owner,
                owner,
                label,
                plugin == null ? "<plugin>:" + label : plugin + ":" + label,
                CommandPolicy.FILE);
    }

    private com.mojang.brigadier.builder.LiteralArgumentBuilder<CommandSourceStack> literal(
            String label) {
        var builder =
                Commands.literal(label)
                        .requires(source -> visible(label, source))
                        .executes(context -> run(label, "", context))
                        .then(
                                Commands.argument("args", StringArgumentType.greedyString())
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
