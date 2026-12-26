// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.paper;

import org.bukkit.block.Smoker;

/** A Smoker state (ADR-063): an {@link ErisFurnace} with the marker interface. */
@SuppressWarnings({"unchecked", "removal", "deprecation"}) // erased stubs inherited
public final class ErisSmoker extends ErisFurnace implements Smoker {

    ErisSmoker(ErisBlock block, ErisBlockData data, boolean placed, StateData pluginData) {
        super(block, data, placed, pluginData);
    }
}
