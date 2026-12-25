// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.paper;

import dev.brms.eris.bridge.LivingEntityBridge;
import dev.brms.eris.mc1211.paper.generated.UnsupportedCreeper;

/**
 * A creeper, which {@code CreeperPowerEvent} demands by type (ADR-050). Its own members are not
 * implemented.
 */
@SuppressWarnings({"rawtypes", "unchecked", "deprecation", "removal", "cast"})
public class ErisCreeper extends UnsupportedCreeper {

    public ErisCreeper(ErisServer server, LivingEntityBridge bridge) {
        super(server, bridge);
    }
}
