// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.paper;

import dev.brms.eris.bridge.LivingEntityBridge;
import dev.brms.eris.mc1211.paper.generated.UnsupportedPig;

/**
 * A pig, which {@code PigZapEvent} demands by type (ADR-050). Saddle and steering are not
 * implemented.
 */
@SuppressWarnings({"rawtypes", "unchecked", "deprecation", "removal", "cast"})
public class ErisPig extends UnsupportedPig {

    public ErisPig(ErisServer server, LivingEntityBridge bridge) {
        super(server, bridge);
    }
}
