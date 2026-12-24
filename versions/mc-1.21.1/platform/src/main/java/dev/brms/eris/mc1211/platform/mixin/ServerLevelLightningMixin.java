// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.platform.mixin;

import com.llamalad7.mixinextras.injector.ModifyReceiver;
import dev.brms.eris.bridge.LightningStrike;
import dev.brms.eris.mc1211.platform.LightningMixinSupport;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.Entity;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

/** ADR-050 lightning: notes the cause {@code WEATHER}; changes nothing. */
@Mixin(value = ServerLevel.class, priority = ProtectionMixinPriority.VALUE)
abstract class ServerLevelLightningMixin {

    /**
     * Target: the {@code addFreshEntity} calls of {@code ServerLevel#tickChunk}. Reason: a
     * thunderstorm strike. Both calls match (the other adds the trap horse), so that a mod adding a
     * call does not move the hook; only a bolt is noted.
     */
    @ModifyReceiver(
            method = "tickChunk(Lnet/minecraft/world/level/chunk/LevelChunk;I)V",
            at =
                    @At(
                            value = "INVOKE",
                            target =
                                    "Lnet/minecraft/server/level/ServerLevel;addFreshEntity(Lnet/minecraft/world/entity/Entity;)Z"),
            require = 1)
    private ServerLevel eris$cause(ServerLevel level, Entity entity) {
        if (LightningMixinSupport.active()) {
            LightningMixinSupport.note(entity, LightningStrike.Cause.WEATHER);
        }
        return level;
    }
}
