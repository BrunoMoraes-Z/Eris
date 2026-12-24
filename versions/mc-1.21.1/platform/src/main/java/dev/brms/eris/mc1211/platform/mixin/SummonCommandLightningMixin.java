// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.platform.mixin;

import com.llamalad7.mixinextras.injector.ModifyReceiver;
import dev.brms.eris.bridge.LightningStrike;
import dev.brms.eris.mc1211.platform.LightningMixinSupport;
import net.minecraft.server.commands.SummonCommand;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.Entity;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

/** ADR-050 lightning: notes the cause {@code COMMAND}; changes nothing. */
@Mixin(value = SummonCommand.class, priority = ProtectionMixinPriority.VALUE)
abstract class SummonCommandLightningMixin {

    /**
     * Target: {@code tryAddFreshEntityWithPassengers} in {@code SummonCommand#createEntity}.
     * Reason: a summoned bolt.
     */
    @ModifyReceiver(
            method =
                    "createEntity(Lnet/minecraft/commands/CommandSourceStack;Lnet/minecraft/core/Holder$Reference;Lnet/minecraft/world/phys/Vec3;Lnet/minecraft/nbt/CompoundTag;Z)Lnet/minecraft/world/entity/Entity;",
            at =
                    @At(
                            value = "INVOKE",
                            target =
                                    "Lnet/minecraft/server/level/ServerLevel;tryAddFreshEntityWithPassengers(Lnet/minecraft/world/entity/Entity;)Z"),
            require = 1)
    private static ServerLevel eris$cause(ServerLevel level, Entity entity) {
        if (LightningMixinSupport.active()) {
            LightningMixinSupport.note(entity, LightningStrike.Cause.COMMAND);
        }
        return level;
    }
}
