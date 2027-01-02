// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.paper;

import dev.brms.eris.bridge.EntityBridge;
import dev.brms.eris.mc1211.paper.generated.UnsupportedFallingBlock;
import org.bukkit.Material;
import org.bukkit.block.data.BlockData;

/**
 * A {@code FallingBlock} (ADR-045). Its block data is known from the first {@code
 * EntityChangeBlockEvent} about it (take-off or landing) while the wrapper lives; before that it
 * throws, so that a plugin never takes an unknown block for air.
 */
@SuppressWarnings({"rawtypes", "unchecked", "deprecation", "removal", "cast"})
public class ErisFallingBlock extends UnsupportedFallingBlock implements FallingBlockData {

    private final ErisServer server;
    private final EntityBridge bridge;
    private volatile BlockData state;

    public ErisFallingBlock(ErisServer server, EntityBridge bridge) {
        super(server, bridge);
        this.server = server;
        this.bridge = bridge;
    }

    @Override
    public void known(BlockData data) {
        state = data;
    }

    @Override
    public BlockData getBlockData() {
        BlockData known = state;
        // Unknown content throws: a plugin that read AIR would remove or drop nothing.
        return known != null ? known.clone() : super.getBlockData();
    }

    @Override
    public Material getMaterial() {
        BlockData known = state;
        return known != null ? known.getMaterial() : super.getMaterial();
    }

    /** What it carries, as a state at the block it is in, as {@code CraftFallingBlock}. */
    @Override
    public org.bukkit.block.BlockState getBlockState() {
        return server.objects()
                .blockState(
                        (ErisBlock) getLocation().getBlock(),
                        (ErisBlockData) getBlockData(),
                        false);
    }

    /** As {@code CraftFallingBlock}: the game's {@code dropItem} field. */
    @Override
    public boolean getDropItem() {
        return bridge.dropsItem();
    }

    @Override
    public void setDropItem(boolean drop) {
        AsyncGuard.run(server, "FallingBlock#setDropItem", () -> bridge.setDropsItem(drop));
    }
}
