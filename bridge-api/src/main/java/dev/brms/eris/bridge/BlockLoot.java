// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.bridge;

/**
 * The pending loot of a container that can have a loot table (ADR-022 Amendment E). Its presence
 * says the block can hold loot at all; {@code table} says whether loot is still waiting. A
 * container a player placed, or one that was opened, has none. {@link EntityBridge#loot()} uses the
 * same pair for mobs and container entities (ADR-051).
 *
 * @param table the loot table key, for example {@code minecraft:chests/simple_dungeon}; {@code
 *     null} when no loot is pending (the only component that may be null)
 * @param seed the loot seed, 0 when none was set
 */
public record BlockLoot(String table, long seed) {}
