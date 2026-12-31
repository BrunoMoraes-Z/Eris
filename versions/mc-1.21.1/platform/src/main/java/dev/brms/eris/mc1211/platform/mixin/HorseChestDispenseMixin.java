// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.platform.mixin;

import com.llamalad7.mixinextras.sugar.Local;
import dev.brms.eris.mc1211.platform.Dressing;
import dev.brms.eris.mc1211.platform.DressingBehaviour;
import dev.brms.eris.mc1211.platform.MachineMixinSupport;
import net.minecraft.core.dispenser.BlockSource;
import net.minecraft.core.dispenser.DispenseItemBehavior;
import net.minecraft.core.dispenser.OptionalDispenseItemBehavior;
import net.minecraft.world.entity.animal.horse.AbstractChestedHorse;
import net.minecraft.world.item.ItemStack;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/**
 * ADR-071 I5: a dispenser that puts a chest on a donkey, mule or llama ({@code
 * DispenseItemBehavior$5}). Reason: {@code BlockDispenseArmorEvent}. An {@code @Inject}: a refusal
 * ends the method.
 */
@Mixin(
        targets = "net.minecraft.core.dispenser.DispenseItemBehavior$5",
        priority = ProtectionMixinPriority.VALUE)
abstract class HorseChestDispenseMixin implements DressingBehaviour {

    @Override
    public boolean eris$dresses(BlockSource source, ItemStack stack) {
        return source
                .level()
                .getEntitiesOfClass(
                        AbstractChestedHorse.class,
                        Dressing.frontBox(source),
                        horse -> horse.isAlive() && !horse.hasChest())
                .stream()
                .anyMatch(AbstractChestedHorse::isTamed);
    }

    /** Target: the {@code getSlot} that writes the chest. Reason: ask before anything moves. */
    @Inject(
            method = "execute",
            at =
                    @At(
                            value = "INVOKE",
                            target =
                                    "Lnet/minecraft/world/entity/animal/horse/AbstractChestedHorse;getSlot(I)Lnet/minecraft/world/entity/SlotAccess;"),
            require = 1,
            cancellable = true)
    private void eris$armor(
            BlockSource source,
            ItemStack stack,
            CallbackInfoReturnable<ItemStack> callback,
            @Local AbstractChestedHorse horse) {
        if (MachineMixinSupport.armorAsks()
                && MachineMixinSupport.dressed(
                        source,
                        stack,
                        horse,
                        (DispenseItemBehavior) (Object) this,
                        () -> !horse.hasChest(),
                        edited -> horse.getSlot(499).set(edited))) {
            ((OptionalDispenseItemBehavior) (Object) this).setSuccess(true);
            callback.setReturnValue(stack);
        }
    }
}
