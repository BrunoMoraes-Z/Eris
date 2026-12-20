// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.platform.command;

import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.function.BooleanSupplier;
import java.util.function.Consumer;
import java.util.function.Function;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.TickTask;
import net.minecraft.server.level.ServerPlayer;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * Resends the command tree to players whose permission answers changed (ADR-014, Amendment A.8.3
 * item 7), so the client's suggestions follow what {@code canUse} now says. Requests may arrive on
 * any thread; they are collected and flushed once on the server thread, which also resyncs the
 * origin registry first (A.8.7.4). Vanilla resends the tree only when a player's operator level
 * changes (verified with javap on 21.1.268: {@code PlayerList.sendPlayerPermissionLevel} is the
 * only caller of {@code Commands.sendCommands} besides the integrated server), not after {@code
 * /reload}, so {@link #requestAll} covers the reload.
 */
public final class CommandTreeResender {

    private static final Logger LOGGER = LoggerFactory.getLogger("eris");

    private final MinecraftServer server;
    private final BooleanSupplier providersExist;
    private final Function<UUID, ServerPlayer> lookup;
    private final Consumer<ServerPlayer> sender;
    private final Set<UUID> pending = ConcurrentHashMap.newKeySet();
    private final AtomicBoolean scheduled = new AtomicBoolean();

    public CommandTreeResender(MinecraftServer server, BooleanSupplier providersExist) {
        this(
                server,
                providersExist,
                id -> server.getPlayerList().getPlayer(id),
                player -> server.getCommands().sendCommands(player));
    }

    /** With a custom player lookup and sender, for tests. */
    public CommandTreeResender(
            MinecraftServer server,
            BooleanSupplier providersExist,
            Function<UUID, ServerPlayer> lookup,
            Consumer<ServerPlayer> sender) {
        this.server = server;
        this.providersExist = providersExist;
        this.lookup = lookup;
        this.sender = sender;
    }

    /** Asks for a resend to every online player (after {@code /reload}); main thread only. */
    public void requestAll() {
        if (!providersExist.getAsBoolean()) {
            return;
        }
        for (ServerPlayer player : server.getPlayerList().getPlayers()) {
            request(player.getUUID());
        }
    }

    /** Asks for a resend to {@code subject}; a no-op while no provider exists. */
    public void request(UUID subject) {
        if (!providersExist.getAsBoolean()) {
            return;
        }
        pending.add(subject);
        if (scheduled.compareAndSet(false, true)) {
            // Always queued, never run inline: MinecraftServer.execute runs the task at once when
            // called on the server thread outside a task. An inline flush would send the tree
            // from inside whatever asked for it, and sending evaluates canUse, which can create
            // a plugin player wrapper, which asks for another resend: an unbounded recursion (a
            // quit hook did exactly that: its wrapper was dropped, the flush recreated it).
            // Queued, the flush also runs after the quitting player left the player list.
            server.tell(new TickTask(server.getTickCount(), this::flush));
        }
    }

    private void flush() {
        scheduled.set(false);
        List<UUID> batch = new ArrayList<>(pending.size());
        for (UUID id : pending) {
            if (pending.remove(id)) {
                batch.add(id);
            }
        }
        if (batch.isEmpty()) {
            return;
        }
        try {
            var root = server.getCommands().getDispatcher().getRoot();
            if (root instanceof ErisRootNode eris) {
                eris.origins().sync();
            }
            for (UUID id : batch) {
                ServerPlayer player = lookup.apply(id);
                if (player != null) {
                    sender.accept(player);
                }
            }
        } catch (RuntimeException e) {
            LOGGER.warn("Eris could not resend the command tree", e);
        }
    }
}
