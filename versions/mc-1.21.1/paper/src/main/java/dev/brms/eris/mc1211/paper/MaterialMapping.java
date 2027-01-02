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
 * Registry.MATERIAL}, so it works without a {@code Server} being set. The key of a constant is its
 * own {@code Material#getKey}, never derived from its name: the constants ADR-029 Amendment A adds
 * for mod entries are named after their namespace and path.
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
                map.put(material.getKey().asString(), material);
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
        return material.getKey().asString();
    }

    /**
     * The vanilla material for a key. A bare {@code stone} means {@code minecraft:stone}. Returns
     * null for a key without a constant (a modded item or block), never {@code AIR}.
     */
    static Material materialOf(String key) {
        String normalized = key.indexOf(':') < 0 ? VANILLA + key : key;
        // The game's keys are lower case already, and this runs for every block type read.
        Material material = BY_KEY.get(normalized);
        return material != null ? material : BY_KEY.get(normalized.toLowerCase(Locale.ROOT));
    }

    static Material materialOf(NamespacedKey key) {
        return BY_KEY.get(key.asString());
    }

    /**
     * Whether the key names content that has a constant of Paper's own. A constant added for a mod
     * entry does not count, also under {@code minecraft:}, because its name carries the namespace.
     * Saved items rely on this: a key that is not vanilla is what a placeholder stack really is.
     */
    static boolean isVanilla(String key) {
        Material material = materialOf(key);
        if (material == null) {
            return false;
        }
        NamespacedKey real = material.getKey();
        return real.getNamespace().equals(NamespacedKey.MINECRAFT)
                && material.name().equalsIgnoreCase(real.getKey());
    }
}
