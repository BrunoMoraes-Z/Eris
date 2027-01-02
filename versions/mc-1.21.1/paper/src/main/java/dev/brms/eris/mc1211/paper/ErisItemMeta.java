// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.paper;

import dev.brms.eris.bridge.EnchantmentInfo;
import dev.brms.eris.bridge.ItemSnapshot;
import dev.brms.eris.mc1211.paper.generated.UnsupportedItemMeta;
import java.util.ArrayList;
import java.util.Collections;
import java.util.EnumSet;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.TreeMap;
import java.util.TreeSet;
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
 * <p>Items with a subtype ({@link MetaKind}) get a subclass (ADR-048). Unsupported members throw
 * {@link UnsupportedOperationException} naming the method (attribute modifiers).
 *
 * <p>Item flags follow Paper 1.21.1: a flag is the {@code show_in_tooltip=false} of the component
 * it hides ({@code hide_additional_tooltip} is a component of its own). A flag whose component the
 * item does not set is kept by the meta, is applied when the component is set through the meta, and
 * does not reach the item otherwise, as Paper writes no component for it.
 */
@SerializableAs("ItemMeta")
@SuppressWarnings({"cast", "deprecation", "rawtypes", "removal", "unchecked"})
public class ErisItemMeta extends UnsupportedItemMeta implements Damageable, Repairable {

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
    private final MetaKind kind;
    private ItemSnapshot data;

    /** Flags added while their component was absent. */
    private final Set<ItemFlag> pendingFlags = EnumSet.noneOf(ItemFlag.class);

    ErisItemMeta(ErisServer server, ItemSnapshot data) {
        this.server = server;
        this.kind = MetaKind.of(data.typeKey());
        this.data = data;
    }

    /** The meta subtype of the snapshot's item (ADR-048). */
    static ErisItemMeta of(ErisServer server, ItemSnapshot data) {
        return switch (MetaKind.of(data.typeKey())) {
            case BOOK, SIGNED_BOOK -> new ErisBookMeta(server, data);
            case POTION -> new ErisPotionMeta(server, data);
            case FIREWORK -> new ErisFireworkMeta(server, data);
            case FIREWORK_EFFECT -> new ErisFireworkEffectMeta(server, data);
            case SKULL -> new ErisSkullMeta(server, data);
            case ENCHANTED_BOOK -> new ErisEnchantmentStorageMeta(server, data);
            case LEATHER -> new ErisLeatherArmorMeta(server, data);
            case BANNER -> new ErisBannerMeta(server, data);
            case BLOCK_STATE -> new ErisBlockStateMeta(server, data);
            case SHIELD -> new ErisShieldMeta(server, data);
            case CROSSBOW -> new ErisCrossbowMeta(server, data);
            case BASE -> new ErisItemMeta(server, data);
        };
    }

    /** The data this meta carries, with the stack's count left as it was. */
    ItemSnapshot data() {
        return data;
    }

    final MetaKind kind() {
        return kind;
    }

    final ErisServer server() {
        return server;
    }

    /**
     * Whether an item of {@code key} takes this meta, as Paper decides it: the generic meta fits
     * every item, a subtype only items of its own kind.
     */
    final boolean appliesTo(String key) {
        // As Paper, only a meta that came from horse armour goes onto horse armour.
        if (kind == MetaKind.LEATHER
                && key.equals(HORSE_ARMOR)
                && !data.typeKey().equals(HORSE_ARMOR)) {
            return false;
        }
        return kind == MetaKind.BASE || kind == MetaKind.of(key);
    }

    private static final String HORSE_ARMOR = "minecraft:leather_horse_armor";

    /**
     * The item this meta goes onto when {@code key} is asked for. A stack of the placeholder item
     * takes the item of a mod meta (ADR-029 Amendment A, rule A4); ask before {@link #appliesTo},
     * or the meta of a mod item of another kind is refused.
     */
    final String keyOnto(String key) {
        String own = data.typeKey();
        return key.equals(server.items().keyOf(ErisItems.PLACEHOLDER))
                        && !ItemSnapshot.EMPTY_KEY.equals(own)
                        && !MaterialMapping.isVanilla(own)
                ? own
                : key;
    }

