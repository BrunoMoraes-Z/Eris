// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.platform.mixin;

import dev.brms.eris.mc1211.platform.Dressing;
import dev.brms.eris.mc1211.platform.DressingBehaviour;
import net.minecraft.core.dispenser.BlockSource;
import net.minecraft.world.item.ItemStack;
import org.spongepowered.asm.mixin.Mixin;

/**
 * ADR-071 I5: the behaviours of worn items and of heads. Target: {@code ArmorItem$1} and {@code
 * DispenseItemBehavior$11}. Reason: whether they would dress someone decides which event a dispense
 * raises; the event itself comes from {@code ArmorItem#dispenseArmor}.
 */
@Mixin(
        targets = {
            "net.minecraft.world.item.ArmorItem$1",
            "net.minecraft.core.dispenser.DispenseItemBehavior$11"
        },
        priority = ProtectionMixinPriority.VALUE)
abstract class WornBehaviourMixin implements DressingBehaviour {

    @Override
    public boolean eris$dresses(BlockSource source, ItemStack stack) {
        return Dressing.wears(source, stack);
    }
}
