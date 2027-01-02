// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.bridge;

import java.util.Objects;
import java.util.Optional;

/**
 * A player is closing a container (or leaving while it is open), fired on the main thread before
 * the game removes the menu, not cancellable.
 *
 * @param player the player
 * @param top the container above the player inventory, empty for the player's own screen
 * @param reason why, as the code that closed it told; taken when the close happens, also when the
 *     hook fires later
 */
public record InventoryClose(PlayerBridge player, Optional<InventoryBridge> top, Reason reason) {

    /**
     * The names of Bukkit's {@code InventoryCloseEvent.Reason}. What the platform can tell is in
     * ADR-071 "Mob data".
     */
    public enum Reason {
        /** Nobody said why: a mod, or a path of the game without a reason of its own. */
        UNKNOWN,
        /** A plugin teleported the player. Told by the binding, which closes the window for it. */
        TELEPORT,
        /** The game found the menu no longer usable: too far, or the block is gone. */
        CANT_USE,
        /**
         * The chunk or entity of the container was unloaded. The game does not close a menu for it,
         * so the platform never gives this; it exists for a plugin that closes with it.
         */
        UNLOADED,
        /** Another menu opens. */
        OPEN_NEW,
        /** The player's client closed it. */
        PLAYER,
        DISCONNECT,
        DEATH,
        PLUGIN
    }

    public InventoryClose {
        Objects.requireNonNull(reason, "reason");
    }

    /** A close whose reason nobody told. */
    public InventoryClose(PlayerBridge player, Optional<InventoryBridge> top) {
        this(player, top, Reason.UNKNOWN);
    }
}
