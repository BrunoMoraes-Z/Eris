// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.platform.bridge;

import dev.brms.eris.bridge.ChunkBridge;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.BooleanSupplier;
import net.minecraft.Util;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.StringTag;
import net.minecraft.nbt.Tag;
import net.minecraft.nbt.visitors.CollectFields;
import net.minecraft.nbt.visitors.FieldSelector;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ChunkResult;
import net.minecraft.server.level.ServerChunkCache;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.TicketType;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.chunk.ChunkAccess;
import net.minecraft.world.level.chunk.LevelChunk;
import net.minecraft.world.level.chunk.status.ChunkStatus;

/**
 * Chunk loading for the bridge, public vanilla API only (ADR-009 decision 4). It never blocks the
 * server thread and never blocks a caller waiting for the server thread:
 *
 * <ol>
 *   <li>the request hops to the server thread ({@code server.execute}; inline when already there);
 *   <li>{@code generate == false}: the chunk file is scanned through {@code
 *       ChunkMap.chunkScanner()} (the IO worker, which also sees writes not yet flushed); the chunk
 *       exists only if its persisted {@code Status} is {@code minecraft:full}, which is Paper's
 *       rule ({@code CraftWorld#isChunkGenerated}: persisted status FULL); anything else completes
 *       empty without creating a holder;
 *   <li>{@code ServerChunkCache.getChunkFuture(x, z, FULL, true)} is called from the vanilla
 *       background executor, because on the server thread it blocks ({@code managedBlock}); off
 *       that thread it queues the work on the main-thread executor and chains the holder future;
 *   <li>the result is delivered with {@code whenCompleteAsync(..., server)}, so every dependent
 *       stage runs on the server thread, after a short platform ticket was added (vanilla's own
 *       {@code UNKNOWN} ticket lasts one tick).
 * </ol>
 *
 * Pending futures are tracked per world key and completed empty on world unload and server stop.
 * After {@link #close()} nothing that would need a later tick is waited for, and a thread blocked
 * on a load is released once the server ended (ADR-022 Amendment F, {@link LoadFuture}).
 */
final class ChunkLoads {

    /** Keeps a chunk loaded for a moment after an asynchronous load completed. */
    static final TicketType<ChunkPos> ASYNC_LOAD =
            TicketType.create("eris_async_load", Comparator.comparingLong(ChunkPos::toLong), 20);

    /**
     * Keeps the chunk while an asynchronous load runs. Vanilla's own {@code UNKNOWN} ticket lasts
     * one tick, which is enough for the blocking server-thread load but not for a load that spans
     * ticks: the holder would drop and the future fail as "unloaded". No timeout: a slow load must
     * not expire on a running server. Removed when the load ends, and every pending load ends at
     * unload or stop.
     */
    static final TicketType<ChunkPos> ASYNC_LOADING =
            TicketType.create("eris_async_loading", Comparator.comparingLong(ChunkPos::toLong));

    private static final String FULL_STATUS =
            BuiltInRegistries.CHUNK_STATUS.getKey(ChunkStatus.FULL).toString();

    private final ErisGameBridge bridge;
    private final MinecraftServer server;
    private final Map<String, Set<LoadFuture<Optional<ChunkBridge>>>> pending =
            new ConcurrentHashMap<>();
    private final BooleanSupplier serverEnded;
    private volatile boolean closed;

    ChunkLoads(ErisGameBridge bridge) {
        this(bridge, AsyncReads.serverEnded(bridge.server()));
    }

    /** The end of the server is a parameter for the tests. */
    ChunkLoads(ErisGameBridge bridge, BooleanSupplier serverEnded) {
        this.bridge = bridge;
        this.server = bridge.server();
        this.serverEnded = serverEnded;
    }

