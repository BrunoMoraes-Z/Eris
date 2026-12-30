// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.platform.mixin;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import dev.brms.eris.bridge.EntityDiscard;
import dev.brms.eris.mc1211.platform.EntityLifeSupport;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.level.block.entity.BeehiveBlockEntity;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

/**
 * ADR-071 track A3, the cause of {@code EntityRemoveEvent}. Target: the discard of an entity that
 * entered a hive. Runs only when the game discards; a no-op without plugins.
 */
@Mixin(value = BeehiveBlockEntity.class, priority = ProtectionMixinPriority.VALUE)
abstract class BeehiveRemoveCauseMixin {

    @WrapOperation(
            method = "addOccupant(Lnet/minecraft/world/entity/Entity;)V",
            at = @At(value = "INVOKE", target = "Lnet/minecraft/world/entity/Entity;discard()V"),
            require = 1)
    private void eris$cause0(Entity entity, Operation<Void> original) {
        Object[] outer = EntityLifeSupport.note(entity, EntityDiscard.Cause.ENTER_BLOCK);
        try {
            original.call(entity);
        } finally {
            EntityLifeSupport.endNote(outer);
        }
    }
}
