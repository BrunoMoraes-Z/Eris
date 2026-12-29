// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.platform.mixin;

import java.util.Set;
import java.util.UUID;
import net.minecraft.world.entity.raid.Raid;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Accessor;

/**
 * Target: private fields of {@code Raid}. Reason: {@code org.bukkit.Raid} reads them and the reason
 * of {@code RaidStopEvent} comes from the raid's state (ADR-070). Accessors only: no behaviour
 * changes and no call site is injected.
 */
@Mixin(value = Raid.class, priority = 1000)
public interface RaidAccess {

    @Accessor("ticksActive")
    long eris$ticksActive();

    @Accessor("celebrationTicks")
    int eris$celebrationTicks();

    @Accessor("numGroups")
    int eris$numGroups();

    @Accessor("heroesOfTheVillage")
    Set<UUID> eris$heroes();
}
