// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.paper;

import dev.brms.eris.bridge.LivingEntityBridge;
import dev.brms.eris.mc1211.paper.generated.UnsupportedWanderingTrader;

/** A wandering trader, as {@link ErisVillager}. Its own members are not implemented. */
@SuppressWarnings({"rawtypes", "unchecked", "deprecation", "removal", "cast"})
public class ErisWanderingTrader extends UnsupportedWanderingTrader {

    public ErisWanderingTrader(ErisServer server, LivingEntityBridge bridge) {
        super(server, bridge);
    }

    // What the bridge does not carry answers a neutral value: a read in a listener never throws.

    @Override
    public boolean canDrinkMilk() {
        return true;
    }

    @Override
    public boolean canDrinkPotion() {
        return true;
    }

    @Override
    public int getDespawnDelay() {
        return 0;
    }

    @Override
    public org.bukkit.Location getWanderingTowards() {
        return null;
    }
}
