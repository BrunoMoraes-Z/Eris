// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.paper;

import dev.brms.eris.bridge.LivingEntityBridge;
import dev.brms.eris.mc1211.paper.generated.UnsupportedElderGuardian;

/**
 * An elder guardian. Its reads answer, neutrally where the bridge carries nothing; writes without a
 * contract are not implemented (ADR-071 W2).
 */
@SuppressWarnings({"rawtypes", "unchecked", "deprecation", "removal", "cast"})
public class ErisElderGuardian extends UnsupportedElderGuardian {

    public ErisElderGuardian(ErisServer server, LivingEntityBridge bridge) {
        super(server, bridge);
    }

    // What the bridge does not carry answers a neutral value: a read in a listener never throws.

    @Override
    public boolean isElder() {
        return true;
    }

    @Override
    public boolean hasLaser() {
        return false;
    }

    @Override
    public boolean isMoving() {
        return false;
    }

    /** The elder's own attack time. */
    @Override
    public int getLaserDuration() {
        return 60;
    }

    /** What Paper answers while it does not attack. */
    @Override
    public int getLaserTicks() {
        return -10;
    }
}
