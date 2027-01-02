// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.platform.mixin;

import com.llamalad7.mixinextras.injector.ModifyExpressionValue;
import com.llamalad7.mixinextras.injector.wrapmethod.WrapMethod;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.sugar.Local;
import dev.brms.eris.mc1211.platform.AnimalMixinSupport;
import dev.brms.eris.mc1211.platform.BreedingAnimal;
import net.minecraft.world.entity.animal.Animal;
import net.minecraft.world.entity.animal.horse.Llama;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

/** ADR-071 track E1: a llama fed into love. */
@Mixin(value = Llama.class, priority = ProtectionMixinPriority.VALUE)
abstract class LlamaLoveMixin {

    /**
     * Target: the last condition of the love branch of {@code Llama#handleEating}. Reason: {@code
     * EntityEnterLoveModeEvent} before the food is used; a refusal skips the love.
     */
    @ModifyExpressionValue(
            method =
                    "handleEating(Lnet/minecraft/world/entity/player/Player;Lnet/minecraft/world/item/ItemStack;)Z",
            at =
                    @At(
                            value = "INVOKE",
                            target =
                                    "Lnet/minecraft/world/entity/animal/horse/Llama;canFallInLove()Z"),
            require = 1,
            order = ProtectionMixinPriority.VALUE_ORDER)
    private boolean eris$love(
            boolean canLove,
            @Local(argsOnly = true) Player player,
            @Local(argsOnly = true) ItemStack food) {
        return canLove && AnimalMixinSupport.feedIntoLove((Animal) (Object) this, player, food);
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
