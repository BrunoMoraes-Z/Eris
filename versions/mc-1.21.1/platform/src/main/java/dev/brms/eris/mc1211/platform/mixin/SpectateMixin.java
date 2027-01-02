// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.platform.mixin;

import com.llamalad7.mixinextras.injector.wrapmethod.WrapMethod;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import dev.brms.eris.mc1211.platform.PlayerMomentMixinSupport;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.Entity;
import net.neoforged.neoforge.entity.PartEntity;
import org.spongepowered.asm.mixin.Mixin;

/**
 * Target: {@code ServerPlayer#setCamera}. Reason (ADR-071 B5): the two spectating events. A refused
 * change never reaches the method, so the camera stays and no packet tells the client otherwise.
 */
@Mixin(value = ServerPlayer.class, priority = ProtectionMixinPriority.VALUE)
abstract class SpectateMixin {

    @WrapMethod(method = "setCamera(Lnet/minecraft/world/entity/Entity;)V", require = 1)
    private void eris$spectate(Entity camera, Operation<Void> original) {
        PlayerMomentMixinSupport.Handler hook = PlayerMomentMixinSupport.handler();
        ServerPlayer self = (ServerPlayer) (Object) this;
        if (hook == null || !PlayerMomentMixinSupport.real(self)) {
            original.call(camera);
            return;
        }
        // As the method resolves it: nothing is oneself, a part is its parent.
        Entity next = camera == null ? self : camera;
        while (next instanceof PartEntity<?> part) {
            next = part.getParent();
        }
        Entity previous = self.getCamera();
        if (next != previous && hook.refuseSpectate(self, previous, next)) {
            return;
        }
        original.call(camera);
    }
}