    CompletableFuture<Optional<ChunkBridge>> load(
            McWorld world, int x, int z, boolean generate, boolean urgent) {
        LoadFuture<Optional<ChunkBridge>> result = new LoadFuture<>(serverEnded);
        // Once closed, only the server thread can still be answered: inline, for a loaded chunk.
        if (bridge.isStopping() || server.isStopped() || (closed && !server.isSameThread())) {
            result.abandon(Optional.empty());
            return result;
        }
        Set<LoadFuture<Optional<ChunkBridge>>> forWorld =
                pending.computeIfAbsent(world.key(), k -> ConcurrentHashMap.newKeySet());
        forWorld.add(result);
        result.whenComplete((r, t) -> forWorld.remove(result));
        if (closed && !server.isSameThread()) {
            result.abandon(Optional.empty()); // close() may have drained before the add
            return result;
        }
        server.execute(() -> start(world, x, z, generate, result));
        return result;
    }

    /** Completes every pending load of a world with empty (world unload). */
    void drain(String worldKey) {
        Set<LoadFuture<Optional<ChunkBridge>>> forWorld = pending.remove(worldKey);
        if (forWorld != null) {
            for (LoadFuture<Optional<ChunkBridge>> future : new ArrayList<>(forWorld)) {
                future.complete(Optional.empty());
            }
        }
    }

    /** Completes every pending load with empty (server stop, bridge close). */
    void drainAll() {
        for (String key : List.copyOf(pending.keySet())) {
            Set<LoadFuture<Optional<ChunkBridge>>> forWorld = pending.remove(key);
            if (forWorld != null) {
                new ArrayList<>(forWorld).forEach(load -> load.abandon(Optional.empty()));
            }
        }
    }

    /**
     * The server thread will run no more queued work that a caller may be waiting for, so it is
     * stopping: completes the pending loads empty, and later ones too unless the chunk is already
     * loaded and the caller is on the server thread. Not the bridge's stopping flag: a plugin's
     * {@code onDisable} still loads and captures synchronously.
     */
    void close() {
        closed = true;
        drainAll();
    }

    private void start(
            McWorld world,
            int x,
            int z,
            boolean generate,
            LoadFuture<Optional<ChunkBridge>> result) {
        try {
            ServerLevel level = world.levelOrNull();
            if (level == null || bridge.isStopping() || result.isDone()) {
                giveUp(result);
                return;
            }
            ServerChunkCache cache = level.getChunkSource();
            if (cache.getChunkNow(x, z) != null) {
                hold(level, x, z);
                result.complete(Optional.of(new McChunk(bridge, world, x, z)));
                return;
            }
            if (closed) {
                result.abandon(Optional.empty());
                return;
            }
            if (generate) {
                requestFull(world, level, x, z, result);
                return;
            }
            ChunkPos pos = new ChunkPos(x, z);
            CollectFields fields = new CollectFields(new FieldSelector(StringTag.TYPE, "Status"));
            cache.chunkMap
                    .chunkScanner()
                    .scanChunk(pos, fields)
                    .whenCompleteAsync(
                            (ignored, failure) -> {
                                if (failure != null || !isFull(fields.getResult())) {
                                    result.complete(Optional.empty());
                                } else if (world.levelOrNull() == level
                                        && !bridge.isStopping()
                                        && !result.isDone()) {
                                    requestFull(world, level, x, z, result);
                                } else {
                                    giveUp(result);
                                }
                            },
                            server);
        } catch (Throwable t) {
            bridge.logFailure("chunk load", t);
            giveUp(result);
        }
    }

    /** Ends a load without a chunk: abandoned when the server is stopping, else just empty. */
    private void giveUp(LoadFuture<Optional<ChunkBridge>> result) {
        if (closed || bridge.isStopping() || serverEnded.getAsBoolean()) {
            result.abandon(Optional.empty());
        } else {
            result.complete(Optional.empty());
        }
    }

    /** Whether the scanned tag says the chunk was saved fully generated. */
    static boolean isFull(Tag scanned) {
        return scanned instanceof CompoundTag tag && FULL_STATUS.equals(tag.getString("Status"));
    }

