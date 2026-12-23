// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.paper;

import dev.brms.eris.bridge.LivingEntityBridge;
import dev.brms.eris.mc1211.paper.generated.UnsupportedArmorStand;

/**
 * An armor stand (ADR-039): a living entity plugins test for with {@code instanceof}. Poses, parts
 * and the stand's own item accessors are not implemented.
 */
@SuppressWarnings({"rawtypes", "unchecked", "deprecation", "removal", "this-escape"})
public class ErisArmorStand extends UnsupportedArmorStand {

    public ErisArmorStand(ErisServer server, LivingEntityBridge bridge) {
        super(server, bridge);
    }
}
