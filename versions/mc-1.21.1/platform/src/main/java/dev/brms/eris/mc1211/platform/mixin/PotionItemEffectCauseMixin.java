// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.platform.mixin;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import dev.brms.eris.bridge.PotionEffectChange.Cause;
import dev.brms.eris.mc1211.platform.EffectMixinSupport;
import java.util.function.Consumer;
import net.minecraft.world.effect.MobEffectInstance;
import net.minecraft.world.item.PotionItem;
import net.minecraft.world.item.alchemy.PotionContents;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

/**
 * Target: the effects loop of {@code PotionItem#finishUsingItem}. Reason: the cause {@code
 * POTION_DRINK} of {@code EntityPotionEffectEvent} (ADR-071 track B2), which the game does not
 * carry. Only a note around the game's own call; with no subscriber the call goes out as it is.
 */
@Mixin(value = PotionItem.class, priority = 1000)
abstract class PotionItemEffectCauseMixin {
    @WrapOperation(
            method = "finishUsingItem",
            at =
                    @At(
                            value = "INVOKE",
                            target =
                                    "Lnet/minecraft/world/item/alchemy/PotionContents;forEachEffect(Ljava/util/function/Consumer;)V"),
            require = 1)
    private void eris$drink(
            PotionContents contents,
            Consumer<MobEffectInstance> consumer,
            Operation<Void> original) {
        if (!EffectMixinSupport.noting()) {
            original.call(contents, consumer);
            return;
        }
        int previous = EffectMixinSupport.beginForAll(Cause.POTION_DRINK);
        try {
            original.call(contents, consumer);
        } finally {
            EffectMixinSupport.end(previous);
        }
    }
}