    private void requestFull(
            McWorld world,
            ServerLevel level,
            int x,
            int z,
            LoadFuture<Optional<ChunkBridge>> result) {
        ServerChunkCache cache = level.getChunkSource();
        ChunkPos pos = new ChunkPos(x, z);
        cache.addRegionTicket(ASYNC_LOADING, pos, 0, pos);
        result.whenComplete((done, failure) -> {
            // Removal is a server-thread operation. drain and drainAll complete (and so release)
            // every pending load on unload and server stop.
            if (!server.isStopped()) {
                server.execute(() -> cache.removeRegionTicket(ASYNC_LOADING, pos, 0, pos));
            }
        });
        // Off the server thread getChunkFuture queues the work and returns without blocking.
        Util.backgroundExecutor()
                .execute(() -> {
                    try {
                        cache.getChunkFuture(x, z, ChunkStatus.FULL, true)
                                .whenCompleteAsync(
                                        (chunkResult, failure) ->
                                                deliver(
                                                        world,
                                                        level,
                                                        x,
                                                        z,
                                                        chunkResult,
                                                        failure,
                                                        result),
                                        server);
                    } catch (Throwable t) {
                        bridge.logFailure("chunk load", t);
                        giveUp(result);
                    }
                });
    }

    private void deliver(
            McWorld world,
            ServerLevel level,
            int x,
            int z,
            ChunkResult<ChunkAccess> chunkResult,
            Throwable failure,
            LoadFuture<Optional<ChunkBridge>> result) {
        try {
            if (failure != null
                    || chunkResult == null
                    || !chunkResult.isSuccess()
                    || world.levelOrNull() != level
                    || bridge.isStopping()
                    || !server.isSameThread()) {
                giveUp(result);
                return;
            }
            // The future's own value, not getChunkNow: the visible chunk map is only promoted at
            // the next tick, so getChunkNow can still answer null for a chunk that just finished.
            if (!(chunkResult.orElse(null) instanceof LevelChunk)) {
                result.complete(Optional.empty());
                return;
            }
            hold(level, x, z);
            result.complete(Optional.of(new McChunk(bridge, world, x, z)));
        } catch (Throwable t) {
            bridge.logFailure("chunk load", t);
            giveUp(result);
        }
    }

    private static void hold(ServerLevel level, int x, int z) {
        ChunkPos pos = new ChunkPos(x, z);
        level.getChunkSource().addRegionTicket(ASYNC_LOAD, pos, 0, pos);
    }

    /**
     * Synchronous load on the server thread. Blocks the way vanilla's own {@code getChunk} does
     * (the server keeps running its queued tasks while it waits). With {@code generate == false} a
     * chunk that is not saved as fully generated is not created.
     */
    ChunkAccess loadNow(McWorld world, int x, int z, boolean generate) {
        ServerLevel level = world.levelOrNull();
        if (level == null) {
            return null;
        }
        LevelChunk unloading = world.unloadingChunk(x, z);
        if (unloading != null) {
            // Before anything else, and without a ticket: a load now would read the old file.
            return unloading;
        }
        LevelChunk loaded = level.getChunkSource().getChunkNow(x, z);
        if (loaded != null) {
            hold(level, x, z);
            return loaded;
        }
        if (!generate) {
            CollectFields fields = new CollectFields(new FieldSelector(StringTag.TYPE, "Status"));
            CompletableFuture<Void> scan =
                    level.getChunkSource()
                            .chunkMap
                            .chunkScanner()
                            .scanChunk(new ChunkPos(x, z), fields);
            server.managedBlock(scan::isDone);
            if (scan.isCompletedExceptionally() || !isFull(fields.getResult())) {
                return null;
            }
        }
        ChunkAccess chunk = level.getChunk(x, z);
        hold(level, x, z);
        return chunk;
    }
}
