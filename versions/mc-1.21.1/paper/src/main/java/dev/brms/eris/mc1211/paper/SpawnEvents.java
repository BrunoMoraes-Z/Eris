// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.paper;

import com.destroystokyo.paper.event.entity.EntityAddToWorldEvent;
import com.destroystokyo.paper.event.entity.EntityRemoveFromWorldEvent;
import com.destroystokyo.paper.event.player.PlayerPostRespawnEvent;
import dev.brms.eris.bridge.BlockRef;
import dev.brms.eris.bridge.EntityAdded;
import dev.brms.eris.bridge.EntityDiscard;
import dev.brms.eris.bridge.EntityRemovedFromWorld;
import dev.brms.eris.bridge.EntitySpawn;
import dev.brms.eris.bridge.PlayerRespawned;
import dev.brms.eris.bridge.PlayerTrack;
import dev.brms.eris.bridge.PlayerUntrack;
import dev.brms.eris.bridge.SpawnSource;
import io.papermc.paper.event.player.PlayerTrackEntityEvent;
import io.papermc.paper.event.player.PlayerUntrackEntityEvent;
import org.bukkit.block.CreatureSpawner;
import org.bukkit.block.TrialSpawner;
import org.bukkit.entity.Entity;
import org.bukkit.entity.Player;
import org.bukkit.event.entity.CreatureSpawnEvent.SpawnReason;
import org.bukkit.event.entity.EntityRemoveEvent;
import org.bukkit.event.entity.EntitySpawnEvent;
import org.bukkit.event.entity.SpawnerSpawnEvent;
import org.bukkit.event.entity.TrialSpawnerSpawnEvent;

/**
 * Spawn, tracking and respawn events (ADR-071 track A3). Each handler checks for a listener before
 * it builds anything.
 */
final class SpawnEvents {

    private final ErisServer server;
    private final ErisPluginManager manager;

    SpawnEvents(ErisServer server, ErisPluginManager manager) {
        this.server = server;
        this.manager = manager;
    }

    /**
     * The Bukkit reason of the game's spawn type, as Paper passes it where the type settles it;
     * {@code DEFAULT} for a type whose sites differ (summoned, event, conversion, structure) and
     * when the game gives none.
     */
    @SuppressWarnings("deprecation") // CHUNK_GEN, which Paper still passes
    static SpawnReason reason(EntitySpawn spawn) {
        String name = spawn.origin().map(SpawnSource::reason).orElse("");
        return switch (name) {
            case "natural" -> SpawnReason.NATURAL;
            case "chunk_generation" -> SpawnReason.CHUNK_GEN;
            case "spawner" -> SpawnReason.SPAWNER;
            case "trial_spawner" -> SpawnReason.TRIAL_SPAWNER;
            case "breeding" -> SpawnReason.BREEDING;
            case "jockey" -> SpawnReason.JOCKEY;
            case "reinforcement" -> SpawnReason.REINFORCEMENTS;
            case "spawn_egg" -> SpawnReason.SPAWNER_EGG;
            case "dispenser" -> SpawnReason.DISPENSE_EGG;
            case "command" -> SpawnReason.COMMAND;
            case "patrol" -> SpawnReason.PATROL;
            default -> SpawnReason.DEFAULT;
        };
    }

    /**
     * {@code SpawnerSpawnEvent} or {@code TrialSpawnerSpawnEvent}, before the event of the entity's
     * kind, as Paper's spawners call it. Only the root a spawner made carries its block.
     *
     * @return whether a plugin refused, so no further spawn event is called
     */
    boolean onSpawnerSpawn(EntitySpawn spawn) {
        SpawnSource origin = spawn.origin().orElse(null);
        if (origin == null || origin.spawner().isEmpty()) {
            return false;
        }
        boolean trial = origin.reason().equals("trial_spawner");
        if (!manager.wants(
                trial ? TrialSpawnerSpawnEvent.class : SpawnerSpawnEvent.class, spawn.vetoed())) {
            return false;
        }
        Entity entity = server.objects().entity(spawn.entity());
        Object state = state(origin.spawner().get());
        // As Paper, a spawner cart passes no block.
        EntitySpawnEvent event =
                trial
                        ? new TrialSpawnerSpawnEvent(
                                entity, state instanceof TrialSpawner found ? found : null)
                        : new SpawnerSpawnEvent(
                                entity, state instanceof CreatureSpawner found ? found : null);
        manager.dispatch(event, spawn.vetoed());
        if (spawn.vetoed() || !event.isCancelled()) {
            return false;
        }
        spawn.cancelled(true);
        if (entity instanceof ErisEntity refused) {
            refused.notAdded();
        }
        return true;
    }

    private Object state(BlockRef ref) {
        ErisWorld world = server.objects().worldByKey(ref.worldKey());
        return world == null
                ? null
                : world.getBlockAt(ref.pos().x(), ref.pos().y(), ref.pos().z()).getState();
    }

    void onAdded(EntityAdded added) {
        if (manager.hasListeners(EntityAddToWorldEvent.class)) {
            manager.callEvent(
                    new EntityAddToWorldEvent(
                            server.objects().entity(added.entity()),
                            server.objects().world(added.world())));
        }
    }

    void onRemoved(EntityRemovedFromWorld removed) {
        if (manager.hasListeners(EntityRemoveFromWorldEvent.class)) {
            manager.callEvent(
                    new EntityRemoveFromWorldEvent(
                            server.objects().reported(removed.entity()),
                            server.objects().world(removed.world())));
        }
    }

    @SuppressWarnings("removal") // Paper marks the event for removal and still fires it
    void onDiscarded(EntityDiscard discard) {
        if (manager.hasListeners(EntityRemoveEvent.class)) {
            manager.callEvent(
                    new EntityRemoveEvent(
                            server.objects().entity(discard.entity()),
                            EntityRemoveEvent.Cause.valueOf(discard.cause().name())));
        }
    }

    void onTrack(PlayerTrack track) {
        if (manager.hasListeners(PlayerTrackEntityEvent.class)) {
            PlayerTrackEntityEvent event =
                    new PlayerTrackEntityEvent(
                            server.objects().player(track.player()),
                            server.objects().entity(track.entity()));
            manager.callEvent(event);
            track.cancelled(event.isCancelled());
        }
    }

    void onUntrack(PlayerUntrack untrack) {
        if (manager.hasListeners(PlayerUntrackEntityEvent.class)) {
            manager.callEvent(
                    new PlayerUntrackEntityEvent(
                            (Player) server.objects().reported(untrack.player()),
                            server.objects().reported(untrack.entity())));
        }
    }

    void onRespawned(PlayerRespawned respawned) {
        if (manager.hasListeners(PlayerPostRespawnEvent.class)) {
            manager.callEvent(
                    new PlayerPostRespawnEvent(
                            server.objects().player(respawned.player()),
                            server.objects().location(respawned.location()),
                            respawned.bed()));
        }
    }
}
