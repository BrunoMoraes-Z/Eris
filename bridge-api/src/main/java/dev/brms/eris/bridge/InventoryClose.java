// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.bridge;

import java.util.Optional;

/**
 * A player is closing a container (or leaving while it is open), fired on the main thread before
 * the game removes the menu, not cancellable.
 *
 * @param player the player
 * @param top the container above the player inventory, empty for the player's own screen
 */
public record InventoryClose(PlayerBridge player, Optional<InventoryBridge> top) {}
