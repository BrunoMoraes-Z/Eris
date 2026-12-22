// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.bridge;

/**
 * An immutable copy of a loaded chunk, taken by {@link ChunkBridge#capture} (ADR-022 Amendment E):
 * what Bukkit's {@code ChunkSnapshot} reads. Its data is copied, so it stays valid after the chunk
 * changes or unloads and every method is a plain memory read that never blocks, loads or fails for
 * a thread reason. It does not keep the chunk or the world reachable. It can keep the chunk's live
 * section containers reachable, through the resize handler that a copied palette shares with its
 * original, as on Paper.
 *
 * <p>{@code x} and {@code z} are chunk-relative (0 to 15) and {@code y} is a world coordinate from
 * {@link #minHeight()} (inclusive) to {@link #maxHeight()} (exclusive); anything else throws {@link
 * IllegalArgumentException}. A read of data the capture was made without (height map, biomes,
 * light) throws {@link IllegalStateException}.
 *
 * <p>Block states and biomes travel as strings (canonical state text, registry key). A cell read
 * allocates nothing: the implementation returns the same {@code String} instance for the same state
 * or biome, so a caller can keep a map from that string to its own type and pay two map reads per
 * cell.
 */
@AnyThread
public interface ChunkCapture {

    /** The lowest Y of the captured chunk (inclusive). */
    int minHeight();

    /** The highest Y of the captured chunk (exclusive). */
    int maxHeight();

    /**
     * The world's {@link WorldBridge#dayTimeTotal()} when the capture was made: Bukkit's {@code
     * getCaptureFullTime} is {@code World#getFullTime}, not the world age ({@link
     * WorldBridge#fullTime()}).
     */
    long dayTimeTotal();

    /**
     * Whether a 16-block section held only air.
     *
     * @param section the index from the bottom of the chunk, 0 for the section at {@link
     *     #minHeight()}; not a Y
     */
    boolean sectionEmpty(int section);

    /** The block state in the canonical string form of {@link BlockTypeInfo}, a mod's included. */
    String blockState(int x, int y, int z);

    /**
     * Whether the chunk may hold this exact canonical state. {@code false} is certain; {@code true}
     * can be stale, because the game answers from the section palettes, which keep states that were
     * replaced, and a section with very many states always answers {@code true}. Paper has the same
     * semantics.
     */
    boolean containsState(String state);

    /**
     * The Y of the highest block of the {@code MOTION_BLOCKING} height map at a column, as {@link
     * WorldBridge#highestBlockY} answers it.
     */
    int highestBlockY(int x, int z);

    /**
     * The key of the biome stored for a position, for example {@code minecraft:plains}, a mod's
     * included: the stored 4x4x4 cell without the client's border blending, as {@link
     * WorldBridge#biome}.
     */
    String biome(int x, int y, int z);

    /** Whether the chunk may hold this biome key; same precision as {@link #containsState}. */
    boolean containsBiome(String biomeKey);

    /**
     * The height-adjusted temperature of the biome at a position. The game evaluates it at the
     * world position, so the implementation adds the chunk's origin to {@code x} and {@code z}, as
     * Paper does.
     */
    double biomeTemperature(int x, int y, int z);

    /** The sky light level, 0 to 15. */
    int skyLight(int x, int y, int z);

    /** The block light level, 0 to 15. */
    int blockLight(int x, int y, int z);
}
