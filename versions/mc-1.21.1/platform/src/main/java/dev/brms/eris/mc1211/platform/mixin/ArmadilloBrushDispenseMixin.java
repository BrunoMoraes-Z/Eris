// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.platform.mixin;

import com.llamalad7.mixinextras.sugar.Local;
import dev.brms.eris.mc1211.platform.Dressing;
import dev.brms.eris.mc1211.platform.DressingBehaviour;
import dev.brms.eris.mc1211.platform.MachineMixinSupport;
import java.util.List;
import net.minecraft.core.dispenser.BlockSource;
import net.minecraft.core.dispenser.DispenseItemBehavior;
import net.minecraft.core.dispenser.OptionalDispenseItemBehavior;
import net.minecraft.world.entity.EntitySelector;
import net.minecraft.world.entity.animal.armadillo.Armadillo;
import net.minecraft.world.item.ItemStack;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/**
 * ADR-071 I5: a dispenser that brushes an armadillo ({@code DispenseItemBehavior$16}), for which
 * Paper raises {@code BlockDispenseArmorEvent} too. An {@code @Inject}: a refusal ends the method.
 */
@Mixin(
        targets = "net.minecraft.core.dispenser.DispenseItemBehavior$16",
        priority = ProtectionMixinPriority.VALUE)
abstract class ArmadilloBrushDispenseMixin implements DressingBehaviour {

    @Override
    public boolean eris$dresses(BlockSource source, ItemStack stack) {
        return !source.level()
                .getEntitiesOfClass(
                        Armadillo.class, Dressing.frontBox(source), EntitySelector.NO_SPECTATORS)
                .isEmpty();
    }

    /** Target: the walk over the armadillos. Reason: ask before anything moves. */
    @Inject(
            method = "execute",
            at = @At(value = "INVOKE", target = "Ljava/util/List;iterator()Ljava/util/Iterator;"),
            require = 1,
            cancellable = true)
    private void eris$armor(
            BlockSource source,
            ItemStack stack,
            CallbackInfoReturnable<ItemStack> callback,
            @Local List<Armadillo> targets) {
        if (MachineMixinSupport.armorAsks()
                && MachineMixinSupport.dressed(
                        source,
                        stack,
                        targets.get(0),
                        (DispenseItemBehavior) (Object) this,
                        () -> true,
                        null)) {
            ((OptionalDispenseItemBehavior) (Object) this).setSuccess(true);
            callback.setReturnValue(stack);
        }
    }
}
