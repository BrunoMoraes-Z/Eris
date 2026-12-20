// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.platform.mixin;

import net.minecraft.core.Direction;
import net.minecraft.core.dispenser.BlockSource;
import net.minecraft.core.dispenser.DefaultDispenseItemBehavior;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Invoker;

/**
 * Target: {@code DefaultDispenseItemBehavior#playSound} and {@code #playAnimation} (protected,
 * virtual). Reason: a cancelled {@code BlockDispenseEvent} skips the behaviour but must keep its
 * click and animation, as Paper does (ADR-027 section 6); the sound differs per behaviour (a
 * projectile's configured level event, an optional behaviour's failure click), so the platform
 * calls the behaviour's own methods. An invoker only adds two bridge methods; it injects nothing
 * into any call site and the calls dispatch virtually, so a mod subclass keeps its overrides.
 */
@Mixin(value = DefaultDispenseItemBehavior.class, priority = 1000)
public interface DefaultDispenseItemBehaviorAccess {

    @Invoker("playSound")
    void eris$playSound(BlockSource source);

    @Invoker("playAnimation")
    void eris$playAnimation(BlockSource source, Direction facing);
}
