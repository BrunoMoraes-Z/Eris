// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.platform.mixin;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import dev.brms.eris.mc1211.platform.OrderProbe;
import java.util.Optional;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.world.level.block.NetherPortalBlock;
import net.minecraft.world.level.portal.PortalForcer;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

/**
 * Test only (applied when {@code eris.test.mixinProbe} is set): another mod wrapping the call of
 * the portal builder with the default priority and answering a portal of its own, as FTB Chunks
 * does.
 */
@Mixin(value = NetherPortalBlock.class, priority = 1000)
abstract class OrderProbePortalMixin {

    @WrapOperation(
            method = "getExitPortal",
            at =
                    @At(
                            value = "INVOKE",
                            target =
                                    "Lnet/minecraft/world/level/portal/PortalForcer;createPortal(Lnet/minecraft/core/BlockPos;Lnet/minecraft/core/Direction$Axis;)Ljava/util/Optional;"),
            require = 1)
    private Optional<?> probe$createPortal(
            PortalForcer forcer,
            BlockPos pos,
            Direction.Axis axis,
            Operation<Optional<?>> original) {
        Optional<?> made = original.call(forcer, pos, axis);
        return OrderProbe.PORTAL_ANSWER != null ? OrderProbe.PORTAL_ANSWER : made;
    }
}
