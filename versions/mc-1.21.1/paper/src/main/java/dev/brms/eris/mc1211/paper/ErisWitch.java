// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.paper;

import dev.brms.eris.bridge.LivingEntityBridge;
import dev.brms.eris.mc1211.paper.generated.UnsupportedWitch;

/**
 * A witch, with the raid members of {@link ErisRaider}. What the interface adds is not implemented
 * (ADR-071 W2).
 */
@SuppressWarnings({"rawtypes", "unchecked", "deprecation", "removal", "cast"})
public class ErisWitch extends UnsupportedWitch {

    public ErisWitch(ErisServer server, LivingEntityBridge bridge) {
        super(server, bridge);
    }
}
