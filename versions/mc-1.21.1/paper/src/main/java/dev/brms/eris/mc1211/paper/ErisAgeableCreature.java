// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.paper;

import dev.brms.eris.bridge.LivingEntityBridge;

/**
 * A {@code Creature} that is {@code Ageable} but not an animal (a villager, a wandering trader).
 * Paper's API makes them {@code Ageable}; {@link ErisObjects} picks this from the API's class of
 * the entity type.
 */
@SuppressWarnings({"rawtypes", "unchecked", "deprecation", "removal"})
public class ErisAgeableCreature extends ErisCreature implements UnsupportedAgeableMembers {

    public ErisAgeableCreature(ErisServer server, LivingEntityBridge bridge) {
        super(server, bridge);
    }
}
