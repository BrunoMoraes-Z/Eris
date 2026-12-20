// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.paper;

import dev.brms.eris.bridge.EnchantmentInfo;
import dev.brms.eris.bridge.ItemSnapshot;
import dev.brms.eris.mc1211.paper.generated.UnsupportedItemMeta;
import java.util.ArrayList;
import java.util.EnumSet;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import net.kyori.adventure.text.Component;
import org.bukkit.NamespacedKey;
import org.bukkit.configuration.serialization.ConfigurationSerializable;
import org.bukkit.configuration.serialization.SerializableAs;
import org.bukkit.enchantments.Enchantment;
import org.bukkit.inventory.ItemFlag;
import org.bukkit.inventory.meta.Damageable;
import org.bukkit.inventory.meta.Repairable;

/**
 * The {@code ItemMeta} of a stack: a typed view over a copy of the stack's component patch
 * (ADR-020). A setter edits exactly its own component; every other component, readable or not,
 * stays as it was, so a stack that goes through a plugin and back loses nothing. The view holds the
 * snapshot with the stack's origin, which {@link ErisItemStack#setItemMeta} puts back.
 *
 * <p>Known differences from Paper: unsupported members throw {@link UnsupportedOperationException}
 * naming the method (attribute modifiers, persistent data container, item flags other than
 * enchants, unbreakable and additional tooltip); one class stands for every meta subtype.
 */
@SerializableAs("ItemMeta")
@SuppressWarnings({"cast", "deprecation", "rawtypes", "removal", "unchecked"})
public final class ErisItemMeta extends UnsupportedItemMeta implements Damageable, Repairable {

    static final String CUSTOM_NAME = "minecraft:custom_name";
    static final String ITEM_NAME = "minecraft:item_name";
    static final String LORE = "minecraft:lore";
    static final String ENCHANTMENTS = "minecraft:enchantments";
    static final String DAMAGE = "minecraft:damage";
    static final String MAX_DAMAGE = "minecraft:max_damage";
    static final String UNBREAKABLE = "minecraft:unbreakable";
    static final String CUSTOM_MODEL_DATA = "minecraft:custom_model_data";
    static final String REPAIR_COST = "minecraft:repair_cost";
    static final String HIDE_ADDITIONAL = "minecraft:hide_additional_tooltip";

    private final ErisServer server;
    private ItemSnapshot data;

    ErisItemMeta(ErisServer server, ItemSnapshot data) {
        this.server = server;
        this.data = data;
    }

    /** The data this meta carries, with the stack's count left as it was. */
    ItemSnapshot data() {
        return data;
    }

    // --- raw component access ---------------------------------------------------------------

    private Object tree(String key) {
        String snbt = data.set().get(key);
        return snbt == null ? null : Snbt.parse(snbt);
    }

    private void put(String key, Object tree) {
        data = data.withComponent(key, Snbt.write(tree));
    }

    private void clear(String key) {
        data = data.withoutComponent(key, false);
    }

    private Integer intOf(String key) {
        return tree(key) instanceof Number n ? n.intValue() : null;
    }

    // --- names and lore ----------------------------------------------------------------------

    @Override
    public boolean hasDisplayName() {
        return data.set().containsKey(CUSTOM_NAME);
    }

    @Override
    public Component displayName() {
        String snbt = data.set().get(CUSTOM_NAME);
        return snbt == null ? null : ErisText.read(snbt);
    }

    @Override
    public void displayName(Component name) {
        if (name == null) {
            clear(CUSTOM_NAME);
        } else {
            data = data.withComponent(CUSTOM_NAME, ErisText.write(name));
        }
    }

    @Override
    public String getDisplayName() {
        Component name = displayName();
        return name == null ? null : ErisText.legacy(name);
    }

    @Override
    public void setDisplayName(String name) {
        displayName(name == null ? null : ErisText.fromLegacy(name));
    }

    @Override
    public boolean hasItemName() {
        return data.set().containsKey(ITEM_NAME);
    }

    @Override
    public Component itemName() {
        String snbt = data.set().get(ITEM_NAME);
        return snbt == null ? Component.empty() : ErisText.read(snbt);
    }

    @Override
    public void itemName(Component name) {
        if (name == null) {
            clear(ITEM_NAME);
        } else {
            data = data.withComponent(ITEM_NAME, ErisText.write(name));
        }
    }

