// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.platform.mixin;

import com.llamalad7.mixinextras.injector.ModifyExpressionValue;
import dev.brms.eris.mc1211.platform.BlastMixinSupport;
import net.minecraft.server.level.ServerEntity;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.Entity;
import org.objectweb.asm.Opcodes;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;

/** ADR-071 B3: {@code PlayerVelocityEvent} where the tracker sends a marked velocity. */
@Mixin(value = ServerEntity.class, priority = ProtectionMixinPriority.VALUE)
abstract class ServerEntityVelocityMixin {

    @Shadow @Final private Entity entity;

    /**
     * Target: the {@code hurtMarked} test of {@code ServerEntity#sendChanges}. Reason: the event of
     * a player's velocity. Refused: nothing is sent and the flag stays, so the game asks again at
     * the next update, as Paper.
     */
    @ModifyExpressionValue(
            method = "sendChanges",
            at =
                    @At(
                            value = "FIELD",
                            target = "Lnet/minecraft/world/entity/Entity;hurtMarked:Z",
                            opcode = Opcodes.GETFIELD),
            require = 1,
            order = ProtectionMixinPriority.VALUE_ORDER)
    private boolean eris$velocity(boolean marked) {
        BlastMixinSupport.Velocity handler = BlastMixinSupport.velocity();
        if (handler == null || !marked || !(entity instanceof ServerPlayer player)) {
            return marked;
        }
        return handler.send(player, player.getDeltaMovement());
    }
}
