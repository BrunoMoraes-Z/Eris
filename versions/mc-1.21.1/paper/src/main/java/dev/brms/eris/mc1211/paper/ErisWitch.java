// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.paper;

import dev.brms.eris.bridge.LivingEntityBridge;
import dev.brms.eris.mc1211.paper.generated.UnsupportedWitch;

/**
 * A witch, with the raid members of {@link ErisRaider}. Its reads answer, neutrally where the
 * bridge carries nothing; writes without a contract are not implemented (ADR-071 W2).
 */
@SuppressWarnings({"rawtypes", "unchecked", "deprecation", "removal", "cast"})
public class ErisWitch extends UnsupportedWitch {

    public ErisWitch(ErisServer server, LivingEntityBridge bridge) {
        super(server, bridge);
    }

    // What the bridge does not carry answers a neutral value: a read in a listener never throws.

    @Override
    public boolean isDrinkingPotion() {
        return false;
    }

    @Override
    public int getPotionUseTimeLeft() {
        return 0;
    }

    @Override
    public org.bukkit.inventory.ItemStack getDrinkingPotion() {
        return null;
    }
}
