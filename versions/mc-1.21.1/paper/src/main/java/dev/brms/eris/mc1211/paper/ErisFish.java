// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.paper;

import dev.brms.eris.bridge.LivingEntityBridge;
import dev.brms.eris.mc1211.paper.generated.UnsupportedFish;

/**
 * The base of the fish wrappers: {@code PlayerBucketFishEvent} and protection plugins test for
 * {@code Fish}. What the interface adds is not implemented (ADR-071 W1).
 */
@SuppressWarnings({"rawtypes", "unchecked", "deprecation", "removal", "cast"})
public class ErisFish extends UnsupportedFish {

    public ErisFish(ErisServer server, LivingEntityBridge bridge) {
        super(server, bridge);
    }
}
