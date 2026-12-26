// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.platform.mixin;

import net.minecraft.world.entity.vehicle.Boat;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Accessor;
import org.spongepowered.asm.mixin.gen.Invoker;

/**
 * Target: {@code Boat#status} (private field) and {@code Boat#getStatus()} (private). Reason:
 * Bukkit's {@code Boat#getStatus}. An accessor and an invoker: no behaviour changes and no call
 * site is injected.
 */
@Mixin(value = Boat.class, priority = 1000)
public interface BoatAccess {

    @Accessor("status")
    Boat.Status eris$status();

    @Invoker("getStatus")
    Boat.Status eris$computeStatus();
}
