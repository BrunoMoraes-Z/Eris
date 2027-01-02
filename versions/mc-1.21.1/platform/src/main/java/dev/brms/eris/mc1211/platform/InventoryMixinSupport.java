// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.platform;

import dev.brms.eris.bridge.InventoryClose;
import java.util.List;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.inventory.AbstractContainerMenu;
import net.minecraft.world.inventory.ClickType;
import net.minecraft.world.inventory.Slot;
import net.minecraft.world.item.ItemStack;

/**
 * Entry of the inventory Mixins into the bridge (ADR-020). The field is null unless a plugin
 * listens to one of the Mixin-backed events, so a server without such plugins pays one volatile
 * read per click, hotbar change or creative write and the Mixin returns. A handler never throws: on
 * a failure it logs one line and answers "not cancelled" (fail open), so a mod's stack that Eris
 * cannot read never blocks the game.
 */
public final class InventoryMixinSupport {

    /** What the Mixins call; implemented by the bridge's inventory hooks. */
    public interface Handler {
        /** Returns true when a plugin cancelled the click. */
        boolean click(
                ServerPlayer player,
                AbstractContainerMenu menu,
                int slot,
                int button,
                ClickType type);

        /** Returns true when a plugin cancelled the hotbar selection. */
        boolean held(ServerPlayer player, int next);

        /**
         * A drag ended over {@code slots}; returns true when a plugin cancelled it. A drag over one
         * slot is reported as a click on that slot.
         */
        boolean drag(
                ServerPlayer player, AbstractContainerMenu menu, List<Slot> slots, int dragType);

        /** Returns true when a plugin cancelled the creative-mode slot write. */
        boolean creative(ServerPlayer player, int slot, ItemStack stack);
    }

    /** The close of a player's menu, before the game removes it (ADR-069). */
    public interface Closing {
        /** Fires the close; never throws. {@code menu} is still the player's open menu. */
        void closing(ServerPlayer player, AbstractContainerMenu menu, InventoryClose.Reason reason);

        /**
         * {@code player} is about to die: a close still waiting for its player is heard now, before
         * the game takes the drops. Never throws.
         */
        void dying(ServerPlayer player);

        /**
         * {@code player} died and the game took the drops: the menu still open is closed. Never
         * throws.
         */
        void atDeath(ServerPlayer player);

        /**
         * Runs {@code close}, which removes the open menu of {@code player}. What the removal
         * writes into the inventory is the game's or a mod's doing and not a close handler's.
         */
        void removing(ServerPlayer player, Runnable close);
    }

    // Why the close that is about to run happens, and whose it is. Server thread only; set around
    // one close call, taken by the close itself.
    private static Player notedPlayer;
    private static InventoryClose.Reason notedReason;

    /**
     * Runs {@code close}, which closes the menu of {@code player}, noting why (ADR-071 piece G4).
     * The note lasts no longer than the call: the close takes it, and what was noted before comes
     * back, also when {@code close} throws or closes nothing.
     */
    public static void closeAs(Player player, InventoryClose.Reason reason, Runnable close) {
        if (closing == null
                || !(player instanceof ServerPlayer server)
                || !server.server.isSameThread()) {
            close.run();
            return;
        }
        Player outerPlayer = notedPlayer;
        InventoryClose.Reason outerReason = notedReason;
        notedPlayer = player;
        notedReason = reason;
        try {
            close.run();
        } finally {
            notedPlayer = outerPlayer;
            notedReason = outerReason;
        }
    }

    /** The reason noted for this close, taken so that no later one reads it. */
    public static InventoryClose.Reason takeReason(Player player) {
        if (notedPlayer != player || !((ServerPlayer) player).server.isSameThread()) {
            return InventoryClose.Reason.UNKNOWN;
        }
        InventoryClose.Reason reason = notedReason;
        notedPlayer = null;
        notedReason = null;
        return reason;
    }

    private static volatile Handler handler;
    private static volatile Closing closing;

    /** The close handler, or null when no plugin listens to the close. */
    public static Closing closing() {
        return closing;
    }

    /** Installs or clears the close handler. */
    public static void closing(Closing value) {
        closing = value;
    }

    private InventoryMixinSupport() {}

    /** The current handler, or null when no plugin listens to a Mixin-backed event. */
    public static Handler handler() {
        return handler;
    }

    /** Installs or clears the handler. */
    public static void handler(Handler value) {
        handler = value;
    }
}
