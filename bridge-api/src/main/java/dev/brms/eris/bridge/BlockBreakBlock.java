// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.bridge;

import java.util.List;
import java.util.Objects;

/**
 * A block broke another and its drops are about to appear. Main thread; a handler must not retain
 * the instance.
 */
public final class BlockBreakBlock {

    private final BlockRef block;
    private final BlockRef source;
    private List<ItemSnapshot> items;
    private int experience;

    public BlockBreakBlock(
            BlockRef block, BlockRef source, List<ItemSnapshot> items, int experience) {
        this.block = Objects.requireNonNull(block, "block");
        this.source = Objects.requireNonNull(source, "source");
        this.items = List.copyOf(items);
        this.experience = experience;
    }

    public BlockRef block() {
        return block;
    }

    public BlockRef source() {
        return source;
    }

    public List<ItemSnapshot> items() {
        return items;
    }

    public void items(List<ItemSnapshot> items) {
        this.items = List.copyOf(items);
    }

    /** The experience the broken block drops. */
    public int experience() {
        return experience;
    }

    /** Setting the current value changes nothing. Kept at 0 or more. */
    public void experience(int experience) {
        if (experience != this.experience) {
            this.experience = Math.max(0, experience);
        }
    }
}
