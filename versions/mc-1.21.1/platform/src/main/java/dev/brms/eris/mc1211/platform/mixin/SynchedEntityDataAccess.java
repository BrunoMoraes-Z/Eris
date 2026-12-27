// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.platform.mixin;

import net.minecraft.network.syncher.SynchedEntityData;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Accessor;

/**
 * Target: the {@code itemsById} field of {@code SynchedEntityData}. Reason: Paper's self refresh
 * sends every synched value of the player ({@code packAll}, which CraftBukkit adds), and the game
 * only offers the values that differ from their default. Accessor: it changes no behaviour and
 * injects into no call site.
 */
@Mixin(value = SynchedEntityData.class, priority = 1000)
public interface SynchedEntityDataAccess {

    @Accessor("itemsById")
    SynchedEntityData.DataItem<?>[] eris$itemsById();
}
