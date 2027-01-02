// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.bridge;

import java.nio.file.Path;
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

    /**
     * Sets the world spawn; returns {@code false} when the position was refused. The overworld and
     * a world a plugin created (ADR-068) each have their own spawn. The game keeps none for any
     * other dimension, so those refuse (ADR-058): it would store nothing, but keep the chunks
     * around the position loaded and point the compass of every player at it.
     */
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

    /** Starts or stops rain; {@link WorldHooks#weather()} may refuse the change. */
    @MainThread
    void setRaining(boolean raining);

    /** Starts or stops a thunderstorm; {@link WorldHooks#weather()} may refuse the change. */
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
     * server stops first. A thread that blocks on it, or on a stage derived from it, for a load the
     * stop abandoned or will never run gets {@code IllegalStateException("Asynchronous block read
     * aborted: the server is stopping")} (ADR-022 Amendment F).
     *
     * @param urgent load ahead of background work (players' own destination chunks)
     */
    @AnyThread
    CompletableFuture<Optional<ChunkBridge>> chunkAsync(
            int chunkX, int chunkZ, boolean generate, boolean urgent);

    // --- Blocks (ADR-022) -------------------------------------------------------------------

    /**
     * A light value at a position, 0 to 15 (see {@link LightKind}); 0 for an unloaded chunk. Served
     * like {@link #blockState}: a racy read of a loaded chunk from any thread.
     */
    @AnyThread
    int light(int x, int y, int z, LightKind kind);

    /**
     * The inventory of the container block at the position, or empty when the block has none (a
     * chest, barrel, shulker box, hopper, a mod's machine that exposes a {@code Container}). With
     * {@code combined} a double chest answers one inventory of both halves, as Bukkit's {@code
     * Chest#getInventory} does; without it only this half, as {@code getBlockInventory} does.
     * Finding the container is a racy read of a loaded chunk from any thread; reading or writing
     * the stacks of the returned inventory stays main-thread only, as for every {@link
     * InventoryBridge}.
     */
    @AnyThread
    Optional<InventoryBridge> blockInventory(int x, int y, int z, boolean combined);

    /** The sea level, 63 in the overworld (immutable). */
    @AnyThread
    int seaLevel();

    /** The logical height of the dimension, the highest Y a chorus fruit or portal reaches. */
    @AnyThread
    int logicalHeight();

    /**
     * The block state at a position in the string form of {@link BlockTypeInfo}. Callable from any
     * thread, with Paper's semantics (verified with {@code javap} on build 133). On the server
     * thread it loads the chunk. Off it, a chunk that is loaded and fully published is read racily
     * without blocking, and the read is retried once if it tears; a chunk that is not loaded costs
     * a hop to the server thread: the platform queues the read and serves a few per tick so a scan
     * cannot starve the tick. As on Paper there is no time limit and an interrupt does not end the
     * wait (ADR-022 Amendment F). Once the server will serve no more reads, because it stops, the
     * call fails with {@code IllegalStateException("Asynchronous block read aborted: the server is
     * stopping")}. The platform logs one warning per call site that reads off the server thread,
     * and reports a wait past five seconds.
     */
    @AnyThread
    String blockState(int x, int y, int z);

    /**
     * Whether the block at the position owns a block entity. Same threading rules as {@link
     * #blockState}.
     */
    @AnyThread
    boolean hasBlockEntity(int x, int y, int z);

    /**
     * The pending loot of the container at the position (ADR-022 Amendment E), or empty when the
     * block cannot have a loot table. Vanilla and mod containers alike. Reading never rolls the
     * loot. Same threading rules as {@link #blockState}.
     */
    @AnyThread
    Optional<BlockLoot> blockLoot(int x, int y, int z);

    /**
     * The key of the biome stored for a position, for example {@code minecraft:plains}, a mod's
     * included (ADR-022 Amendment E): the 4x4x4 cell without border blending, Bukkit's {@code
     * World#getBiome}. It never loads or generates a chunk and never waits: a chunk that is not
     * loaded answers what the world generator would put there, and so does one that is still
     * loading or generating. An unloaded world answers {@code minecraft:plains}; a biome that is in
     * no registry answers {@code eris:unregistered}.
     */
    @AnyThread
    String biome(int x, int y, int z);

    /**
     * Writes a block state. Replacing a {@code minecraft:} block that has a block entity with a
     * different block removes the old block entity first, the guard Paper's {@code
     * CraftBlock.setTypeAndData} performs (verified in build 133); a mod's block entity is cleared
     * if it is {@code Clearable} (as {@code /setblock} does) and otherwise left to the block's own
     * {@code onRemove} and the game, so a mod's cleanup runs with its entity present (ADR-022).
     * With {@code physics} the update uses the game's normal flags (3), without it flag 1042 and a
     * client update, exactly as Paper.
     *
     * @return {@code false} when the position is outside the buildable height or the state is
     *     invalid
     */
    @MainThread
    boolean setBlockState(int x, int y, int z, String state, boolean physics);

    /**
     * Breaks the block the way Bukkit's {@code Block#breakNaturally} does: the block's own drop
     * logic runs once (its loot table with the block entity, so a mod's machine drops what its loot
     * table and {@code BlockDropsEvent} listeners say, exactly as a player break), then the block
     * is removed. Nothing here is a player action: no break event of the game is fired and the
     * block's {@code playerWillDestroy} does not run.
     *
     * @param tool the tool the drops are computed with, or {@code null} for "regardless of the
     *     tool": the block's {@code requiresCorrectToolForDrops} flag is then not applied and the
     *     loot is rolled with an empty hand. With a tool, a block that needs the correct tool and
     *     is not mined by it drops nothing but is still removed
     * @param triggerEffect play the block-break particles and sound (level event 2001)
     * @param dropExperience drop the experience of the block (ores)
     * @return whether the block was removed and dropped its items, as Paper answers (verified with
     *     {@code javap} on build 133: removal result and drop flag combined); {@code false} for
     *     air, a position outside the buildable height, and a tool that is not the correct one
     */
    @MainThread
    boolean breakNaturally(
            int x, int y, int z, ItemSnapshot tool, boolean triggerEffect, boolean dropExperience);

    /**
     * The Y of the highest block of a height map at a column, as {@code LevelChunk#getHeight}
     * answers (the Y of that block itself, one below the first free one). {@code heightMap} is a
     * Bukkit {@code HeightMap} name such as {@code MOTION_BLOCKING}. Loads the chunk; same
     * threading rule as {@link #blockState}.
     */
    @AnyThread
    int highestBlockY(int x, int z, String heightMap);

    /**
     * Whether the chunk exists as a generated chunk, in memory or on disk, without generating it
     * (the {@code generate=false} read path of ADR-009).
     */
    @MainThread
    boolean isChunkGenerated(int chunkX, int chunkZ);

    /** The border of this world. */
    @AnyThread
    WorldBorderBridge border();

    /** Sets the remaining ticks of the current rain phase. */
    @MainThread
    void setRainTime(int ticks);

    /** Sets the remaining ticks of the current thunderstorm phase. */
    @MainThread
    void setThunderTime(int ticks);

    /** The remaining ticks of the rain or clear phase (racy snapshot). */
    @AnyThread
    int rainTime();

    /** The remaining ticks of the thunder or clear phase (racy snapshot). */
    @AnyThread
    int thunderTime();

    /**
     * Spawns an entity of a type at a position through the game's own path ({@code
     * EntityType#create} and {@code addFreshEntity}), so mods see it.
     *
     * @return empty when the key is not an entity type, the type cannot be spawned, or a mod
     *     cancelled the spawn
     */
    @MainThread
    Optional<EntityBridge> spawnEntity(LocationRecord at, String entityTypeKey);

    /**
     * Strikes lightning. With {@code effectOnly} the bolt is harmless (no fire, no damage).
     *
     * @return the bolt, also when a plugin or a mod refused it (it is then not in the world, as
     *     Paper's {@code World#strikeLightning}); empty only when there is no world or no bolt
     */
    @MainThread
    Optional<EntityBridge> strikeLightning(LocationRecord at, boolean effectOnly);

    /**
     * Creates an explosion. {@code source} may be {@code null}. Block breaking maps to the game's
     * block interaction of the source (the {@code NONE} interaction when {@code breakBlocks} is
     * false), as Paper's {@code CraftWorld#createExplosion}.
     *
     * @return {@code false} when the explosion was cancelled
     */
    @MainThread
    boolean explode(
            LocationRecord at, float power, boolean fire, boolean breakBlocks, EntityBridge source);

    /**
     * The live {@code ServerLevel}, opaque; {@code null} when unloaded. CraftBukkit layer and
     * platform only; never cache it.
     */
    @MainThread
    Object nativeHandle();

    /**
     * Sends a level-event packet to every player of this world whose location is within {@code
     * radius} blocks of {@code at} (squared-distance compare, as Paper's {@code World#playEffect};
     * the default radius is 64). ADR-022 Amendment C.
     */
    @MainThread
    void playLevelEvent(LocationRecord at, int eventId, int data, int radius);

    // --- ADR-051: the defaults throw until the platform implements them, then they go ---------

    /**
     * The entities in the loaded chunks whose bounding box intersects the box, players included, in
     * the game's order ({@code Level#getEntities}); empty when the world is unloaded. It loads no
     * chunk. Main thread only, as Paper guards {@code World#getNearbyEntities}.
     *
     * <p>Any finite box is allowed. The platform limits X to what the game's section index can
     * hold, past which the game throws or wraps around. The parts of a multipart entity (the ender
     * dragon's, a mod's) are left out: they are no entities of their own for this bridge.
     *
     * @param min the corner with the lowest coordinates
     * @param max the corner with the highest coordinates
     */
    @MainThread
    default List<EntityBridge> entitiesIntersecting(Vec3d min, Vec3d max) {
        throw new UnsupportedOperationException("WorldBridge#entitiesIntersecting");
    }

    /**
     * Sets the pending loot of the container at the position, table and seed; a null table clears
     * it without rolling. Loads the chunk like {@link #setBlockState}. The table need not exist, as
     * on Paper.
     *
     * <p>A table is refused on a container that holds items and has no loot pending: the game saves
     * the table or the items, never both, so the items would be lost.
     *
     * @return {@code false} when nothing changed: refused as above, or {@link #blockLoot} is empty
     * @throws IllegalArgumentException when the table key is not a valid resource location
     */
    @MainThread
    default boolean setBlockLoot(int x, int y, int z, BlockLoot loot) {
        throw new UnsupportedOperationException("WorldBridge#setBlockLoot");
    }

    /**
     * Creates an entity in this world without adding it: no event fires and nobody sees it until
     * {@link #addEntity}. Every read and write of its bridge that needs no world works on it.
     *
     * <p>The returned object keeps the game entity alive until it is added; other bridges of the
     * same entity do not. A caller that drops it drops the entity.
     *
     * @param finalizeSpawn run {@code Mob#finalizeSpawn} as {@link #spawnEntity} does (random
     *     equipment, variants, a jockey's mount, which the game may add at once); ignored for an
     *     entity that is not a mob
     * @return empty when the world is unloaded, the key is not an entity type or the type cannot be
     *     summoned
     */
    @MainThread
    default Optional<EntityBridge> createEntity(
            LocationRecord at, String entityTypeKey, boolean finalizeSpawn) {
        throw new UnsupportedOperationException("WorldBridge#createEntity");
    }

    /**
     * Adds an entity of {@link #createEntity} to this world through the game's own path, so mods
     * and {@link EntityHooks#spawn()} see it once. Riders that are in no world yet are added with
     * it; those already in one are left alone, or their join event would fire again. {@link
     * #createEntity} plus this call is what {@link #spawnEntity} does.
     *
     * @return whether the entity is in the world now: {@code false} when a plugin or a mod refused
     *     it, or it was removed before this call. A refused entity keeps its mounts; the binding
     *     detaches them
     * @throws IllegalArgumentException when the entity is already in a world or was created for
     *     another one
     */
    @MainThread
    default boolean addEntity(EntityBridge entity) {
        throw new UnsupportedOperationException("WorldBridge#addEntity");
    }

    // --- ADR-019 Amendment A -------------------------------------------------------------------

    /**
     * The plugin data of the block entity at the position, vanilla or a mod's (ADR-019 Amendment
     * A): what Paper keeps under {@code PublicBukkitValues}. The bytes have the form of {@link
     * EntityBridge#persistentData()}: uncompressed binary NBT, one compound with an empty name; a
     * zero-length array when the block entity has no plugin data. The caller owns the array. Empty
     * when the world is unloaded or the position has no block entity. Same threading rules as
     * {@link #blockState}.
     */
    @AnyThread
    Optional<byte[]> blockPersistentData(int x, int y, int z);

    /**
     * Replaces the data of {@link #blockPersistentData}, in the same form; a zero-length array or
     * an empty compound clears it. Data that differs marks the chunk for saving; equal data changes
     * nothing. No neighbour is updated, nothing is sent to clients and the block entity is not told
     * ({@code BlockEntity#setChanged} is not called): the data means nothing to the game. Loads the
     * chunk like {@link #setBlockState}.
     *
     * @return {@code false} when the world is unloaded or the position has no block entity
     * @throws IllegalArgumentException when the bytes are {@code null} or not exactly one compound;
     *     nothing changes then
     */
    @MainThread
    boolean setBlockPersistentData(int x, int y, int z, byte[] nbt);

    // --- ADR-055 ----------------------------------------------------------------------------

    /**
     * The folder of this dimension in the game's own layout ({@code DimensionType#getStorageFolder}
     * under the live level folder), absolute and normalised: the level folder for the overworld,
     * {@code DIM-1}, {@code DIM1} or {@code dimensions/<namespace>/<path>} inside it for the
     * others. Immutable, and answered while the world is unloaded too.
     */
    @AnyThread
    Path folder();

    /**
     * Writes the biome of the 4x4x4 cell that holds the position, the cell {@link #biome} reads. Y
     * is clamped to the build height. A chunk that is not loaded is neither loaded nor changed. The
     * clients are not told; {@link #refreshChunk} does that.
     *
     * @param biomeKey any biome of the server's registry, a mod's included
     * @return whether the cell changed: {@code false} when its chunk is not loaded or it already
     *     had this biome
     * @throws IllegalArgumentException when no biome has this key
     */
    @MainThread
    boolean setBiome(int x, int y, int z, String biomeKey);

    /**
     * Sends a chunk again, blocks, biomes and light, to every player who has it, the way the game
     * and NeoForge send it the first time.
     *
     * @return {@code false} when the chunk is not loaded far enough to be sent; {@code true}
     *     otherwise, also when no player has it
     */
    @MainThread
    boolean refreshChunk(int chunkX, int chunkZ);

    /**
     * Sets a game rule by its vanilla name and runs the game's change callback, so clients learn
     * about it. A mod's rule works too when its value is a boolean or an integer.
     *
     * <p>The game keeps <b>one</b> set of rules for all dimensions: the change shows in every
     * world. Paper keeps one set per world.
     *
     * @param value the text form {@link #gameRule} answers. Boolean rules read anything but {@code
     *     true} as {@code false}; an integer must parse and lie in the range of the rule
     * @return {@code false} when nothing was written: the world is unloaded, no rule has this name,
     *     the integer is refused, or the rule holds another type of value
     */
    @MainThread
    boolean setGameRule(String name, String value);

    /**
     * The redstone signal the block at the position gives in a direction, 0 to 15 ({@code
     * Level#getSignal}); for a block that conducts, that includes the strong power it receives. 0
     * in an unloaded world. Like the two reads below it runs the code of the blocks around the
     * position, mods' included, and may load neighbouring chunks, hence the server thread.
     *
     * @param side the game's own direction argument, passed as it is: to ask what the neighbour on
     *     side {@code s} gives a block, pass the neighbour's position and {@code s}
     */
    @MainThread
    int signal(int x, int y, int z, BlockSide side);

    /**
     * The strongest strong power the six neighbours give the position, 0 to 15 ({@code
     * Level#getDirectSignalTo}).
     */
    @MainThread
    int directSignalTo(int x, int y, int z);

    /** Whether any of the six neighbours powers the position ({@code Level#hasNeighborSignal}). */
    @MainThread
    boolean hasNeighborSignal(int x, int y, int z);

    // --- ADR-058 ------------------------------------------------------------------------------

    /** The names are those of the game and of Bukkit. */
    enum Difficulty {
        PEACEFUL,
        EASY,
        NORMAL,
        HARD
    }

    /** The difficulty (racy snapshot). The game keeps one for all dimensions. */
    @AnyThread
    Difficulty difficulty();

    /**
     * Sets the difficulty of the server, past a lock, as Paper does; hardcore keeps {@code HARD}.
     * Only the overworld may: plugins write every world in turn, and the last one would win for
     * all. A difficulty that is already set changes nothing.
     *
     * @return {@code false} when the world is unloaded, or is not the overworld and the difficulty
     *     differs from the one asked for
     */
    @MainThread
    boolean setDifficulty(Difficulty difficulty);

    /** Whether players may hurt each other here: {@link #setPvpAllowed}, or the server's rule. */
    @AnyThread
    boolean pvpAllowed();

    /**
     * Allows or forbids PvP in this dimension alone, over the server's rule, until the server
     * stops. The rule itself ({@link ServerInfoBridge#pvpAllowed}) stays.
     */
    @MainThread
    void setPvpAllowed(boolean allowed);

    /**
     * The value a game rule has in a new world, in the text form of {@link #gameRule}; empty when
     * no rule has this name.
     */
    @AnyThread
    Optional<String> gameRuleDefault(String name);

    /** The coordinate scale of the dimension type: 8 for the nether. */
    @AnyThread
    double coordinateScale();

    /** Whether the dimension type has sky light. */
    @AnyThread
    boolean hasSkyLight();

    /** Whether the world generates as a superflat one ({@code ServerLevel#isFlat}). */
    @AnyThread
    boolean isFlat();

    /** Whether the server generates structures. The game keeps one answer for all dimensions. */
    @AnyThread
    boolean generatesStructures();

    // --- ADR-056: sounds ----------------------------------------------------------------------

    /**
     * Plays a sound at a place to the players in its range, the game's own way ({@code
     * ServerLevel#playSeededSound}): NeoForge's {@code PlayLevelSoundEvent} fires, so a mod may
     * change or stop it. Arguments as in {@link PlayerBridge#playSound(LocationRecord, String,
     * String, float, float, long)}; the coordinates are read in this world, whatever {@code at}
     * names. Nothing happens in an unloaded world.
     */
    @MainThread
    void playSound(
            LocationRecord at,
            String soundKey,
            String category,
            float volume,
            float pitch,
            long seed);

    /**
     * Plays a sound that follows an entity to the players in its range, as the form above. Nothing
     * happens when the entity is gone or in another world.
     */
    @MainThread
    void playSound(
            EntityBridge emitter,
            String soundKey,
            String category,
            float volume,
            float pitch,
            long seed);

    // --- ADR-066: the defaults throw until the platform implements them ------------------------

    /**
     * The first block on the way from one point to another. It loads no chunk: as on Paper the ray
     * ends without a hit at one that is not loaded, where the game's own {@code Level#clip} would
     * load it.
     *
     * @param collidersOnly pass through blocks without collision, such as grass; otherwise the
     *     outline counts
     * @param filter the blocks that can be hit, asked in the order of the ray and never for air;
     *     {@code null} for all. What it throws ends the call
     */
    @MainThread
    default Optional<BlockHit> rayTraceBlocks(
            Vec3d from,
            Vec3d to,
            RayFluids fluids,
            boolean collidersOnly,
            java.util.function.Predicate<BlockCoord> filter) {
        throw new UnsupportedOperationException("WorldBridge#rayTraceBlocks");
    }

    /**
     * Whether something solid is in the box: a block's collision shape or an entity others collide
     * with, such as a boat or a shulker ({@code CollisionGetter#noCollision}). The world border
     * does not count, as on Paper.
     */
    @MainThread
    default boolean hasCollisions(Box3d box) {
        throw new UnsupportedOperationException("WorldBridge#hasCollisions");
    }

    /**
     * Sends particles to players of this world within 32 blocks, or 512 with {@link
     * ParticleBurst#force()}, the game's limits.
     *
     * @param receivers who may get them, or {@code null} for everyone; players in another world are
     *     skipped
     * @param source the player they come from, or {@code null}: receivers who cannot see that
     *     player get nothing
     * @throws IllegalArgumentException when no particle type has the key or the data is not of its
     *     form; nothing is sent then
     */
    @MainThread
    default void spawnParticles(
            ParticleBurst burst, List<PlayerBridge> receivers, PlayerBridge source) {
        throw new UnsupportedOperationException("WorldBridge#spawnParticles");
    }

    /** The chunks marked by {@code /forceload} or a plugin; not the tickets mods hold. */
    @MainThread
    default List<ChunkCoord> forcedChunks() {
        throw new UnsupportedOperationException("WorldBridge#forcedChunks");
    }

    /**
     * Marks a chunk to stay loaded, or removes the mark; saved with the world. A new mark loads the
     * chunk at once.
     *
     * <p>The platform looks first and calls {@code ServerLevel#setChunkForced} only for a change: a
     * call that changes nothing makes the game forget to save earlier marks (MC-143952).
     *
     * @return whether the mark changed
     */
    @MainThread
    default boolean setChunkForced(int chunkX, int chunkZ, boolean forced) {
        throw new UnsupportedOperationException("WorldBridge#setChunkForced");
    }

    /** The facts of the dimension type, answered while the world is unloaded too. Immutable. */
    @AnyThread
    default DimensionTraits dimensionTraits() {
        throw new UnsupportedOperationException("WorldBridge#dimensionTraits");
    }

    /** Whether it is bright enough to count as day; false where time is fixed (racy snapshot). */
    @AnyThread
    default boolean isDay() {
        throw new UnsupportedOperationException("WorldBridge#isDay");
    }

    /** Whether the server is hardcore. The game keeps one answer for all dimensions. */
    @AnyThread
    default boolean isHardcore() {
        throw new UnsupportedOperationException("WorldBridge#isHardcore");
    }

    /** Whether monsters spawn naturally here (racy snapshot). */
    @AnyThread
    default boolean spawnsMonsters() {
        throw new UnsupportedOperationException("WorldBridge#spawnsMonsters");
    }

    /** Whether animals spawn naturally here (racy snapshot). */
    @AnyThread
    default boolean spawnsAnimals() {
        throw new UnsupportedOperationException("WorldBridge#spawnsAnimals");
    }

    /**
     * Sets both spawn switches of this dimension ({@code Level#setSpawnSettings}). They are not
     * saved, and the game sets them again for every dimension when the difficulty changes.
     */
    @MainThread
    default void setSpawnFlags(boolean monsters, boolean animals) {
        throw new UnsupportedOperationException("WorldBridge#setSpawnFlags");
    }

    /**
     * Places a configured feature, such as a tree, as a sapling would without its checks: the
     * feature's own conditions decide. {@code minecraft:chorus_plant} grows from the position
     * whatever is below, as on Paper.
     *
     * @param featureKey a key of the configured-feature registry, a data pack's included
     * @param random the source of the feature's choices
     * @return whether it was placed; {@code false} in an unloaded world or for an unknown key
     */
    @MainThread
    default boolean placeFeature(
            int x, int y, int z, String featureKey, java.util.random.RandomGenerator random) {
        throw new UnsupportedOperationException("WorldBridge#placeFeature");
    }

    // --- block entity data of the typed states ---------------------------------------------------

    /**
     * The data of the block entity at the position that the Paper API exposes as typed state, for
     * the vanilla spawner, skull, banner, sign, hanging sign and beacon only: the keys below, as
     * the game saves them, in the form of {@link #blockPersistentData}. A key the game does not
     * save is absent. Nothing else of the block entity is read, neither mod attachments nor plugin
     * data.
     *
     * <ul>
     *   <li>{@code minecraft:mob_spawner}: {@code Delay}, {@code MinSpawnDelay}, {@code
     *       MaxSpawnDelay}, {@code SpawnCount}, {@code MaxNearbyEntities}, {@code
     *       RequiredPlayerRange}, {@code SpawnRange}, {@code SpawnData}, {@code SpawnPotentials}
     *   <li>{@code minecraft:skull}: {@code profile}, {@code note_block_sound}, {@code custom_name}
     *   <li>{@code minecraft:banner}: {@code patterns}, {@code CustomName}
     *   <li>{@code minecraft:sign}, {@code minecraft:hanging_sign}: {@code front_text}, {@code
     *       back_text}, {@code is_waxed}
     *   <li>{@code minecraft:beacon}: {@code Levels}, {@code primary_effect}, {@code
     *       secondary_effect}, {@code CustomName}, {@code Lock}
     * </ul>
     *
     * <p>Empty for any other block entity (a mod's included), for no block entity and for an
     * unloaded world. Loads the chunk. The caller owns the array. Server thread only: a live block
     * entity is never serialised elsewhere.
     */
    @MainThread
    Optional<byte[]> blockEntityData(int x, int y, int z);

    /**
     * Writes keys of {@link #blockEntityData} over the block entity at the position, if it is of
     * the given type ({@code minecraft:mob_spawner}, ...). A key that is not in {@code nbt} keeps
     * its value, and so does everything else the block entity holds: mod attachments, {@code
     * NeoForgeData} and plugin data. Keys outside the list of the type are ignored. An empty {@code
     * patterns} list takes the patterns off a banner. A skull's {@code profile} given as an empty
     * string takes the owner off the head, and each of a beacon's {@code primary_effect}, {@code
     * secondary_effect}, {@code CustomName} and {@code Lock} given as an empty string takes that
     * one away; no other key has such a form. A beacon's {@code Levels} is read only, because the
     * game counts the base itself, and an effect no beacon can have is dropped by the game. The
     * block entity is marked changed and the clients are sent its new data. Loads the chunk.
     *
     * @return {@code false} when nothing was written: unloaded world, no block entity, another
     *     type, a mod's block or an empty compound
     * @throws IllegalArgumentException when {@code nbt} is null or not exactly one compound;
     *     nothing is changed
     */
    @MainThread
    boolean setBlockEntityData(int x, int y, int z, String type, byte[] nbt);

    // --- ADR-068: the defaults throw until the platform implements them, then they go ---------

    /** Saves the world, and waits for the disk when {@code flush} is set. */
    @MainThread
    default void save(boolean flush) {
        throw new UnsupportedOperationException("WorldBridge#save");
    }

    /** Whether the server's autosave includes this world (racy snapshot). */
    @AnyThread
    default boolean autoSave() {
        throw new UnsupportedOperationException("WorldBridge#autoSave");
    }

    /** Includes this world in the server's autosave or leaves it out. */
    @MainThread
    default void autoSave(boolean enabled) {
        throw new UnsupportedOperationException("WorldBridge#autoSave");
    }

    // --- ADR-066 Amendment A: chunk tickets of plugins ----------------------------------------

    /**
     * Holds a chunk loaded for a plugin (Bukkit {@code World#addPluginChunkTicket}). The chunk is
     * loaded when this returns, and it and its entities tick (ticket level 31). A new ticket loads
     * the chunk at once and may generate it.
     *
     * <p>The tickets are apart from {@link #setChunkForced}, from {@code /forceload} and from what
     * mods hold: none of them sees, adds or removes another's. They are never saved. A ticket stays
     * until its owner's name is given to {@link #removePluginTicket} or {@link
     * #removePluginTickets}, or the world is unloaded; an unload that fails and leaves the world in
     * service keeps it, and a world loaded again under the same key starts without any.
     *
     * <p>While a world has a plugin ticket its entities and block entities keep ticking without
     * players, as with a forced chunk. The game otherwise stops them after 300 ticks.
     *
     * @param owner the plugin's name. The caller makes sure that the plugin is enabled at the time
     *     of the call, also of one that was queued, and releases the tickets when it is disabled
     * @return whether the ticket is new; {@code false} when the owner has one here already, or the
     *     world is unloaded or being unloaded
     */
    @MainThread
    default boolean addPluginTicket(int chunkX, int chunkZ, String owner) {
        throw new UnsupportedOperationException("WorldBridge#addPluginTicket");
    }

    /**
     * Removes the owner's ticket of a chunk. The chunk unloads on a later tick if nothing else
     * holds it.
     *
     * @return whether there was one
     */
    @MainThread
    default boolean removePluginTicket(int chunkX, int chunkZ, String owner) {
        throw new UnsupportedOperationException("WorldBridge#removePluginTicket");
    }

    /**
     * Removes all tickets of the owner in this world, before it returns; nothing is queued, since a
     * task queued while the server stops may never run. Does nothing without tickets or in an
     * unloaded world. The default does nothing because nothing can be held before the platform
     * implements {@link #addPluginTicket}, and this runs whenever a plugin is disabled.
     */
    @MainThread
    default void removePluginTickets(String owner) {}

    /**
     * The owners with a ticket on this chunk, a copy (racy snapshot). A chunk that is loaded only
     * because a neighbour has a ticket answers an empty list. Loads nothing.
     */
    @AnyThread
    default List<String> pluginTicketOwners(int chunkX, int chunkZ) {
        throw new UnsupportedOperationException("WorldBridge#pluginTicketOwners");
    }

    /**
     * Every plugin ticket of this world by owner, a copy (racy snapshot). An owner without a ticket
     * is not in it. Loads nothing.
     */
    @AnyThread
    default java.util.Map<String, List<ChunkCoord>> pluginTickets() {
        throw new UnsupportedOperationException("WorldBridge#pluginTickets");
    }

    // --- ADR-072: silent defaults, so that a call without an implementation does no harm ---------

    /** How much the world holds now. Server thread: it walks the loaded chunks. */
    @MainThread
    default WorldCounts counts() {
        return WorldCounts.NONE;
    }

    /** The players who were sent the chunk; none for a chunk that is not loaded. */
    @MainThread
    default List<PlayerBridge> playersSeeing(int chunkX, int chunkZ) {
        return List.of();
    }

    /** The biome at the position; empty in a chunk that is not loaded, which is not loaded. */
    @MainThread
    default Optional<BlockClimate> climate(int x, int y, int z) {
        return Optional.empty();
    }

    /** The ticks of clear weather a command or plugin asked for; 0 for none (racy snapshot). */
    @AnyThread
    default int clearWeatherTime() {
        return 0;
    }

    /**
     * Sets {@link #clearWeatherTime()}; the weather is shared by the dimensions as the game does.
     */
    @MainThread
    default void setClearWeatherTime(int ticks) {}

    /**
     * The data plugins stored on the world, in the form of {@link EntityBridge#persistentData}. It
     * is kept in a file of its own in the world's {@code data} folder, made with the first write,
     * so a server without plugins neither reads nor loses it.
     */
    @MainThread
    default byte[] persistentData() {
        return new byte[0];
    }

    /**
     * Replaces {@link #persistentData()}; saved with the world.
     *
     * @throws IllegalArgumentException when the bytes are null or not one valid compound
     */
    @MainThread
    default void setPersistentData(byte[] nbt) {}

    /**
     * Makes a falling block of a state, not in the world yet ({@link #addEntity}). No block is
     * taken away for it, and a block entity of the state has no data.
     *
     * @throws IllegalArgumentException when the state is unknown
     */
    @MainThread
    default Optional<EntityBridge> createFallingBlock(LocationRecord at, String state) {
        return Optional.empty();
    }

    /**
     * Rolls what the block would drop, by its loot table with every mod's changes to it. Nothing is
     * dropped and no event is posted. A container's contents are not among them.
     *
     * @param tool an empty stack for none
     * @param breaker who breaks it; may be {@code null}
     */
    @MainThread
    default List<ItemSnapshot> blockDrops(
            int x, int y, int z, ItemSnapshot tool, EntityBridge breaker) {
        return List.of();
    }

    /**
     * The boxes of the block at the position, relative to its corner: what stops entities, or the
     * outline a player sees. Empty for a block without one. Loads the chunk.
     */
    @MainThread
    default List<Box3d> blockShape(int x, int y, int z, boolean collision) {
        return List.of();
    }

    /** Whether a block of this state could stand at the position; the block is asked. */
    @MainThread
    default boolean canSurvive(int x, int y, int z, String state) {
        return false;
    }

    /**
     * Uses bone meal on a face of the block, without an item; growth is asked as for a player's.
     *
     * @return whether something grew
     */
    @MainThread
    default boolean applyBoneMeal(int x, int y, int z, BlockSide face) {
        return false;
    }

    /** Ticks the block at the position now. */
    @MainThread
    default void tickBlock(int x, int y, int z, BlockTick kind) {}

    /**
     * How many mobs of a spawn category may live around a player here; -1 when no plugin set it,
     * and the game's number holds.
     *
     * @param category as {@link EntityBridge#spawnCategory()}
     */
    @AnyThread
    default int spawnLimit(String category) {
        return -1;
    }

    /**
     * Sets {@link #spawnLimit}; -1 gives the game its number back. 0 stops natural spawns of the
     * category in this world; spawners, eggs and plugins do not count. A number above the game's
     * raises only what the whole world may hold: the game's own limit around each player stays, so
     * it shows with several players only. Not saved: the plugin sets it again at each start, as on
     * Paper. Nothing happens for an unknown category.
     */
    @MainThread
    default void setSpawnLimit(String category, int limit) {}

    /** The ticks between two tries to spawn a category; -1 when no plugin set it. */
    @AnyThread
    default int spawnInterval(String category) {
        return -1;
    }

    /**
     * Sets {@link #spawnInterval}; -1 gives the game its own back, and 0 stops natural spawns of
     * the category. A number below the game's own does not make it try more often. Not saved.
     */
    @MainThread
    default void setSpawnInterval(String category, int ticks) {}
}