    /** The components as the meta holds them, without what {@link #data} adds for an item. */
    final ItemSnapshot stored() {
        return data;
    }

    private static final String BLOCK_ENTITY_DATA = "minecraft:block_entity_data";

    /** As Paper, block data goes only onto the item type the meta was read from. */
    private boolean dropsBlockData(String key) {
        return kind == MetaKind.BLOCK_STATE && !key.equals(data.typeKey());
    }

    private ItemSnapshot withoutOwnComponents(ItemSnapshot snapshot) {
        for (String component : kind.components()) {
            snapshot = snapshot.withoutComponent(component, false);
        }
        return snapshot;
    }

    /** The data {@code setItemMeta} puts on an item of {@code key}. */
    final ItemSnapshot dataOnto(String key) {
        return dropsBlockData(key) ? withoutOwnComponents(data()) : data();
    }

    /** The data for {@code setType}, which unlike {@code asMetaFor} does not convert books. */
    final ItemSnapshot retypedData(String key) {
        MetaKind target = MetaKind.of(key);
        if (kind == MetaKind.BLOCK_STATE) {
            // As Paper: contents and lock follow any type, the block entity data only a type
            // that has a block state.
            return target == MetaKind.BLOCK_STATE
                    ? stored()
                    : stored().withoutComponent(BLOCK_ENTITY_DATA, false);
        }
        boolean books =
                kind == MetaKind.BOOK && target == MetaKind.SIGNED_BOOK
                        || kind == MetaKind.SIGNED_BOOK && target == MetaKind.BOOK;
        if (!books) {
            return dataFor(key);
        }
        ItemSnapshot result = stored();
        for (String component : kind.components()) {
            result = result.withoutComponent(component, false);
        }
        return result;
    }

    /**
     * The data to put on an item of {@code key}: what only the meta's own subtype understands is
     * left out when the target has another one, and book content follows the book's form.
     */
    final ItemSnapshot dataFor(String key) {
        MetaKind target = MetaKind.of(key);
        if (dropsBlockData(key)) {
            return withoutOwnComponents(stored());
        }
        if (target == kind) {
            return stored();
        }
        if (kind == MetaKind.BOOK && target == MetaKind.SIGNED_BOOK
                || kind == MetaKind.SIGNED_BOOK && target == MetaKind.BOOK) {
            return ErisBookMeta.convert(server, data, target);
        }
        ItemSnapshot result = stored();
        boolean bannerAndShield =
                kind == MetaKind.BANNER && target == MetaKind.SHIELD
                        || kind == MetaKind.SHIELD && target == MetaKind.BANNER;
        for (String component : kind.components()) {
            if (!target.components().contains(component) || bannerAndShield) {
                result = result.withoutComponent(component, false);
            }
        }
        return result;
    }

    // --- persistent data -------------------------------------------------------------------

    private static final String CUSTOM_DATA = "minecraft:custom_data";

    /** Paper keeps an item's container in this compound of the custom data (ADR-048). */
    static final String BUKKIT_VALUES = "PublicBukkitValues";

    @SuppressWarnings("unchecked")
    static Map<String, Object> bukkitValues(ItemSnapshot snapshot) {
        String snbt = snapshot.set().get(CUSTOM_DATA);
        if (snbt != null
                && Snbt.parse(snbt) instanceof Map<?, ?> custom
                && ((Map<String, Object>) custom).get(BUKKIT_VALUES) instanceof Map<?, ?> values) {
            return (Map<String, Object>) values;
        }
        return new LinkedHashMap<>();
    }

    @Override
    public org.bukkit.persistence.PersistentDataContainer getPersistentDataContainer() {
        return new ErisPersistentDataContainer(
                new ErisDataContainerView.Store() {
                    @Override
                    public Map<String, Object> load() {
                        return bukkitValues(data);
                    }

                    @Override
                    public void save(Map<String, Object> values) {
                        Map<String, Object> custom = compound(CUSTOM_DATA);
                        if (values.isEmpty()) {
                            custom.remove(BUKKIT_VALUES);
                        } else {
                            custom.put(BUKKIT_VALUES, values);
                        }
                        if (custom.isEmpty()) {
                            clear(CUSTOM_DATA);
                        } else {
                            put(CUSTOM_DATA, custom);
                        }
                    }
                });
    }

