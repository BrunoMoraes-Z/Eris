// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.platform.mixin;

import com.llamalad7.mixinextras.injector.ModifyExpressionValue;
import com.llamalad7.mixinextras.injector.ModifyReceiver;
import com.llamalad7.mixinextras.injector.v2.WrapWithCondition;
import com.llamalad7.mixinextras.sugar.Local;
import dev.brms.eris.bridge.Knockback;
import dev.brms.eris.mc1211.platform.BlastMixinSupport;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.phys.Vec3;
import org.objectweb.asm.Opcodes;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

/** ADR-071 B3: what an attack of a player does to the target's velocity. */
@Mixin(value = Player.class, priority = ProtectionMixinPriority.VALUE)
abstract class PlayerAttackPushMixin {

    /**
     * Targets: the two knockbacks of {@code Player#attack}, the hit first, then the sweep. Reason
     * (ADR-071 B3): their cause and attacker.
     */
    @ModifyReceiver(
            method = "attack(Lnet/minecraft/world/entity/Entity;)V",
            at =
                    @At(
                            value = "INVOKE",
                            target = "Lnet/minecraft/world/entity/LivingEntity;knockback(DDD)V",
                            ordinal = 0),
            require = 1)
    private LivingEntity eris$hitCause(LivingEntity target, double strength, double x, double z) {
        BlastMixinSupport.note(target, Knockback.Cause.ENTITY_ATTACK, (Entity) (Object) this);
        return target;
    }

    @ModifyReceiver(
            method = "attack(Lnet/minecraft/world/entity/Entity;)V",
            at =
                    @At(
                            value = "INVOKE",
                            target = "Lnet/minecraft/world/entity/LivingEntity;knockback(DDD)V",
                            ordinal = 1),
            require = 1)
    private LivingEntity eris$sweepCause(LivingEntity target, double strength, double x, double z) {
        BlastMixinSupport.note(target, Knockback.Cause.SWEEP_ATTACK, (Entity) (Object) this);
        return target;
    }

    /**
     * Target: the {@code push} of {@code Player#attack} on an entity that is not living. Reason
     * (ADR-071 B3): {@code EntityPushedByEntityAttackEvent}; a condition, so nothing is boxed.
     */
    @WrapWithCondition(
            method = "attack(Lnet/minecraft/world/entity/Entity;)V",
            at = @At(value = "INVOKE", target = "Lnet/minecraft/world/entity/Entity;push(DDD)V"),
            require = 1)
    private boolean eris$attack(Entity target, double x, double y, double z) {
        BlastMixinSupport.Push handler = BlastMixinSupport.push();
        return handler == null
                || BlastMixinSupport.attackPush(handler, target, (Entity) (Object) this, x, y, z);
    }

    /**
     * Target: the {@code hurtMarked} test of {@code Player#attack} on a hurt player, whose velocity
     * is sent here. Reason (ADR-071 B3): {@code PlayerVelocityEvent}, which shows the velocity from
     * before the hit, as Paper. Refused: nothing is sent and the flag stays.
     */
    @ModifyExpressionValue(
            method = "attack(Lnet/minecraft/world/entity/Entity;)V",
            at =
                    @At(
                            value = "FIELD",
                            target = "Lnet/minecraft/world/entity/Entity;hurtMarked:Z",
                            opcode = Opcodes.GETFIELD),
            require = 1,
            order = ProtectionMixinPriority.VALUE_ORDER)
    private boolean eris$velocity(
            boolean marked, @Local(argsOnly = true) Entity target, @Local Vec3 before) {
        BlastMixinSupport.Velocity handler = BlastMixinSupport.velocity();
        if (handler == null || !marked || !(target instanceof ServerPlayer player)) {
            return marked;
        }
        return handler.send(player, before);
    }
}
