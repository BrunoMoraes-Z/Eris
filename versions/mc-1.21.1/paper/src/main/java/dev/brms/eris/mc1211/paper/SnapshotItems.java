// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.paper;

import dev.brms.eris.bridge.InventoryBridge;
import dev.brms.eris.bridge.ItemSnapshot;

/**
 * The items of a container state (ADR-063): what each slot held when the state was made, and, once
 * a plugin asked for the snapshot inventory, a detached container filled from that. {@code update}
 * writes only what the plugin changed, or everything when the block had to be placed again.
 */
public final class SnapshotItems {

    private final ErisObjects objects;
    // The block entity family the items are of; they go into no other.
    private final String kind;
    private final ItemSnapshot[] baseline;
    private InventoryBridge copy;

    private SnapshotItems(ErisObjects objects, String kind, ItemSnapshot[] baseline) {
        this.objects = objects;
        this.kind = kind;
        this.baseline = baseline;
    }

    /** Takes the slots of a block's container without rolling a pending loot table. */
    static SnapshotItems take(ErisObjects objects, String kind, InventoryBridge live) {
        ItemSnapshot[] baseline = new ItemSnapshot[live.size()];
        for (int i = 0; i < baseline.length; i++) {
            baseline[i] = live.peek(i);
        }
        return new SnapshotItems(objects, kind, baseline);
    }

    /** The detached container, made on the first call. */
    synchronized InventoryBridge bridge() {
        if (copy == null) {
            copy = filled(baseline);
            for (int i = 0; i < baseline.length; i++) {
                // Compared later with what this container answers, in its own encoding.
                baseline[i] = copy.get(i);
            }
        }
        return copy;
    }

    private InventoryBridge filled(ItemSnapshot[] stacks) {
        InventoryBridge made = objects.detachedContainer(stacks.length);
        for (int i = 0; i < stacks.length; i++) {
            if (!stacks[i].isEmpty()) {
                made.set(i, stacks[i]);
            }
        }
        return made;
    }

    /** An independent copy, with the same record of what the plugin changed. */
    synchronized SnapshotItems copy() {
        SnapshotItems made = new SnapshotItems(objects, kind, baseline.clone());
        if (copy != null) {
            ItemSnapshot[] now = new ItemSnapshot[baseline.length];
            for (int i = 0; i < now.length; i++) {
                now[i] = copy.get(i);
            }
            made.copy = made.filled(now);
        }
        return made;
    }

    /** Whether the block has a container, asked before the block is set. */
    static boolean stands(ErisBlock block) {
        return block.bridge()
                .blockInventory(block.getX(), block.getY(), block.getZ(), false)
                .isPresent();
    }

    /**
     * What {@code update} does after the block. A block entity that survived takes the slots the
     * plugin changed; a new one takes all of them, as on Paper. A container of another family takes
     * none, and so does one with loot pending, as the game saves the table or the items.
     */
    synchronized void writeBack(ErisBlock block, boolean stood) {
        if (!StateData.sameKind(block, kind)) {
            return;
        }
        int x = block.getX();
        int y = block.getY();
        int z = block.getZ();
        var loot = block.bridge().blockLoot(x, y, z);
        if (loot.isPresent() && loot.get().table() != null) {
            return;
        }
        InventoryBridge live = block.bridge().blockInventory(x, y, z, false).orElse(null);
        if (live == null) {
            return;
        }
        int size = Math.min(baseline.length, live.size());
        for (int i = 0; i < size; i++) {
            ItemSnapshot now = copy == null ? baseline[i] : copy.get(i);
            boolean write =
                    stood
                            ? !now.equals(baseline[i]) && !(now.isEmpty() && baseline[i].isEmpty())
                            : !now.isEmpty();
            if (write) {
                live.set(i, now);
            }
            // What this update left in the block: a later one writes only what changed since.
            baseline[i] = now;
        }
    }
}
