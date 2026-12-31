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
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.Saddleable;
import net.minecraft.world.item.ItemStack;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/**
 * ADR-071 I5: a dispenser that saddles an entity ({@code DispenseItemBehavior$3}). Reason: {@code
 * BlockDispenseArmorEvent}. An {@code @Inject}: a refusal ends the method.
 */
@Mixin(
        targets = "net.minecraft.core.dispenser.DispenseItemBehavior$3",
        priority = ProtectionMixinPriority.VALUE)
abstract class SaddleDispenseMixin implements DressingBehaviour {

    @Override
    public boolean eris$dresses(BlockSource source, ItemStack stack) {
        return !source.level()
                .getEntitiesOfClass(
                        LivingEntity.class,
                        Dressing.frontBox(source),
                        entity ->
                                entity instanceof Saddleable saddleable
                                        && !saddleable.isSaddled()
                                        && saddleable.isSaddleable())
                .isEmpty();
    }

    /** Target: the {@code split} that takes the saddle. Reason: ask before anything moves. */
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
            @Local List<LivingEntity> targets) {
        if (MachineMixinSupport.armorAsks()
                && MachineMixinSupport.dressed(
                        source,
                        stack,
                        targets.get(0),
                        (DispenseItemBehavior) (Object) this,
                        () ->
                                targets.get(0) instanceof Saddleable saddleable
                                        && !saddleable.isSaddled()
                                        && saddleable.isSaddleable(),
                        edited ->
                                ((Saddleable) targets.get(0))
                                        .equipSaddle(edited, SoundSource.BLOCKS))) {
            ((OptionalDispenseItemBehavior) (Object) this).setSuccess(true);
            callback.setReturnValue(stack);
        }
    }
}
