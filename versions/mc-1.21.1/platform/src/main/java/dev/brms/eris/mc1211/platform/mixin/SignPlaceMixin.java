// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.platform.mixin;

import com.llamalad7.mixinextras.injector.wrapmethod.WrapMethod;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import dev.brms.eris.mc1211.platform.SignMixinSupport;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.item.context.UseOnContext;
import net.neoforged.neoforge.common.CommonHooks;
import org.spongepowered.asm.mixin.Mixin;

/**
 * ADR-071: NeoForge opens the editor of a placed sign before it asks about the placement; Paper
 * after. While a plugin listens to the editor, it is held back until the placement is accepted.
 *
 * <p>Target: {@code CommonHooks#onPlaceItemIntoWorld}. Reason: it is where the placement is
 * captured, asked about and, when refused, undone.
 */
@Mixin(value = CommonHooks.class, priority = ProtectionMixinPriority.VALUE)
abstract class SignPlaceMixin {

    @WrapMethod(method = "onPlaceItemIntoWorld")
    private static InteractionResult eris$place(
            UseOnContext context, Operation<InteractionResult> original) {
        if (SignMixinSupport.open() == null) {
            return original.call(context);
        }
        Object outer = SignMixinSupport.placing();
        InteractionResult result = null;
        try {
            result = original.call(context);
        } finally {
            SignMixinSupport.placed(outer, result);
        }
        return result;
    }
}
