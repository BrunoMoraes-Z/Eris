// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.platform.mixin;

import com.llamalad7.mixinextras.injector.ModifyReceiver;
import dev.brms.eris.bridge.EntityTarget;
import dev.brms.eris.mc1211.platform.TargetMixinSupport;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.animal.Bee;
import net.minecraft.world.level.block.entity.BeehiveBlockEntity;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

/** ADR-052 target reason: bees let out of a hive. */
@Mixin(value = BeehiveBlockEntity.class, priority = ProtectionMixinPriority.VALUE)
abstract class BeehiveBlockEntityTargetMixin {
    /**
     * Target: {@code setTarget} in {@code emptyAllLivingFromHive}. Reason: the player who did it.
     */
    @ModifyReceiver(
            method =
                    "emptyAllLivingFromHive(Lnet/minecraft/world/entity/player/Player;Lnet/minecraft/world/level/block/state/BlockState;Lnet/minecraft/world/level/block/entity/BeehiveBlockEntity$BeeReleaseStatus;)V",
            at =
                    @At(
                            value = "INVOKE",
                            target =
                                    "Lnet/minecraft/world/entity/animal/Bee;setTarget(Lnet/minecraft/world/entity/LivingEntity;)V"),
            require = 1)
    private Bee eris$released(Bee mob, LivingEntity target) {
        TargetMixinSupport.note(mob, target, EntityTarget.Reason.CLOSEST_PLAYER);
        return mob;
    }
}
