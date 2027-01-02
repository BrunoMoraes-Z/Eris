// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.paper;

import dev.brms.eris.bridge.LivingEntityBridge;
import dev.brms.eris.mc1211.paper.generated.UnsupportedBat;

/**
 * A bat. Its reads answer, neutrally where the bridge carries nothing; writes without a contract
 * are not implemented (ADR-071 W2).
 */
@SuppressWarnings({"rawtypes", "unchecked", "deprecation", "removal", "cast"})
public class ErisBat extends UnsupportedBat {

    public ErisBat(ErisServer server, LivingEntityBridge bridge) {
        super(server, bridge);
    }

    // What the bridge does not carry answers a neutral value: a read in a listener never throws.

    @Override
    public boolean isAwake() {
        return false;
    }

    @Override
    public org.bukkit.Location getTargetLocation() {
        return null;
    }
}
