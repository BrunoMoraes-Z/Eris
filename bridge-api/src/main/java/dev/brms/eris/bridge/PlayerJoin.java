// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.bridge;

/** A player finished joining and is in the world. Fired on the main thread. */
public record PlayerJoin(PlayerBridge player) {}
