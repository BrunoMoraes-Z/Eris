// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.platform;

import net.minecraft.world.Container;
import net.minecraft.world.inventory.AbstractContainerMenu;
import net.minecraft.world.inventory.Slot;

/**
 * The guard of a crafting grid a plugin wrote into (ADR-069 section 2): {@code /recipe} shows
 * ingredients nobody owns, so they may leave the grid only through the plugin API or through a
 * click. A recipe book placement is refused and {@code Slot#mayPickup} answers false outside a
 * click, which stops the recipe transfer of viewers such as JEI.
 *
 * <p>The note is on the grid and ends when the grid is empty. That also covers the player's own
 * menu, which lives as long as the player. Until a plugin writes into a grid, every check is one
 * volatile read. Everything here is server thread state.
 */
public final class CraftGridSupport {

    /** Implemented on the crafting container by its Mixin. */
    public interface Grid {
        boolean eris$written();

        void eris$written(boolean written);
    }

    private static volatile boolean armed;
    private static int clicks;

    private CraftGridSupport() {}

    /** A plugin put an item into {@code container}; nothing for any other container. */
    public static void written(Container container) {
        if (container instanceof Grid grid) {
            grid.eris$written(true);
            armed = true;
        }
    }

    public static void enterClick() {
        clicks++;
    }

    public static void leaveClick() {
        clicks--;
    }

    /** Whether any grid was written since the server started. */
    public static boolean armed() {
        return armed;
    }

    /** Whether an item may not be taken from {@code slot} right now. */
    public static boolean holds(Slot slot) {
        return clicks == 0 && guarded(slot.container);
    }

    /** Whether {@code menu} has a guarded grid. */
    public static boolean guarded(AbstractContainerMenu menu) {
        for (Slot slot : menu.slots) {
            if (guarded(slot.container)) {
                return true;
            }
        }
        return false;
    }

    private static boolean guarded(Container container) {
        if (!(container instanceof Grid grid) || !grid.eris$written()) {
            return false;
        }
        if (container.isEmpty()) {
            grid.eris$written(false);
            return false;
        }
        return true;
    }
}
