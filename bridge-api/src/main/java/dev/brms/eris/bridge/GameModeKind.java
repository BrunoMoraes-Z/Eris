// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.bridge;

/** A player's game mode, mirroring {@code org.bukkit.GameMode} (verified against Paper 1.21.1). */
public enum GameModeKind {
    SURVIVAL,
    CREATIVE,
    ADVENTURE,
    SPECTATOR
}
