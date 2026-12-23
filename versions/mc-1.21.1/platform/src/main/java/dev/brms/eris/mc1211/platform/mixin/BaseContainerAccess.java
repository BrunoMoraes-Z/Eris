// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.platform.mixin;

import net.minecraft.core.NonNullList;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.block.entity.BaseContainerBlockEntity;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Invoker;

/**
 * Target: {@code BaseContainerBlockEntity#getItems()} (protected). Reason: the stored list is the
 * only read of a loot chest that does not generate its loot, as CraftBukkit's {@code getContents}.
 * An invoker: it changes no behaviour and injects into no call site.
 */
@Mixin(value = BaseContainerBlockEntity.class, priority = 1000)
public interface BaseContainerAccess {

    @Invoker("getItems")
    NonNullList<ItemStack> eris$getItems();
}
