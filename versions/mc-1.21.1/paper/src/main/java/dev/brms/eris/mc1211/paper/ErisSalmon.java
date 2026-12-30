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
}
