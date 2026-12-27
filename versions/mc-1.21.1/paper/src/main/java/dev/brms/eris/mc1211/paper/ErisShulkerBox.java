// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.paper;

import dev.brms.eris.bridge.BlockLoot;
import dev.brms.eris.mc1211.paper.generated.UnsupportedShulkerBox;
import org.bukkit.DyeColor;

/** A shulker box state (ADR-063). The lid and the lock are not implemented. */
@SuppressWarnings({"unchecked", "removal", "deprecation"}) // erased stubs inherited
public final class ErisShulkerBox extends UnsupportedShulkerBox {

    ErisShulkerBox(
            ErisBlock block,
            ErisBlockData data,
            boolean placed,
            BlockLoot captured,
            StateData pluginData) {
        super(block, data, placed, pluginData);
        initLoot(captured);
    }

    /** Null for the undyed box, as Paper. */
    @Override
    public DyeColor getColor() {
        String name = getType().name();
        return name.equals("SHULKER_BOX")
                ? null
                : DyeColor.valueOf(name.substring(0, name.length() - "_SHULKER_BOX".length()));
    }
}
