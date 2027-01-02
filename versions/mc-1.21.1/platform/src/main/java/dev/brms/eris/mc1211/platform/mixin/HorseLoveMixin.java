// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.platform.mixin;

import com.llamalad7.mixinextras.injector.ModifyExpressionValue;
import com.llamalad7.mixinextras.injector.wrapmethod.WrapMethod;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.sugar.Local;
import dev.brms.eris.mc1211.platform.AnimalMixinSupport;
import dev.brms.eris.mc1211.platform.BreedingAnimal;
import net.minecraft.world.entity.animal.Animal;
import net.minecraft.world.entity.animal.horse.AbstractHorse;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

/** ADR-071 track E1: a horse fed into love. */
@Mixin(value = AbstractHorse.class, priority = ProtectionMixinPriority.VALUE)
abstract class HorseLoveMixin {

    /**
     * Target: the last condition of both love branches of {@code AbstractHorse#handleEating}, a
     * golden carrot and a golden apple. Reason: {@code EntityEnterLoveModeEvent} before the food is
     * used; a refusal answers "already in love", so nothing is counted as eaten for love.
     */
    @ModifyExpressionValue(
            method =
                    "handleEating(Lnet/minecraft/world/entity/player/Player;Lnet/minecraft/world/item/ItemStack;)Z",
            at =
                    @At(
                            value = "INVOKE",
                            target =
                                    "Lnet/minecraft/world/entity/animal/horse/AbstractHorse;isInLove()Z"),
            require = 2,
            order = ProtectionMixinPriority.VALUE_ORDER)
    private boolean eris$love(
            boolean inLove,
            @Local(argsOnly = true) Player player,
            @Local(argsOnly = true) ItemStack food) {
        return inLove || !AnimalMixinSupport.feedIntoLove((Animal) (Object) this, player, food);
    }

    /**
     * Target: the whole of {@code handleEating}. Reason: an answer the condition above got is not
     * left on the animal when the love it was for does not follow.
     */
    @WrapMethod(
            method =
                    "handleEating(Lnet/minecraft/world/entity/player/Player;Lnet/minecraft/world/item/ItemStack;)Z",
            require = 1)
    private boolean eris$eat(Player player, ItemStack food, Operation<Boolean> original) {
        try {
            return original.call(player, food);
        } finally {
            ((BreedingAnimal) (Object) this).eris$answerLove(0);
        }
    }
}
