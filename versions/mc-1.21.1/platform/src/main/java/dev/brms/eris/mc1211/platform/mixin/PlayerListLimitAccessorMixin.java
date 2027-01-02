// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.platform.mixin;

import net.minecraft.server.players.PlayerList;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Mutable;
import org.spongepowered.asm.mixin.gen.Accessor;

/**
 * Target: {@code PlayerList}. Reason (ADR-072): {@code Server#setMaxPlayers} writes the player
 * limit, a final field with no setter. An accessor only; a mod that overrides {@code getMaxPlayers}
 * keeps its answer.
 */
@Mixin(value = PlayerList.class, priority = 1000)
public interface PlayerListLimitAccessorMixin {

    @Mutable
    @Accessor("maxPlayers")
    void eris$setMaxPlayers(int players);
}
