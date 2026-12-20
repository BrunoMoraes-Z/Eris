// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.bridge;

import java.util.List;
import java.util.Optional;

/**
 * An explosion computed its affected blocks and is about to destroy them, fired on the main thread
 * (NeoForge {@code ExplosionEvent.Detonate}, so any mod's explosion is covered). A plugin removes
 * entries from {@link #blocks()} to spare blocks (the platform writes the list back), may cancel
 * the whole detonation and may change the drop {@code yield}. {@code source} is the exploding
 * entity (creeper, TNT entity, a mod's projectile), empty for a block or bare explosion.
 */
public final class ExplosionBlocks {

    private final String worldKey;
    private final double x;
    private final double y;
    private final double z;
    private final Optional<EntityBridge> source;
    private final List<BlockPos> blocks;
    private float yield;
    private boolean cancelled;

    public ExplosionBlocks(
            String worldKey,
            double x,
            double y,
            double z,
            Optional<EntityBridge> source,
            List<BlockPos> blocks,
            float yield) {
        this.worldKey = worldKey;
        this.x = x;
        this.y = y;
        this.z = z;
        this.source = source;
        this.blocks = blocks;
        this.yield = yield;
    }

    public String worldKey() {
        return worldKey;
    }

    public double x() {
        return x;
    }

    public double y() {
        return y;
    }

    public double z() {
        return z;
    }

    public Optional<EntityBridge> source() {
        return source;
    }

    /** The blocks that will be destroyed; mutable, removals are honoured. */
    public List<BlockPos> blocks() {
        return blocks;
    }

    /** The fraction of destroyed blocks that drops items (1 / radius in vanilla). */
    public float yield() {
        return yield;
    }

    public void yield(float yield) {
        this.yield = yield;
    }

    public boolean cancelled() {
        return cancelled;
    }

    public void cancelled(boolean cancelled) {
        this.cancelled = cancelled;
    }
}
