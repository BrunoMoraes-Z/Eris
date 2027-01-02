// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.platform.mixin;

import net.minecraft.server.level.ServerBossEvent;
import net.minecraft.world.level.dimension.end.EndDragonFight;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Accessor;

/**
 * Target: the boss bar of {@code EndDragonFight}. Reason: {@code EnderDragonBridge#bossBar}
 * (ADR-071 "Mob data"). Nothing is injected.
 */
@Mixin(value = EndDragonFight.class, priority = ProtectionMixinPriority.VALUE)
public interface EndDragonFightAccess {

    @Accessor("dragonEvent")
    ServerBossEvent eris$bossEvent();
}
