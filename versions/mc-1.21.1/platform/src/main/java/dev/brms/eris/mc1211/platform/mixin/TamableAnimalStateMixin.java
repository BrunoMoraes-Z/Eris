// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.platform.mixin;

import com.llamalad7.mixinextras.injector.wrapmethod.WrapMethod;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import dev.brms.eris.mc1211.platform.AnimalMixinSupport;
import net.minecraft.network.chat.Component;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.TamableAnimal;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;

/** ADR-071 track E1: a tamed animal sitting, and the message of its death. */
@Mixin(value = TamableAnimal.class, priority = ProtectionMixinPriority.VALUE)
abstract class TamableAnimalStateMixin {

    // While the saved state is read back: Paper raises nothing then.
    @Unique private boolean eris$loading;

    /** Target: {@code TamableAnimal#setInSittingPose}. Reason: {@code EntityToggleSitEvent}. */
    @WrapMethod(method = "setInSittingPose(Z)V", require = 1)
    private void eris$sit(boolean sitting, Operation<Void> original) {
        AnimalMixinSupport.Handler handler = AnimalMixinSupport.sit();
        TamableAnimal self = (TamableAnimal) (Object) this;
        if (handler == null
                || eris$loading
                || !AnimalMixinSupport.inWorld(self)
                || handler.sit(self, sitting)) {
            original.call(sitting);
        }
    }

    /** Target: the pose read back from NBT. Reason: it is no change a plugin decides. */
    @WrapOperation(
            method = "readAdditionalSaveData(Lnet/minecraft/nbt/CompoundTag;)V",
            at =
                    @At(
                            value = "INVOKE",
                            target =
                                    "Lnet/minecraft/world/entity/TamableAnimal;setInSittingPose(Z)V"),
            require = 1)
    private void eris$load(TamableAnimal self, boolean sitting, Operation<Void> original) {
        boolean before = eris$loading;
        eris$loading = true;
        try {
            original.call(self, sitting);
        } finally {
            eris$loading = before;
        }
    }

    /**
     * Target: the message to the owner in {@code TamableAnimal#die}. Reason: {@code
     * TameableDeathMessageEvent}, which may change or drop it.
     */
    @WrapOperation(
            method = "die(Lnet/minecraft/world/damagesource/DamageSource;)V",
            at =
                    @At(
                            value = "INVOKE",
                            target =
                                    "Lnet/minecraft/world/entity/LivingEntity;sendSystemMessage(Lnet/minecraft/network/chat/Component;)V"),
            require = 1)
    private void eris$deathMessage(
            LivingEntity owner, Component message, Operation<Void> original) {
        AnimalMixinSupport.Handler handler = AnimalMixinSupport.petDeath();
        Component sent =
                handler == null
                        ? message
                        : handler.petDeath((TamableAnimal) (Object) this, message);
        if (sent != null) {
            original.call(owner, sent);
        }
    }
}
