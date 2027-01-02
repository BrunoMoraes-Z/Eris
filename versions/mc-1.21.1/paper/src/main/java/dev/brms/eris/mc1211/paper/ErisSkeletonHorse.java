// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.paper;

import dev.brms.eris.bridge.LivingEntityBridge;
import dev.brms.eris.mc1211.paper.generated.UnsupportedSkeletonHorse;

/**
 * A skeleton horse. Its trap members are not implemented. Its reads answer, neutrally where the
 * bridge carries nothing; writes without a contract are not implemented (ADR-071 W2).
 */
@SuppressWarnings({"rawtypes", "unchecked", "deprecation", "removal", "cast"})
public class ErisSkeletonHorse extends UnsupportedSkeletonHorse {

    public ErisSkeletonHorse(ErisServer server, LivingEntityBridge bridge) {
        super(server, bridge);
    }

    // What the bridge does not carry answers a neutral value: a read in a listener never throws.

    @Override
    public boolean isTrapped() {
        return false;
    }

    @Override
    public boolean isTrap() {
        return false;
    }

    @Override
    public int getTrapTime() {
        return 0;
    }
}
