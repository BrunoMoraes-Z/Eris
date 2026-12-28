// SPDX-License-Identifier: GPL-3.0-only

package org.bukkit.craftbukkit.block;

import dev.brms.eris.mc1211.paper.ErisBlockData;
import dev.brms.eris.mc1211.paper.ErisSkull;
import dev.brms.eris.mc1211.paper.StateData;
import org.bukkit.SkullType;
import org.bukkit.block.BlockFace;
import org.bukkit.block.Skull;

/** The {@code Skull} state of a server with the CraftBukkit facade. */
@SuppressWarnings({"unchecked", "deprecation", "removal", "this-escape"}) // erased stubs
public class CraftSkull extends CraftSkullBase {

    private final ErisSkull state;

    public CraftSkull(CraftBlock block, ErisBlockData data, boolean placed, ErisSkull state) {
        super(block, data, placed);
        this.state = state;
    }

    @Override
    protected Skull skullDelegate() {
        return state;
    }

    @Override
    public StateData stateData() {
        return state.stateData();
    }

    // The block data of this state is what update writes, not the delegate's.

    @Override
    public BlockFace getRotation() {
        return ErisSkull.rotationOf(getBlockData());
    }

    @Override
    public void setRotation(BlockFace face) {
        setBlockData(ErisSkull.rotated(getBlockData(), face));
    }

    @Override
    public SkullType getSkullType() {
        return ErisSkull.typeOf(getType());
    }
}
