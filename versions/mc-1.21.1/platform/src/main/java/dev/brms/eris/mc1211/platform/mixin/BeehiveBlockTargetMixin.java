// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.platform.mixin;

import com.llamalad7.mixinextras.injector.ModifyReceiver;
import dev.brms.eris.bridge.EntityTarget;
import dev.brms.eris.mc1211.platform.TargetMixinSupport;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.animal.Bee;
import net.minecraft.world.level.block.BeehiveBlock;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

/** ADR-052 target reason: bees of a broken hive. */
@Mixin(value = BeehiveBlock.class, priority = ProtectionMixinPriority.VALUE)
abstract class BeehiveBlockTargetMixin {
    /** Target: {@code setTarget} in {@code angerNearbyBees}. Reason: a player is near the hive. */
    @ModifyReceiver(
            method =
                    "angerNearbyBees(Lnet/minecraft/world/level/Level;Lnet/minecraft/core/BlockPos;)V",
            at =
                    @At(
                            value = "INVOKE",
                            target =
                                    "Lnet/minecraft/world/entity/animal/Bee;setTarget(Lnet/minecraft/world/entity/LivingEntity;)V"),
            require = 1)
    private Bee eris$angerBees(Bee mob, LivingEntity target) {
        TargetMixinSupport.note(mob, target, EntityTarget.Reason.CLOSEST_PLAYER);
        return mob;
    }
}
