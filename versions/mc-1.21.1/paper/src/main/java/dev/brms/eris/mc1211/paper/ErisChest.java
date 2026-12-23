// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.paper;

import dev.brms.eris.bridge.BlockLoot;
import dev.brms.eris.mc1211.paper.generated.UnsupportedChest;
import org.bukkit.block.Chest;
import org.bukkit.inventory.Inventory;
import org.bukkit.loot.LootTable;

/**
 * A chest or trapped chest state (M4). {@code getInventory} is the live inventory, both halves for
 * a double chest; {@code getBlockInventory} is this half only. The loot table and seed are the ones
 * pending when the state was made (ADR-022 Amendment E). Known differences from Paper: the holder
 * of a double chest's inventory is this state, not a {@code DoubleChest}; lid, lock and the loot
 * setters are not implemented; the inventory is live, not a snapshot.
 */
@SuppressWarnings({"unchecked", "removal", "deprecation"})
public final class ErisChest extends UnsupportedChest {

    private final BlockLoot loot;
    private volatile Chest holder = this;

    ErisChest(ErisBlock block, ErisBlockData data, boolean placed, BlockLoot loot) {
        super(block, data, placed);
        this.loot = loot;
    }

    /** The object plugins hold when this one only does the work for it (the CraftBukkit facade). */
    public void adoptedBy(Chest outer) {
        this.holder = outer;
    }

    @Override
    public BlockLoot capturedLoot() {
        return loot;
    }

    @Override
    public LootTable getLootTable() {
        return ErisLootableState.tableOf(loot);
    }

    @Override
    public long getSeed() {
        return loot == null ? 0 : loot.seed();
    }

    private Inventory inventory(boolean combined) {
        ErisBlock block = (ErisBlock) getBlock();
        var found = block.bridge().blockInventory(getX(), getY(), getZ(), combined);
        if (found.isEmpty()) {
            throw new IllegalStateException("There is no chest at " + getBlock().getLocation());
        }
        return block.erisServer().objects().inventory(found.get(), holder);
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
    public Inventory getSnapshotInventory() {
        return inventory(true);
    }

    @Override
    public boolean isBlocked() {
        return false;
    }
}
