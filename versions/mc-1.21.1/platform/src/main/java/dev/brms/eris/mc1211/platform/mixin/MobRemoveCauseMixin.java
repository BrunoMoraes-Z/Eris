// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.platform.mixin;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import dev.brms.eris.bridge.EntityDiscard;
import dev.brms.eris.mc1211.platform.EntityLifeSupport;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.item.ItemEntity;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

/**
 * ADR-071 track A3, the cause of {@code EntityRemoveEvent}. Targets: the despawn check, the
 * conversion and the pickup of items by a mob. Runs only when the game discards; a no-op without
 * plugins.
 */
@Mixin(value = Mob.class, priority = ProtectionMixinPriority.VALUE)
abstract class MobRemoveCauseMixin {

    @WrapOperation(
            method = "checkDespawn()V",
            at = @At(value = "INVOKE", target = "Lnet/minecraft/world/entity/Mob;discard()V"),
            require = 3)
    private void eris$cause0(Mob entity, Operation<Void> original) {
        Object[] outer = EntityLifeSupport.note(entity, EntityDiscard.Cause.DESPAWN);
        try {
            original.call(entity);
        } finally {
            EntityLifeSupport.endNote(outer);
        }
    }

    @WrapOperation(
            method =
                    "convertTo(Lnet/minecraft/world/entity/EntityType;Z)Lnet/minecraft/world/entity/Mob;",
            at = @At(value = "INVOKE", target = "Lnet/minecraft/world/entity/Mob;discard()V"),
            require = 1)
    private void eris$cause1(Mob entity, Operation<Void> original) {
        Object[] outer = EntityLifeSupport.note(entity, EntityDiscard.Cause.TRANSFORMATION);
        try {
            original.call(entity);
        } finally {
            EntityLifeSupport.endNote(outer);
        }
    }

    @WrapOperation(
            method = "pickUpItem(Lnet/minecraft/world/entity/item/ItemEntity;)V",
            at =
                    @At(
                            value = "INVOKE",
                            target = "Lnet/minecraft/world/entity/item/ItemEntity;discard()V"),
            require = 1)
    private void eris$cause2(ItemEntity entity, Operation<Void> original) {
        Object[] outer = EntityLifeSupport.note(entity, EntityDiscard.Cause.PICKUP);
        try {
            original.call(entity);
        } finally {
            EntityLifeSupport.endNote(outer);
        }
    }
}
