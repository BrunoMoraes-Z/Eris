// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.paper;

import dev.brms.eris.bridge.BlockCoord;
import dev.brms.eris.bridge.BlockLoot;
import dev.brms.eris.bridge.BlockRef;
import dev.brms.eris.mc1211.paper.generated.UnsupportedDispenser;
import org.bukkit.Material;
import org.bukkit.projectiles.BlockProjectileSource;

/** A dispenser state (ADR-063). {@code dispense} and the custom name are not implemented. */
@SuppressWarnings({"unchecked", "removal", "deprecation"}) // erased stubs inherited
public final class ErisDispenser extends UnsupportedDispenser {

    ErisDispenser(
            ErisBlock block,
            ErisBlockData data,
            boolean placed,
            BlockLoot captured,
            StateData pluginData) {
        super(block, data, placed, pluginData);
        initLoot(captured);
    }

    /** Null when the block is no longer a dispenser, as Paper. */
    @Override
    public BlockProjectileSource getBlockProjectileSource() {
        ErisBlock block = (ErisBlock) getBlock();
        if (block.getType() != Material.DISPENSER) {
            return null;
        }
        return new ErisBlockProjectileSource(
                block.erisServer(),
                new BlockRef(
                        ((ErisWorld) block.getWorld()).bridge().key(),
                        new BlockCoord(getX(), getY(), getZ())));
    }
}
