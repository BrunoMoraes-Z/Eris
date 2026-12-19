// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.bridge;

/**
 * A player arrived in another world, after the move. Not cancellable. NeoForge: {@code
 * PlayerEvent.PlayerChangedDimensionEvent} (post, verified in 21.1.268).
 *
 * @param player the player, already in the new world
 * @param fromWorldKey the dimension key the player left
 */
public record PlayerChangedWorld(PlayerBridge player, String fromWorldKey) {}
