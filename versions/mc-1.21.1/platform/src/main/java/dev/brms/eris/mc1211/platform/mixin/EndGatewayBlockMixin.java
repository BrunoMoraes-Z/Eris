// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.platform.mixin;

import com.llamalad7.mixinextras.injector.ModifyExpressionValue;
import com.llamalad7.mixinextras.sugar.Local;
import dev.brms.eris.bridge.PortalEnter;
import dev.brms.eris.mc1211.platform.PortalMixinSupport;
import net.minecraft.core.BlockPos;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.EndGatewayBlock;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

/**
 * Target: {@code EndGatewayBlock#entityInside}. Reason: {@code EntityPortalEnterEvent} (ADR-071),
 * asked as on Paper before the cooldown of the gateway is looked at, so that a refused entity does
 * not start it.
 */
@Mixin(value = EndGatewayBlock.class, priority = ProtectionMixinPriority.VALUE)
abstract class EndGatewayBlockMixin {

    @ModifyExpressionValue(
            method = "entityInside",
            at =
                    @At(
                            value = "INVOKE",
                            target = "Lnet/minecraft/world/entity/Entity;canUsePortal(Z)Z"),
            require = 1,
            order = ProtectionMixinPriority.VALUE_ORDER)
    private boolean eris$enter(
            boolean usable,
            @Local(argsOnly = true) Level level,
            @Local(argsOnly = true) BlockPos pos,
            @Local(argsOnly = true) Entity entity) {
        PortalMixinSupport.Entering hook = PortalMixinSupport.entering();
        return usable
                && (hook == null || hook.enter(entity, level, pos, PortalEnter.Type.END_GATEWAY));
    }
}
