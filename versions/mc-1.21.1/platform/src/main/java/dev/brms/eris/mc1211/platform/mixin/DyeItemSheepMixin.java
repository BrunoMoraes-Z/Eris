// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.platform.mixin;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import com.llamalad7.mixinextras.sugar.Share;
import com.llamalad7.mixinextras.sugar.ref.LocalRef;
import dev.brms.eris.mc1211.platform.AnimalMixinSupport;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.animal.Sheep;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.DyeColor;
import net.minecraft.world.item.DyeItem;
import net.minecraft.world.item.ItemStack;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/** ADR-071 track E1: a player dyes a sheep. */
@Mixin(value = DyeItem.class, priority = ProtectionMixinPriority.VALUE)
abstract class DyeItemSheepMixin {

    /**
     * Target: before the new wool colour in {@code DyeItem#interactLivingEntity}. Reason: {@code
     * SheepDyeWoolEvent} before the dye is used; a refusal passes, as on Paper.
     */
    @Inject(
            method =
                    "interactLivingEntity(Lnet/minecraft/world/item/ItemStack;Lnet/minecraft/world/entity/player/Player;Lnet/minecraft/world/entity/LivingEntity;Lnet/minecraft/world/InteractionHand;)Lnet/minecraft/world/InteractionResult;",
            at =
                    @At(
                            value = "INVOKE",
                            target =
                                    "Lnet/minecraft/world/entity/animal/Sheep;setColor(Lnet/minecraft/world/item/DyeColor;)V"),
            cancellable = true,
            require = 1)
    private void eris$dye(
            ItemStack stack,
            Player player,
            LivingEntity entity,
            InteractionHand hand,
            CallbackInfoReturnable<InteractionResult> cir,
            @Share("eris$color") LocalRef<DyeColor> chosen) {
        AnimalMixinSupport.Handler handler = AnimalMixinSupport.dye();
        if (handler == null) {
            return;
        }
        DyeColor answer =
                handler.dye(entity, ((DyeItem) (Object) this).getDyeColor(), player, stack);
        if (answer == null) {
            AnimalMixinSupport.resync(player, entity);
            cir.setReturnValue(InteractionResult.PASS);
            return;
        }
        chosen.set(answer);
    }

    /** Target: that colour. Reason: the colour a plugin set. */
    @WrapOperation(
            method =
                    "interactLivingEntity(Lnet/minecraft/world/item/ItemStack;Lnet/minecraft/world/entity/player/Player;Lnet/minecraft/world/entity/LivingEntity;Lnet/minecraft/world/InteractionHand;)Lnet/minecraft/world/InteractionResult;",
            at =
                    @At(
                            value = "INVOKE",
                            target =
                                    "Lnet/minecraft/world/entity/animal/Sheep;setColor(Lnet/minecraft/world/item/DyeColor;)V"),
            require = 1)
    private void eris$color(
            Sheep sheep,
            DyeColor color,
            Operation<Void> original,
            @Share("eris$color") LocalRef<DyeColor> chosen) {
        original.call(sheep, chosen.get() == null ? color : chosen.get());
    }
}
