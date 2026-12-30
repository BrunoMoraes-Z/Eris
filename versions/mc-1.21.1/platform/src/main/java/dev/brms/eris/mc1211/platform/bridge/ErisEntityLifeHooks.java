// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.platform.bridge;

import dev.brms.eris.bridge.BlockCoord;
import dev.brms.eris.bridge.EntityAdded;
import dev.brms.eris.bridge.EntityDiscard;
import dev.brms.eris.bridge.EntityRemovedFromWorld;
import dev.brms.eris.bridge.HookPoint;
import dev.brms.eris.bridge.LocationRecord;
import dev.brms.eris.bridge.PlayerRespawned;
import dev.brms.eris.bridge.PlayerTrack;
import dev.brms.eris.bridge.PlayerUntrack;
import dev.brms.eris.bridge.SimpleHookPoint;
import dev.brms.eris.mc1211.platform.EntityLifeSupport;
import java.util.function.Consumer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.tags.BlockTags;
import net.minecraft.world.entity.Entity;
import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.neoforge.common.util.FakePlayer;
import net.neoforged.neoforge.event.entity.EntityLeaveLevelEvent;
import net.neoforged.neoforge.event.entity.player.PlayerEvent;

/**
 * Entities in a world and who sees them (ADR-071 track A3). The Mixins reach {@link
 * EntityLifeSupport}, whose handler is installed only while a plugin listens to one of the hooks;
 * the NeoForge listeners of removal, unpairing and respawn likewise.
 */
final class ErisEntityLifeHooks implements EntityLifeSupport.Handler {

    private final ErisGameBridge bridge;
    private final SimpleHookPoint<EntityAdded> added;
    private final SimpleHookPoint<EntityRemovedFromWorld> removed;
    private final SimpleHookPoint<EntityDiscard> discarded;
    private final SimpleHookPoint<PlayerTrack> track;
    private final SimpleHookPoint<PlayerUntrack> untrack;
    private final SimpleHookPoint<PlayerRespawned> respawned;
    private final ActivatingHookPoint<EntityAdded> addedActive;
    private final ActivatingHookPoint<EntityRemovedFromWorld> removedActive;
    private final ActivatingHookPoint<EntityDiscard> discardedActive;
    private final ActivatingHookPoint<PlayerTrack> trackActive;
    private final ActivatingHookPoint<PlayerUntrack> untrackActive;
    private final ActivatingHookPoint<PlayerRespawned> respawnedActive;
    private final Consumer<EntityLeaveLevelEvent> leaveListener = this::onLeave;
    private final Consumer<PlayerEvent.StopTracking> stopListener = this::onStopTracking;
    private final Consumer<PlayerEvent.PlayerRespawnEvent> respawnListener = this::onRespawn;
    private boolean leaving;
    private boolean stopping;
    private boolean respawning;

    ErisEntityLifeHooks(ErisGameBridge bridge, System.Logger logger) {
        this.bridge = bridge;
        this.added = new SimpleHookPoint<>("entity.added", logger);
        this.removed = new SimpleHookPoint<>("entity.removed", logger);
        this.discarded = new SimpleHookPoint<>("entity.discarded", logger);
        this.track = new SimpleHookPoint<>("player.track", logger);
        this.untrack = new SimpleHookPoint<>("player.untrack", logger);
        this.respawned = new SimpleHookPoint<>("player.respawned", logger);
        this.addedActive = new ActivatingHookPoint<>(added, this::refresh);
        this.removedActive = new ActivatingHookPoint<>(removed, this::refresh);
        this.discardedActive = new ActivatingHookPoint<>(discarded, this::refresh);
        this.trackActive = new ActivatingHookPoint<>(track, this::refresh);
        this.untrackActive = new ActivatingHookPoint<>(untrack, this::refresh);
        this.respawnedActive = new ActivatingHookPoint<>(respawned, this::refresh);
    }

    HookPoint<EntityAdded> added() {
        return addedActive;
    }

    HookPoint<EntityRemovedFromWorld> removed() {
        return removedActive;
    }

    HookPoint<EntityDiscard> discarded() {
        return discardedActive;
    }

    HookPoint<PlayerTrack> track() {
        return trackActive;
    }

    HookPoint<PlayerUntrack> untrack() {
        return untrackActive;
    }

    HookPoint<PlayerRespawned> respawned() {
        return respawnedActive;
    }

    /** Installs and takes back what the current subscribers need. */
    private void refresh() {
        boolean reports =
                added.hasSubscribers()
                        || removed.hasSubscribers()
                        || discarded.hasSubscribers()
                        || track.hasSubscribers()
                        || untrack.hasSubscribers();
        if (reports) {
            EntityLifeSupport.set(this);
        } else {
            EntityLifeSupport.clear(this);
        }
        leaving =
                listen(
                        removed.hasSubscribers(),
                        leaving,
                        EntityLeaveLevelEvent.class,
                        leaveListener);
        stopping =
                listen(
                        untrack.hasSubscribers(),
                        stopping,
                        PlayerEvent.StopTracking.class,
                        stopListener);
        respawning =
                listen(
                        respawned.hasSubscribers(),
                        respawning,
                        PlayerEvent.PlayerRespawnEvent.class,
                        respawnListener);
    }

