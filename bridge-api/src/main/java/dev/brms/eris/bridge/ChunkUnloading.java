// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.bridge;

/** A chunk is about to be unloaded (ADR-070). */
public record ChunkUnloading(ChunkBridge chunk) {}
