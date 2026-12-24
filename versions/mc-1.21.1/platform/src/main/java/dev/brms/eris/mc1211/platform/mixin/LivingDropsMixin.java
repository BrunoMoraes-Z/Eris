// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.platform.mixin;

import com.llamalad7.mixinextras.injector.ModifyReturnValue;
import dev.brms.eris.mc1211.platform.DeathMixinSupport;
import java.util.Collection;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.item.ItemEntity;
import net.neoforged.neoforge.common.CommonHooks;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

/** ADR-044: the death event with the drops that will really fall ({@code EntityDeathEvent}). */
@Mixin(value = CommonHooks.class, priority = ProtectionMixinPriority.VALUE)
abstract class LivingDropsMixin {

    /**
     * Target: the result of {@code onLivingDrops}. Reason: {@code LivingDropsEvent} is over, so the
     * collection is what the game is about to add to the world. The result is never changed.
     */
    @ModifyReturnValue(
            method =
                    "onLivingDrops(Lnet/minecraft/world/entity/LivingEntity;Lnet/minecraft/world/damagesource/DamageSource;Ljava/util/Collection;Z)Z",
            at = @At("RETURN"),
            require = 1)
    private static boolean eris$livingDrops(
            boolean cancelled,
            LivingEntity entity,
            DamageSource source,
            Collection<ItemEntity> drops) {
        DeathMixinSupport.Drops handler = DeathMixinSupport.drops();
        if (handler != null) {
            handler.dropping(entity, drops, cancelled);
        }
        return cancelled;
    }
}
