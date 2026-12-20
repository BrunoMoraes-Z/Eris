// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.paper;

import dev.brms.eris.bridge.EnchantmentInfo;
import java.util.Set;
import net.kyori.adventure.text.Component;
import org.bukkit.NamespacedKey;
import org.bukkit.enchantments.Enchantment;
import org.bukkit.enchantments.EnchantmentTarget;
import org.bukkit.entity.EntityCategory;
import org.bukkit.entity.EntityType;
import org.bukkit.inventory.EquipmentSlotGroup;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.ItemType;

/**
 * An enchantment of the running server by key (ADR-020), vanilla or from a data pack or mod. Only
 * the identity and the level range are known to the bridge; every other member throws a clear
 * {@link UnsupportedOperationException}.
 */
@SuppressWarnings({"cast", "deprecation", "removal"})
final class ErisEnchantment extends Enchantment {

    private final ErisServer server;
    private final EnchantmentInfo info;
    private final NamespacedKey key;

    ErisEnchantment(ErisServer server, EnchantmentInfo info) {
        this.server = server;
        this.info = info;
        this.key = NamespacedKey.fromString(info.key());
    }

    @Override
    public NamespacedKey getKey() {
        return key;
    }

    @Override
    public String getName() {
        // Paper's legacy names are upper-case constants; derive from the path.
        return key.getKey().toUpperCase(java.util.Locale.ROOT);
    }

    @Override
    public int getMaxLevel() {
        return info.maxLevel();
    }

    @Override
    public int getStartLevel() {
        return info.startLevel();
    }

    @Override
    public String translationKey() {
        return info.translationKey();
    }

    @Override
    public String getTranslationKey() {
        return info.translationKey();
    }

    @Override
    public Component description() {
        return Component.translatable(info.translationKey());
    }

    @Override
    public Component displayName(int level) {
        Component name = description();
        return getMaxLevel() == 1 && level == 1
                ? name
                : name.append(Component.space())
                        .append(Component.translatable("enchantment.level." + level));
    }

    @Override
    public boolean equals(Object o) {
        return o instanceof ErisEnchantment other && key.equals(other.key);
    }

    @Override
    public int hashCode() {
        return key.hashCode();
    }

    @Override
    public String toString() {
        return "EnchantmentWrapper[" + key + "]";
    }

    private static UnsupportedOperationException unsupported(String member) {
        return Unsupported.method("Enchantment#" + member);
    }

    @Override
    public EnchantmentTarget getItemTarget() {
        throw unsupported("getItemTarget()");
    }

    @Override
    public boolean isTreasure() {
        throw unsupported("isTreasure()");
    }

    @Override
    public boolean isCursed() {
        return key.getKey().endsWith("_curse") || key.getKey().contains("curse_of");
    }

    @Override
    public boolean conflictsWith(Enchantment other) {
        throw unsupported("conflictsWith(Enchantment)");
    }

    @Override
    public boolean canEnchantItem(ItemStack item) {
        throw unsupported("canEnchantItem(ItemStack)");
    }

    @Override
    public boolean isTradeable() {
        throw unsupported("isTradeable()");
    }

    @Override
    public boolean isDiscoverable() {
        throw unsupported("isDiscoverable()");
    }

    @Override
    public int getMinModifiedCost(int level) {
        throw unsupported("getMinModifiedCost(int)");
    }

    @Override
    public int getMaxModifiedCost(int level) {
        throw unsupported("getMaxModifiedCost(int)");
    }

    @Override
    public int getAnvilCost() {
        throw unsupported("getAnvilCost()");
    }

    @Override
    public io.papermc.paper.enchantments.EnchantmentRarity getRarity() {
        throw unsupported("getRarity()");
    }

    @Override
    public float getDamageIncrease(int level, EntityCategory category) {
        throw unsupported("getDamageIncrease(int, EntityCategory)");
    }

    @Override
    public float getDamageIncrease(int level, EntityType entityType) {
        throw unsupported("getDamageIncrease(int, EntityType)");
    }

    @Override
    public Set<EquipmentSlotGroup> getActiveSlotGroups() {
        throw unsupported("getActiveSlotGroups()");
    }

    @Override
    public io.papermc.paper.registry.set.RegistryKeySet<ItemType> getSupportedItems() {
        throw unsupported("getSupportedItems()");
    }

    @Override
    public io.papermc.paper.registry.set.RegistryKeySet<ItemType> getPrimaryItems() {
        throw unsupported("getPrimaryItems()");
    }

    @Override
    public int getWeight() {
        throw unsupported("getWeight()");
    }

    @Override
    public io.papermc.paper.registry.set.RegistryKeySet<Enchantment> getExclusiveWith() {
        throw unsupported("getExclusiveWith()");
    }
}
