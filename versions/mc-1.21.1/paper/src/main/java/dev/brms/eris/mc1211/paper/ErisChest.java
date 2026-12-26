// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.paper;

import dev.brms.eris.bridge.BlockLoot;
import dev.brms.eris.mc1211.paper.generated.UnsupportedChest;
import org.bukkit.inventory.Inventory;

/**
 * A chest or trapped chest state (M4, ADR-063). {@code getInventory} is the live inventory, both
 * halves for a double chest; {@code getBlockInventory} is this half only, and the snapshot
 * inventory is a detached copy of this half, as on Paper. The loot table and seed are those pending
 * when the state was made (ADR-022 Amendment E), and {@code update} writes the ones a plugin set.
 * Known differences from Paper: the holder of a double chest's inventory is this state, not a
 * {@code DoubleChest}; lid and lock are not implemented.
 */
@SuppressWarnings({"unchecked", "removal", "deprecation"}) // erased stubs inherited
public final class ErisChest extends UnsupportedChest {

    ErisChest(
            ErisBlock block,
            ErisBlockData data,
            boolean placed,
            BlockLoot captured,
            StateData pluginData) {
        super(block, data, placed, pluginData);
        initLoot(captured);
    }

    private Inventory inventory(boolean combined) {
        ErisBlock block = (ErisBlock) getBlock();
        var found = block.bridge().blockInventory(getX(), getY(), getZ(), combined);
        if (found.isEmpty()) {
            throw new IllegalStateException("There is no chest at " + getBlock().getLocation());
        }
        return block.erisServer().objects().inventory(found.get(), holder());
    }

    @Override
    public Inventory getInventory() {
        return inventory(true);
    }

    @Override
    public Inventory getBlockInventory() {
        return inventory(false);
    }

    @Override
    public boolean isBlocked() {
        return false;
    }
}
