// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.bridge;

import java.util.Objects;
import java.util.Optional;

/**
 * Bone meal is about to change blocks (ADR-064; Bukkit {@code BlockFertilizeEvent}). The world
 * still holds what was there before. A cancel changes nothing and keeps the bone meal; blocks
 * removed from {@link #blocks()} stay as they were. Bone meal that changes no block fires nothing.
 *
 * <p>When the same use grew a tree, {@link StructureGrow} fired first with the same {@link
 * BlockChanges} object, and a refusal there makes this payload start cancelled. As on Paper a
 * handler may take that back, and then the tree grows.
 *
 * <p>Not {@link Vetoable}: what a mod refused fires nothing. Main-thread confined: a handler must
 * not retain the instance.
 */
public final class BlockFertilize {

    private final String worldKey;
    private final BlockCoord position;
    private final Optional<PlayerBridge> player;
    private final BlockChanges blocks;
    private boolean cancelled;

    /**
     * @param position the block the bone meal was used on
     * @param player the real player who used it; empty for a dispenser, a machine or a mob
     * @param blocks what is about to be set, not empty
     * @param cancelled whether the plugins refused the {@link StructureGrow} of the same use
     */
    public BlockFertilize(
            String worldKey,
            BlockCoord position,
            Optional<PlayerBridge> player,
            BlockChanges blocks,
            boolean cancelled) {
        this.worldKey = Objects.requireNonNull(worldKey, "worldKey");
        this.position = Objects.requireNonNull(position, "position");
        this.player = Objects.requireNonNull(player, "player");
        this.blocks = Objects.requireNonNull(blocks, "blocks");
        this.cancelled = cancelled;
    }

    public String worldKey() {
        return worldKey;
    }

    public BlockCoord position() {
        return position;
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
