// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.bridge;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;

/**
 * A player placed a block, fired on the main thread right after the world changed (NeoForge reports
 * placement after the fact). Cancelling makes the platform restore the replaced state, its block
 * entity and the player's item, the way NeoForge reverts a cancelled placement, and resend the
 * block. Instances are confined to the main thread.
 *
 * <p>One use of an item that changed several positions (a bed, a door, a mod's multiblock) is one
 * payload with a non-empty {@link #replacedBlocks()} (Bukkit {@code BlockMultiPlaceEvent}, ADR-022
 * Amendment I). One cancel reverts all of them.
 */
public final class BlockPlace implements Vetoable {

    /**
     * A position of a multiple placement.
     *
     * @param pos the changed position
     * @param state what was there before the item was used, in the string form of {@link
     *     BlockTypeInfo}
     */
    public record ReplacedBlock(BlockCoord pos, String state) {
        public ReplacedBlock {
            Objects.requireNonNull(pos, "pos");
            Objects.requireNonNull(state, "state");
        }
    }

    private final PlayerBridge player;
    private final String worldKey;
    private final int x;
    private final int y;
    private final int z;
    private final String placed;
    private final String replaced;
    private final int againstX;
    private final int againstY;
    private final int againstZ;
    private final ItemSnapshot item;
    private final boolean offHand;
    private final boolean vetoed;
    private final List<ReplacedBlock> replacedBlocks;
    private boolean cancelled;

    /**
     * Creates the payload for an event a mod cancelled when {@code vetoed} is true (ADR-028). A
     * vetoed payload starts cancelled; the platform discards whatever the plugins do to it.
     */
    public BlockPlace(
            PlayerBridge player,
            String worldKey,
            int x,
            int y,
            int z,
            String placed,
            String replaced,
            int againstX,
            int againstY,
            int againstZ,
            ItemSnapshot item,
            boolean offHand,
            boolean vetoed) {
        this(
                player,
                worldKey,
                List.of(new ReplacedBlock(new BlockCoord(x, y, z), replaced)),
                placed,
                againstX,
                againstY,
                againstZ,
                item,
                offHand,
                vetoed);
    }

    /**
     * Creates the payload from every state the game captured while the item was used. {@link #x()},
     * {@link #y()}, {@link #z()} and {@link #replaced()} are those of the first entry.
     *
     * @param captured in capture order, not empty. A position may repeat (a door over a plant): its
     *     first entry, the state from before the use, counts and the later ones are dropped
     * @param placed the state now at the first position
     * @param vetoed whether a mod cancelled the event, as in the other constructors
     * @throws IllegalArgumentException when {@code captured} is empty
     */
    public BlockPlace(
            PlayerBridge player,
            String worldKey,
            List<ReplacedBlock> captured,
            String placed,
            int againstX,
            int againstY,
            int againstZ,
            ItemSnapshot item,
            boolean offHand,
            boolean vetoed) {
        if (captured.isEmpty()) {
            throw new IllegalArgumentException("a placement changes at least one block");
        }
        ReplacedBlock first = captured.get(0);
        this.player = player;
        this.worldKey = worldKey;
        this.x = first.pos().x();
        this.y = first.pos().y();
        this.z = first.pos().z();
        this.placed = placed;
        this.replaced = first.state();
        this.replacedBlocks = severalPositions(captured);
        this.againstX = againstX;
        this.againstY = againstY;
        this.againstZ = againstZ;
        this.item = item;
        this.offHand = offHand;
        this.vetoed = vetoed;
        this.cancelled = vetoed;
    }

    /** Creates the payload for an event no mod cancelled ({@code vetoed = false}). */
    public BlockPlace(
            PlayerBridge player,
            String worldKey,
            int x,
            int y,
            int z,
            String placed,
            String replaced,
            int againstX,
            int againstY,
            int againstZ,
            ItemSnapshot item,
            boolean offHand) {
        this(
                player, worldKey, x, y, z, placed, replaced, againstX, againstY, againstZ, item,
                offHand, false);
    }

    /** One entry per position, or nothing when there is only one position. */
    private static List<ReplacedBlock> severalPositions(List<ReplacedBlock> captured) {
        if (captured.size() == 1) {
            return List.of();
        }
        Map<BlockCoord, ReplacedBlock> byPosition = new LinkedHashMap<>();
        for (ReplacedBlock block : captured) {
            byPosition.putIfAbsent(block.pos(), block);
        }
        return byPosition.size() == 1 ? List.of() : List.copyOf(byPosition.values());
    }

    public PlayerBridge player() {
        return player;
    }

    public String worldKey() {
        return worldKey;
    }

    public int x() {
        return x;
    }

    public int y() {
        return y;
    }

    public int z() {
        return z;
    }

    /** The state now at the position, in the string form of {@link BlockTypeInfo}. */
    public String placed() {
        return placed;
    }

    /** The state that was there before. */
    public String replaced() {
        return replaced;
    }

    /**
     * What a placement of several positions replaced: immutable, in the order the game changed
     * them, each position once, the first being {@link #x()}, {@link #y()}, {@link #z()}. Empty for
     * a placement of a single position; otherwise it has at least two entries.
     */
    public List<ReplacedBlock> replacedBlocks() {
        return replacedBlocks;
    }

    /**
     * The block the player clicked (X), which is the placed position itself when the click replaced
     * a plant or snow. When a mod posted the placement on its own the click is unknown, and it is
     * the neighbour that matches the state NeoForge names.
     */
    public int againstX() {
        return againstX;
    }

    public int againstY() {
        return againstY;
    }

    public int againstZ() {
        return againstZ;
    }

    /** The stack the player placed from, with the count it had before the placement. */
    public ItemSnapshot item() {
        return item;
    }

    /** Whether the off hand held the stack. */
    public boolean offHand() {
        return offHand;
    }

    /**
     * Whether a mod cancelled the NeoForge event before the bridge ran (ADR-028). When true the
     * game action stays cancelled whatever a plugin writes to this payload: the platform applies
     * nothing. Set at construction, so it is safe to read from the main thread only like the rest
     * of the payload.
     */
    @Override
    public boolean vetoed() {
        return vetoed;
    }

    public boolean cancelled() {
        return cancelled;
    }

    public void cancelled(boolean cancelled) {
        this.cancelled = cancelled;
    }
}
