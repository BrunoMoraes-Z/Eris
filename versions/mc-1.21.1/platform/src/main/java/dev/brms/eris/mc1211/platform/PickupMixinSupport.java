// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.platform;

import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.entity.projectile.AbstractArrow;
import net.minecraft.world.item.ItemStack;

/**
 * Entry of the pickup Mixins into the bridge (ADR-067). Both switches are one volatile field, off
 * unless a plugin listens.
 */
public final class PickupMixinSupport {

    /** The game's own {@code playerTouch} is posting the pickup event right now. */
    public static final int TOUCHING = 1;

    /** A plugin put another stack on the item entity: the game must read it again. */
    public static final int REPLACED = 2;

    /** A plugin asked for no flying item. */
    public static final int NO_FLY = 4;

    /** What one touch of an item entity carries from the listener to the Mixin. */
    public interface Touch {
        int eris$touch();

        void eris$touch(int flags);
    }

    /** The stack a plugin put in place of an arrow's own, for the touch that runs. */
    public interface ArrowTouch {
        ItemStack eris$replacement();

        void eris$replacement(ItemStack stack);
    }

    /** Server thread; never throws. */
    public interface ArrowHandler {
        /**
         * @return false when a plugin refused the pickup
         */
        boolean pickingUp(Player player, AbstractArrow arrow, ItemStack stack);
    }

    private static volatile boolean items;
    private static volatile ArrowHandler arrows;

    private PickupMixinSupport() {}

    public static boolean items() {
        return items;
    }

    public static void items(boolean listening) {
        items = listening;
    }

    public static ArrowHandler arrows() {
        return arrows;
    }

    public static void arrows(ArrowHandler value) {
        arrows = value;
    }

    /**
     * How many items of the stack {@code Inventory#add} would take now, as it decides it: the main
     * slots and the off hand, a damaged stack only into a free slot, and everything for a player
     * with infinite materials.
     */
    public static int room(Player player, ItemStack stack) {
        int count = stack.getCount();
        if (player.hasInfiniteMaterials()) {
            return count;
        }
        Inventory inventory = player.getInventory();
        if (stack.isDamaged()) {
            return inventory.getFreeSlot() >= 0 ? count : 0;
        }
        int room = space(inventory, inventory.offhand.get(0), stack);
        for (int i = 0; i < inventory.items.size() && room < count; i++) {
            ItemStack held = inventory.items.get(i);
            room +=
                    held.isEmpty()
                            ? inventory.getMaxStackSize(stack)
                            : space(inventory, held, stack);
        }
        return Math.min(count, room);
    }

    private static int space(Inventory inventory, ItemStack held, ItemStack stack) {
        if (held.isEmpty()
                || !held.isStackable()
                || !ItemStack.isSameItemSameComponents(held, stack)) {
            return 0;
        }
        return Math.max(0, inventory.getMaxStackSize(held) - held.getCount());
    }
}
