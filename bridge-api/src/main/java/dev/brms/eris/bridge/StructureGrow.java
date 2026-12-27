// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.bridge;

import java.util.Objects;
import java.util.Optional;

/**
 * A sapling, a mushroom or a fungus is about to become a tree (ADR-064; Bukkit {@code
 * StructureGrowEvent}). The game has computed the whole tree, but the world still holds the
 * sapling. A cancel keeps the sapling; blocks removed from {@link #blocks()} stay as they were.
 *
 * <p>Not {@link Vetoable}: a tree a mod refused fires nothing. Main-thread confined: a handler must
 * not retain the instance.
 */
public final class StructureGrow {

    private final String worldKey;
    private final BlockCoord position;
    private final Optional<String> featureKey;
    private final boolean fromBonemeal;
    private final Optional<PlayerBridge> player;
    private final BlockChanges blocks;
    private boolean cancelled;

    /**
     * @param position the sapling, or the block the bone meal was used on
     * @param featureKey the key of the configured feature that grows, after a mod may have chosen
     *     another one; empty for a feature without a key
     * @param fromBonemeal whether someone used bone meal; false for a dispenser, as on Paper
     * @param player the real player who used it; empty for every other source
     * @param blocks what is about to be set, not empty
     */
    public StructureGrow(
            String worldKey,
            BlockCoord position,
            Optional<String> featureKey,
            boolean fromBonemeal,
            Optional<PlayerBridge> player,
            BlockChanges blocks) {
        this.worldKey = Objects.requireNonNull(worldKey, "worldKey");
        this.position = Objects.requireNonNull(position, "position");
        this.featureKey = Objects.requireNonNull(featureKey, "featureKey");
        this.fromBonemeal = fromBonemeal;
        this.player = Objects.requireNonNull(player, "player");
        this.blocks = Objects.requireNonNull(blocks, "blocks");
    }

    public String worldKey() {
        return worldKey;
    }

    public BlockCoord position() {
        return position;
    }

    /** For example {@code minecraft:oak_bees_002} or a mod's own; the binding maps it. */
    public Optional<String> featureKey() {
        return featureKey;
    }

    public boolean fromBonemeal() {
        return fromBonemeal;
    }

    public Optional<PlayerBridge> player() {
        return player;
    }

    public BlockChanges blocks() {
        return blocks;
    }

    public boolean cancelled() {
        return cancelled;
    }

    public void cancelled(boolean cancelled) {
        this.cancelled = cancelled;
    }
}
