// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.platform.mixin;

import com.llamalad7.mixinextras.injector.ModifyExpressionValue;
import dev.brms.eris.mc1211.platform.EntityStateMixinSupport;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.Mob;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

/** ADR-050 conversion ({@code EntityTransformEvent}). */
@Mixin(value = Mob.class, priority = ProtectionMixinPriority.VALUE)
abstract class MobConvertMixin {

    /**
     * Target: the result of {@code EntityType#create} in {@code Mob#convertTo}. Reason: a mob
     * conversion, before the equipment moves; null is a result the method already handles.
     */
    @ModifyExpressionValue(
            method =
                    "convertTo(Lnet/minecraft/world/entity/EntityType;Z)Lnet/minecraft/world/entity/Mob;",
            at =
                    @At(
                            value = "INVOKE",
                            target =
                                    "Lnet/minecraft/world/entity/EntityType;create(Lnet/minecraft/world/level/Level;)Lnet/minecraft/world/entity/Entity;"),
            require = 1,
            order = ProtectionMixinPriority.VALUE_ORDER)
    private Entity eris$convert(Entity created) {
        EntityStateMixinSupport.Conversion handler = EntityStateMixinSupport.conversion();
        if (handler == null || !(created instanceof Mob replacement)) {
            return created;
        }
        return handler.allows((Mob) (Object) this, replacement) ? created : null;
    }
}
