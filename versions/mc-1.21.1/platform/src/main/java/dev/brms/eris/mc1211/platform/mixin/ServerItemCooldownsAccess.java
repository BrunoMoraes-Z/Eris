// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.platform.mixin;

import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.item.ServerItemCooldowns;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Accessor;

/** Target: {@code ServerItemCooldowns#player}. Reason: the player of a cooldown. Reads only. */
@Mixin(value = ServerItemCooldowns.class, priority = 1000)
public interface ServerItemCooldownsAccess {

    @Accessor("player")
    ServerPlayer eris$player();
}
