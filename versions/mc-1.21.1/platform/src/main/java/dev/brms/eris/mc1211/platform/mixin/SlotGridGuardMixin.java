// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.platform.mixin;

import com.llamalad7.mixinextras.injector.ModifyReturnValue;
import dev.brms.eris.mc1211.platform.CraftGridSupport;
import dev.brms.eris.mc1211.platform.MenuMixinSupport;
import net.minecraft.world.inventory.Slot;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

/**
 * Target: {@code Slot#mayPickup}. Reason: the crafting grid guard (ADR-069 section 2): outside a
 * click nothing is taken from a grid a plugin wrote into, and no result is picked up before the
 * plugins were asked about it (ADR-070). It only ever turns a yes into a no, and returns at once
 * while no grid was written and nothing is owed.
 */
@Mixin(value = Slot.class, priority = 1000)
abstract class SlotGridGuardMixin {

    @ModifyReturnValue(method = "mayPickup", at = @At("RETURN"), require = 1)
    private boolean eris$guardGrid(boolean original) {
        Slot self = (Slot) (Object) this;
        return original
                && !(CraftGridSupport.armed() && CraftGridSupport.holds(self))
                && !MenuMixinSupport.owed(self);
    }
}