    @Override
    public String getItemName() {
        return ErisText.legacy(itemName());
    }

    @Override
    public void setItemName(String name) {
        itemName(name == null ? null : ErisText.fromLegacy(name));
    }

    @Override
    public boolean hasLore() {
        return tree(LORE) instanceof List<?> l && !l.isEmpty();
    }

    @Override
    public List<Component> lore() {
        if (!(tree(LORE) instanceof List<?> lines) || lines.isEmpty()) {
            return null;
        }
        List<Component> result = new ArrayList<>(lines.size());
        for (Object line : lines) {
            result.add(ErisText.fromTree(line));
        }
        return result;
    }

    @Override
    public void lore(List lore) {
        if (lore == null || lore.isEmpty()) {
            clear(LORE);
            return;
        }
        List<Object> lines = new ArrayList<>();
        for (Object line : lore) {
            lines.add(Snbt.parse(ErisText.write((Component) line)));
        }
        put(LORE, lines);
    }

    @Override
    public List<String> getLore() {
        List<Component> lore = lore();
        if (lore == null) {
            return null;
        }
        List<String> legacy = new ArrayList<>(lore.size());
        lore.forEach(line -> legacy.add(ErisText.legacy(line)));
        return legacy;
    }

    @Override
    public void setLore(List lore) {
        if (lore == null || lore.isEmpty()) {
            clear(LORE);
            return;
        }
        List<Component> lines = new ArrayList<>(lore.size());
        for (Object line : lore) {
            lines.add(ErisText.fromLegacy((String) line));
        }
        lore(lines);
    }

    // --- enchantments ------------------------------------------------------------------------

    private Map<String, Object> levels() {
        if (tree(ENCHANTMENTS) instanceof Map<?, ?> map
                && ((Map<String, Object>) map).get("levels") instanceof Map<?, ?> levels) {
            return (Map<String, Object>) levels;
        }
        return new LinkedHashMap<>();
    }

    private void putLevels(Map<String, Object> levels) {
        if (levels.isEmpty()) {
            clear(ENCHANTMENTS);
            return;
        }
        Map<String, Object> root =
                tree(ENCHANTMENTS) instanceof Map<?, ?> m
                        ? new LinkedHashMap<>((Map<String, Object>) m)
                        : new LinkedHashMap<>();
        root.put("levels", levels);
        put(ENCHANTMENTS, root);
    }

    @Override
    public boolean hasEnchants() {
        return !levels().isEmpty();
    }

    @Override
    public boolean hasEnchant(Enchantment enchantment) {
        return levels().containsKey(enchantment.getKey().asString());
    }

    @Override
    public int getEnchantLevel(Enchantment enchantment) {
        return levels().get(enchantment.getKey().asString()) instanceof Number n ? n.intValue() : 0;
    }

    @Override
    public Map<Enchantment, Integer> getEnchants() {
        Map<Enchantment, Integer> result = new LinkedHashMap<>();
        for (Map.Entry<String, Object> e : levels().entrySet()) {
            Enchantment enchantment = server.enchantment(e.getKey());
            if (enchantment != null && e.getValue() instanceof Number n) {
                result.put(enchantment, n.intValue());
            }
        }
        return Map.copyOf(result);
    }

    @Override
    public boolean addEnchant(Enchantment enchantment, int level, boolean ignoreLevelRestriction) {
        Objects.requireNonNull(enchantment, "Enchantment cannot be null");
        if (!ignoreLevelRestriction
                && (level < enchantment.getStartLevel() || level > enchantment.getMaxLevel())) {
            return false;
        }
        Map<String, Object> levels = levels();
        Object old = levels.put(enchantment.getKey().asString(), level);
        putLevels(levels);
        return old == null || ((Number) old).intValue() != level;
    }

    @Override
    public boolean removeEnchant(Enchantment enchantment) {
        Map<String, Object> levels = levels();
        boolean had = levels.remove(enchantment.getKey().asString()) != null;
        if (had) {
            putLevels(levels);
        }
        return had;
    }

    @Override
    public void removeEnchantments() {
        clear(ENCHANTMENTS);
    }

    @Override
    public boolean hasConflictingEnchant(Enchantment enchantment) {
        return false; // exclusivity sets are not exposed yet; callers add enchants unsafely
    }

