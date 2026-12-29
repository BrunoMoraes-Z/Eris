// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.platform.bridge;

import com.google.common.primitives.Ints;
import com.mojang.brigadier.Message;
import com.mojang.brigadier.context.StringRange;
import com.mojang.brigadier.suggestion.Suggestion;
import com.mojang.brigadier.suggestion.Suggestions;
import com.mojang.brigadier.suggestion.SuggestionsBuilder;
import dev.brms.eris.bridge.PlayerLocaleChange;
import dev.brms.eris.bridge.PlayerTabComplete;
import dev.brms.eris.bridge.SimpleHookPoint;
import dev.brms.eris.bridge.Suggestions.Entry;
import dev.brms.eris.mc1211.platform.ClientPacketMixinSupport;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.RejectedExecutionException;
import java.util.concurrent.ThreadPoolExecutor;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.Consumer;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.ComponentUtils;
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
        implements ClientPacketMixinSupport.Locales,
                ClientPacketMixinSupport.Completions,
                ClientPacketMixinSupport.Offers {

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
    private final SimpleHookPoint<dev.brms.eris.bridge.Suggestions> offer;
    private final ActivatingHookPoint<dev.brms.eris.bridge.Suggestions> offerActive;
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
        this.offer = new SimpleHookPoint<>("player.suggestions", logger);
        this.offerActive = new ActivatingHookPoint<>(offer, this::syncOffer);
    }

    ActivatingHookPoint<PlayerLocaleChange> localeChange() {
        return localeActive;
    }

    ActivatingHookPoint<PlayerTabComplete> tabComplete() {
        return completeActive;
    }

    ActivatingHookPoint<dev.brms.eris.bridge.Suggestions> suggestions() {
        return offerActive;
    }

    private synchronized void syncOffer() {
        if (offer.hasSubscribers()) {
            ClientPacketMixinSupport.setOffers(this);
        } else {
            ClientPacketMixinSupport.clearOffers(this);
        }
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
        ClientPacketMixinSupport.clearOffers(this);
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
                    send(listener, player, packet, request.completions());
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

    @Override
    public Consumer<Suggestions> offering(
            ServerPlayer player, String line, Consumer<Suggestions> send) {
        return suggestions -> {
            MinecraftServer server = bridge.server();
            if (server.isSameThread()) {
                offerThenSend(player, line, suggestions, send);
            } else {
                // A mod completed on a thread of its own: the plugins are asked on the server's.
                server.execute(() -> offerThenSend(player, line, suggestions, send));
            }
        };
    }

    private void offerThenSend(
            ServerPlayer player, String line, Suggestions suggestions, Consumer<Suggestions> send) {
        if (player.hasDisconnected()) {
            return;
        }
        Suggestions left = offered(player, line, suggestions);
        if (left != null) {
            send.accept(left);
        }
    }

    /**
     * What the plugins leave of {@code suggestions}: the same instance when they changed nothing,
     * null when they cancelled. As Paper, an empty list reaches them already cancelled; left that
     * way and still empty, it is the game's packet that goes out.
     */
    private Suggestions offered(ServerPlayer player, String line, Suggestions suggestions) {
        try {
            var registries = bridge.server().registryAccess();
            StringRange range = suggestions.getRange();
            List<Suggestion> list = suggestions.getList();
            List<Entry> entries = new ArrayList<>(list.size());
            // By value: a binding that edits the list builds equal entries anew.
            Map<Entry, Message> tooltips = new HashMap<>();
            for (Suggestion suggestion : list) {
                Message tooltip = suggestion.getTooltip();
                Entry entry =
                        new Entry(
                                suggestion.getText(),
                                tooltip == null
                                        ? null
                                        : Texts.toJson(
                                                ComponentUtils.fromMessage(tooltip), registries));
                entries.add(entry);
                if (tooltip != null) {
                    tooltips.put(entry, tooltip);
                }
            }
            dev.brms.eris.bridge.Suggestions request =
                    new dev.brms.eris.bridge.Suggestions(
                            bridge.ownerPlayer(player),
                            line,
                            range.getStart(),
                            range.getLength(),
                            entries);
            boolean empty = entries.isEmpty();
            request.cancelled(empty);
            offer.fire(request);
            boolean unchanged =
                    request.start() == range.getStart()
                            && request.length() == range.getLength()
                            && request.entries().equals(entries);
            if (request.cancelled() && !(empty && unchanged)) {
                return null;
            }
            if (unchanged) {
                return suggestions;
            }
            StringRange replaced =
                    StringRange.between(request.start(), request.start() + request.length());
            List<Suggestion> edited = new ArrayList<>(request.entries().size());
            for (Entry entry : request.entries()) {
                Message tooltip = tooltips.get(entry);
                if (tooltip == null && entry.tooltipJson() != null) {
                    tooltip = Texts.json(entry.tooltipJson(), registries);
                }
                edited.add(new Suggestion(replaced, entry.text(), tooltip));
            }
            return new Suggestions(replaced, edited);
        } catch (RuntimeException e) {
            // Never the line: it may hold a password.
            logger.log(System.Logger.Level.WARNING, "The suggestions hook failed", e);
            return suggestions;
        }
    }

    /** Paper's {@code handleCustomCommandSuggestions0} for a handled request. */
    private void send(
            ServerGamePacketListenerImpl listener,
            ServerPlayer player,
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
        Suggestions suggestions = builder.build();
        if (suggestions.isEmpty()) {
            return;
        }
        // As Paper, on this thread: AsyncPlayerSendSuggestionsEvent sees these too.
        if (offer.hasSubscribers()) {
            suggestions = offered(player, line, suggestions);
            if (suggestions == null) {
                return;
            }
        }
        if (suggestions.getList().size() > LIMIT) {
            suggestions =
                    new Suggestions(
                            suggestions.getRange(), suggestions.getList().subList(0, LIMIT));
        }
        listener.send(new ClientboundCommandSuggestionsPacket(packet.getId(), suggestions));
    }
}
