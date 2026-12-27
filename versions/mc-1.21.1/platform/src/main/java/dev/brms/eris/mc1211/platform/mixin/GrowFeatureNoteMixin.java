// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.platform.mixin;

import com.llamalad7.mixinextras.injector.ModifyReturnValue;
import dev.brms.eris.mc1211.platform.BoneMealSupport;
import net.neoforged.neoforge.event.EventHooks;
import net.neoforged.neoforge.event.level.BlockGrowFeatureEvent;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

/**
 * ADR-064: notes which feature a bone meal grows, after the mods chose. Serves fungi too, which
 * place theirs in a lambda.
 */
@Mixin(value = EventHooks.class, priority = ProtectionMixinPriority.VALUE)
abstract class GrowFeatureNoteMixin {

    /**
     * Target: the return of {@code EventHooks#fireBlockGrowFeature}. Reason: the feature key of
     * {@code StructureGrowEvent}.
     */
    @ModifyReturnValue(method = "fireBlockGrowFeature", at = @At("RETURN"), require = 1)
    private static BlockGrowFeatureEvent eris$note(BlockGrowFeatureEvent event) {
        if (BoneMealSupport.applying() && !event.isCanceled() && event.getFeature() != null) {
            BoneMealSupport.growing(
                    event.getFeature()
                            .unwrapKey()
                            .map(key -> key.location().toString())
                            .orElse(null));
        }
        return event;
    }
}
