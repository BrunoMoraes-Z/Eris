// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.platform.mixin;

import com.llamalad7.mixinextras.injector.ModifyExpressionValue;
import com.llamalad7.mixinextras.sugar.Local;
import dev.brms.eris.bridge.BlockIgnite;
import dev.brms.eris.mc1211.platform.FireMixinSupport;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.projectile.SmallFireball;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

/** ADR-039 fire: a small fireball that hits a block fires {@code BlockIgniteEvent} first. */
@Mixin(value = SmallFireball.class, priority = ProtectionMixinPriority.VALUE)
abstract class SmallFireballFireMixin {

    /**
     * Target: the {@code isEmptyBlock} test of {@code SmallFireball#onHitBlock}, after the mob
     * griefing rule. Reason: a refusal answers "not empty", so no fire is placed.
     */
    @ModifyExpressionValue(
            method = "onHitBlock(Lnet/minecraft/world/phys/BlockHitResult;)V",
            at =
                    @At(
                            value = "INVOKE",
                            target =
                                    "Lnet/minecraft/world/level/Level;isEmptyBlock(Lnet/minecraft/core/BlockPos;)Z"),
            require = 1,
            order = ProtectionMixinPriority.VALUE_ORDER)
    private boolean eris$ignite(boolean empty, @Local BlockPos pos) {
        FireMixinSupport.Handler handler = FireMixinSupport.ignite();
        if (handler == null || !empty) {
            return empty;
        }
        SmallFireball self = (SmallFireball) (Object) this;
        ServerLevel level = FireMixinSupport.serverLevel(self.level());
        if (level == null) {
            return empty;
        }
        Entity owner = self.getOwner();
        return !handler.igniteRefused(
                level, pos, BlockIgnite.Cause.FIREBALL, null, owner != null ? owner : self);
    }
}
