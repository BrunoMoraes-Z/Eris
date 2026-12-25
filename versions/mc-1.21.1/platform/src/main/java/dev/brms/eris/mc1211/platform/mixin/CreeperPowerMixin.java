// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.platform.mixin;

import com.llamalad7.mixinextras.injector.v2.WrapWithCondition;
import com.llamalad7.mixinextras.sugar.Local;
import dev.brms.eris.mc1211.platform.EntityStateMixinSupport;
import net.minecraft.network.syncher.EntityDataAccessor;
import net.minecraft.network.syncher.SynchedEntityData;
import net.minecraft.world.entity.LightningBolt;
import net.minecraft.world.entity.monster.Creeper;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

/** ADR-050 creeper power ({@code CreeperPowerEvent}). */
@Mixin(value = Creeper.class, priority = ProtectionMixinPriority.VALUE)
abstract class CreeperPowerMixin {

    /** Target: the powered flag write in {@code Creeper#thunderHit}. Reason: lightning charges. */
    @WrapWithCondition(
            method =
                    "thunderHit(Lnet/minecraft/server/level/ServerLevel;Lnet/minecraft/world/entity/LightningBolt;)V",
            at =
                    @At(
                            value = "INVOKE",
                            target =
                                    "Lnet/minecraft/network/syncher/SynchedEntityData;set(Lnet/minecraft/network/syncher/EntityDataAccessor;Ljava/lang/Object;)V"),
            require = 1)
    private boolean eris$power(
            SynchedEntityData data,
            EntityDataAccessor<?> key,
            Object value,
            @Local(argsOnly = true) LightningBolt bolt) {
        EntityStateMixinSupport.Power handler = EntityStateMixinSupport.power();
        return handler == null || handler.allows((Creeper) (Object) this, bolt);
    }
}
