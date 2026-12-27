// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.platform.mixin;

import com.llamalad7.mixinextras.injector.ModifyReturnValue;
import com.llamalad7.mixinextras.sugar.Local;
import dev.brms.eris.mc1211.platform.PortalMixinSupport;
import java.util.Optional;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.LevelAccessor;
import net.minecraft.world.level.portal.PortalShape;
import net.neoforged.neoforge.event.EventHooks;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

/**
 * Target: {@code EventHooks#onTrySpawnPortal}, asked when fire is placed in a frame. Reason: {@code
 * PortalCreateEvent} with reason {@code FIRE} (ADR-064), after every mod; an empty result is the
 * mods' own way to refuse.
 */
@Mixin(value = EventHooks.class, priority = ProtectionMixinPriority.VALUE)
abstract class PortalFireEventMixin {

    @ModifyReturnValue(method = "onTrySpawnPortal", at = @At("RETURN"), require = 1)
    private static Optional<PortalShape> eris$lit(
            Optional<PortalShape> shape, @Local(argsOnly = true) LevelAccessor level) {
        PortalMixinSupport.Portals hook = PortalMixinSupport.portals();
        if (hook == null
                || shape.isEmpty()
                || !(level instanceof ServerLevel server)
                || !server.getServer().isSameThread()) {
            return shape;
        }
        return hook.fire(server, shape);
    }
}
