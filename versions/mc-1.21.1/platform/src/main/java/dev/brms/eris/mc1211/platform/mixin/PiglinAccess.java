// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.platform.mixin;

import net.minecraft.world.entity.monster.piglin.Piglin;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Accessor;
import org.spongepowered.asm.mixin.gen.Invoker;

/**
 * Target: the private state of {@code Piglin}. Reason: {@code PiglinBridge} (ADR-071 "Mob data").
 * Nothing is injected.
 */
@Mixin(value = Piglin.class, priority = ProtectionMixinPriority.VALUE)
public interface PiglinAccess {

    @Accessor("cannotHunt")
    void eris$setCannotHunt(boolean cannotHunt);

    @Invoker("isChargingCrossbow")
    boolean eris$chargingCrossbow();
}