    private static <T extends net.neoforged.bus.api.Event> boolean listen(
            boolean wanted, boolean installed, Class<T> type, Consumer<T> listener) {
        if (wanted && !installed) {
            NeoForge.EVENT_BUS.addListener(
                    net.neoforged.bus.api.EventPriority.LOWEST, false, type, listener);
        } else if (!wanted && installed) {
            NeoForge.EVENT_BUS.unregister(listener);
        }
        return wanted;
    }

    void close() {
        EntityLifeSupport.clear(this);
        leaving = listen(false, leaving, EntityLeaveLevelEvent.class, leaveListener);
        stopping = listen(false, stopping, PlayerEvent.StopTracking.class, stopListener);
        respawning =
                listen(false, respawning, PlayerEvent.PlayerRespawnEvent.class, respawnListener);
    }

    private void onLeave(EntityLeaveLevelEvent event) {
        if (event.getLevel() instanceof ServerLevel level) {
            EntityLifeSupport.removed(event.getEntity(), level);
        }
    }

    private void onStopTracking(PlayerEvent.StopTracking event) {
        if (event.getEntity() instanceof ServerPlayer viewer && !(viewer instanceof FakePlayer)) {
            EntityLifeSupport.untracked(viewer, event.getTarget());
        }
    }

    private void onRespawn(PlayerEvent.PlayerRespawnEvent event) {
        if (!(event.getEntity() instanceof ServerPlayer player)
                || player instanceof FakePlayer
                || !player.server.isSameThread()) {
            return;
        }
        try {
            // Paper's isBedSpawn: the block where a player who died appears is a bed.
            boolean bed =
                    !event.isEndConquered()
                            && player.serverLevel()
                                    .getBlockState(player.blockPosition())
                                    .is(BlockTags.BEDS);
            LocationRecord at =
                    new LocationRecord(
                            player.level().dimension().location().toString(),
                            player.getX(),
                            player.getY(),
                            player.getZ(),
                            player.getYRot(),
                            player.getXRot());
            respawned.fire(new PlayerRespawned(bridge.wrap(player), at, bed));
        } catch (Throwable t) {
            bridge.logFailure("player respawned", t);
        }
    }

    /**
     * The bridge object of an entity that is in the world now. A respawned player is added and
     * shown before the game lists it under its id, so the player's wrapper still holds the dead
     * one: it is moved on here, as Paper's handle already is.
     */
    private dev.brms.eris.bridge.EntityBridge current(Entity entity) {
        dev.brms.eris.bridge.EntityBridge found = bridge.entity(entity);
        if (entity instanceof ServerPlayer
                && !entity.isRemoved()
                && found instanceof McPlayer known
                && known.handle() != entity) {
            known.refresh(entity);
        }
        return found;
    }

    @Override
    public void added(Entity entity, ServerLevel level) {
        if (added.hasSubscribers()) {
            try {
                added.fire(new EntityAdded(current(entity), bridge.worldOf(level)));
            } catch (Throwable t) {
                bridge.logFailure("entity added", t);
            }
        }
    }

    @Override
    public void removed(Entity entity, ServerLevel level) {
        if (removed.hasSubscribers()) {
            try {
                removed.fire(
                        new EntityRemovedFromWorld(bridge.entity(entity), bridge.worldOf(level)));
            } catch (Throwable t) {
                bridge.logFailure("entity removed", t);
            }
        }
    }

    @Override
    public void discarded(Entity entity, EntityDiscard.Cause cause) {
        if (discarded.hasSubscribers()) {
            try {
                discarded.fire(new EntityDiscard(bridge.entity(entity), cause));
            } catch (Throwable t) {
                bridge.logFailure("entity discarded", t);
            }
        }
    }

    @Override
    public void untracked(ServerPlayer viewer, Entity entity) {
        if (untrack.hasSubscribers()) {
            try {
                untrack.fire(new PlayerUntrack(bridge.wrap(viewer), bridge.entity(entity)));
            } catch (Throwable t) {
                bridge.logFailure("entity untrack", t);
            }
        }
    }

    @Override
    public boolean wantsTrack() {
        return track.hasSubscribers();
    }

    @Override
    public boolean mayTrack(ServerPlayer viewer, Entity entity) {
        if (viewer instanceof FakePlayer) {
            return true;
        }
        try {
            PlayerTrack payload =
                    new PlayerTrack(
                            (dev.brms.eris.bridge.PlayerBridge) current(viewer), current(entity));
            track.fire(payload);
            return !payload.cancelled();
        } catch (Throwable t) {
            bridge.logFailure("entity track", t);
            return true;
        }
    }

    /** The block of a spawner, for the spawn hook. */
    static dev.brms.eris.bridge.BlockRef ref(ServerLevel level, net.minecraft.core.BlockPos pos) {
        return new dev.brms.eris.bridge.BlockRef(
                level.dimension().location().toString(),
                new BlockCoord(pos.getX(), pos.getY(), pos.getZ()));
    }
}
