// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.platform.mixin;

import com.llamalad7.mixinextras.injector.v2.WrapWithCondition;
import dev.brms.eris.mc1211.platform.ItemUseMixinSupport;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.level.Level;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

/**
 * ADR-071 I4: {@code EntityDropItemEvent}. Target: the {@code addFreshEntity} of {@code
 * LivingEntity#createWitherRose}. Reason: the rose dropped where no block can be planted.
 */
@Mixin(value = LivingEntity.class, priority = ProtectionMixinPriority.VALUE)
abstract class WitherRoseDropMixin {

    @WrapWithCondition(
            method = "createWitherRose",
            at =
                    @At(
                            value = "INVOKE",
                            target =
                                    "Lnet/minecraft/world/level/Level;addFreshEntity(Lnet/minecraft/world/entity/Entity;)Z"),
            require = 1)
    private boolean eris$drop(Level level, Entity item) {
        return ItemUseMixinSupport.mayDrop((Entity) (Object) this, (ItemEntity) item);
    }
}
