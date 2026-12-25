// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.paper;

import dev.brms.eris.bridge.EnchantmentInfo;
import java.util.Arrays;
import java.util.HashMap;
import java.util.Map;
import java.util.Set;
import java.util.stream.Collectors;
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

    /** The vanilla exclusive sets; data packs and mods are not reported (ADR-048). */
    private static final Map<String, Set<String>> EXCLUSIVE = exclusiveSets();

    private static Map<String, Set<String>> exclusiveSets() {
        Map<String, Set<String>> sets = new HashMap<>();
        exclusive(
                sets, "protection", "blast_protection", "fire_protection", "projectile_protection");
        exclusive(sets, "frost_walker", "depth_strider");
        exclusive(sets, "multishot", "piercing");
        exclusive(
                sets, "sharpness", "smite", "bane_of_arthropods", "impaling", "density", "breach");
        exclusive(sets, "fortune", "silk_touch");
        // Not symmetric groups: mending, loyalty and channeling have no exclusive set themselves.
        sets.put("minecraft:infinity", Set.of("minecraft:mending"));
        sets.put("minecraft:riptide", Set.of("minecraft:loyalty", "minecraft:channeling"));
        return Map.copyOf(sets);
    }

    private static void exclusive(Map<String, Set<String>> sets, String... names) {
        Set<String> all =
                Arrays.stream(names).map(n -> "minecraft:" + n).collect(Collectors.toSet());
        all.forEach(n -> sets.put(n, all));
    }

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
        String mine = key.asString();
        String theirs = other.getKey().asString();
        // As Paper: an enchantment also conflicts with itself.
        return mine.equals(theirs)
                || EXCLUSIVE.getOrDefault(mine, Set.of()).contains(theirs)
                || EXCLUSIVE.getOrDefault(theirs, Set.of()).contains(mine);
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
