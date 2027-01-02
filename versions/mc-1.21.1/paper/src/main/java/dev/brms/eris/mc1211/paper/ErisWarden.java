// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.paper;

import dev.brms.eris.bridge.LivingEntityBridge;
import dev.brms.eris.mc1211.paper.generated.UnsupportedWarden;

/**
 * A warden. Its reads answer, neutrally where the bridge carries nothing; writes without a contract
 * are not implemented (ADR-071 W2).
 */
@SuppressWarnings({"rawtypes", "unchecked", "deprecation", "removal", "cast"})
public class ErisWarden extends UnsupportedWarden {

    public ErisWarden(ErisServer server, LivingEntityBridge bridge) {
        super(server, bridge);
    }

    // What the bridge does not carry answers a neutral value: a read in a listener never throws.

    @Override
    public int getAnger() {
        return 0;
    }

    @Override
    public int getAnger(org.bukkit.entity.Entity entity) {
        return 0;
    }

    @Override
    public int getHighestAnger() {
        return 0;
    }

    @Override
    public org.bukkit.entity.Warden.AngerLevel getAngerLevel() {
        return org.bukkit.entity.Warden.AngerLevel.CALM;
    }

    @Override
    public org.bukkit.entity.LivingEntity getEntityAngryAt() {
        return null;
    }
}
