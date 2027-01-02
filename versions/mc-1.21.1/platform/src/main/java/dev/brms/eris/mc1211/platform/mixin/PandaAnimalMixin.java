// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.platform.mixin;

import com.llamalad7.mixinextras.injector.wrapmethod.WrapMethod;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import com.llamalad7.mixinextras.sugar.Share;
import com.llamalad7.mixinextras.sugar.ref.LocalIntRef;
import dev.brms.eris.mc1211.platform.AnimalMixinSupport;
import dev.brms.eris.mc1211.platform.BreedingAnimal;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.animal.Panda;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

/** ADR-071 track E1: a panda fed into love, and a panda sitting. */
@Mixin(value = Panda.class, priority = ProtectionMixinPriority.VALUE)
abstract class PandaAnimalMixin {

    /**
     * Target: the food {@code Panda#mobInteract} takes on the way into love, the second {@code
     * usePlayerItem}. Reason: plugins are asked before it is used up.
     */
    @WrapOperation(
            method =
                    "mobInteract(Lnet/minecraft/world/entity/player/Player;Lnet/minecraft/world/InteractionHand;)Lnet/minecraft/world/InteractionResult;",
            at =
                    @At(
                            value = "INVOKE",
                            target =
                                    "Lnet/minecraft/world/entity/animal/Panda;usePlayerItem(Lnet/minecraft/world/entity/player/Player;Lnet/minecraft/world/InteractionHand;Lnet/minecraft/world/item/ItemStack;)V",
                            ordinal = 1),
            require = 1)
    private void eris$feed(
            Panda self,
            Player player,
            InteractionHand hand,
            ItemStack stack,
            Operation<Void> original,
            @Share("eris$love") LocalIntRef love) {
        AnimalMixinSupport.Handler handler = AnimalMixinSupport.love();
        if (handler == null) {
            if (AnimalMixinSupport.keepsFood()) {
                ((BreedingAnimal) self).eris$keepFood(stack.copy());
            }
            original.call(self, player, hand, stack);
            return;
        }
        ItemStack copy = stack.copy();
        int ticks = handler.love(self, player, stack);
        love.set(AnimalMixinSupport.encodeLove(ticks));
        if (ticks == AnimalMixinSupport.REFUSED) {
            AnimalMixinSupport.resync(player, self);
            return;
        }
        ((BreedingAnimal) self).eris$keepFood(copy);
        original.call(self, player, hand, stack);
    }

    /** Target: the {@code setInLove} after that food. Reason: one question per feeding. */
    @WrapOperation(
            method =
                    "mobInteract(Lnet/minecraft/world/entity/player/Player;Lnet/minecraft/world/InteractionHand;)Lnet/minecraft/world/InteractionResult;",
            at =
                    @At(
                            value = "INVOKE",
                            target =
                                    "Lnet/minecraft/world/entity/animal/Panda;setInLove(Lnet/minecraft/world/entity/player/Player;)V"),
            require = 1)
    private void eris$fedLove(
            Panda self,
            Player player,
            Operation<Void> original,
            @Share("eris$love") LocalIntRef love) {
        int answered = love.get();
        if (answered == AnimalMixinSupport.REFUSED) {
            return;
        }
        ((BreedingAnimal) self).eris$answerLove(answered);
        try {
            original.call(self, player);
        } finally {
            ((BreedingAnimal) self).eris$answerLove(0);
        }
    }

    /** Target: {@code Panda#sit}. Reason: {@code EntityToggleSitEvent}, on every call. */
    @WrapMethod(method = "sit(Z)V", require = 1)
    private void eris$sit(boolean sitting, Operation<Void> original) {
        AnimalMixinSupport.Handler handler = AnimalMixinSupport.sit();
        Panda self = (Panda) (Object) this;
        if (handler == null || !AnimalMixinSupport.inWorld(self) || handler.sit(self, sitting)) {
            original.call(sitting);
        }
    }
}
