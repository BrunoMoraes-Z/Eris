// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.platform;

import net.minecraft.core.dispenser.BlockSource;
import net.minecraft.world.item.ItemStack;

/**
 * A dispense behaviour of the game that dresses an entity, added by the armour Mixins (ADR-071 I5).
 * A mod's own behaviour object does not implement it, so it keeps the plain dispense event.
 */
public interface DressingBehaviour {

    /**
     * Whether this dispense would dress someone, by the behaviour's own tests. It changes nothing.
     */
    boolean eris$dresses(BlockSource source, ItemStack stack);
}
