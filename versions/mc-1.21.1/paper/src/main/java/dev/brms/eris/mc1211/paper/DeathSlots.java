// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.paper;

import dev.brms.eris.bridge.InventoryBridge;
import dev.brms.eris.bridge.ItemSnapshot;

/**
 * The inventory of a dying player while {@code PlayerDeathEvent} runs (ADR-044 section 4a). On
 * Paper a stack a plugin takes from an inventory is a view of the stack object: it keeps its
 * content when the slot is emptied or given another stack, and a change through it is a change of
 * the listed drop. Until ADR-049 track V4 the event does this with cells of its own instead of the
 * live stacks: every view of a slot taken during the event and the listed drop of that slot share
 * one {@link Cell}; a write that puts another stack into the slot first detaches the cell with what
 * it holds, and so does the end of the event, before the platform writes the slots. Without this a
 * grave plugin that stores {@code getContents()} and clears the inventory would be left with empty
 * stacks.
 *
 * <p>Main thread only. Views taken before the event are not covered.
 */
final class DeathSlots {

    /** The stack of one slot, live until another stack takes its place. */
    final class Cell implements ErisItemStack.Cell {

        private final int slot;
        private final ItemSnapshot before;
        private ItemSnapshot detached;

        private Cell(int slot) {
            this.slot = slot;
            this.before = inventory.get(slot);
        }

        @Override
        public ItemSnapshot get() {
            return detached != null ? detached : inventory.get(slot);
        }

        /** A change of the stack itself, as through a Paper mirror. */
        @Override
        public void set(ItemSnapshot snapshot) {
            changed = true;
            if (detached != null) {
                detached = snapshot;
            } else {
                inventory.set(slot, snapshot);
            }
        }

        private void detach() {
            if (detached == null) {
                detached = inventory.get(slot);
            }
        }
    }

    private final ErisServer server;
    private final InventoryBridge inventory;
    // The cell of the stack each slot held when the event began, and of the one it holds now.
    private final Cell[] first;
    private final Cell[] current;
    private boolean changed;

    DeathSlots(ErisServer server, InventoryBridge inventory) {
        this.server = server;
        this.inventory = inventory;
        this.first = new Cell[inventory.size()];
        this.current = new Cell[first.length];
    }

    boolean covers(InventoryBridge other) {
        return inventory.equals(other);
    }

    private Cell cell(int slot) {
        Cell cell = current[slot];
        if (cell == null) {
            cell = new Cell(slot);
            current[slot] = cell;
            if (first[slot] == null) {
                first[slot] = cell;
            }
        }
        return cell;
    }

    /** A view of what the slot holds now. */
    ErisItemStack view(int slot) {
        return server.objects().itemStack(cell(slot));
    }

    /**
     * The view of the first slot at or after {@code from} that held {@code wanted} when the event
     * began, or -1. The listed drops are the slots in order, so this finds the slot of each.
     */
    int find(ItemSnapshot wanted, int from) {
        for (int slot = from; slot < first.length; slot++) {
            ItemSnapshot held = first[slot] != null ? first[slot].before : inventory.get(slot);
            if (held.equals(wanted)) {
                return slot;
            }
        }
        return -1;
    }

    /** The view of the stack the slot held when the event began. */
    ErisItemStack original(int slot) {
        Cell cell = first[slot] != null ? first[slot] : cell(slot);
        return server.objects().itemStack(cell);
    }

    /** Another stack is about to take the place of the one in {@code slot}. */
    void beforeWrite(int slot) {
        if (slot >= 0 && slot < current.length) {
            cell(slot).detach();
            current[slot] = null;
        }
    }

    void beforeClear() {
        for (int slot = 0; slot < current.length; slot++) {
            beforeWrite(slot);
        }
    }

    /** A change of the amount of the stack in {@code slot}, which Paper makes on the object. */
    void change(int slot, ItemSnapshot snapshot) {
        cell(slot).set(snapshot);
    }

    /** Whether a stack was changed through a view, so the drops must be compared. */
    boolean changed() {
        return changed;
    }

    /** Ends the event: every view keeps what it holds now, whatever is written to the slots. */
    void detachAll() {
        for (int slot = 0; slot < first.length; slot++) {
            if (first[slot] != null) {
                first[slot].detach();
            }
            if (current[slot] != null) {
                current[slot].detach();
            }
        }
    }
}
