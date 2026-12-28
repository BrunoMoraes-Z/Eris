// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.paper;

import dev.brms.eris.bridge.ChunkBridge;
import dev.brms.eris.bridge.ChunkEntities;
import dev.brms.eris.bridge.ChunkLoaded;
import dev.brms.eris.bridge.ChunkUnloading;
import dev.brms.eris.bridge.EntityBridge;
import dev.brms.eris.bridge.PlayerChunk;
import io.papermc.paper.event.packet.PlayerChunkLoadEvent;
import io.papermc.paper.event.packet.PlayerChunkUnloadEvent;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.logging.Level;
import java.util.logging.Logger;
import org.bukkit.Chunk;
import org.bukkit.entity.Entity;
import org.bukkit.event.world.ChunkLoadEvent;
import org.bukkit.event.world.ChunkPopulateEvent;
import org.bukkit.event.world.ChunkUnloadEvent;
import org.bukkit.event.world.EntitiesLoadEvent;
import org.bukkit.event.world.EntitiesUnloadEvent;

/**
 * The Bukkit events of the chunk hooks (ADR-070 track K). Each handler checks for a listener before
 * it builds anything.
 *
 * <p>Differences from Paper, both deliberate: {@code ChunkLoadEvent} comes up to one tick late and
 * block populators do not run, and {@code setSaveChunk(false)} is ignored, because it would throw
 * away the data of mods in the chunk.
 */
final class ChunkEvents {

    private static final Logger LOG = Logger.getLogger("Eris");

    private final ErisServer server;
    private final ErisPluginManager manager;
    private final Set<String> warnedSave = ConcurrentHashMap.newKeySet();

    ChunkEvents(ErisServer server, ErisPluginManager manager) {
        this.server = server;
        this.manager = manager;
    }

    void onLoad(ChunkLoaded loaded) {
        boolean load = manager.hasListeners(ChunkLoadEvent.class);
        boolean populate = loaded.newChunk() && manager.hasListeners(ChunkPopulateEvent.class);
        Chunk chunk = load || populate ? chunk(loaded.chunk()) : null;
        if (chunk == null) {
            return;
        }
        if (load) {
            manager.callEvent(new ChunkLoadEvent(chunk, loaded.newChunk()));
        }
        if (populate) {
            manager.callEvent(new ChunkPopulateEvent(chunk));
        }
    }

    void onUnload(ChunkUnloading unloading) {
        if (!manager.hasListeners(ChunkUnloadEvent.class)) {
            return;
        }
        Chunk chunk = chunk(unloading.chunk());
        if (chunk == null) {
            return;
        }
        ChunkUnloadEvent event = new ChunkUnloadEvent(chunk, true);
        manager.dispatch(
                event,
                registered -> {
                    if (!event.isSaveChunk()) {
                        event.setSaveChunk(true);
                        String name = registered.getPlugin().getName();
                        if (warnedSave.add(name)) {
                            LOG.log(
                                    Level.WARNING,
                                    "{0} asked not to save a chunk on unload (setSaveChunk(false));"
                                            + " Eris saves it anyway, because not saving would throw"
                                            + " away the data of mods. Logged once per plugin.",
                                    name);
                        }
                    }
                });
    }

    void onEntitiesLoad(ChunkEntities loaded) {
        if (!manager.hasListeners(EntitiesLoadEvent.class)) {
            return;
        }
        Chunk chunk = chunk(loaded.chunk());
        if (chunk != null) {
            manager.callEvent(new EntitiesLoadEvent(chunk, entities(loaded.entities())));
        }
    }

    void onEntitiesUnload(ChunkEntities unloading) {
        if (!manager.hasListeners(EntitiesUnloadEvent.class)) {
            return;
        }
        Chunk chunk = chunk(unloading.chunk());
        if (chunk != null) {
            manager.callEvent(new EntitiesUnloadEvent(chunk, entities(unloading.entities())));
        }
    }

    void onPlayerChunk(PlayerChunk changed) {
        Class<? extends org.bukkit.event.Event> type =
                changed.sent() ? PlayerChunkLoadEvent.class : PlayerChunkUnloadEvent.class;
        if (!manager.hasListeners(type)) {
            return;
        }
        Chunk chunk = chunk(changed.chunk());
        if (chunk == null) {
            return;
        }
        var player = server.objects().player(changed.player());
        manager.callEvent(
                changed.sent()
                        ? new PlayerChunkLoadEvent(chunk, player)
                        : new PlayerChunkUnloadEvent(chunk, player));
    }

    /** The wrapper of a chunk of a world plugins know, or null. */
    private Chunk chunk(ChunkBridge chunk) {
        return server.objects().worldByKey(chunk.worldKey()) == null
                ? null
                : server.objects().chunk(chunk);
    }

    private List<Entity> entities(List<EntityBridge> entities) {
        List<Entity> result = new ArrayList<>(entities.size());
        for (EntityBridge entity : entities) {
            result.add(server.objects().entity(entity));
        }
        return result;
    }
}
