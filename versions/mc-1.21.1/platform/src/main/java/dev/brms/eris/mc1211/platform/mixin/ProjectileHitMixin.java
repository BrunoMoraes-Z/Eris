// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.platform.mixin;

import com.llamalad7.mixinextras.injector.v2.WrapWithCondition;
import dev.brms.eris.mc1211.platform.ProjectileNote;
import net.minecraft.world.entity.projectile.Projectile;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.BlockHitResult;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;

/**
 * Target: {@code Projectile#onHitBlock}. Reason: a refused block hit (ADR-065) lands all the same,
 * as on Paper, but the block does not react (target, bell, TNT, chorus flower).
 */
@Mixin(value = Projectile.class, priority = ProtectionMixinPriority.VALUE)
abstract class ProjectileHitMixin implements ProjectileNote {

    @Unique private boolean eris$blockRefused;

    @Override
    public boolean eris$blockRefused() {
        return eris$blockRefused;
    }

    @Override
    public void eris$blockRefused(boolean refused) {
        eris$blockRefused = refused;
    }

    @WrapWithCondition(
            method = "onHitBlock",
            at =
                    @At(
                            value = "INVOKE",
                            target =
                                    "Lnet/minecraft/world/level/block/state/BlockState;onProjectileHit(Lnet/minecraft/world/level/Level;Lnet/minecraft/world/level/block/state/BlockState;Lnet/minecraft/world/phys/BlockHitResult;Lnet/minecraft/world/entity/projectile/Projectile;)V"),
            require = 1)
    private boolean eris$reacts(
            BlockState block,
            Level level,
            BlockState state,
            BlockHitResult ray,
            Projectile projectile) {
        boolean refused = eris$blockRefused;
        eris$blockRefused = false;
        return !refused;
    }
}
