// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.platform.mixin;

import net.minecraft.core.component.PatchedDataComponentMap;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Accessor;

/**
 * Target: the {@code item} and {@code components} fields of {@code ItemStack}. Reason: an emptied
 * stack still has both, but every public reader answers air and no components while its count is 0,
 * and copying it by raising the count first would show the server thread an item that is not there.
 * Accessors: they change no behaviour and inject into no call site.
 */
@Mixin(value = ItemStack.class, priority = 1000)
public interface ItemStackAccess {

    @Accessor("item")
    Item eris$item();

    @Accessor("components")
    PatchedDataComponentMap eris$components();
}
