// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.platform.mixin;

import com.llamalad7.mixinextras.injector.ModifyExpressionValue;
import com.llamalad7.mixinextras.sugar.Local;
import dev.brms.eris.mc1211.platform.EntityWorldMixinSupport;
import net.minecraft.core.BlockPos;
import net.minecraft.world.entity.animal.SnowGolem;
import net.minecraft.world.level.block.state.BlockState;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

/** ADR-045: a snow golem lays its trail ({@code EntityBlockFormEvent}). */
@Mixin(value = SnowGolem.class, priority = ProtectionMixinPriority.VALUE)
abstract class SnowGolemMixin {

    /**
     * Target: the {@code canSurvive} test of {@code SnowGolem#aiStep}, made only where there is
     * air. Reason: a refusal keeps the air; a replaced state is set here, because the loop goes on
     * with the game's own.
     */
    @ModifyExpressionValue(
            method = "aiStep()V",
            at =
                    @At(
                            value = "INVOKE",
                            target =
                                    "Lnet/minecraft/world/level/block/state/BlockState;canSurvive(Lnet/minecraft/world/level/LevelReader;Lnet/minecraft/core/BlockPos;)Z"),
            require = 1,
            order = ProtectionMixinPriority.VALUE_ORDER)
    private boolean eris$snowTrail(boolean survives, @Local BlockPos pos, @Local BlockState snow) {
        EntityWorldMixinSupport.Handler handler = EntityWorldMixinSupport.form();
        if (handler == null || !survives) {
            return survives;
        }
        SnowGolem self = (SnowGolem) (Object) this;
        BlockState formed = EntityWorldMixinSupport.formed(handler, self.level(), self, pos, snow);
        if (formed == snow) {
            return true;
        }
        if (formed != null) {
            self.level().setBlockAndUpdate(pos, formed);
        }
        return false;
    }
}
