// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.platform.mixin;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import dev.brms.eris.bridge.EntityDiscard;
import dev.brms.eris.mc1211.platform.EntityLifeSupport;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.level.entity.EntityInLevelCallback;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * ADR-071 track A3, {@code EntityRemoveEvent}. Targets: the head of {@code Entity#setRemoved}
 * (Paper calls its event there, before the reason is set) and the {@code discard} of {@code
 * onBelowWorld} (the cause). The handler is null without plugins.
 */
@Mixin(value = Entity.class, priority = ProtectionMixinPriority.VALUE)
abstract class EntityRemoveMixin {

    @Shadow private EntityInLevelCallback levelCallback;

    @Inject(
            method = "setRemoved(Lnet/minecraft/world/entity/Entity$RemovalReason;)V",
            at = @At("HEAD"),
            require = 1)
    private void eris$removing(Entity.RemovalReason reason, CallbackInfo ci) {
        // An entity in no world (never added, or gone already) raises nothing.
        if (EntityLifeSupport.handler() != null && levelCallback != EntityInLevelCallback.NULL) {
            EntityLifeSupport.removing((Entity) (Object) this, reason);
        }
    }

    @WrapOperation(
            method = "onBelowWorld()V",
            at = @At(value = "INVOKE", target = "Lnet/minecraft/world/entity/Entity;discard()V"),
            require = 1)
    private void eris$belowWorld(Entity entity, Operation<Void> original) {
        Object[] outer = EntityLifeSupport.note(entity, EntityDiscard.Cause.OUT_OF_WORLD);
        try {
            original.call(entity);
        } finally {
            EntityLifeSupport.endNote(outer);
        }
    }
}
