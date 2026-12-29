// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.platform;

import javax.annotation.Nullable;
import net.minecraft.world.inventory.AbstractContainerMenu;
import net.minecraft.world.inventory.CartographyTableMenu;

/**
 * Entry of the station menu Mixins into the bridge (ADR-070, track A). The handler field is null
 * unless a plugin listens to a prepare event, so a server without such plugins pays one volatile
 * read per station change and click.
 *
 * <p>While a player's click runs, the changes of the menu he clicks in are only noted and the event
 * is asked when the game is done with the items: after every {@code quickMoveStack} (so a
 * shift-click that repeats sees the plugin's answer each time) and at the end of the click. Asking
 * from the middle of a take would hand plugins inputs that are half consumed, and a window closed
 * there would give back items the take still counts on. Everything here is server thread state.
 */
public final class MenuMixinSupport {

    /** Implemented by the bridge; never throws. */
    public interface Handler {
        /** Asks the plugins about the result {@code menu} holds now. */
        void prepare(AbstractContainerMenu menu);
    }

    /** A menu a mod refused to give a result for (ADR-031): plugins are not asked. */
    public interface MenuVeto {
        boolean eris$vetoed();
    }

    /** The click that was running before the current one. */
    public record Scope(@Nullable AbstractContainerMenu menu, boolean pending) {}

    private static volatile Handler handler;

    private static AbstractContainerMenu clicking;
    private static boolean pending;
    private static AbstractContainerMenu asking;

    private MenuMixinSupport() {}

    public static Handler handler() {
        return handler;
    }

    public static void handler(Handler value) {
        handler = value;
    }

    /** A station recomputed (or kept) its result. */
    public static void changed(AbstractContainerMenu menu) {
        Handler current = handler;
        if (current == null || menu == asking) {
            return; // a handler's own change does not ask again
        }
        if (menu == clicking) {
            pending = true;
        } else {
            ask(current, menu);
        }
    }

    public static Scope enter(AbstractContainerMenu menu) {
        Scope outer = new Scope(clicking, pending);
        clicking = menu;
        pending = false;
        return outer;
    }

    public static void leave(Scope outer) {
        clicking = outer.menu();
        pending = outer.pending();
    }

    /** Asks about a noted change of {@code menu}; true when it asked. */
    public static boolean flush(AbstractContainerMenu menu) {
        Handler current = handler;
        if (current == null || menu != clicking || !pending) {
            return false;
        }
        pending = false;
        ask(current, menu);
        return true;
    }

    private static void ask(Handler current, AbstractContainerMenu menu) {
        AbstractContainerMenu outer = asking;
        asking = menu;
        try {
            current.prepare(menu);
        } finally {
            asking = outer;
        }
    }

    /**
     * Whether a change of the cartography table's result container is ignored: the game would
     * compute its own result over the one the plugins gave. Paper removed that call altogether.
     */
    public static boolean keepsResult(AbstractContainerMenu menu) {
        return handler != null && menu.getClass() == CartographyTableMenu.class;
    }
}
