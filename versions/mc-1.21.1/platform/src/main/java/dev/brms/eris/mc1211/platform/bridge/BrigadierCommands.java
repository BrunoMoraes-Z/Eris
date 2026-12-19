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
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.Consumer;
import java.util.function.Function;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.commands.Commands;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;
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
    // Nodes this class added to the current dispatcher, by label.
    private final Map<String, CommandNode<CommandSourceStack>> installed = new HashMap<>();
    private CommandDispatcher<CommandSourceStack> dispatcher;

    BrigadierCommands(
            MinecraftServer server, Function<CommandSourceStack, CommandSenderBridge> senders) {
        this.server = server;
        this.senders = senders;
        this.dispatcher = server.getCommands().getDispatcher();
        NeoForge.EVENT_BUS.addListener(listener);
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
            install(label);
        }
        resend();
        return () -> {
            for (String label : labels) {
                live.remove(label, registration);
            }
            resend();
        };
    }

    void close() {
        NeoForge.EVENT_BUS.unregister(listener);
        live.clear();
        resend();
    }

    /** A new dispatcher (after {@code /reload}): every live command goes in again. */
    private void onRegisterCommands(RegisterCommandsEvent event) {
        dispatcher = event.getDispatcher();
        installed.clear();
        for (String label : live.keySet()) {
            install(label);
        }
    }

    private void install(String label) {
        if (installed.containsKey(label)) {
            return;
        }
        CommandNode<CommandSourceStack> existing = dispatcher.getRoot().getChild(label);
        if (existing != null) {
            LOGGER.warn(
                    "Plugin command /{} was not registered: the server already has a command with"
                            + " that name (the plugin:label form still works)",
                    label);
            return;
        }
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
        installed.put(label, dispatcher.register(builder));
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
