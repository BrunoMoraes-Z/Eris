// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.platform.mixin;

import com.llamalad7.mixinextras.injector.wrapmethod.WrapMethod;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import dev.brms.eris.mc1211.platform.AnimalMixinSupport;
import net.minecraft.world.entity.animal.Fox;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;

/** ADR-071 track E1: a fox sitting. */
@Mixin(value = Fox.class, priority = ProtectionMixinPriority.VALUE)
abstract class FoxSitMixin {

    // While the saved state is read back: Paper raises nothing then.
    @Unique private boolean eris$loading;

    /** Target: {@code Fox#setSitting}. Reason: {@code EntityToggleSitEvent}. */
    @WrapMethod(method = "setSitting(Z)V", require = 1)
    private void eris$sit(boolean sitting, Operation<Void> original) {
        AnimalMixinSupport.Handler handler = AnimalMixinSupport.sit();
        Fox self = (Fox) (Object) this;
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
                            target = "Lnet/minecraft/world/entity/animal/Fox;setSitting(Z)V"),
            require = 1)
    private void eris$load(Fox self, boolean sitting, Operation<Void> original) {
        boolean before = eris$loading;
        eris$loading = true;
        try {
            original.call(self, sitting);
        } finally {
            eris$loading = before;
        }
    }
}
