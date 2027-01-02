// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.platform.mixin;

import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Accessor;

/**
 * Target: the end of a running cooldown. Reason: a refused cooldown leaves the client with what is
 * left of the older one. Reads only.
 */
@Mixin(targets = "net.minecraft.world.item.ItemCooldowns$CooldownInstance", priority = 1000)
public interface CooldownInstanceAccess {

    @Accessor("endTime")
    int eris$endTime();
}
