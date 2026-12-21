// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.platform.mixin;

import com.llamalad7.mixinextras.injector.wrapmethod.WrapMethod;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import dev.brms.eris.mc1211.platform.OrderProbe;
import java.util.Set;
import net.minecraft.server.network.ServerGamePacketListenerImpl;
import net.minecraft.world.entity.RelativeMovement;
import org.spongepowered.asm.mixin.Mixin;

/**
 * Test only: stands in for a mod wrapping {@code teleport(DDDFFSet)} at Mixin priority 5000, to
 * show how the ADR-030 gate nests against it. Applied only with {@code eris.test.mixinProbe}.
 */
@Mixin(value = ServerGamePacketListenerImpl.class, priority = 5000)
abstract class OrderProbeTeleportHighMixin {

    @WrapMethod(method = "teleport(DDDFFLjava/util/Set;)V", require = 1)
    private void probe$teleportHigh(
            double x,
            double y,
            double z,
            float yaw,
            float pitch,
            Set<RelativeMovement> relative,
            Operation<Void> original) {
        OrderProbe.TRACE.add("High:enter");
        original.call(x, y, z, yaw, pitch, relative);
        OrderProbe.TRACE.add("High:exit");
    }
}