    // --- flags and the rest -----------------------------------------------------------------

    private boolean showEnchants() {
        return !(tree(ENCHANTMENTS) instanceof Map<?, ?> m)
                || !Byte.valueOf((byte) 0).equals(((Map<String, Object>) m).get("show_in_tooltip"));
    }

    @Override
    public Set<ItemFlag> getItemFlags() {
        Set<ItemFlag> flags = EnumSet.noneOf(ItemFlag.class);
        for (ItemFlag flag : ItemFlag.values()) {
            if (hasItemFlag(flag)) {
                flags.add(flag);
            }
        }
        return flags;
    }

    @Override
    public boolean hasItemFlag(ItemFlag flag) {
        return switch (flag) {
            case HIDE_ENCHANTS -> hasEnchants() && !showEnchants();
            case HIDE_UNBREAKABLE ->
                    tree(UNBREAKABLE) instanceof Map<?, ?> m
                            && Byte.valueOf((byte) 0)
                                    .equals(((Map<String, Object>) m).get("show_in_tooltip"));
            case HIDE_ADDITIONAL_TOOLTIP -> data.set().containsKey(HIDE_ADDITIONAL);
            default -> false;
        };
    }

    @Override
    public void addItemFlags(ItemFlag... flags) {
        for (ItemFlag flag : flags) {
            switch (flag) {
                case HIDE_ENCHANTS -> {
                    Map<String, Object> root =
                            tree(ENCHANTMENTS) instanceof Map<?, ?> m
                                    ? new LinkedHashMap<>((Map<String, Object>) m)
                                    : new LinkedHashMap<>(Map.of("levels", new LinkedHashMap<>()));
                    root.put("show_in_tooltip", (byte) 0);
                    put(ENCHANTMENTS, root);
                }
                case HIDE_UNBREAKABLE -> {
                    Map<String, Object> root =
                            tree(UNBREAKABLE) instanceof Map<?, ?> m
                                    ? new LinkedHashMap<>((Map<String, Object>) m)
                                    : new LinkedHashMap<>();
                    root.put("show_in_tooltip", (byte) 0);
                    put(UNBREAKABLE, root);
                }
                case HIDE_ADDITIONAL_TOOLTIP -> put(HIDE_ADDITIONAL, new LinkedHashMap<>());
                default ->
                        throw Unsupported.method(
                                "ItemMeta#addItemFlags(" + flag + ") (not mapped yet)");
            }
        }
    }

    @Override
    public void removeItemFlags(ItemFlag... flags) {
        for (ItemFlag flag : flags) {
            switch (flag) {
                case HIDE_ENCHANTS -> {
                    if (tree(ENCHANTMENTS) instanceof Map<?, ?> m) {
                        Map<String, Object> root = new LinkedHashMap<>((Map<String, Object>) m);
                        root.remove("show_in_tooltip");
                        put(ENCHANTMENTS, root);
                    }
                }
                case HIDE_UNBREAKABLE -> {
                    if (tree(UNBREAKABLE) instanceof Map<?, ?> m) {
                        Map<String, Object> root = new LinkedHashMap<>((Map<String, Object>) m);
                        root.remove("show_in_tooltip");
                        put(UNBREAKABLE, root);
                    }
                }
                case HIDE_ADDITIONAL_TOOLTIP -> clear(HIDE_ADDITIONAL);
                default -> {}
            }
        }
    }

    @Override
    public boolean isUnbreakable() {
        return data.set().containsKey(UNBREAKABLE);
    }

    @Override
    public void setUnbreakable(boolean unbreakable) {
        if (!unbreakable) {
            clear(UNBREAKABLE);
        } else if (!data.set().containsKey(UNBREAKABLE)) {
            put(UNBREAKABLE, new LinkedHashMap<>());
        }
    }

    @Override
    public boolean hasCustomModelData() {
        return data.set().containsKey(CUSTOM_MODEL_DATA);
    }

    @Override
    public int getCustomModelData() {
        Integer value = intOf(CUSTOM_MODEL_DATA);
        if (value == null) {
            throw new IllegalStateException(
                    "We don't have CustomModelData! Check hasCustomModelData first!");
        }
        return value;
    }

