// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.platform.bridge;

import com.mojang.brigadier.tree.CommandNode;
import com.mojang.brigadier.tree.RootCommandNode;
import dev.brms.eris.bridge.HookPoint;
import dev.brms.eris.bridge.PlayerCommandList;
import dev.brms.eris.bridge.SimpleHookPoint;
import dev.brms.eris.mc1211.platform.CommandListSupport;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import net.minecraft.commands.SharedSuggestionProvider;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.TickTask;
import net.minecraft.server.level.ServerPlayer;
import net.neoforged.neoforge.common.util.FakePlayer;

/**
 * The command list hook (ADR-069 track 2). While a plugin listens every send of the command tree is
 * queued, one per player however often it was asked for, and built in a task on the server thread.
 * A queued send goes out whatever happens to the listeners meanwhile.
 */
final class ErisCommandListHooks implements CommandListSupport.Handler {

    private final ErisGameBridge bridge;
    private final System.Logger logger;
    private final SimpleHookPoint<PlayerCommandList> commandList;
    private final ActivatingHookPoint<PlayerCommandList> active;
    private final Set<UUID> queued = ConcurrentHashMap.newKeySet();
    // Server thread: the player whose queued tree is being built and sent right now.
    private UUID sending;
    // Server thread: the queued send has passed the gate; a further one comes from inside it.
    private boolean started;
    private boolean failed;
    // Guarded by this.
    private boolean closed;

    ErisCommandListHooks(ErisGameBridge bridge, System.Logger logger) {
        this.bridge = bridge;
        this.logger = logger;
        this.commandList = new SimpleHookPoint<>("player.commandList", logger);
        this.active = new ActivatingHookPoint<>(commandList, this::sync);
    }

    HookPoint<PlayerCommandList> hook() {
        return active;
    }

    private synchronized void sync() {
        if (!closed) {
            CommandListSupport.set(commandList.hasSubscribers() ? this : null);
        }
    }

    synchronized void close() {
        closed = true;
        CommandListSupport.clear(this);
    }

    @Override
    public boolean defers(ServerPlayer player) {
        try {
            MinecraftServer server = player.server;
            if (player instanceof FakePlayer) {
                return false;
            }
            UUID id = player.getUUID();
            if (server.isSameThread() && id.equals(sending)) {
                // The queued send itself goes through; one asked for from inside it (from the
                // event) is dropped, or a handler that calls updateCommands would loop for ever.
                boolean nested = started;
                started = true;
                return nested;
            }
            if (queued.add(id)) {
                // Always queued: execute() would run at once on the server thread.
                server.tell(new TickTask(server.getTickCount(), () -> send(server, id)));
            }
            return true;
        } catch (Throwable t) {
            failed("defer", t);
            return false;
        }
    }

    private void send(MinecraftServer server, UUID id) {
        queued.remove(id);
        ServerPlayer player = server.getPlayerList().getPlayer(id);
        if (player == null) {
            return;
        }
        sending = id;
        started = false;
        try {
            server.getCommands().sendCommands(player);
        } catch (Throwable t) {
            failed("send", t);
        } finally {
            sending = null;
        }
    }

    @Override
    public void edit(ServerPlayer player, RootCommandNode<SharedSuggestionProvider> root) {
        try {
            if (!commandList.hasSubscribers()
                    || player instanceof FakePlayer
                    || !player.getUUID().equals(sending)
                    || !player.server.isSameThread()) {
                return;
            }
            List<String> labels = new ArrayList<>(root.getChildren().size());
            for (CommandNode<SharedSuggestionProvider> child : root.getChildren()) {
                labels.add(child.getName());
            }
            PlayerCommandList event = new PlayerCommandList(bridge.wrap(player), labels);
            commandList.fire(event);
            Set<String> hidden = event.hidden();
            if (!hidden.isEmpty()) {
                root.getChildren().removeIf(child -> hidden.contains(child.getName()));
            }
        } catch (Throwable t) {
            failed("edit", t);
        }
    }

    private void failed(String what, Throwable t) {
        if (!failed) {
            failed = true;
            logger.log(System.Logger.Level.WARNING, "Eris command list hook failed: " + what, t);
        }
    }
}
