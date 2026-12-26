// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.paper;

import dev.brms.eris.mc1211.paper.generated.UnsupportedBed;
import org.bukkit.DyeColor;

/** A bed state (ADR-063): the colour is that of the block type, and cannot be set, as Paper. */
@SuppressWarnings({"unchecked", "removal", "deprecation"}) // erased stubs inherited
public final class ErisBed extends UnsupportedBed {

    ErisBed(ErisBlock block, ErisBlockData data, boolean placed, StateData pluginData) {
        super(block, data, placed, pluginData);
    }

    @Override
    public DyeColor getColor() {
        String name = getType().name();
        return DyeColor.valueOf(name.substring(0, name.length() - "_BED".length()));
    }

    @Override
    public void setColor(DyeColor color) {
        throw new UnsupportedOperationException("Must set block type to appropriate bed colour");
    }
}
