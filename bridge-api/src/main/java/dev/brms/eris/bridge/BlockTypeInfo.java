// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.bridge;

import java.util.List;
import java.util.Map;

/**
 * Facts about one registered block, vanilla or modded (ADR-022). Immutable, taken from the frozen
 * block registry, readable from any thread. Block states travel as strings in the command form
 * {@code namespace:path[property=value,...]} (the form {@code /setblock} takes); this record lists
 * the properties so the binding can validate and merge without a round trip.
 *
 * @param key the block's registry key
 * @param defaultState the default state in canonical string form (every property, sorted by
 *     property name, as the game prints it)
 * @param properties property name to its allowed values, in the game's order, sorted by name
 * @param air whether the default state is air ({@code BlockState#isAir})
 * @param solid whether the default state blocks motion ({@code BlockState#blocksMotion}), the
 *     answer behind Bukkit's {@code Material#isSolid} (verified in Paper build 133)
 * @param occluding whether the default state is a redstone conductor, the answer behind {@code
 *     Material#isOccluding} (Paper build 133)
 * @param hasBlockEntity whether the default state owns a block entity
 * @param hardness the destroy time of the default state, negative for unbreakable
 * @param blastResistance the explosion resistance
 * @param translationKey the block's translation key
 * @param itemKey the key of the item that places this block; {@code null} when none does (the only
 *     component that may be null)
 */
public record BlockTypeInfo(
        String key,
        String defaultState,
        Map<String, List<String>> properties,
        boolean air,
        boolean solid,
        boolean occluding,
        boolean hasBlockEntity,
        float hardness,
        float blastResistance,
        String translationKey,
        String itemKey) {

    public BlockTypeInfo {
        properties = Map.copyOf(properties);
    }
}