    // --- raw component access ---------------------------------------------------------------

    final Object tree(String key) {
        String snbt = data.set().get(key);
        return snbt == null ? null : Snbt.parse(snbt);
    }

    /** A component as a compound the caller may change; empty when absent or of another form. */
    @SuppressWarnings("unchecked")
    final Map<String, Object> compound(String key) {
        return tree(key) instanceof Map<?, ?> m ? (Map<String, Object>) m : new LinkedHashMap<>();
    }

    final void put(String key, Object tree) {
        ItemFlag flag = flagOf(key);
        if (flag != null && (pendingFlags.remove(flag) || isHidden(key))) {
            tree = hidden(key, tree);
        }
        data = data.withComponent(key, Snbt.write(tree));
    }

    final void clear(String key) {
        ItemFlag flag = flagOf(key);
        if (flag != null && isHidden(key)) {
            pendingFlags.add(flag);
        }
        data = data.withoutComponent(key, false);
    }

    final Set<ItemFlag> pendingFlags() {
        return pendingFlags;
    }

    /** Takes over the flags another meta holds without a component. */
    final void copyPendingFlags(ErisItemMeta from) {
        pendingFlags.addAll(from.pendingFlags);
    }

    private static final String SHOW_IN_TOOLTIP = "show_in_tooltip";

    /** The component a flag hides through {@code show_in_tooltip}; null for the separate one. */
    private static String componentOf(ItemFlag flag) {
        return switch (flag) {
            case HIDE_ENCHANTS -> ENCHANTMENTS;
            case HIDE_ATTRIBUTES -> "minecraft:attribute_modifiers";
            case HIDE_UNBREAKABLE -> UNBREAKABLE;
            case HIDE_DESTROYS -> "minecraft:can_break";
            case HIDE_PLACED_ON -> "minecraft:can_place_on";
            case HIDE_DYE -> ErisLeatherArmorMeta.DYED;
            case HIDE_ARMOR_TRIM -> "minecraft:trim";
            case HIDE_STORED_ENCHANTS -> ErisEnchantmentStorageMeta.STORED;
            case HIDE_ADDITIONAL_TOOLTIP -> null;
        };
    }

    private static ItemFlag flagOf(String component) {
        for (ItemFlag flag : ItemFlag.values()) {
            if (component.equals(componentOf(flag))) {
                return flag;
            }
        }
        return null;
    }

    private boolean isHidden(String component) {
        return tree(component) instanceof Map<?, ?> m
                && Byte.valueOf((byte) 0).equals(m.get(SHOW_IN_TOOLTIP));
    }

    private String hiddenSnbt(String component) {
        return Snbt.write(hidden(component, tree(component)));
    }

    /**
     * A component tree with its tooltip line hidden. A component the codec also reads in a short
     * form (a list of modifiers, a colour number, one predicate, bare levels) is widened first.
     */
    @SuppressWarnings("unchecked")
    private static Object hidden(String component, Object tree) {
        String wrapper =
                switch (component) {
                    case "minecraft:attribute_modifiers" -> "modifiers";
                    case "minecraft:dyed_color" -> "rgb";
                    case "minecraft:can_break", "minecraft:can_place_on" -> "predicates";
                    case ENCHANTMENTS, "minecraft:stored_enchantments" -> "levels";
                    default -> null;
                };
        Map<String, Object> root;
        if (tree instanceof Map<?, ?> m
                && (wrapper == null || m.containsKey(wrapper) || m.containsKey(SHOW_IN_TOOLTIP))) {
            root = new LinkedHashMap<>((Map<String, Object>) m);
        } else {
            root = new LinkedHashMap<>();
            boolean single = "predicates".equals(wrapper) && !(tree instanceof List);
            root.put(wrapper, single ? List.of(tree) : tree);
        }
        root.put(SHOW_IN_TOOLTIP, (byte) 0);
        return root;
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
        // Paper answers "" for an item with no name, not null.
        return name == null ? "" : ErisText.legacy(name);
    }

