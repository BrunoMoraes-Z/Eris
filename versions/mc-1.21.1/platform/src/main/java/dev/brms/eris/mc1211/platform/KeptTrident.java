// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.platform;

import net.minecraft.world.entity.projectile.AbstractArrow;
import net.minecraft.world.entity.projectile.ThrownTrident;

/**
 * A thrown trident whose item the thrower kept. The mark is saved with the entity, so that it holds
 * after a restart.
 */
public final class KeptTrident {

    private static final String MARK = "eris:kept";

    private KeptTrident() {}

    public static void mark(ThrownTrident trident) {
        if (trident.pickup == AbstractArrow.Pickup.ALLOWED) {
            trident.pickup = AbstractArrow.Pickup.CREATIVE_ONLY;
        }
        trident.getPersistentData().putBoolean(MARK, true);
    }

    public static boolean is(ThrownTrident trident) {
        return trident.getPersistentData().getBoolean(MARK);
    }
}
