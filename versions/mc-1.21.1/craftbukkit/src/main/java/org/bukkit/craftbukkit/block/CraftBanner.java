// SPDX-License-Identifier: GPL-3.0-only

package org.bukkit.craftbukkit.block;

import dev.brms.eris.mc1211.paper.ErisBanner;
import dev.brms.eris.mc1211.paper.ErisBlockData;
import dev.brms.eris.mc1211.paper.StateData;
import org.bukkit.block.Banner;

/** The {@code Banner} state of a server with the CraftBukkit facade. */
@SuppressWarnings({"unchecked", "deprecation", "removal", "this-escape"}) // erased stubs
public class CraftBanner extends CraftBannerBase {

    private final ErisBanner state;

    public CraftBanner(CraftBlock block, ErisBlockData data, boolean placed, ErisBanner state) {
        super(block, data, placed);
        this.state = state;
    }

    @Override
    protected Banner bannerDelegate() {
        return state;
    }

    @Override
    public StateData stateData() {
        return state.stateData();
    }
}
