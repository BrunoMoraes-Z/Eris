// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.platform.mixin;

import com.llamalad7.mixinextras.injector.ModifyExpressionValue;
import com.llamalad7.mixinextras.sugar.Local;
import dev.brms.eris.bridge.BlockIgnite;
import dev.brms.eris.mc1211.platform.FireMixinSupport;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.Explosion;
import net.minecraft.world.level.Level;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;

/**
 * ADR-039 fire: each fire an incendiary explosion is about to set fires {@code BlockIgniteEvent}.
 */
@Mixin(value = Explosion.class, priority = ProtectionMixinPriority.VALUE)
abstract class ExplosionFireMixin {

    @Shadow @Final private Level level;

    /**
     * Target: the {@code isSolidRender} test below the fire position in {@code
     * Explosion#finalizeExplosion}, the last test before the fire is placed. Reason: a refusal
     * answers "not solid".
     */
    @ModifyExpressionValue(
            method = "finalizeExplosion(Z)V",
            at =
                    @At(
                            value = "INVOKE",
                            target =
                                    "Lnet/minecraft/world/level/block/state/BlockState;isSolidRender(Lnet/minecraft/world/level/BlockGetter;Lnet/minecraft/core/BlockPos;)Z"),
            require = 1,
            order = ProtectionMixinPriority.VALUE_ORDER)
    private boolean eris$ignite(boolean solid, @Local BlockPos pos) {
        FireMixinSupport.Handler handler = FireMixinSupport.ignite();
        if (handler == null || !solid) {
            return solid;
        }
        ServerLevel server = FireMixinSupport.serverLevel(level);
        return server == null
                || !handler.igniteRefused(
                        server,
                        pos,
                        BlockIgnite.Cause.EXPLOSION,
                        null,
                        ((Explosion) (Object) this).getDirectSourceEntity());
    }
}
