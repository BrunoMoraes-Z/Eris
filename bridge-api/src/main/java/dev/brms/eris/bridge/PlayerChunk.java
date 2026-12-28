// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.bridge;

/** A chunk was sent to a player, or dropped from his client when not {@code sent} (ADR-070). */
public record PlayerChunk(PlayerBridge player, ChunkBridge chunk, boolean sent) {}
