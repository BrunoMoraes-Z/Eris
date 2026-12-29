// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.platform.bridge;

import dev.brms.eris.bridge.ChunkCoord;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.Consumer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.TicketType;
import net.minecraft.world.level.ChunkPos;
import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.neoforge.event.tick.LevelTickEvent;

/**
 * The chunk tickets of plugins in one level (ADR-066 Amendment A). The record here, chunk to owner
 * names, is the truth; the game holds one ticket per chunk with an owner. Nothing is saved. While a
 * ticket exists the level is kept ticking without players, as a forced chunk would.
 *
 * <p>Changes are made on the server thread; the two lists can be read from any thread.
 */
final class McPluginTickets {

    private static final TicketType<ChunkPos> TYPE =
            TicketType.create("eris:plugin", Comparator.comparingLong(ChunkPos::toLong));

    /** Ticket level 31, entity ticking, as Paper's plugin tickets. */
    private static final int DISTANCE = 2;

    private final ServerLevel level;
    private final Map<Long, List<String>> owners = new ConcurrentHashMap<>();
    private Consumer<LevelTickEvent.Pre> keepTicking;

    McPluginTickets(ServerLevel level) {
        this.level = level;
    }

    ServerLevel level() {
        return level;
    }

    /** Whether the tick listener is registered, which it is exactly while there are tickets. */
    boolean keepsTicking() {
        return keepTicking != null;
    }

    /** Records the ticket; the caller loads the chunk afterwards. */
    boolean add(int chunkX, int chunkZ, String owner) {
        long key = ChunkPos.asLong(chunkX, chunkZ);
        List<String> held = owners.getOrDefault(key, List.of());
        if (held.contains(owner)) {
            return false;
        }
        List<String> more = new ArrayList<>(held);
        more.add(owner);
        owners.put(key, List.copyOf(more));
        if (held.isEmpty()) {
            ChunkPos pos = new ChunkPos(chunkX, chunkZ);
            level.getChunkSource().addRegionTicket(TYPE, pos, DISTANCE, pos);
        }
        listen();
        return true;
    }

    boolean remove(int chunkX, int chunkZ, String owner) {
        long key = ChunkPos.asLong(chunkX, chunkZ);
        List<String> held = owners.get(key);
        if (held == null || !held.contains(owner)) {
            return false;
        }
        List<String> fewer = new ArrayList<>(held);
        fewer.remove(owner);
        if (fewer.isEmpty()) {
            owners.remove(key);
            ChunkPos pos = new ChunkPos(chunkX, chunkZ);
            level.getChunkSource().removeRegionTicket(TYPE, pos, DISTANCE, pos);
            if (owners.isEmpty()) {
                unlisten();
            }
        } else {
            owners.put(key, List.copyOf(fewer));
        }
        return true;
    }

    void removeAll(String owner) {
        for (long key : new ArrayList<>(owners.keySet())) {
            remove(ChunkPos.getX(key), ChunkPos.getZ(key), owner);
        }
    }

    List<String> owners(int chunkX, int chunkZ) {
        return owners.getOrDefault(ChunkPos.asLong(chunkX, chunkZ), List.of());
    }

    Map<String, List<ChunkCoord>> byOwner() {
        Map<String, List<ChunkCoord>> result = new HashMap<>();
        owners.forEach((key, names) -> {
            ChunkCoord chunk = new ChunkCoord(ChunkPos.getX(key), ChunkPos.getZ(key));
            for (String name : names) {
                result.computeIfAbsent(name, n -> new ArrayList<>()).add(chunk);
            }
        });
        result.replaceAll((name, chunks) -> List.copyOf(chunks));
        return Map.copyOf(result);
    }

    /** The level goes: its game tickets go with it, only the listener has to be taken away. */
    void drop() {
        owners.clear();
        unlisten();
    }

    // NeoForge posts the event right before ServerLevel#tick, which counts the ticks without
    // players and stops the entities above 300.
    private void listen() {
        if (keepTicking != null) {
            return;
        }
        keepTicking =
                event -> {
                    if (event.getLevel() == level) {
                        level.resetEmptyTime();
                    }
                };
        NeoForge.EVENT_BUS.addListener(LevelTickEvent.Pre.class, keepTicking);
    }

    private void unlisten() {
        if (keepTicking != null) {
            NeoForge.EVENT_BUS.unregister(keepTicking);
            keepTicking = null;
        }
    }
}
