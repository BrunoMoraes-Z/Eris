// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.platform.mixin;

import com.mojang.authlib.GameProfile;
import net.minecraft.world.entity.player.Player;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Mutable;
import org.spongepowered.asm.mixin.gen.Accessor;

/**
 * Target: the private final field {@code Player#gameProfile}. Reason (ADR-035): Bukkit's {@code
 * Player#setPlayerProfile} replaces the live profile, as Paper's does by assigning the field. The
 * platform builds a new {@code GameProfile} and assigns it here; the old object is never mutated
 * because the network thread may still encode it inside a player-info packet. An accessor only adds
 * one bridge method; it injects nothing into any call site, so it changes no behaviour with or
 * without plugins, and no access transformer widens the game class.
 */
@Mixin(value = Player.class, priority = 1000)
public interface PlayerAccess {

    @Mutable
    @Accessor("gameProfile")
    void eris$setGameProfile(GameProfile profile);
}
