// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.platform.mixin;

import com.llamalad7.mixinextras.injector.v2.WrapWithCondition;
import dev.brms.eris.mc1211.platform.BlastMixinSupport;
import net.minecraft.world.entity.projectile.FireworkRocketEntity;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

/** ADR-071 B3: the three places a firework rocket explodes. */
@Mixin(value = FireworkRocketEntity.class, priority = ProtectionMixinPriority.VALUE)
abstract class FireworkExplodeMixin {

    /**
     * Target: the {@code explode} of {@code FireworkRocketEntity#tick}. Reason (ADR-071 B3): {@code
     * FireworkExplodeEvent}; a refused rocket is asked again when the game tries again.
     */
    @WrapWithCondition(
            method = "tick",
            at =
                    @At(
                            value = "INVOKE",
                            target =
                                    "Lnet/minecraft/world/entity/projectile/FireworkRocketEntity;explode()V"),
            require = 1)
    private boolean eris$expired(FireworkRocketEntity self) {
        BlastMixinSupport.Firework handler = BlastMixinSupport.firework();
        return handler == null || !BlastMixinSupport.fireworkRefused(handler, self);
    }

    /**
     * Target: the {@code explode} of {@code FireworkRocketEntity#onHitEntity}. Reason (ADR-071 B3):
     * {@code FireworkExplodeEvent}; a refused rocket is asked again when the game tries again.
     */
    @WrapWithCondition(
            method = "onHitEntity",
            at =
                    @At(
                            value = "INVOKE",
                            target =
                                    "Lnet/minecraft/world/entity/projectile/FireworkRocketEntity;explode()V"),
            require = 1)
    private boolean eris$hitEntity(FireworkRocketEntity self) {
        BlastMixinSupport.Firework handler = BlastMixinSupport.firework();
        return handler == null || !BlastMixinSupport.fireworkRefused(handler, self);
    }

    /**
     * Target: the {@code explode} of {@code FireworkRocketEntity#onHitBlock}. Reason (ADR-071 B3):
     * {@code FireworkExplodeEvent}; a refused rocket is asked again when the game tries again.
     */
    @WrapWithCondition(
            method = "onHitBlock",
            at =
                    @At(
                            value = "INVOKE",
                            target =
                                    "Lnet/minecraft/world/entity/projectile/FireworkRocketEntity;explode()V"),
            require = 1)
    private boolean eris$hitBlock(FireworkRocketEntity self) {
        BlastMixinSupport.Firework handler = BlastMixinSupport.firework();
        return handler == null || !BlastMixinSupport.fireworkRefused(handler, self);
    }
}
