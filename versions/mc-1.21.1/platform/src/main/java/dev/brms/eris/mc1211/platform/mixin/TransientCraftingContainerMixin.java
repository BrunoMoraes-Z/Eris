// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.platform.mixin;

import dev.brms.eris.mc1211.platform.CraftGridSupport;
import net.minecraft.world.inventory.TransientCraftingContainer;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;

/**
 * Target: {@code TransientCraftingContainer}, the grid of the crafting table and of the player's
 * own screen. Reason: it carries the note that a plugin wrote into it (ADR-069 section 2), which
 * ends with the grid. A field only; no method changes.
 */
@Mixin(value = TransientCraftingContainer.class, priority = 1000)
abstract class TransientCraftingContainerMixin implements CraftGridSupport.Grid {

    @Unique private boolean eris$written;

    @Override
    public boolean eris$written() {
        return eris$written;
    }

    @Override
    public void eris$written(boolean written) {
        this.eris$written = written;
    }
}
