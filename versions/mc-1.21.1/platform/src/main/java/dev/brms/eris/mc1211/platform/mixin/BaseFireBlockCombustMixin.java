// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.platform.mixin;

import com.llamalad7.mixinextras.injector.ModifyReceiver;
import com.llamalad7.mixinextras.sugar.Local;
import dev.brms.eris.mc1211.platform.EntityStateMixinSupport;
import net.minecraft.core.BlockPos;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.level.block.BaseFireBlock;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

/** ADR-050 combust: notes the block; changes nothing. */
@Mixin(value = BaseFireBlock.class, priority = ProtectionMixinPriority.VALUE)
abstract class BaseFireBlockCombustMixin {

    /**
     * Target: {@code igniteForSeconds} in {@code BaseFireBlock#entityInside}. Reason: notes the
     * fire block.
     */
    @ModifyReceiver(
            method =
                    "entityInside(Lnet/minecraft/world/level/block/state/BlockState;Lnet/minecraft/world/level/Level;Lnet/minecraft/core/BlockPos;Lnet/minecraft/world/entity/Entity;)V",
            at =
                    @At(
                            value = "INVOKE",
                            target = "Lnet/minecraft/world/entity/Entity;igniteForSeconds(F)V"),
            require = 1)
    private Entity eris$combuster(
            Entity victim, float seconds, @Local(argsOnly = true) BlockPos pos) {
        EntityStateMixinSupport.note(victim, EntityStateMixinSupport.Fire.FIRE_BLOCK, pos, null);
        return victim;
    }
}
