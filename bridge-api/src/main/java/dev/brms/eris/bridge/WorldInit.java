// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.bridge;

/**
 * A world is built and registered but has no spawn yet (ADR-068). Bukkit's {@code WorldInitEvent}.
 * For dimensions the server or a mod loads, it fires right before {@link WorldLoad}.
 */
public record WorldInit(WorldBridge world) {}
