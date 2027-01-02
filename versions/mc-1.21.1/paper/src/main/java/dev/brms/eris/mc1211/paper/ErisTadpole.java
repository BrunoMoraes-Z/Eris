// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.paper;

import dev.brms.eris.bridge.LivingEntityBridge;
import dev.brms.eris.mc1211.paper.generated.UnsupportedTadpole;

/** A tadpole, a {@code Fish} in the API (ADR-071 W1). Its own members are not implemented. */
@SuppressWarnings({"rawtypes", "unchecked", "deprecation", "removal", "cast"})
public class ErisTadpole extends UnsupportedTadpole {

    public ErisTadpole(ErisServer server, LivingEntityBridge bridge) {
        super(server, bridge);
    }

    // What the bridge does not carry answers a neutral value: a read in a listener never throws.

    @Override
    public int getAge() {
        return 0;
    }

    @Override
    public boolean getAgeLock() {
        return false;
    }
}
