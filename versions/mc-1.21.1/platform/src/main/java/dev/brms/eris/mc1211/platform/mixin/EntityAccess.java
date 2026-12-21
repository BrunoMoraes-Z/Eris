// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.platform.mixin;

import net.minecraft.world.entity.Entity;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Invoker;

/**
 * Target: {@code Entity#getSharedFlag} and {@code #setSharedFlag} (protected, virtual). Reason:
 * Bukkit's {@code LivingEntity#isGliding}/{@code setGliding} are the synched flag 7 (ADR-022
 * Amendment C) and vanilla offers no public way to write a flag. An invoker only adds two bridge
 * methods; it injects nothing into any call site and the calls dispatch virtually, so it changes no
 * behaviour with or without plugins and no access transformer widens the game class.
 */
@Mixin(value = Entity.class, priority = 1000)
public interface EntityAccess {

    @Invoker("getSharedFlag")
    boolean eris$getSharedFlag(int flag);

    @Invoker("setSharedFlag")
    void eris$setSharedFlag(int flag, boolean value);
}
