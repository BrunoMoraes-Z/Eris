// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.platform.mixin;

import com.llamalad7.mixinextras.injector.v2.WrapWithCondition;
import com.llamalad7.mixinextras.sugar.Local;
import dev.brms.eris.mc1211.platform.ShearFishMixinSupport;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.FishingRodItem;
import net.minecraft.world.level.Level;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

/**
 * Target: the {@code addFreshEntity} call of {@code FishingRodItem#use}. Reason (ADR-043 section
 * 7): {@code PlayerFishEvent} with {@code FISHING} may refuse the cast. NeoForge has no event.
 */
@Mixin(value = FishingRodItem.class, priority = ProtectionMixinPriority.VALUE)
abstract class FishingRodItemMixin {

    @WrapWithCondition(
            method = "use",
            at =
                    @At(
                            value = "INVOKE",
                            target =
                                    "Lnet/minecraft/world/level/Level;addFreshEntity(Lnet/minecraft/world/entity/Entity;)Z"),
            require = 1)
    private boolean eris$cast(
            Level level,
            Entity bobber,
            @Local(argsOnly = true) Player player,
            @Local(argsOnly = true) InteractionHand hand) {
        ShearFishMixinSupport.Fishing hook = ShearFishMixinSupport.fishing();
        return hook == null || ShearFishMixinSupport.cast(hook, level, bobber, player, hand);
    }
}
