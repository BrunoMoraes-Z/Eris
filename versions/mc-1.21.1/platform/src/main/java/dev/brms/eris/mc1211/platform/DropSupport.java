// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.platform;

import net.minecraft.world.inventory.AbstractContainerMenu;
import net.minecraft.world.item.ItemStack;

/**
 * What the drop Mixins and the return of a cancelled drop share: whether anything listens to the
 * drop hook, the menu whose click is dropping, and the creative stack being thrown. Server thread
 * only, apart from the flag.
 */
public final class DropSupport {

    private static volatile boolean active;
    private static AbstractContainerMenu click;
    private static ItemStack conjured;

    private DropSupport() {}

    public static boolean active() {
        return active;
    }

    public static void active(boolean on) {
        active = on;
    }

    /** The menu whose click is dropping, whose free cursor may take a cancelled stack; or null. */
    public static AbstractContainerMenu click() {
        return click;
    }

    /** Sets {@link #click()} and returns what it was, to be put back afterwards. */
    public static AbstractContainerMenu swapClick(AbstractContainerMenu menu) {
        AbstractContainerMenu outer = click;
        click = menu;
        return outer;
    }

    /** The stack a creative client made up and is throwing, or null. */
    public static ItemStack conjured() {
        return conjured;
    }

    /** Sets {@link #conjured()} and returns what it was, to be put back afterwards. */
    public static ItemStack swapConjured(ItemStack stack) {
        ItemStack outer = conjured;
        conjured = stack;
        return outer;
    }
}
