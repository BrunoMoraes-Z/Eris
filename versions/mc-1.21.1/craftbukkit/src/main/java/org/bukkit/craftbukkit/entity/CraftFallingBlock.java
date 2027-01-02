// SPDX-License-Identifier: GPL-3.0-only

package org.bukkit.craftbukkit.entity;

import dev.brms.eris.bridge.EntityBridge;
import dev.brms.eris.mc1211.paper.ErisFallingBlock;
import dev.brms.eris.mc1211.paper.FallingBlockData;
import org.bukkit.block.data.BlockData;
import org.bukkit.craftbukkit.CraftServer;
import org.bukkit.entity.FallingBlock;

/** The facade wrapper of a {@code FallingBlock} (ADR-045). */
@SuppressWarnings({"unchecked", "deprecation", "removal"}) // erased stubs inherited
public class CraftFallingBlock extends CraftFallingBlockBase implements FallingBlockData {

    private final ErisFallingBlock falling;

    @SuppressWarnings("this-escape") // the delegate learns its owner after construction
    public CraftFallingBlock(CraftServer server, EntityBridge bridge) {
        super(server, bridge);
        this.falling = new ErisFallingBlock(server, bridge);
        falling.adoptedBy(this);
    }

    @Override
    protected final FallingBlock fallingDelegate() {
        return falling;
    }

    @Override
    public void known(BlockData state) {
        falling.known(state);
    }

    /** Paper's typed handle. */
    @Override
    public net.minecraft.world.entity.item.FallingBlockEntity getHandle() {
        return (net.minecraft.world.entity.item.FallingBlockEntity) super.getHandle();
    }
}
