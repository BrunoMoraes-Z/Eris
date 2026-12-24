// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.bridge;

import java.util.Optional;

/**
 * What only a lightning bolt has (ADR-050), see {@link EntityBridge#lightning()}.
 *
 * @param effect whether the bolt was made by {@link WorldBridge#strikeLightning} with {@code
 *     effectOnly} (Bukkit {@code LightningStrike#isEffect}); a harmless bolt of the game, such as a
 *     skeleton trap's, answers {@code false}
 * @param causingPlayer the player behind the bolt (a channeling trident), if any
 */
public record LightningInfo(boolean effect, Optional<PlayerBridge> causingPlayer) {}
