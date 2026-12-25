// SPDX-License-Identifier: GPL-3.0-only

package org.bukkit.craftbukkit.block;

import dev.brms.eris.mc1211.paper.ErisBlockData;
import dev.brms.eris.mc1211.paper.ErisSign;
import dev.brms.eris.mc1211.paper.StateData;
import org.bukkit.block.Sign;

/**
 * The sign state of a server with the CraftBukkit facade (ADR-022 Amendment E): a {@link
 * CraftBlockState} that is a {@code Sign}. The lines live in the binding's sign state it owns; the
 * block data and the write back are this state's.
 */
@SuppressWarnings({
    "unchecked",
    "deprecation",
    "removal"
}) // erased stubs inherited from the binding
public class CraftSign extends CraftSignBase {

    private final ErisSign sign;

    public CraftSign(CraftBlock block, ErisBlockData data, boolean placed, ErisSign sign) {
        super(block, data, placed);
        this.sign = sign;
    }

    @Override
    protected Sign signDelegate() {
        return sign;
    }

    @Override
    public StateData stateData() {
        return sign.stateData();
    }

    @Override
    public boolean update(boolean force, boolean applyPhysics) {
        boolean updated = super.update(force, applyPhysics);
        if (updated) {
            sign.writeText();
        }
        return updated;
    }
}
