// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.paper;

import dev.brms.eris.bridge.LivingEntityBridge;
import dev.brms.eris.mc1211.paper.generated.UnsupportedTurtle;

/**
 * A turtle. Its reads answer, neutrally where the bridge carries nothing; writes without a contract
 * are not implemented (ADR-071 W2).
 */
@SuppressWarnings({"rawtypes", "unchecked", "deprecation", "removal", "cast"})
public class ErisTurtle extends UnsupportedTurtle {

    public ErisTurtle(ErisServer server, LivingEntityBridge bridge) {
        super(server, bridge);
    }

    // What the bridge does not carry answers a neutral value: a read in a listener never throws.

    /** Its own place: the home is not known. */
    @Override
    public org.bukkit.Location getHome() {
        return getLocation();
    }

    @Override
    public boolean hasEgg() {
        return false;
    }

    @Override
    public boolean isDigging() {
        return false;
    }

    @Override
    public boolean isGoingHome() {
        return false;
    }

    @Override
    public boolean isLayingEgg() {
        return false;
    }
}
