// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.platform.mixin;

import com.llamalad7.mixinextras.injector.ModifyExpressionValue;
import com.llamalad7.mixinextras.sugar.Local;
import com.llamalad7.mixinextras.sugar.ref.LocalRef;
import dev.brms.eris.mc1211.platform.EntityWorldMixinSupport;
import net.minecraft.core.BlockPos;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.level.block.state.BlockState;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

/** ADR-045: a wither's victim leaves a wither rose ({@code EntityBlockFormEvent}). */
@Mixin(value = LivingEntity.class, priority = ProtectionMixinPriority.VALUE)
abstract class WitherRoseMixin {

    /**
     * Target: the {@code canSurvive} test of {@code LivingEntity#createWitherRose}. Reason: a
     * refusal makes the rose drop as an item, as on Paper; a replaced state is what the game then
     * sets.
     */
    @ModifyExpressionValue(
            method = "createWitherRose(Lnet/minecraft/world/entity/LivingEntity;)V",
            at =
                    @At(
                            value = "INVOKE",
                            target =
                                    "Lnet/minecraft/world/level/block/state/BlockState;canSurvive(Lnet/minecraft/world/level/LevelReader;Lnet/minecraft/core/BlockPos;)Z"),
            require = 1,
            order = ProtectionMixinPriority.VALUE_ORDER)
    private boolean eris$witherRose(
            boolean survives, @Local BlockPos pos, @Local LocalRef<BlockState> rose) {
        EntityWorldMixinSupport.Handler handler = EntityWorldMixinSupport.form();
        if (handler == null || !survives) {
            return survives;
        }
        LivingEntity self = (LivingEntity) (Object) this;
        BlockState formed =
                EntityWorldMixinSupport.formed(handler, self.level(), self, pos, rose.get());
        if (formed == null) {
            return false;
        }
        rose.set(formed);
        return true;
    }
}
