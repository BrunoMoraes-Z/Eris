// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.paper;

import dev.brms.eris.bridge.LivingEntityBridge;
import dev.brms.eris.mc1211.paper.generated.UnsupportedEnderman;

/**
 * {@code Enderman}: an enderman. WorldGuard judges its block changes with {@code instanceof}
 * (ADR-045), so a plain wrapper would be let through without an error. What the interface adds to
 * its parent throws a clear {@link UnsupportedOperationException} until the bridge carries it.
 * Under the CraftBukkit facade the facade's class owns one of these and forwards to it.
 */
@SuppressWarnings({"rawtypes", "unchecked", "deprecation", "removal", "cast"})
public class ErisEnderman extends UnsupportedEnderman {

    public ErisEnderman(ErisServer server, LivingEntityBridge bridge) {
        super(server, bridge);
    }
}
