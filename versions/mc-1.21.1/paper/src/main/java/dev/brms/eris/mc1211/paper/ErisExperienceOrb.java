// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.paper;

import dev.brms.eris.bridge.EntityBridge;
import dev.brms.eris.mc1211.paper.generated.UnsupportedExperienceOrb;

/**
 * An experience orb, which the experience events demand by type (ADR-071 W1). Its value is not
 * carried by the bridge yet, so what the interface adds is not implemented.
 */
@SuppressWarnings({"rawtypes", "unchecked", "deprecation", "removal", "cast"})
public class ErisExperienceOrb extends UnsupportedExperienceOrb {

    public ErisExperienceOrb(ErisServer server, EntityBridge bridge) {
        super(server, bridge);
    }
}
