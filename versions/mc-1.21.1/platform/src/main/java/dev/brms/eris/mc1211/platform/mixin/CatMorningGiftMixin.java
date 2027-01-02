// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.platform.mixin;

import com.llamalad7.mixinextras.injector.v2.WrapWithCondition;
import dev.brms.eris.mc1211.platform.ItemUseMixinSupport;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.animal.Cat;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.level.Level;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;

/**
 * ADR-071 I4: {@code EntityDropItemEvent}. Target: the {@code addFreshEntity} of {@code
 * Cat$CatRelaxOnOwnerGoal#giveMorningGift}. Reason: a cat's gift.
 */
@Mixin(
        targets = "net.minecraft.world.entity.animal.Cat$CatRelaxOnOwnerGoal",
        priority = ProtectionMixinPriority.VALUE)
abstract class CatMorningGiftMixin {

    @Shadow @Final private Cat cat;

    @WrapWithCondition(
            method = "giveMorningGift",
            at =
                    @At(
                            value = "INVOKE",
                            target =
                                    "Lnet/minecraft/world/level/Level;addFreshEntity(Lnet/minecraft/world/entity/Entity;)Z"),
            require = 1)
    private boolean eris$drop(Level level, Entity item) {
        return ItemUseMixinSupport.mayDrop(cat, (ItemEntity) item);
    }
}
