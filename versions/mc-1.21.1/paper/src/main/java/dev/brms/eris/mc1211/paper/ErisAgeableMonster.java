// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.paper;

import dev.brms.eris.bridge.LivingEntityBridge;

/**
 * A {@code Monster} that is {@code Ageable} (a zombie and its kinds, a piglin, a piglin brute, a
 * zoglin). Paper's API makes them {@code Ageable}; {@link ErisObjects} picks this from the API's
 * class of the entity type.
 */
@SuppressWarnings({"rawtypes", "unchecked", "deprecation", "removal"})
public class ErisAgeableMonster extends ErisMonster implements UnsupportedAgeableMembers {

    public ErisAgeableMonster(ErisServer server, LivingEntityBridge bridge) {
        super(server, bridge);
    }
}
