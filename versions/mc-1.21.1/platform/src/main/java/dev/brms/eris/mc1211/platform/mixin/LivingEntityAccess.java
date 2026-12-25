// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.platform.mixin;

import net.minecraft.world.entity.LivingEntity;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Accessor;
import org.spongepowered.asm.mixin.gen.Invoker;

/**
 * Target: {@code LivingEntity#isImmobile} (protected, virtual). Reason: Paper fires {@code
 * PlayerMoveEvent} only for a player that is not immobile (ADR-030 D1), and the move gate runs
 * outside the entity hierarchy. An invoker only adds a bridge method; it injects nothing into any
 * call site and the call dispatches virtually, so every override (the player's, a mod's) is kept.
 * The {@code dead} field is read by the death hook (ADR-044): the game does nothing for an entity
 * that already died.
 */
@Mixin(value = LivingEntity.class, priority = 1000)
public interface LivingEntityAccess {

    @Invoker("isImmobile")
    boolean eris$isImmobile();

    @Accessor("dead")
    boolean eris$dead();
}
