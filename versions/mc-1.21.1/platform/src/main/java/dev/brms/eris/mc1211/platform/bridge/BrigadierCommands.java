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
import java.util.ArrayList;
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

    private record Registration(CommandHandler handler) {}

    private final MinecraftServer server;
    private final Function<CommandSourceStack, CommandSenderBridge> senders;
    private final Consumer<RegisterCommandsEvent> listener = this::onRegisterCommands;
    private final Map<String, Registration> live = new ConcurrentHashMap<>();
    // Labels this class added to each dispatcher. Guarded by `lock`: after /reload the event that
    // announces the new dispatcher fires on a worker thread (ReloadableServerResources builds
    // Commands inside a CompletableFuture continuation), while plugins register on the main thread.
    private final Map<CommandDispatcher<CommandSourceStack>, Set<String>> installed =
            new WeakHashMap<>();
    private final Object lock = new Object();

    BrigadierCommands(
            MinecraftServer server, Function<CommandSourceStack, CommandSenderBridge> senders) {
        this.server = server;
        this.senders = senders;
        // LOWEST: Brigadier merges a node onto an existing one of the same name and keeps the
        // existing `requires`, so Eris must see every mod's literal first and then leave it alone.
        NeoForge.EVENT_BUS.addListener(EventPriority.LOWEST, listener);
    }

    @Override
    public Subscription register(String name, List<String> aliases, CommandHandler handler) {
        Registration registration = new Registration(handler);
        List<String> labels = new ArrayList<>();
        labels.add(name.toLowerCase(Locale.ROOT));
        for (String alias : aliases) {
            String label = alias.toLowerCase(Locale.ROOT);
            if (!labels.contains(label)) {
                labels.add(label);
            }
        }
        for (String label : labels) {
            live.put(label, registration);
        }
        onServerThread(() -> {
            for (String label : labels) {
                install(label, server.getCommands().getDispatcher());
            }
            resend();
        });
        return () -> {
            for (String label : labels) {
                live.remove(label, registration);
            }
            onServerThread(this::resend);
        };
    }

    void close() {
        NeoForge.EVENT_BUS.unregister(listener);
        live.clear();
        onServerThread(this::resend);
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

    /** A new dispatcher (after {@code /reload}): every live command goes in again. */
    private void onRegisterCommands(RegisterCommandsEvent event) {
        for (String label : List.copyOf(live.keySet())) {
            install(label, event.getDispatcher());
        }
    }

    private void install(String label, CommandDispatcher<CommandSourceStack> dispatcher) {
        synchronized (lock) {
            Set<String> labels =
                    installed.computeIfAbsent(dispatcher, key -> new java.util.HashSet<>());
            if (labels.contains(label)) {
                return;
            }
            CommandNode<CommandSourceStack> existing = dispatcher.getRoot().getChild(label);
            if (existing != null) {
                LOGGER.warn(
                        "Plugin command /{} was not registered: the server already has a command"
                                + " with that name (the plugin:label form still works)",
                        label);
                return;
            }
            dispatcher.register(literal(label));
            labels.add(label);
        }
    }

    private com.mojang.brigadier.builder.LiteralArgumentBuilder<CommandSourceStack> literal(
            String label) {
        var builder =
                Commands.literal(label)
                        .requires(source -> live.containsKey(label))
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
