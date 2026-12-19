// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.bridge;

/**
 * A world finished loading. Not cancellable. NeoForge: {@code LevelEvent.Load} (not cancellable,
 * fired from {@code MinecraftServer.createLevels} and for dimensions mods add later). The platform
 * fires this hook only for worlds that load after the bridge exists; worlds already loaded are
 * reported by {@link WorldDirectory#list()} (ADR-009).
 */
public record WorldLoad(WorldBridge world) {}
