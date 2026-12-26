// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.paper;

import dev.brms.eris.bridge.BlockLoot;
import dev.brms.eris.mc1211.paper.generated.UnsupportedBarrel;

/** A barrel state (ADR-063). The lid and the lock are not implemented. */
@SuppressWarnings({"unchecked", "removal", "deprecation"}) // erased stubs inherited
public final class ErisBarrel extends UnsupportedBarrel {

    ErisBarrel(
            ErisBlock block,
            ErisBlockData data,
            boolean placed,
            BlockLoot captured,
            StateData pluginData) {
        super(block, data, placed, pluginData);
        initLoot(captured);
    }
}
