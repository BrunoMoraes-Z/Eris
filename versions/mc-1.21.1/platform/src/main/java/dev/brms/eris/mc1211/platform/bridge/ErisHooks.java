// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.platform.bridge;

import dev.brms.eris.bridge.HookPoint;
import dev.brms.eris.bridge.PlayerChangedWorld;
import dev.brms.eris.bridge.PlayerChat;
import dev.brms.eris.bridge.PlayerHooks;
import dev.brms.eris.bridge.PlayerJoin;
import dev.brms.eris.bridge.PlayerQuit;
import dev.brms.eris.bridge.PlayerRespawn;
import dev.brms.eris.bridge.SimpleHookPoint;
import java.util.function.Consumer;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerPlayer;
import net.neoforged.bus.api.EventPriority;
import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.neoforge.event.ServerChatEvent;
import net.neoforged.neoforge.event.entity.player.PlayerEvent;

/**
 * Fires the player hooks from the NeoForge events (ADR-008). Every listener starts with the {@code
 * hasSubscribers()} gate, so an event nobody subscribed to costs one volatile read and allocates
 * nothing.
 *
 * <ul>
 *   <li>join: {@code PlayerLoggedInEvent}, fired by {@code PlayerList.placeNewPlayer} on the main
 *       thread after the player is in the world;
 *   <li>quit: {@code PlayerLoggedOutEvent}, fired by {@code PlayerList.remove} before the player
 *       leaves the list, so the quit hook still sees the player online;
 *   <li>chat: {@code ServerChatEvent} at {@link #CHAT_PRIORITY}, skipped when a mod cancelled it.
 *       {@code ServerGamePacketListenerImpl.handleChat} reaches the event through {@code
 *       server.execute}, so it fires on the main thread (verified in 21.1.268).
 * </ul>
 */
final class ErisHooks implements PlayerHooks {

    /**
     * Mods that decorate or filter chat run at NORMAL; plugins see the result. MONITOR-style
     * observers of the final message run later still.
     */
    static final EventPriority CHAT_PRIORITY = EventPriority.LOW;

    private final Consumer<PlayerEvent.PlayerLoggedInEvent> joinListener = this::onJoin;
    private final Consumer<PlayerEvent.PlayerLoggedOutEvent> quitListener = this::onQuit;
    private final Consumer<ServerChatEvent> chatListener = this::onChat;
    private final ErisGameBridge bridge;
    private final SimpleHookPoint<PlayerJoin> join;
    private final SimpleHookPoint<PlayerQuit> quit;
    private final SimpleHookPoint<PlayerChat> chat;
    private final SimpleHookPoint<PlayerChangedWorld> changedWorld;
    private final SimpleHookPoint<PlayerRespawn> respawn;

    ErisHooks(ErisGameBridge bridge, System.Logger logger) {
        this.bridge = bridge;
        this.join = new SimpleHookPoint<>("player.join", logger);
        this.quit = new SimpleHookPoint<>("player.quit", logger);
        this.chat = new SimpleHookPoint<>("player.chat", logger);
        // M2: these exist but are not fired yet (roadmap M2, platform track).
        this.changedWorld = new SimpleHookPoint<>("player.changedWorld", logger);
        this.respawn = new SimpleHookPoint<>("player.respawn", logger);
        NeoForge.EVENT_BUS.addListener(joinListener);
        NeoForge.EVENT_BUS.addListener(quitListener);
        NeoForge.EVENT_BUS.addListener(CHAT_PRIORITY, false, ServerChatEvent.class, chatListener);
    }

    @Override
    public HookPoint<PlayerJoin> join() {
        return join;
    }

    @Override
    public HookPoint<PlayerQuit> quit() {
        return quit;
    }

    @Override
    public HookPoint<PlayerChat> chat() {
        return chat;
    }

    @Override
    public HookPoint<PlayerChangedWorld> changedWorld() {
        return changedWorld;
    }

    @Override
    public HookPoint<PlayerRespawn> respawn() {
        return respawn;
    }

    void close() {
        NeoForge.EVENT_BUS.unregister(joinListener);
        NeoForge.EVENT_BUS.unregister(quitListener);
        NeoForge.EVENT_BUS.unregister(chatListener);
    }

    private void onJoin(PlayerEvent.PlayerLoggedInEvent event) {
        if (!join.hasSubscribers() || !(event.getEntity() instanceof ServerPlayer player)) {
            return;
        }
        join.fire(new PlayerJoin(bridge.wrap(player)));
    }

    private void onQuit(PlayerEvent.PlayerLoggedOutEvent event) {
        if (!(event.getEntity() instanceof ServerPlayer player)) {
            return;
        }
        try {
            if (quit.hasSubscribers()) {
                quit.fire(new PlayerQuit(bridge.wrap(player)));
            }
        } finally {
            bridge.forget(player);
        }
    }

    private void onChat(ServerChatEvent event) {
        if (!chat.hasSubscribers()) {
            return;
        }
        String raw = event.getRawText();
        PlayerChat message = new PlayerChat(bridge.wrap(event.getPlayer()), raw);
        chat.fire(message);
        if (message.cancelled()) {
            event.setCanceled(true);
        } else if (!raw.equals(message.message())) {
            // Only a rewrite replaces the text, so decoration other mods applied survives.
            event.setMessage(Component.literal(message.message()));
        }
    }
}