    @Override
    public void setDisplayName(String name) {
        // As Paper, an empty name removes the name.
        displayName(name == null || name.isEmpty() ? null : ErisText.fromLegacy(name));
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

    @SuppressWarnings("unchecked")
    final Map<String, Object> levels(String component) {
        if (tree(component) instanceof Map<?, ?> map
                && ((Map<String, Object>) map).get("levels") instanceof Map<?, ?> levels) {
            return (Map<String, Object>) levels;
        }
        return new LinkedHashMap<>();
    }

    final void putLevels(String component, Map<String, Object> levels) {
        if (levels.isEmpty()) {
            clear(component);
            return;
        }
        Map<String, Object> root = compound(component);
        root.put("levels", levels);
        put(component, root);
    }

    final Map<Enchantment, Integer> enchantmentsOf(Map<String, Object> levels) {
        Map<Enchantment, Integer> result = new LinkedHashMap<>();
        // By key, as Paper's EnchantmentMap; Map.copyOf would shuffle it per JVM.
        for (Map.Entry<String, Object> e : new TreeMap<>(levels).entrySet()) {
            Enchantment enchantment = server.enchantment(e.getKey());
            if (enchantment != null && e.getValue() instanceof Number n) {
                result.put(enchantment, n.intValue());
            }
        }
        return Collections.unmodifiableMap(result);
    }

    final boolean addTo(
            String component, Enchantment enchantment, int level, boolean ignoreLevelRestriction) {
        Objects.requireNonNull(enchantment, "Enchantment cannot be null");
        if (!ignoreLevelRestriction
                && (level < enchantment.getStartLevel() || level > enchantment.getMaxLevel())) {
            return false;
        }
        Map<String, Object> levels = levels(component);
        Object old = levels.put(enchantment.getKey().asString(), level);
        putLevels(component, levels);
        return old == null || ((Number) old).intValue() != level;
    }

    @Override
    public boolean hasEnchants() {
        return !levels(ENCHANTMENTS).isEmpty();
    }

    @Override
    public boolean hasEnchant(Enchantment enchantment) {
        return levels(ENCHANTMENTS).containsKey(enchantment.getKey().asString());
    }

    @Override
    public int getEnchantLevel(Enchantment enchantment) {
        return levels(ENCHANTMENTS).get(enchantment.getKey().asString()) instanceof Number n
                ? n.intValue()
                : 0;
    }

    @Override
    public Map<Enchantment, Integer> getEnchants() {
        return enchantmentsOf(levels(ENCHANTMENTS));
    }

    @Override
    public boolean addEnchant(Enchantment enchantment, int level, boolean ignoreLevelRestriction) {
        return addTo(ENCHANTMENTS, enchantment, level, ignoreLevelRestriction);
    }

    @Override
    public boolean removeEnchant(Enchantment enchantment) {
        Map<String, Object> levels = levels(ENCHANTMENTS);
        boolean had = levels.remove(enchantment.getKey().asString()) != null;
        if (had) {
            putLevels(ENCHANTMENTS, levels);
        }
        return had;
    }

    @Override
    public void removeEnchantments() {
        clear(ENCHANTMENTS);
    }

    @Override
    public boolean hasConflictingEnchant(Enchantment enchantment) {
        return getEnchants().keySet().stream().anyMatch(e -> e.conflictsWith(enchantment));
    }

    // --- flags and the rest -----------------------------------------------------------------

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
        String component = componentOf(flag);
        if (component == null) {
            return data.set().containsKey(HIDE_ADDITIONAL);
        }
        return pendingFlags.contains(flag) || isHidden(component);
    }

    @Override
    public void addItemFlags(ItemFlag... flags) {
        for (ItemFlag flag : flags) {
            String component = componentOf(flag);
            if (component == null) {
                put(HIDE_ADDITIONAL, new LinkedHashMap<>());
            } else if (data.set().containsKey(component)) {
                data = data.withComponent(component, hiddenSnbt(component));
            } else {
                pendingFlags.add(flag);
            }
        }
    }

