// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.paper;

import dev.brms.eris.bridge.LivingEntityBridge;
import dev.brms.eris.mc1211.paper.generated.UnsupportedMagmaCube;

/**
 * A magma cube. Its reads answer, neutrally where the bridge carries nothing; writes without a
 * contract are not implemented (ADR-071 W2).
 */
@SuppressWarnings({"rawtypes", "unchecked", "deprecation", "removal", "cast"})
public class ErisMagmaCube extends UnsupportedMagmaCube {

    public ErisMagmaCube(ErisServer server, LivingEntityBridge bridge) {
        super(server, bridge);
    }
}
