// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.platform.mixin;

import com.llamalad7.mixinextras.sugar.Local;
import dev.brms.eris.mc1211.platform.Dressing;
import dev.brms.eris.mc1211.platform.MachineMixinSupport;
import net.minecraft.core.dispenser.BlockSource;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.item.ArmorItem;
import net.minecraft.world.item.ItemStack;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/**
 * Target: {@code ArmorItem#dispenseArmor}, the helper behind worn items, heads and pumpkins.
 * Reason: {@code BlockDispenseArmorEvent} (ADR-071 I5). An {@code @Inject}, not a value wrap: a
 * refusal and an edit end the method. Priority: the protection one.
 */
@Mixin(value = ArmorItem.class, priority = ProtectionMixinPriority.VALUE)
abstract class ArmorItemDispenseMixin {

    /** Target: the {@code split} that takes the piece. Reason: ask before anything moves. */
    @Inject(
            method = "dispenseArmor",
            at =
                    @At(
                            value = "INVOKE",
                            target =
                                    "Lnet/minecraft/world/item/ItemStack;split(I)Lnet/minecraft/world/item/ItemStack;"),
            require = 1,
            cancellable = true)
    private static void eris$armor(
            BlockSource source,
            ItemStack stack,
            CallbackInfoReturnable<Boolean> callback,
            @Local LivingEntity target,
            @Local EquipmentSlot slot) {
        if (MachineMixinSupport.armorAsks()
                && MachineMixinSupport.dressed(
                        source,
                        stack,
                        target,
                        MachineMixinSupport.armorBehaviour(),
                        () -> Dressing.canWear(stack, target),
                        edited -> {
                            target.setItemSlot(slot, edited);
                            if (target instanceof Mob mob) {
                                mob.setDropChance(slot, 2.0F);
                                mob.setPersistenceRequired();
                            }
                        })) {
            callback.setReturnValue(true);
        }
    }
}
