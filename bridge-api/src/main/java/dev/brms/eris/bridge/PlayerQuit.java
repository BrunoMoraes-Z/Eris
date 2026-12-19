// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.bridge;

/** A player is leaving and is still reachable through {@link GameBridge#onlinePlayers()}. */
public record PlayerQuit(PlayerBridge player) {}
