// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.paper;

import java.util.HashMap;
import java.util.Locale;
import java.util.Map;
import org.bukkit.Material;
import org.bukkit.NamespacedKey;

/**
 * The single place that converts between the vanilla {@link Material} enum and namespaced keys
 * (roadmap G6, ADR-015).
 *
 * <p>{@code Material} stays the vanilla enum. A key that has no constant, such as an item of a mod,
 * answers {@code null} here and never {@code AIR}: callers keep the key (the key-based API of
 * ADR-015) instead of losing the item. When the policy for modded content changes (the opt-in enum
 * extension of ADR-015 stage 2) only this class changes.
 *
 * <p>The table is built from {@code Material.values()} (non-legacy constants), not from {@code
 * Registry.MATERIAL}, so it works without a {@code Server} being set. A vanilla constant maps to
 * {@code minecraft:<lower-case name>}, as Paper's {@code Material#getKey}.
 */
final class MaterialMapping {

    private static final String VANILLA = NamespacedKey.MINECRAFT + ":";
    private static final Map<String, Material> BY_KEY = build();

    private MaterialMapping() {}

    @SuppressWarnings("deprecation") // isLegacy: legacy constants have no key
    private static Map<String, Material> build() {
        Map<String, Material> map = new HashMap<>();
        for (Material material : Material.values()) {
            if (!material.isLegacy()) {
                map.put(VANILLA + material.name().toLowerCase(Locale.ROOT), material);
            }
        }
        return Map.copyOf(map);
    }

    /** The namespaced key of a non-legacy material, such as {@code minecraft:stone}. */
    @SuppressWarnings("deprecation")
    static String keyOf(Material material) {
        if (material.isLegacy()) {
            throw new IllegalArgumentException("Legacy material has no key: " + material);
        }
        return VANILLA + material.name().toLowerCase(Locale.ROOT);
    }

    /**
     * The vanilla material for a key. A bare {@code stone} means {@code minecraft:stone}. Returns
     * null for a key without a constant (a modded item or block), never {@code AIR}.
     */
    static Material materialOf(String key) {
        String normalized = key.indexOf(':') < 0 ? VANILLA + key : key;
        return BY_KEY.get(normalized.toLowerCase(Locale.ROOT));
    }

    static Material materialOf(NamespacedKey key) {
        return BY_KEY.get(key.asString());
    }

    /** Whether the key names vanilla content that has a {@code Material} constant. */
    static boolean isVanilla(String key) {
        return materialOf(key) != null;
    }
}
