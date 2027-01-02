// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.paper;

import dev.brms.eris.bridge.LivingEntityBridge;
import dev.brms.eris.mc1211.paper.generated.UnsupportedSalmon;

/** A salmon (ADR-071 W1). Its own members are not implemented. */
@SuppressWarnings({"rawtypes", "unchecked", "deprecation", "removal", "cast"})
public class ErisSalmon extends UnsupportedSalmon {

    public ErisSalmon(ErisServer server, LivingEntityBridge bridge) {
        super(server, bridge);
    }

    // What the bridge does not carry answers a neutral value: a read in a listener never throws.

    @Override
    public int getSchoolSize() {
        return 1;
    }

    @Override
    public int getMaxSchoolSize() {
        return 5;
    }

    @Override
    public io.papermc.paper.entity.SchoolableFish getSchoolLeader() {
        return null;
    }
}
