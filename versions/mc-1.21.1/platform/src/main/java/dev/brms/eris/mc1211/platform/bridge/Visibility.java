// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.platform.bridge;

import dev.brms.eris.mc1211.platform.TrackerMixinSupport;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.Consumer;
import net.minecraft.network.protocol.game.ClientboundPlayerInfoRemovePacket;
import net.minecraft.network.protocol.game.ClientboundPlayerInfoUpdatePacket;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.Entity;
import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.neoforge.event.entity.player.PlayerEvent;

/**
 * Who is hidden from whom (ADR-022). The table is consulted by the tracker Mixin, so a hidden
 * target is never paired with the viewer again: not when the viewer leaves range and returns, not
 * when the target logs out and in (the join listener removes the tab entry the game just sent).
 * Hiding unpairs through the tracker entry, which fires NeoForge's {@code StopTracking} as the
 * game's own unpairing does; showing pairs again and fires {@code StartTracking}. A viewer's own
 * hidden set ends when the viewer leaves, as Paper's.
 */
final class Visibility implements TrackerMixinSupport.Handler {

    private final Map<UUID, Set<UUID>> hidden = new ConcurrentHashMap<>();
    private final Consumer<PlayerEvent.PlayerLoggedInEvent> joinListener = this::onJoin;
    private boolean installed;

    boolean canSee(UUID viewer, UUID target) {
        Set<UUID> set = hidden.get(viewer);
        return set == null || !set.contains(target);
    }

    @Override
    public boolean hidden(ServerPlayer viewer, Entity entity) {
        Set<UUID> set = hidden.get(viewer.getUUID());
        return set != null && set.contains(entity.getUUID());
    }

    private synchronized void install() {
        if (!installed) {
            NeoForge.EVENT_BUS.addListener(joinListener);
            TrackerMixinSupport.handler(this);
            installed = true;
        }
    }

    synchronized void close() {
        if (installed) {
            NeoForge.EVENT_BUS.unregister(joinListener);
            TrackerMixinSupport.handler(null);
            installed = false;
        }
        hidden.clear();
    }

    private static net.minecraft.server.level.ChunkMap.TrackedEntity tracked(
            ServerPlayer viewer, ServerPlayer target) {
        return viewer.serverLevel().getChunkSource().chunkMap.entityMap.get(target.getId());
    }

    private static void unpair(ServerPlayer viewer, ServerPlayer target) {
        if (viewer.connection == null) {
            return;
        }
        viewer.connection.send(new ClientboundPlayerInfoRemovePacket(List.of(target.getUUID())));
        var tracked = tracked(viewer, target);
        if (tracked != null) {
            tracked.removePlayer(viewer);
        }
    }

    void hide(ServerPlayer viewer, ServerPlayer target) {
        install();
        if (hidden.computeIfAbsent(viewer.getUUID(), id -> ConcurrentHashMap.newKeySet())
                .add(target.getUUID())) {
            unpair(viewer, target);
        }
    }

    void show(ServerPlayer viewer, ServerPlayer target) {
        Set<UUID> set = hidden.get(viewer.getUUID());
        if (set == null || !set.remove(target.getUUID())) {
            return;
        }
        if (set.isEmpty()) {
            hidden.remove(viewer.getUUID());
        }
        if (viewer.connection != null) {
            viewer.connection.send(
                    ClientboundPlayerInfoUpdatePacket.createPlayerInitializing(List.of(target)));
            var tracked = tracked(viewer, target);
            if (tracked != null) {
                tracked.removePlayer(viewer);
                tracked.updatePlayer(viewer);
            }
        }
    }

    /**
     * Swaps a player's profile so every viewer that can see it learns the new one (ADR-035, the
     * order of Paper's {@code CraftPlayer#setPlayerProfile}). For each online viewer, the viewer
     * itself included, that is not hiding the target: unpair through the tracker entry (NeoForge's
     * {@code StopTracking}) and send the tab remove; then {@code swap} runs once; then each viewer
     * gets the tab add built from the new profile and is paired again through the tracker ({@code
     * StartTracking}). A viewer that hides the target receives nothing.
     */
    void refreshProfile(ServerPlayer target, Runnable swap) {
        refreshProfile(target, swap, false);
    }

    /**
     * As {@link #refreshProfile(ServerPlayer, Runnable)}; with {@code joinWindow} the target's own
     * entry gets only the tab remove and add, no tracker work (ADR-035, Amendment A).
     */
    void refreshProfile(ServerPlayer target, Runnable swap, boolean joinWindow) {
        MinecraftServer server = target.getServer();
        List<ServerPlayer> viewers = new java.util.ArrayList<>();
        if (server != null) {
            for (ServerPlayer viewer : server.getPlayerList().getPlayers()) {
                if (viewer.connection != null && canSee(viewer.getUUID(), target.getUUID())) {
                    viewers.add(viewer);
                }
            }
        }
        List<UUID> removed = List.of(target.getUUID());
        // The tracker entry is the viewer's level's: a viewer in another dimension has none (entity
        // ids are global) and only gets the tab entries, which are server-wide.
        for (ServerPlayer viewer : viewers) {
            var tracked = joinWindow && viewer == target ? null : tracked(viewer, target);
            if (tracked != null) {
                tracked.removePlayer(viewer);
            }
            viewer.connection.send(new ClientboundPlayerInfoRemovePacket(removed));
        }
        swap.run();
        for (ServerPlayer viewer : viewers) {
            viewer.connection.send(
                    ClientboundPlayerInfoUpdatePacket.createPlayerInitializing(List.of(target)));
            var tracked = joinWindow && viewer == target ? null : tracked(viewer, target);
            if (tracked != null) {
                tracked.updatePlayer(viewer);
            }
        }
    }

    /** A viewer who left starts with nobody hidden. */
    void forgetViewer(UUID viewer) {
        hidden.remove(viewer);
    }

    /** A hidden target who logs in again: the game just told every viewer about it. */
    private void onJoin(PlayerEvent.PlayerLoggedInEvent event) {
        if (!(event.getEntity() instanceof ServerPlayer target)) {
            return;
        }
        MinecraftServer server = target.getServer();
        if (server == null) {
            return;
        }
        for (Map.Entry<UUID, Set<UUID>> entry : hidden.entrySet()) {
            if (entry.getValue().contains(target.getUUID())) {
                ServerPlayer viewer = server.getPlayerList().getPlayer(entry.getKey());
                if (viewer != null && viewer.connection != null) {
                    unpair(viewer, target);
                }
            }
        }
    }
}
