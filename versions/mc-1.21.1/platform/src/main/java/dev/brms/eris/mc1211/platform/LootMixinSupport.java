// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.platform;

import java.util.List;
import java.util.function.Supplier;
import net.minecraft.world.Container;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.storage.loot.LootContext;
import net.minecraft.world.level.storage.loot.LootTable;

/**
 * Entry of the loot Mixin into the bridge (ADR-070 track L). One volatile handler, null unless a
 * plugin listens.
 */
public final class LootMixinSupport {

    /** What the Mixin calls; implemented by the bridge's loot hook. It never throws. */
    public interface Handler {
        /**
         * {@code table} is about to put {@code items} into {@code container}; the loot modifiers of
         * mods have run. The list may be changed. {@code slots} is the game's read of the free
         * slots: answered for a fill that goes on, never called for a refused one, which gets no
         * slot and no items.
         */
        List<Integer> slots(
                LootTable table,
                Container container,
                LootContext context,
                List<ItemStack> items,
                Supplier<List<Integer>> slots);
    }

    private static volatile Handler handler;

    private LootMixinSupport() {}

    public static Handler handler() {
        return handler;
    }

    public static void set(Handler next) {
        handler = next;
    }

    /** Switches off what {@code held} still holds; a newer handler stays. */
    public static void clear(Handler held) {
        if (handler == held) {
            handler = null;
        }
    }
}
