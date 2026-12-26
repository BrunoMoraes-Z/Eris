// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.paper;

import java.util.HashSet;
import java.util.List;
import java.util.Set;
import org.bukkit.Material;
import org.bukkit.NamespacedKey;
import org.bukkit.Tag;

/**
 * A tag of items or blocks as a set of {@link Material} (ADR-020). Membership is the game's data
 * tag, by key, for vanilla and modded members alike. A member without a constant is left out.
 */
final class ErisMaterialTag implements Tag<Material> {

    private final NamespacedKey key;
    private final Set<Material> values;

    ErisMaterialTag(NamespacedKey key, List<String> memberKeys) {
        this.key = key;
        Set<Material> members = new HashSet<>();
        for (String member : memberKeys) {
            Material material = MaterialMapping.materialOf(member);
            if (material != null) {
                members.add(material);
            }
        }
        this.values = Set.copyOf(members);
    }

    @Override
    public boolean isTagged(Material item) {
        return values.contains(item);
    }

    @Override
    public Set<Material> getValues() {
        return values;
    }

    @Override
    public NamespacedKey getKey() {
        return key;
    }
}