    @Override
    public void removeItemFlags(ItemFlag... flags) {
        for (ItemFlag flag : flags) {
            String component = componentOf(flag);
            if (component == null) {
                clear(HIDE_ADDITIONAL);
                continue;
            }
            pendingFlags.remove(flag);
            if (isHidden(component)) {
                Map<String, Object> root = compound(component);
                root.remove(SHOW_IN_TOOLTIP);
                data = data.withComponent(component, Snbt.write(root));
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
        ErisItemMeta copy = of(server, data);
        copy.copyPendingFlags(this);
        return copy;
    }

    @Override
    public boolean equals(Object o) {
        return o instanceof ErisItemMeta other
                && kind == other.kind
                && canonical(data().set()).equals(canonical(other.data().set()))
                && data().removed().equals(other.data().removed())
                && pendingFlags.equals(other.pendingFlags);
    }

    @Override
    public int hashCode() {
        return Objects.hash(canonical(data().set()), data().removed(), pendingFlags);
    }

    /** The components with their SNBT in one spelling, whoever wrote it. */
    private static Map<String, String> canonical(Map<String, String> components) {
        Map<String, String> result = new HashMap<>();
        components.forEach((key, value) -> {
            String text = value;
            try {
                text = Snbt.write(Snbt.parse(value));
            } catch (RuntimeException e) {
                // Compared as written.
            }
            result.put(key, text);
        });
        return result;
    }

    @Override
    public String toString() {
        return "ItemMeta" + data.set();
    }

    /** Whether the meta carries no component at all (Paper's {@code isEmpty}). */
    boolean isEmptyMeta() {
        return data.set().isEmpty() && data.removed().isEmpty() && pendingFlags.isEmpty();
    }

    @Override
    public Map<String, Object> serialize() {
        Map<String, Object> paper = PaperMetaFormat.write(this);
        if (paper != null) {
            return paper;
        }
        // A mod item or component: Paper could not read it, so Eris's own form keeps it opaque.
        Map<String, Object> map = new LinkedHashMap<>();
        map.put("meta-type", "UNSPECIFIC");
        map.put("eris-type", data.typeKey());
        Map<String, Object> saved = new LinkedHashMap<>();
        // Sorted: the snapshot's maps iterate in a per-JVM order.
        new TreeMap<>(data().set())
                .forEach((key, value) -> saved.put(key, SavedTypes.savable(value)));
        map.put("eris-components", saved);
        map.put("eris-removed", new ArrayList<>(new TreeSet<>(data.removed())));
        if (!pendingFlags.isEmpty()) {
            map.put("eris-flags", pendingFlags.stream().map(Enum::name).toList());
        }
        return map;
    }

    /** Called by Bukkit's configuration serialization with the map {@link #serialize} wrote. */
    public static ConfigurationSerializable deserialize(Map<String, Object> map) {
        ErisServer server = (ErisServer) org.bukkit.Bukkit.getServer();
        if (!map.containsKey("eris-components")) {
            return PaperMetaFormat.read(server, map);
        }
        String type = SavedTypes.text(map.getOrDefault("eris-type", "minecraft:air"));
        Map<String, String> components = new HashMap<>();
        Object raw = map.get("eris-components");
        if (raw instanceof Map<?, ?> m) {
            m.forEach((k, v) -> components.put(SavedTypes.text(k), SavedTypes.text(v)));
        }
        Set<String> removed = new java.util.HashSet<>();
        if (map.get("eris-removed") instanceof List<?> l) {
            l.forEach(v -> removed.add(SavedTypes.text(v)));
        }
        ErisItemMeta meta = of(server, new ItemSnapshot(type, 1, components, removed, null));
        if (map.get("eris-flags") instanceof List<?> flags) {
            flags.forEach(v -> meta.pendingFlags.add(ItemFlag.valueOf(SavedTypes.text(v))));
        }
        return meta;
    }

    /** Names the enchantments of an info list; used by tests. */
    static NamespacedKey keyOf(EnchantmentInfo info) {
        return NamespacedKey.fromString(info.key());
    }
}
