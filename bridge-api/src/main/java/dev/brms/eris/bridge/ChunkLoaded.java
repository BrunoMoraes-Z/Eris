// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.bridge;

/** A chunk was loaded (ADR-070). */
public record ChunkLoaded(ChunkBridge chunk, boolean newChunk) {}
