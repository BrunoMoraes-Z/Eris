// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.platform.bridge;

import com.google.common.primitives.Ints;
import com.mojang.brigadier.suggestion.SuggestionsBuilder;
import dev.brms.eris.bridge.PlayerLocaleChange;
import dev.brms.eris.bridge.PlayerTabComplete;
import dev.brms.eris.bridge.SimpleHookPoint;
import dev.brms.eris.mc1211.platform.ClientPacketMixinSupport;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.RejectedExecutionException;
import java.util.concurrent.ThreadPoolExecutor;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import net.minecraft.network.chat.Component;
import net.minecraft.network.protocol.game.ClientboundCommandSuggestionsPacket;
import net.minecraft.network.protocol.game.ServerboundCommandSuggestionPacket;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.server.network.ServerGamePacketListenerImpl;

/**
 * The hooks fed by the client's settings and completion packets. Both Mixin switches are off while
 * no plugin subscribes.
 *
 * <p>Completion requests leave the network thread for a small pool of their own, as Paper's do. A
 * request is dropped, unanswered, when its player already has {@link #PER_PLAYER} waiting or the
 * queue is full: handing it to the game instead would let a flood get past a plugin that cancels
 * completion. Paper's tab-spam kick and length limit are not enforced (ADR-041).
 */
