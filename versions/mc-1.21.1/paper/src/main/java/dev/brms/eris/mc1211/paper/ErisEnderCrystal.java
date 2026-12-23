// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.paper;

import dev.brms.eris.bridge.EntityBridge;
import dev.brms.eris.mc1211.paper.generated.UnsupportedEnderCrystal;

/**
 * An end crystal (ADR-039), so that a plugin recognises it in a damage event. Beam target and base
 * plate are not in the bridge.
 */
@SuppressWarnings({"rawtypes", "unchecked", "deprecation", "removal", "this-escape"})
public class ErisEnderCrystal extends UnsupportedEnderCrystal {

    public ErisEnderCrystal(ErisServer server, EntityBridge bridge) {
        super(server, bridge);
    }
}
