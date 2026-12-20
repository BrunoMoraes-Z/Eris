// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.bridge;

import java.util.List;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;

/**
 * A loaded world (a {@code ServerLevel}: vanilla dimension or a mod's). Identity is {@link #key()},
 * the dimension key (ADR-015); {@link #name()} is the Bukkit name derived from it. A bridge object
 * stays valid across unload and reload of the same key: while unloaded {@link #isLoaded()} is
 * {@code false}, reads return neutral values and {@link #nativeHandle()} is {@code null}.
 *
 * <p>Thread contract as in {@link EntityBridge}: {@link AnyThread} reads are racy snapshots, {@link
 * MainThread} methods fail fast off the server thread, and chunk loading never blocks the server
 * thread when asked through {@link #chunkAsync} (ADR-009).
 */
public interface WorldBridge {

    /** The dimension key, for example {@code minecraft:overworld}. Immutable. */
    @AnyThread
    String key();

    /**
     * The Bukkit world name (ADR-015): the vanilla three map to the world, nether and end names,
     * every other dimension to {@code namespace_path}. Stable for a key; the naming algorithm lives
     * in the platform.
     */
    @AnyThread
    String name();

    /** The Bukkit world UUID: derived from the key, stable across restarts. Immutable. */
    @AnyThread
    UUID uuid();

    /** The environment kind. Immutable. */
    @AnyThread
    WorldEnvironment environment();

    /** The world seed. Immutable. */
    @AnyThread
    long seed();

    /** The lowest buildable Y (inclusive). Immutable. */
    @AnyThread
    int minHeight();

    /** The highest buildable Y (exclusive). Immutable. */
    @AnyThread
    int maxHeight();

    /** Whether the world is currently loaded. */
    @AnyThread
    boolean isLoaded();

    /** The world spawn (racy snapshot). */
    @AnyThread
    LocationRecord spawn();

    /** Sets the world spawn; returns {@code false} when the position was refused. */
    @MainThread
    boolean setSpawn(LocationRecord spawn);

    /** The total world age in ticks (racy snapshot). */
    @AnyThread
    long fullTime();

    /**
     * The time of day in ticks, 0 to 23999: {@link #dayTimeTotal()} modulo 24000, never negative
     * (racy snapshot). Paper's {@code World#getTime}.
     */
    @AnyThread
    long dayTime();

    /**
     * Sets the time of day, keeping the day count: the world moves forward to the next moment with
     * that time of day, exactly as Paper's {@code CraftWorld#setTime} does (verified with {@code
     * javap} on build 133: it adds {@code floorMod(time - fullTime, 24000)} to the full time).
     */
    @MainThread
    void setDayTime(long ticks);

    /**
     * The unbounded day time: equals vanilla {@code ServerLevel#getDayTime()}, not the world age
     * ({@link #fullTime()}). Paper's {@code World#getFullTime} returns exactly this (verified with
     * {@code javap} on build 133). Racy snapshot.
     */
    @AnyThread
    long dayTimeTotal();

    /**
     * Sets the unbounded day time ({@code ServerLevel#setDayTime}). Negative values are accepted,
     * as Paper's {@code CraftWorld#setFullTime} accepts them (no validation in build 133): the game
     * stores the value as given and {@link #dayTime()} still reads 0 to 23999.
     */
    @MainThread
    void dayTimeTotal(long ticks);

    /** Whether it is raining (racy snapshot). */
    @AnyThread
    boolean isRaining();

    /** Whether there is a thunderstorm (racy snapshot). */
    @AnyThread
    boolean isThundering();

    /** Starts or stops rain. */
    @MainThread
    void setRaining(boolean raining);

    /** Starts or stops a thunderstorm. */
    @MainThread
    void setThundering(boolean thundering);

    /**
     * The value of a game rule by its vanilla name (for example {@code doDaylightCycle}). Racy
     * snapshot.
     */
    @AnyThread
    Optional<String> gameRule(String name);

    /**
     * The players in this world, in join order. Off the server thread this is a racy best-effort
     * snapshot served from a copy-on-write mirror (ADR-009 decision 2); Paper does not guard it.
     */
    @AnyThread
    List<PlayerBridge> players();

    /**
     * Every entity in the loaded chunks, players included. Off the server thread: a racy
     * best-effort snapshot from a mirror the platform refreshes each tick while off-thread callers
     * keep asking (ADR-009 decision 2).
     */
    @AnyThread
    List<EntityBridge> entities();

    /** Looks an entity of this world up by UUID (racy snapshot). */
    @AnyThread
    Optional<EntityBridge> entity(UUID uuid);

    /** Whether the chunk is loaded; never loads it (racy snapshot). */
    @AnyThread
    boolean isChunkLoaded(int chunkX, int chunkZ);

    /** The chunks that are loaded now (racy snapshot, mirror off-thread as {@link #entities()}). */
    @AnyThread
    List<ChunkBridge> loadedChunks();

    /**
     * Gets a chunk, loading it synchronously on the server thread if needed, as Paper's {@code
     * getChunkAt}/{@code loadChunk} do. This blocks the server thread for as long as vanilla's own
     * synchronous load does; prefer {@link #chunkAsync}. With {@code generate} {@code false}, a
     * chunk that does not exist on disk is not created and the result is empty.
     */
    @MainThread
    Optional<ChunkBridge> chunk(int chunkX, int chunkZ, boolean generate);

    /**
     * Loads a chunk without blocking the server thread. Callable from any thread. The future
     * completes <em>on the server thread</em>, in a later tick than the call when the chunk was not
     * loaded; the chunk is guaranteed loaded while the completion stages run and is held by a
     * short-lived ticket afterwards, so it may unload later (Paper's {@code getChunkAtAsync}
     * contract). With {@code generate} {@code false} a chunk that does not exist on disk yields
     * empty. It completes empty, never exceptionally and never hangs, when the world unloads or the
     * server stops first.
     *
     * @param urgent load ahead of background work (players' own destination chunks)
     */
    @AnyThread
    CompletableFuture<Optional<ChunkBridge>> chunkAsync(
            int chunkX, int chunkZ, boolean generate, boolean urgent);

    /**
     * The live {@code ServerLevel}, opaque; {@code null} when unloaded. CraftBukkit layer and
     * platform only; never cache it.
     */
    @MainThread
    Object nativeHandle();
}