final class ErisClientPacketHooks
        implements ClientPacketMixinSupport.Locales, ClientPacketMixinSupport.Completions {

    private static final int THREADS = 4;
    private static final int QUEUE = 256;
    private static final int PER_PLAYER = 8;

    /** The most suggestions of one packet, as the game itself sends. */
    private static final int LIMIT = 1000;

    private final ErisGameBridge bridge;
    private final System.Logger logger;
    private final SimpleHookPoint<PlayerLocaleChange> locale;
    private final ActivatingHookPoint<PlayerLocaleChange> localeActive;
    private final SimpleHookPoint<PlayerTabComplete> complete;
    private final ActivatingHookPoint<PlayerTabComplete> completeActive;
    private final Map<UUID, AtomicInteger> waiting = new ConcurrentHashMap<>();
    private final Object poolLock = new Object();
    private ThreadPoolExecutor pool;
    private boolean closed;

    ErisClientPacketHooks(ErisGameBridge bridge, System.Logger logger) {
        this.bridge = bridge;
        this.logger = logger;
        this.locale = new SimpleHookPoint<>("player.localeChange", logger);
        this.localeActive = new ActivatingHookPoint<>(locale, this::syncLocale);
        this.complete = new SimpleHookPoint<>("player.tabComplete", logger);
        this.completeActive = new ActivatingHookPoint<>(complete, this::syncComplete);
    }

    ActivatingHookPoint<PlayerLocaleChange> localeChange() {
        return localeActive;
    }

    ActivatingHookPoint<PlayerTabComplete> tabComplete() {
        return completeActive;
    }

    private synchronized void syncLocale() {
        if (locale.hasSubscribers()) {
            ClientPacketMixinSupport.set((ClientPacketMixinSupport.Locales) this);
        } else {
            ClientPacketMixinSupport.clear((ClientPacketMixinSupport.Locales) this);
        }
    }

    private synchronized void syncComplete() {
        if (complete.hasSubscribers()) {
            ClientPacketMixinSupport.set((ClientPacketMixinSupport.Completions) this);
        } else {
            ClientPacketMixinSupport.clear((ClientPacketMixinSupport.Completions) this);
        }
    }

    void close() {
        ClientPacketMixinSupport.clear((ClientPacketMixinSupport.Locales) this);
        ClientPacketMixinSupport.clear((ClientPacketMixinSupport.Completions) this);
        synchronized (poolLock) {
            closed = true;
            if (pool != null) {
                pool.shutdownNow();
            }
        }
    }

    @Override
    public void changing(ServerPlayer player, String language) {
        try {
            locale.fire(new PlayerLocaleChange(bridge.wrap(player), language));
        } catch (RuntimeException e) {
            logger.log(System.Logger.Level.WARNING, "The locale change hook failed", e);
        }
    }

    @Override
    public boolean intercept(
            ServerGamePacketListenerImpl listener,
            ServerPlayer player,
            ServerboundCommandSuggestionPacket packet) {
        ThreadPoolExecutor executor = executor();
        if (executor == null) {
            return false;
        }
        UUID uuid = player.getUUID();
        AtomicInteger count = waiting.computeIfAbsent(uuid, id -> new AtomicInteger());
        if (count.incrementAndGet() > PER_PLAYER) {
            count.decrementAndGet();
            return true;
        }
        try {
            executor.execute(() -> {
                try {
                    answer(listener, player, packet);
                } finally {
                    count.decrementAndGet();
                }
            });
        } catch (RejectedExecutionException full) {
            count.decrementAndGet();
        }
        return true;
    }

    /** Forgets a player who left. */
    void forget(UUID player) {
        waiting.remove(player);
    }

    private ThreadPoolExecutor executor() {
        synchronized (poolLock) {
            if (pool == null && !closed) {
                AtomicInteger ids = new AtomicInteger();
                pool =
                        new ThreadPoolExecutor(
                                THREADS,
                                THREADS,
                                30,
                                TimeUnit.SECONDS,
                                new LinkedBlockingQueue<>(QUEUE),
                                task -> {
                                    Thread thread =
                                            new Thread(
                                                    task,
                                                    "Eris tab-complete #" + ids.incrementAndGet());
                                    thread.setDaemon(true);
                                    return thread;
                                });
                pool.allowCoreThreadTimeOut(true);
            }
            return closed ? null : pool;
        }
    }

    private void answer(
            ServerGamePacketListenerImpl listener,
            ServerPlayer player,
            ServerboundCommandSuggestionPacket packet) {
        try {
            // Never wrap: the player may have left while the request waited, and wrapping would
            // list them as online again.
            PlayerTabComplete request =
                    new PlayerTabComplete(bridge.ownerPlayer(player), packet.getCommand());
            complete.fire(request);
            if (request.cancelled()) {
                return;
            }
            if (request.handled()) {
                if (!request.completions().isEmpty()) {
                    send(listener, packet, request.completions());
                }
                return;
            }
        } catch (RuntimeException e) {
            // Never the line: it may hold a password. The game answers as without plugins.
            logger.log(System.Logger.Level.WARNING, "The tab completion hook failed", e);
        }
        try {
            handOver(listener, packet);
        } catch (RuntimeException e) {
            logger.log(System.Logger.Level.WARNING, "A completion request was not handed back", e);
        }
    }

    /** As {@code PacketUtils#ensureRunningOnSameThread} queues a packet for the server thread. */
    private void handOver(
            ServerGamePacketListenerImpl listener, ServerboundCommandSuggestionPacket packet) {
        MinecraftServer server = bridge.server();
        server.executeIfPossible(() -> {
            if (!listener.shouldHandleMessage(packet)) {
                return;
            }
            try {
                listener.handleCustomCommandSuggestions(packet);
            } catch (Exception e) {
                listener.onPacketError(packet, e);
            }
        });
    }

    /** Paper's {@code handleCustomCommandSuggestions0} for a handled request. */
    private void send(
            ServerGamePacketListenerImpl listener,
            ServerboundCommandSuggestionPacket packet,
            List<PlayerTabComplete.Completion> completions) {
        String line = packet.getCommand();
        SuggestionsBuilder builder =
                new SuggestionsBuilder(line, line.length()).createOffset(line.lastIndexOf(' ') + 1);
        for (PlayerTabComplete.Completion completion : completions) {
            Component tooltip =
                    completion.tooltipJson() == null
                            ? null
                            : Texts.json(
                                    completion.tooltipJson(), bridge.server().registryAccess());
            // As Paper: a leading plus sign does not make a number.
            Integer number = Ints.tryParse(completion.text());
            if (number != null) {
                builder.suggest(number, tooltip);
            } else {
                builder.suggest(completion.text(), tooltip);
            }
        }
        var suggestions = builder.build();
        if (suggestions.isEmpty()) {
            return;
        }
        if (suggestions.getList().size() > LIMIT) {
            suggestions =
                    new com.mojang.brigadier.suggestion.Suggestions(
                            suggestions.getRange(), suggestions.getList().subList(0, LIMIT));
        }
        listener.send(new ClientboundCommandSuggestionsPacket(packet.getId(), suggestions));
    }
}
