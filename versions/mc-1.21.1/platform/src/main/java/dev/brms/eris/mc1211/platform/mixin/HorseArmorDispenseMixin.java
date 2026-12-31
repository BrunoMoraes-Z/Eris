// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.platform.mixin;

import com.llamalad7.mixinextras.sugar.Local;
import dev.brms.eris.mc1211.platform.Dressing;
import dev.brms.eris.mc1211.platform.DressingBehaviour;
import dev.brms.eris.mc1211.platform.MachineMixinSupport;
import net.minecraft.core.dispenser.BlockSource;
import net.minecraft.core.dispenser.DispenseItemBehavior;
import net.minecraft.core.dispenser.OptionalDispenseItemBehavior;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.entity.animal.horse.AbstractHorse;
import net.minecraft.world.item.ItemStack;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/**
 * ADR-071 I5: a dispenser that puts armour or a carpet on a horse ({@code DispenseItemBehavior$4}).
 * Reason: {@code BlockDispenseArmorEvent}. An {@code @Inject}: a refusal ends the method.
 */
@Mixin(
        targets = "net.minecraft.core.dispenser.DispenseItemBehavior$4",
        priority = ProtectionMixinPriority.VALUE)
abstract class HorseArmorDispenseMixin implements DressingBehaviour {

    @Override
    public boolean eris$dresses(BlockSource source, ItemStack stack) {
        return source
                .level()
                .getEntitiesOfClass(
                        AbstractHorse.class,
                        Dressing.frontBox(source),
                        horse -> horse.isAlive() && horse.canUseSlot(EquipmentSlot.BODY))
                .stream()
                .anyMatch(horse ->
                        horse.isBodyArmorItem(stack)
                                && !horse.isWearingBodyArmor()
                                && horse.isTamed());
    }

    /** Target: the {@code split} that takes the armour. Reason: ask before anything moves. */
    @Inject(
            method = "execute",
            at =
                    @At(
                            value = "INVOKE",
                            target =
                                    "Lnet/minecraft/world/item/ItemStack;split(I)Lnet/minecraft/world/item/ItemStack;"),
            require = 1,
            cancellable = true)
    private void eris$armor(
            BlockSource source,
            ItemStack stack,
            CallbackInfoReturnable<ItemStack> callback,
            @Local AbstractHorse horse) {
        if (MachineMixinSupport.armorAsks()
                && MachineMixinSupport.dressed(
                        source,
                        stack,
                        horse,
                        (DispenseItemBehavior) (Object) this,
                        () -> !horse.isWearingBodyArmor(),
                        horse::setBodyArmorItem)) {
            ((OptionalDispenseItemBehavior) (Object) this).setSuccess(true);
            callback.setReturnValue(stack);
        }
    }
}
