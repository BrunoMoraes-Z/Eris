// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.platform.mixin;

import com.llamalad7.mixinextras.injector.v2.WrapWithCondition;
import dev.brms.eris.mc1211.platform.BlastMixinSupport;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.boss.enderdragon.EnderDragon;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

/** ADR-071 B3: the dragon's wings. */
@Mixin(value = EnderDragon.class, priority = ProtectionMixinPriority.VALUE)
abstract class EnderDragonPushMixin {

    /**
     * Target: the {@code push} of the dragon's {@code knockBack}. Reason (ADR-071 B3): {@code
     * EntityPushedByEntityAttackEvent}; a condition, so nothing is boxed.
     */
    @WrapWithCondition(
            method = "knockBack",
            at = @At(value = "INVOKE", target = "Lnet/minecraft/world/entity/Entity;push(DDD)V"),
            require = 1)
    private boolean eris$wings(Entity target, double x, double y, double z) {
        BlastMixinSupport.Push handler = BlastMixinSupport.push();
        return handler == null
                || BlastMixinSupport.attackPush(handler, target, (Entity) (Object) this, x, y, z);
    }
}
