// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.paper;

import dev.brms.eris.mc1211.paper.generated.UnsupportedEndGateway;

/**
 * The {@code EndGateway} state (ADR-071 W1). Its reads answer, neutrally where the bridge carries
 * nothing; writes without a contract are not implemented.
 */
@SuppressWarnings({"unchecked", "removal", "deprecation"}) // erased stubs inherited
public final class ErisEndGateway extends UnsupportedEndGateway {

    ErisEndGateway(ErisBlock block, ErisBlockData data, boolean placed, StateData pluginData) {
        super(block, data, placed, pluginData);
    }

    // What the bridge does not carry answers a neutral value: a read in a listener never throws.

    @Override
    public long getAge() {
        return 0;
    }

    @Override
    public org.bukkit.Location getExitLocation() {
        return null;
    }

    @Override
    public boolean isExactTeleport() {
        return false;
    }
}
