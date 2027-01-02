// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.paper;

import dev.brms.eris.bridge.LivingEntityBridge;
import dev.brms.eris.mc1211.paper.generated.UnsupportedArmorStand;

/**
 * An armor stand (ADR-039): a living entity plugins test for with {@code instanceof}. Its equipment
 * answers truly and its poses as a new stand's; whether it is visible, small, a marker or has
 * locked slots throws until the bridge carries it, because cleanup and shop plugins act on it.
 */
@SuppressWarnings({"rawtypes", "unchecked", "deprecation", "removal", "this-escape"})
public class ErisArmorStand extends UnsupportedArmorStand {

    public ErisArmorStand(ErisServer server, LivingEntityBridge bridge) {
        super(server, bridge);
    }
}
