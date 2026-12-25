// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.bridge;

/**
 * The facts of an entity type that need no entity (ADR-057 track 2).
 *
 * @param key the registry key, for example {@code twilightforest:boar}
 * @param living whether attributes are registered for the type, which every living entity needs
 * @param summonable whether {@code /summon} may create it ({@code EntityType#canSummon})
 */
public record EntityTypeInfo(String key, boolean living, boolean summonable) {}
