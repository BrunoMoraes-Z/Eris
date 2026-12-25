// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.paper;

import dev.brms.eris.bridge.ItemSnapshot;
import java.util.Map;
import org.bukkit.configuration.serialization.DelegateDeserialization;
import org.bukkit.enchantments.Enchantment;
import org.bukkit.inventory.meta.EnchantmentStorageMeta;

/** Meta of an enchanted book ({@code stored_enchantments}). */
@DelegateDeserialization(ErisItemMeta.class)
@SuppressWarnings({"deprecation", "removal", "unchecked"})
final class ErisEnchantmentStorageMeta extends ErisItemMeta implements EnchantmentStorageMeta {

    static final String STORED = "minecraft:stored_enchantments";

    ErisEnchantmentStorageMeta(ErisServer server, ItemSnapshot data) {
        super(server, data);
    }

    @Override
    public boolean hasStoredEnchants() {
        return !levels(STORED).isEmpty();
    }

    @Override
    public boolean hasStoredEnchant(Enchantment enchantment) {
        return levels(STORED).containsKey(enchantment.getKey().asString());
    }

    @Override
    public int getStoredEnchantLevel(Enchantment enchantment) {
        return levels(STORED).get(enchantment.getKey().asString()) instanceof Number n
                ? n.intValue()
                : 0;
    }

    @Override
    public Map<Enchantment, Integer> getStoredEnchants() {
        return enchantmentsOf(levels(STORED));
    }

    @Override
    public boolean addStoredEnchant(Enchantment enchantment, int level, boolean ignoreLevel) {
        return addTo(STORED, enchantment, level, ignoreLevel);
    }

    @Override
    public boolean removeStoredEnchant(Enchantment enchantment) {
        ErisDataContainerView.require(enchantment, "Enchantment");
        Map<String, Object> levels = levels(STORED);
        boolean had = levels.remove(enchantment.getKey().asString()) != null;
        if (had) {
            putLevels(STORED, levels);
        }
        return had;
    }

    @Override
    public boolean hasConflictingStoredEnchant(Enchantment enchantment) {
        return getStoredEnchants().keySet().stream().anyMatch(e -> e.conflictsWith(enchantment));
    }

    @Override
    public ErisEnchantmentStorageMeta clone() {
        return (ErisEnchantmentStorageMeta) super.clone();
    }
}
