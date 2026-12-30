// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.platform.mixin;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import dev.brms.eris.bridge.EntityDiscard;
import dev.brms.eris.mc1211.platform.EntityLifeSupport;
import net.minecraft.world.entity.monster.Creeper;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

/**
 * ADR-071 track A3, the cause of {@code EntityRemoveEvent}. Target: the discard of a creeper that
 * exploded. Runs only when the game discards; a no-op without plugins.
 */
@Mixin(value = Creeper.class, priority = ProtectionMixinPriority.VALUE)
abstract class CreeperRemoveCauseMixin {

    @WrapOperation(
            method = "explodeCreeper()V",
            at =
                    @At(
                            value = "INVOKE",
                            target = "Lnet/minecraft/world/entity/monster/Creeper;discard()V"),
            require = 1)
    private void eris$cause0(Creeper entity, Operation<Void> original) {
        Object[] outer = EntityLifeSupport.note(entity, EntityDiscard.Cause.EXPLODE);
        try {
            original.call(entity);
        } finally {
            EntityLifeSupport.endNote(outer);
        }
    }
}
