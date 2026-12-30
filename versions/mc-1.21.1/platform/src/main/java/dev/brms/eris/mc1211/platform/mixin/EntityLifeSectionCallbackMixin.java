// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.platform.mixin;

import dev.brms.eris.mc1211.platform.EntityLifeSupport;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * ADR-071 track A3. Targets: {@code updateStatus} and {@code onRemove} of the entity manager's
 * callback. Reason: both go on working on the entity after they stopped or started to track it (a
 * handler that removed it in between would leave it in the tick list), so what they report is
 * delivered when they end.
 */
@Mixin(
        targets = "net.minecraft.world.level.entity.PersistentEntitySectionManager$Callback",
        priority = ProtectionMixinPriority.VALUE)
abstract class EntityLifeSectionCallbackMixin {

    @Inject(
            method = {"updateStatus", "onRemove"},
            at = @At("HEAD"),
            require = 2)
    private void eris$start(CallbackInfo ci) {
        EntityLifeSupport.enter();
    }

    @Inject(
            method = {"updateStatus", "onRemove"},
            at = @At("RETURN"),
            require = 2)
    private void eris$end(CallbackInfo ci) {
        EntityLifeSupport.exit();
    }
}
