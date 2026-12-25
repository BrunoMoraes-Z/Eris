// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.paper;

import dev.brms.eris.bridge.LivingEntityBridge;
import dev.brms.eris.mc1211.paper.generated.UnsupportedPigZombie;

/**
 * A zombified piglin, which {@code PigZapEvent} demands by type (ADR-050). Anger, age and
 * conversion are not implemented.
 */
@SuppressWarnings({"rawtypes", "unchecked", "deprecation", "removal", "cast"})
public class ErisPigZombie extends UnsupportedPigZombie {

    public ErisPigZombie(ErisServer server, LivingEntityBridge bridge) {
        super(server, bridge);
    }
}
