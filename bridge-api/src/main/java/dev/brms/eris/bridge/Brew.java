// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.bridge;

import java.util.Arrays;
import java.util.List;
import java.util.Objects;

/** A brewing stand is about to finish brewing (ADR-070). */
public final class Brew {

    private final BlockRef block;
    private final InventoryBridge stand;
    private final int fuel;
    private final List<ItemSnapshot> results;
    private boolean cancelled;

    public Brew(BlockRef block, InventoryBridge stand, int fuel, List<ItemSnapshot> results) {
        this.block = Objects.requireNonNull(block, "block");
        this.stand = Objects.requireNonNull(stand, "stand");
        this.fuel = fuel;
        this.results = threePlaces(results);
    }

    public BlockRef block() {
        return block;
    }

    public InventoryBridge stand() {
        return stand;
    }

    public int fuel() {
        return fuel;
    }

    /** The three bottle places, writable with {@code set}. Fixed size. */
    public List<ItemSnapshot> results() {
        return results;
    }

    public boolean cancelled() {
        return cancelled;
    }

    public void cancelled(boolean cancelled) {
        this.cancelled = cancelled;
    }

    private static List<ItemSnapshot> threePlaces(List<ItemSnapshot> results) {
        if (results.size() != 3) {
            throw new IllegalArgumentException("results must have 3 places: " + results.size());
        }
        return Arrays.asList(results.toArray(new ItemSnapshot[0]));
    }
}