    @Override
    public void setCustomModelData(Integer value) {
        if (value == null) {
            clear(CUSTOM_MODEL_DATA);
        } else {
            put(CUSTOM_MODEL_DATA, value);
        }
    }

    // Damageable ------------------------------------------------------------------------------

    @Override
    public boolean hasDamageValue() {
        return data.set().containsKey(DAMAGE);
    }

    @Override
    public boolean hasDamage() {
        Integer damage = intOf(DAMAGE);
        return damage != null && damage > 0;
    }

    @Override
    public int getDamage() {
        Integer damage = intOf(DAMAGE);
        return damage == null ? 0 : damage;
    }

    @Override
    public void setDamage(int damage) {
        if (damage <= 0) {
            clear(DAMAGE);
        } else {
            put(DAMAGE, damage);
        }
    }

    @Override
    public void resetDamage() {
        clear(DAMAGE);
    }

    @Override
    public boolean hasMaxDamage() {
        return data.set().containsKey(MAX_DAMAGE);
    }

    @Override
    public int getMaxDamage() {
        Integer max = intOf(MAX_DAMAGE);
        if (max == null) {
            throw new IllegalStateException("We don't have max_damage! Check hasMaxDamage first!");
        }
        return max;
    }

    @Override
    public void setMaxDamage(Integer maxDamage) {
        if (maxDamage == null) {
            clear(MAX_DAMAGE);
        } else {
            put(MAX_DAMAGE, maxDamage);
        }
    }

    // Repairable ------------------------------------------------------------------------------

    @Override
    public boolean hasRepairCost() {
        return data.set().containsKey(REPAIR_COST);
    }

    @Override
    public int getRepairCost() {
        Integer cost = intOf(REPAIR_COST);
        return cost == null ? 0 : cost;
    }

    @Override
    public void setRepairCost(int cost) {
        if (cost <= 0) {
            clear(REPAIR_COST);
        } else {
            put(REPAIR_COST, cost);
        }
    }

    // Identity and serialisation -----------------------------------------------------------------

    @Override
    public void setVersion(int version) {
        // The data version of a serialised item; the game's components carry no such field.
    }

    int version() {
        return org.bukkit.Bukkit.getUnsafe().getDataVersion();
    }

    @Override
    public ErisItemMeta clone() {
        return new ErisItemMeta(server, data);
    }

    @Override
    public boolean equals(Object o) {
        return o instanceof ErisItemMeta other
                && data.set().equals(other.data.set())
                && data.removed().equals(other.data.removed());
    }

    @Override
    public int hashCode() {
        return Objects.hash(data.set(), data.removed());
    }

    @Override
    public String toString() {
        return "ItemMeta" + data.set();
    }

    /** Whether the meta carries no component at all (Paper's {@code isEmpty}). */
    boolean isEmptyMeta() {
        return data.set().isEmpty() && data.removed().isEmpty();
    }

    @Override
    public Map<String, Object> serialize() {
        Map<String, Object> map = new LinkedHashMap<>();
        map.put("meta-type", "UNSPECIFIC");
        map.put("eris-type", data.typeKey());
        map.put("eris-components", new LinkedHashMap<>(data.set()));
        map.put("eris-removed", new ArrayList<>(data.removed()));
        return map;
    }

    /** Called by Bukkit's configuration serialization with the map {@link #serialize} wrote. */
    public static ConfigurationSerializable deserialize(Map<String, Object> map) {
        ErisServer server = (ErisServer) org.bukkit.Bukkit.getServer();
        String type = String.valueOf(map.getOrDefault("eris-type", "minecraft:air"));
        Map<String, String> components = new HashMap<>();
        Object raw = map.get("eris-components");
        if (raw instanceof Map<?, ?> m) {
            m.forEach((k, v) -> components.put(String.valueOf(k), String.valueOf(v)));
        }
        Set<String> removed = new java.util.HashSet<>();
        if (map.get("eris-removed") instanceof List<?> l) {
            l.forEach(v -> removed.add(String.valueOf(v)));
        }
        return new ErisItemMeta(server, new ItemSnapshot(type, 1, components, removed, null));
    }

    /** Names the enchantments of an info list; used by tests. */
    static NamespacedKey keyOf(EnchantmentInfo info) {
        return NamespacedKey.fromString(info.key());
    }
}
