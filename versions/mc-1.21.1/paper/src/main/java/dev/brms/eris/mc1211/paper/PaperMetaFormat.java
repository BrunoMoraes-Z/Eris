// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.paper;

import dev.brms.eris.bridge.ItemSnapshot;
import java.util.ArrayList;
import java.util.Base64;
import java.util.Comparator;
import java.util.EnumSet;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.TreeSet;
import java.util.concurrent.ConcurrentHashMap;
import java.util.regex.Pattern;
import org.bukkit.Color;
import org.bukkit.FireworkEffect;
import org.bukkit.attribute.AttributeModifier;
import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.inventory.ItemFlag;
import org.bukkit.inventory.ItemStack;
import org.bukkit.potion.PotionEffect;

/**
 * The {@code ItemMeta} map that Paper 1.21.1 writes ({@code CraftMetaItem} and its subclasses, the
 * {@code SerializableMeta} types), read into item components and written from them.
 *
 * <p>Reading: every key is turned into its component. A key that cannot be turned into one is not
 * lost: it is kept, as YAML, in the {@code ErisPaperData} string of the item's custom data and
 * written back under its own name the next time the meta is saved.
 *
 * <p>Writing: the keys Paper's generic meta reads, and every other component in the {@code
 * unhandled} blob (gzipped NBT), which Paper applies to the item as it is. {@code eris-type} tells
 * Eris which item the meta was read from; Paper ignores it.
 */
final class PaperMetaFormat {

    /** The custom data entry that carries what could not be read. */
    static final String KEPT = "ErisPaperData";

    private static final String CUSTOM_DATA = "minecraft:custom_data";

    private static final Set<String> ITEM_HOLDERS =
            Set.of(
                    "minecraft:container",
                    "minecraft:bundle_contents",
                    "minecraft:charged_projectiles");

    /** The kept entry of components the game refused, by component id. */
    private static final String REFUSED = "eris-refused";

    private static final String PDC = "PublicBukkitValues";
    private static final Set<String> WARNED = ConcurrentHashMap.newKeySet();

    private PaperMetaFormat() {}

    /** Whether the stack can be given to Paper: a vanilla item with vanilla components only. */
    static boolean isVanilla(ItemSnapshot data) {
        return (ItemSnapshot.EMPTY_KEY.equals(data.typeKey())
                        || MaterialMapping.isVanilla(data.typeKey()))
                && data.set().keySet().stream().allMatch(k -> k.startsWith("minecraft:"))
                && data.removed().stream().allMatch(k -> k.startsWith("minecraft:"));
    }

    // --- gzipped NBT ---------------------------------------------------------------------------

    /** What a blob may expand to; more than the game lets an item be. */
    private static final int MAX_NBT = 64 << 20;

    static boolean isGzip(byte[] data) {
        return data.length > 2 && data[0] == (byte) 0x1f && data[1] == (byte) 0x8b;
    }

    static Map<String, Object> readGzip(byte[] data) {
        try (java.util.zip.GZIPInputStream in =
                new java.util.zip.GZIPInputStream(new java.io.ByteArrayInputStream(data))) {
            byte[] bytes = in.readNBytes(MAX_NBT + 1);
            if (bytes.length > MAX_NBT) {
                throw new IllegalArgumentException("NBT too large");
            }
            return NbtBytes.read(bytes);
        } catch (java.io.IOException e) {
            throw new IllegalArgumentException("Not gzipped NBT: " + e.getMessage(), e);
        }
    }

    static byte[] writeGzip(Map<String, Object> root) throws java.io.IOException {
        java.io.ByteArrayOutputStream bytes = new java.io.ByteArrayOutputStream();
        try (java.util.zip.GZIPOutputStream out = new java.util.zip.GZIPOutputStream(bytes)) {
            out.write(NbtBytes.write(root));
        }
        return bytes.toByteArray();
    }

    // --- reading -------------------------------------------------------------------------------

    static ErisItemMeta read(ErisServer server, Map<String, Object> map) {
        Reader reader = new Reader(server, new LinkedHashMap<>(map));
        return reader.read();
    }

    /** A meta-type as the item whose meta Eris builds for it. */
    private static String itemOf(String metaType, Map<String, Object> map) {
        return switch (metaType) {
            case "BOOK" -> "minecraft:writable_book";
            case "BOOK_SIGNED" -> "minecraft:written_book";
            case "POTION" -> "minecraft:potion";
            case "FIREWORK" -> "minecraft:firework_rocket";
            case "FIREWORK_EFFECT" -> "minecraft:firework_star";
            case "SKULL" -> "minecraft:player_head";
            case "ENCHANTED" -> "minecraft:enchanted_book";
            case "LEATHER_ARMOR" -> "minecraft:leather_horse_armor";
            case "COLORABLE_ARMOR" -> "minecraft:leather_chestplate";
            case "BANNER" -> "minecraft:white_banner";
            case "SHIELD" -> "minecraft:shield";
            case "CROSSBOW" -> "minecraft:crossbow";
            case "TILE_ENTITY" ->
                    map.get("blockMaterial") != null
                            ? "minecraft:"
                                    + SavedTypes.text(map.get("blockMaterial"))
                                            .toLowerCase(Locale.ROOT)
                            : ItemSnapshot.EMPTY_KEY;
            default -> ItemSnapshot.EMPTY_KEY;
        };
    }

    private static final class Reader {
        private final ErisServer server;
        private final Map<String, Object> map;
        private String type;
        private final Map<String, Object> components = new LinkedHashMap<>();
        private final Map<String, String> raw = new LinkedHashMap<>();
        private final Set<String> removed = new LinkedHashSet<>();
        private final Map<String, Object> kept = new LinkedHashMap<>();
        private final Set<ItemFlag> flags = new LinkedHashSet<>();
        private Map<String, Object> customData = new LinkedHashMap<>();

        Reader(ErisServer server, Map<String, Object> map) {
            this.server = server;
            this.map = map;
        }

        ErisItemMeta read() {
            map.remove("==");
            String metaType = SavedTypes.text(map.getOrDefault("meta-type", "UNSPECIFIC"));
            Object ownType = map.remove("eris-type");
            type = ownType != null ? SavedTypes.text(ownType) : itemOf(metaType, map);
            map.remove("meta-type");
            map.remove("v");
            map.remove("blockMaterial");

            // The blobs first: the other keys win over what they hold.
            key("unhandled", this::unhandled);
            key("internal", this::internal);
            key("custom", value -> customData.putAll(blob(value)));
            for (String key : new ArrayList<>(map.keySet())) {
                key(key, value -> one(key, value, type));
            }
            keptFromCustomData();
            validate();

            if (!kept.isEmpty()) {
                if (customData.containsKey(KEPT)) {
                    // Damaged or not ours, and in the way: under a free name beside it.
                    int n = 1;
                    while (customData.containsKey(KEPT + n)) {
                        n++;
                    }
                    customData.put(KEPT + n, customData.remove(KEPT));
                }
                customData.put(KEPT, saveKept(kept));
            }
            if (!customData.isEmpty()) {
                components.put(CUSTOM_DATA, customData);
            }
            Map<String, String> set = new LinkedHashMap<>();
            components.forEach((key, value) -> set.put(key, Snbt.write(value)));
            raw.forEach(set::putIfAbsent);
            ErisItemMeta meta =
                    ErisItemMeta.of(server, new ItemSnapshot(type, 1, set, removed, null));
            meta.addItemFlags(flags.toArray(ItemFlag[]::new));
            return meta;
        }

        /**
         * Keeps a component the game would refuse (a trim or instrument of a data pack that is not
         * loaded): with it the whole item could not be given to anyone. The game is asked on the
         * main thread only; a file read elsewhere keeps the component, and using the item then
         * fails loudly.
         */
        private void validate() {
            if (!server.isPrimaryThread() || !accepted("minecraft:stone", null, null)) {
                return;
            }
            Set<String> refused = new LinkedHashSet<>();
            for (String component : new ArrayList<>(components.keySet())) {
                // What holds items is never set aside whole: one item of a removed mod would take
                // the good ones with it. It stays, and using the item fails loudly.
                if (component.equals(CUSTOM_DATA) || holdsItems(component)) {
                    continue;
                }
                String snbt = Snbt.write(components.get(component));
                // A sword for what needs an item that does not stack, stone for the rest.
                if (!accepted("minecraft:stone", component, snbt)
                        && !accepted("minecraft:diamond_sword", component, snbt)) {
                    components.remove(component);
                    refused.add(component);
                    keepRefused(component, snbt);
                }
            }
            if (!refused.isEmpty()) {
                warn(REFUSED, new IllegalArgumentException("Refused by the game: " + refused));
            }
        }

        private boolean holdsItems(String component) {
            return ITEM_HOLDERS.contains(component)
                    || component.equals("minecraft:food")
                            && components.get(component) instanceof Map<?, ?> food
                            && food.containsKey("using_converts_to");
        }

        /** Keeps a component value beside any kept earlier under the same id. */
        @SuppressWarnings("unchecked")
        private void keepRefused(String component, String snbt) {
            Map<String, Object> all =
                    (Map<String, Object>) kept.computeIfAbsent(REFUSED, k -> new LinkedHashMap<>());
            List<Object> values = list(all.get(component));
            if (!values.contains(snbt)) {
                values.add(snbt);
            }
            all.put(component, values);
        }

        private static List<Object> list(Object value) {
            if (value instanceof List<?> l) {
                return new ArrayList<>(l);
            }
            return value == null ? new ArrayList<>() : new ArrayList<>(List.of(value));
        }

        private boolean accepted(String item, String component, String snbt) {
            String components =
                    component == null ? "" : ",components:{\"" + component + "\":" + snbt + "}";
            return server.bridge()
                    .items()
                    .fromSnbt("{id:\"" + item + "\",count:1" + components + "}")
                    .isPresent();
        }

        private interface Step {
            void apply(Object value);
        }

        /** Reads one key; whatever it cannot read is kept. */
        private void key(String key, Step step) {
            if (!map.containsKey(key)) {
                return;
            }
            Object value = map.remove(key);
            try {
                step.apply(value);
            } catch (RuntimeException | LinkageError e) {
                keep(key, value, e);
            }
        }

        private void keep(String key, Object value, Throwable cause) {
            kept.put(key, value);
            warn(key, cause);
        }

        private void warn(String key, Throwable cause) {
            if (WARNED.add(key)) {
                server.getLogger()
                        .warning(
                                "Item data \""
                                        + key
                                        + "\" of a saved item cannot be read; it is kept and saved"
                                        + " again ("
                                        + cause.getMessage()
                                        + ")");
            }
        }

        /** Data an earlier read kept, met again as the custom data of a meta written by Eris. */
        private void keptFromCustomData() {
            if (!(customData.get(KEPT) instanceof String yaml)) {
                return; // Not ours: it stays where it is.
            }
            Map<String, Object> loaded;
            try {
                loaded = loadKept(yaml);
            } catch (RuntimeException e) {
                warn(KEPT, e);
                return; // Damaged: the same.
            }
            customData.remove(KEPT);
            Map<String, Object> again = new LinkedHashMap<>();
            loaded.forEach((key, value) -> {
                // Read again: the server may know it now.
                if (kept.containsKey(key)) {
                    again.put(key, value);
                } else {
                    reread(key, value);
                }
            });
            again.forEach((key, value) -> {
                Object merged = merge(kept.get(key), value);
                kept.put(key, merged != null ? merged : value);
            });
        }

        /**
         * Reads data an earlier read kept. When it would change what the meta has by now, it stays
         * kept instead.
         */
        private void reread(String key, Object value) {
            Map<String, String> before = new LinkedHashMap<>();
            components.forEach((id, tree) -> before.put(id, Snbt.write(tree)));
            map.put(key, value);
            key(key, v -> one(key, v, type));
            boolean replaced = false;
            for (Map.Entry<String, String> had : before.entrySet()) {
                Object old = Snbt.parse(had.getValue());
                if (!preserved(old, components.get(had.getKey()))) {
                    components.put(had.getKey(), old);
                    replaced = true;
                }
            }
            if (replaced) {
                kept.put(key, value);
            }
        }

        /** Whether everything in {@code old} is still there, unchanged. */
        private static boolean preserved(Object old, Object now) {
            if (old instanceof Map<?, ?> a && now instanceof Map<?, ?> b) {
                return a.entrySet().stream()
                        .allMatch(e -> preserved(e.getValue(), b.get(e.getKey())));
            }
            return now != null && Snbt.write(old).equals(Snbt.write(now));
        }

        private void one(String key, Object value, String type) {
            switch (key) {
                case "display-name" -> components.put(ErisItemMeta.CUSTOM_NAME, json(value));
                case "item-name" -> components.put(ErisItemMeta.ITEM_NAME, strictJson(value));
                case "lore" -> components.put(ErisItemMeta.LORE, each(value, Reader::json));
                case "custom-model-data" ->
                        components.put(ErisItemMeta.CUSTOM_MODEL_DATA, integer(value));
                case "repair-cost" -> components.put(ErisItemMeta.REPAIR_COST, integer(value));
                case "Damage" -> components.put(ErisItemMeta.DAMAGE, integer(value));
                case "max-damage" -> components.put(ErisItemMeta.MAX_DAMAGE, integer(value));
                case "max-stack-size" -> components.put("minecraft:max_stack_size", integer(value));
                case "enchants" -> levels(ErisItemMeta.ENCHANTMENTS, key, value);
                case "stored-enchants" -> levels("minecraft:stored_enchantments", key, value);
                case "attribute-modifiers" -> modifiers(value);
                case "ItemFlags" -> {
                    for (Object flag : (Iterable<?>) value) {
                        flags.add(ItemFlag.valueOf(SavedTypes.text(flag)));
                    }
                }
                case "hide-tool-tip" -> marker("minecraft:hide_tooltip", value);
                case "Unbreakable" -> marker(ErisItemMeta.UNBREAKABLE, value);
                case "fire-resistant" -> marker("minecraft:fire_resistant", value);
                case "enchantment-glint-override" ->
                        components.put("minecraft:enchantment_glint_override", bool(value));
                case "rarity" -> {
                    String rarity = SavedTypes.text(value).toLowerCase(Locale.ROOT);
                    if (!RARITIES.contains(rarity)) {
                        throw new IllegalArgumentException("Unknown rarity " + rarity);
                    }
                    components.put("minecraft:rarity", rarity);
                }
                case "food" -> components.put("minecraft:food", food(value));
                case "tool" -> components.put("minecraft:tool", tool(value));
                case "jukebox-playable" ->
                        components.put("minecraft:jukebox_playable", jukebox(value));
                case "removed" -> {
                    for (Object component : (Iterable<?>) value) {
                        removed.add(namespaced(SavedTypes.text(component)));
                    }
                }
                case "PublicBukkitValues" -> customData.put(PDC, pdc(value));
                case "BlockStateTag" -> {
                    Map<String, Object> state = new LinkedHashMap<>();
                    ((Map<?, ?>) value)
                            .forEach((k, v) -> state.put(SavedTypes.text(k), SavedTypes.text(v)));
                    components.put("minecraft:block_state", state);
                }
                case "trim" -> {
                    Map<?, ?> trim = (Map<?, ?>) value;
                    Map<String, Object> out = new LinkedHashMap<>();
                    out.put("material", namespaced(SavedTypes.text(require(trim, "material"))));
                    out.put("pattern", namespaced(SavedTypes.text(require(trim, "pattern"))));
                    components.put("minecraft:trim", out);
                }
                case "color" ->
                        components.put(
                                ErisLeatherArmorMeta.DYED,
                                compound("rgb", ((Color) value).asRGB()));
                case "skull-owner" -> profile(value);
                case "note_block_sound" ->
                        components.put(
                                "minecraft:note_block_sound", namespaced(SavedTypes.text(value)));
                case "title" -> book().put("title", compound("raw", SavedTypes.text(value)));
                case "author" -> book().put("author", SavedTypes.text(value));
                case "resolved" -> {
                    // The codec's default is left out, as the game does.
                    if (bool(value) == 1) {
                        book().put("resolved", (byte) 1);
                    }
                }
                case "generation" -> {
                    if (integer(value) != 0) {
                        book().put("generation", integer(value));
                    }
                }
                case "pages" -> pages(value, type);
                case "potion-type" -> potion().put("potion", namespaced(SavedTypes.text(value)));
                case "custom-color" -> potion().put("custom_color", ((Color) value).asRGB());
                case "custom-effects" ->
                        potion().put("custom_effects", each(value, e -> effect((PotionEffect) e)));
                case "patterns" ->
                        components.put(
                                ErisBannerMeta.PATTERNS,
                                each(value, p -> pattern((org.bukkit.block.banner.Pattern) p)));
                case "base-color" ->
                        components.put(
                                "minecraft:base_color",
                                SavedTypes.text(value).toLowerCase(Locale.ROOT));
                case "power" ->
                        section(ErisFireworkMeta.FIREWORKS)
                                .put("flight_duration", (byte) (int) integer(value));
                case "firework-effects" ->
                        section(ErisFireworkMeta.FIREWORKS)
                                .put("explosions", each(value, e -> explosion((FireworkEffect) e)));
                case "firework-effect" ->
                        components.put(
                                "minecraft:firework_explosion", explosion((FireworkEffect) value));
                case "map-id" -> components.put("minecraft:map_id", integer(value));
                case "display-map-color" ->
                        components.put("minecraft:map_color", ((Color) value).asRGB());
                case "charged-projectiles" ->
                        components.put("minecraft:charged_projectiles", each(value, this::stack));
                case "items" ->
                        components.put("minecraft:bundle_contents", each(value, this::stack));
                // The projectiles say the same.
                case "charged" -> {
                    if (bool(value) == 1
                            && !map.containsKey("charged-projectiles")
                            && !components.containsKey("minecraft:charged_projectiles")) {
                        throw new IllegalArgumentException("Charged without projectiles");
                    }
                }
                case "instrument" ->
                        components.put("minecraft:instrument", namespaced(SavedTypes.text(value)));
                case "ominous-bottle-amplifier" ->
                        components.put("minecraft:ominous_bottle_amplifier", integer(value));
                case "effects" ->
                        components.put(
                                "minecraft:suspicious_stew_effects",
                                each(value, e -> stew((PotionEffect) e)));
                case "Recipes" ->
                        components.put(
                                "minecraft:recipes",
                                each(value, r -> namespaced(SavedTypes.text(r))));
                case "fish-variant" ->
                        section("minecraft:bucket_entity_data")
                                .putIfAbsent("BucketVariantTag", integer(value));
                case "axolotl-variant" ->
                        section("minecraft:bucket_entity_data")
                                .putIfAbsent("Variant", integer(value));
                case "entity-tag" -> section("minecraft:entity_data").putAll(blob(value));
                case "entity-id" ->
                        section("minecraft:entity_data").put("id", SavedTypes.text(value));
                case "invisible" -> entityFlag("Invisible", value);
                case "no-base-plate" -> entityFlag("NoBasePlate", value);
                case "show-arms" -> entityFlag("ShowArms", value);
                case "small" -> entityFlag("Small", value);
                case "marker" -> entityFlag("Marker", value);
                case "LodestonePosWorld" -> lodestone().put("dimension", SavedTypes.text(value));
                case "LodestonePosX" -> position(0, value);
                case "LodestonePosY" -> position(1, value);
                case "LodestonePosZ" -> position(2, value);
                case "LodestoneTracked" ->
                        section("minecraft:lodestone_tracker").put("tracked", bool(value));
                // A component the meta has now stays; the kept one waits beside it.
                case REFUSED ->
                        ((Map<?, ?>) value)
                                .forEach((id, values) -> {
                                    String component = SavedTypes.text(id);
                                    for (Object element : list(values)) {
                                        String snbt = SavedTypes.text(element);
                                        if (components.containsKey(component)) {
                                            keepRefused(component, snbt);
                                        } else {
                                            components.put(component, Snbt.parse(snbt));
                                        }
                                    }
                                });
                default -> throw new IllegalArgumentException("Unknown item data " + key);
            }
        }

        // --- the blobs ---------------------------------------------------------------------

        private static Map<String, Object> blob(Object value) {
            return readGzip(Base64.getDecoder().decode(SavedTypes.text(value)));
        }

        private void unhandled(Object value) {
            blob(value)
                    .forEach((key, tree) -> {
                        if (key.startsWith("!")) {
                            removed.add(key.substring(1));
                        } else {
                            components.put(key, tree);
                        }
                    });
        }

        @SuppressWarnings("unchecked")
        private void internal(Object value) {
            blob(value)
                    .forEach((key, tree) -> {
                        switch (key) {
                            case "block-entity-components" ->
                                    components.putAll((Map<String, Object>) tree);
                            case "block-entity-tag" ->
                                    components.put("minecraft:block_entity_data", tree);
                            case "bucket-entity-tag" ->
                                    components.put("minecraft:bucket_entity_data", tree);
                            case "entity-tag", "EntityTag" ->
                                    components.put("minecraft:entity_data", tree);
                            default ->
                                    throw new IllegalArgumentException(
                                            "Unknown internal item data " + key);
                        }
                    });
        }

        // --- values ------------------------------------------------------------------------

        @SuppressWarnings("unchecked")
        private Map<String, Object> section(String component) {
            return (Map<String, Object>)
                    components.computeIfAbsent(component, k -> new LinkedHashMap<>());
        }

        private Map<String, Object> book() {
            return section("minecraft:written_book_content");
        }

        private Map<String, Object> potion() {
            return section("minecraft:potion_contents");
        }

        @SuppressWarnings("unchecked")
        private Map<String, Object> lodestone() {
            return (Map<String, Object>)
                    section("minecraft:lodestone_tracker")
                            .computeIfAbsent("target", k -> new LinkedHashMap<>());
        }

        private void position(int axis, Object value) {
            Map<String, Object> target = lodestone();
            int[] pos = (int[]) target.computeIfAbsent("pos", k -> new int[3]);
            pos[axis] = integer(value);
        }

        private void entityFlag(String name, Object value) {
            if (bool(value) == 1) {
                section("minecraft:entity_data").put(name, (byte) 1);
            }
        }

        private void marker(String component, Object value) {
            if (bool(value) == 1) {
                components.putIfAbsent(component, new LinkedHashMap<>());
            }
        }

        private static Integer integer(Object value) {
            return ((Number) value).intValue();
        }

        private static byte bool(Object value) {
            return (byte) (((Boolean) value) ? 1 : 0);
        }

        private static Object require(Map<?, ?> map, String key) {
            Object value = map.get(key);
            if (value == null) {
                throw new IllegalArgumentException("Missing " + key);
            }
            return value;
        }

        private static Map<String, Object> compound(String key, Object value) {
            Map<String, Object> result = new LinkedHashMap<>();
            result.put(key, value);
            return result;
        }

        private static List<Object> each(Object value, java.util.function.Function<Object, ?> to) {
            List<Object> result = new ArrayList<>();
            for (Object element : (Iterable<?>) value) {
                result.add(to.apply(element));
            }
            return result;
        }

        /**
         * As Paper's {@code fromJSONOrString}: whatever its lenient JSON reader takes is a text
         * component (a bare word too), everything else is legacy text. A JSON object or array the
         * API cannot parse (a mod's content type, a relative block position) stays as it is: only
         * the game reads it.
         */
        private static String json(Object value) {
            String text = SavedTypes.text(value);
            String component = componentJson(text);
            if (component != null) {
                return component;
            }
            if (isJsonStructure(text)) {
                return text;
            }
            if (text.indexOf('\u00a7') < 0) {
                // The tree Paper makes of text without codes.
                Map<String, Object> root = new LinkedHashMap<>();
                root.put("text", "");
                root.put("extra", List.of(text));
                return new com.google.gson.Gson().toJson(root);
            }
            return (String) Snbt.parse(ErisText.write(ErisText.fromLegacy(text)));
        }

        /** Paper reads an item name as JSON only; other text is kept, not guessed at. */
        private static String strictJson(Object value) {
            String text = SavedTypes.text(value);
            String component = componentJson(text);
            if (component == null && isJsonStructure(text)) {
                return text;
            }
            if (component == null) {
                throw new IllegalArgumentException("Not a text component: " + value);
            }
            return component;
        }

        /** Whether the text is exactly one object or array of strict JSON. */
        private static boolean isJsonStructure(String text) {
            try (com.google.gson.stream.JsonReader json =
                    new com.google.gson.stream.JsonReader(new java.io.StringReader(text))) {
                var first = json.peek();
                if (first != com.google.gson.stream.JsonToken.BEGIN_OBJECT
                        && first != com.google.gson.stream.JsonToken.BEGIN_ARRAY) {
                    return false;
                }
                json.skipValue();
                return json.peek() == com.google.gson.stream.JsonToken.END_DOCUMENT;
            } catch (java.io.IOException | RuntimeException e) {
                return false;
            }
        }

        /** The JSON of the component the text is, or null when it is none. */
        private static String componentJson(String text) {
            var gson = net.kyori.adventure.text.serializer.gson.GsonComponentSerializer.gson();
            try {
                net.kyori.adventure.text.Component component = gson.deserialize(text);
                if (component == null) {
                    return null;
                }
                String start = text.stripLeading();
                return start.startsWith("{") || start.startsWith("[") || start.startsWith("\"")
                        ? text
                        : gson.serialize(component);
            } catch (RuntimeException e) {
                return null;
            }
        }

        /** Applies the enchantments the server has; the others are kept under the same key. */
        @SuppressWarnings("unchecked")
        private void levels(String component, String key, Object value) {
            Map<String, Object> known = new LinkedHashMap<>();
            Map<Object, Object> unknown = new LinkedHashMap<>();
            for (Map.Entry<?, ?> entry : ((Map<?, ?>) value).entrySet()) {
                String name = enchantmentKey(SavedTypes.text(entry.getKey()));
                if (server.enchantment(name) != null && entry.getValue() instanceof Number n) {
                    known.put(name, n.intValue());
                } else {
                    unknown.put(entry.getKey(), entry.getValue());
                }
            }
            if (!known.isEmpty()) {
                Map<String, Object> levels =
                        (Map<String, Object>)
                                section(component)
                                        .computeIfAbsent("levels", k -> new LinkedHashMap<>());
                known.forEach(levels::putIfAbsent);
            }
            if (!unknown.isEmpty()) {
                keep(key, unknown, new IllegalArgumentException("Unknown: " + unknown.keySet()));
            }
        }

        private void modifiers(Object value) {
            List<Object> modifiers = new ArrayList<>();
            for (Map.Entry<?, ?> entry : ((Map<?, ?>) value).entrySet()) {
                String attribute = attributeKey(SavedTypes.text(entry.getKey()));
                for (Object element : (Iterable<?>) entry.getValue()) {
                    AttributeModifier modifier = (AttributeModifier) element;
                    Map<String, Object> out = new LinkedHashMap<>();
                    out.put("type", attribute);
                    out.put("id", modifier.getKey().asString());
                    out.put("amount", modifier.getAmount());
                    out.put("operation", OPERATIONS[modifier.getOperation().ordinal()]);
                    String slot = modifier.getSlotGroup().toString();
                    if (!"any".equals(slot)) {
                        out.put("slot", slot);
                    }
                    modifiers.add(out);
                }
            }
            section("minecraft:attribute_modifiers").put("modifiers", modifiers);
        }

        @SuppressWarnings("unchecked")
        private Map<String, Object> food(Object value) {
            Map<String, Object> saved = ((PaperSavedComponents.Food) value).values();
            Map<String, Object> out = new LinkedHashMap<>();
            saved.forEach((key, v) -> {
                switch (key) {
                    case "nutrition" -> out.put("nutrition", integer(v));
                    case "saturation" -> out.put("saturation", ((Number) v).floatValue());
                    case "can-always-eat" -> out.put("can_always_eat", bool(v));
                    case "eat-seconds" -> out.put("eat_seconds", ((Number) v).floatValue());
                    case "using-converts-to" -> {
                        if (v != null) {
                            out.put("using_converts_to", stack(v));
                        }
                    }
                    case "effects" ->
                            out.put(
                                    "effects",
                                    each(
                                            v,
                                            e -> {
                                                Map<String, Object> effect =
                                                        ((PaperSavedComponents.FoodEffect) e)
                                                                .values();
                                                Map<String, Object> o = new LinkedHashMap<>();
                                                o.put(
                                                        "effect",
                                                        effect(
                                                                (PotionEffect)
                                                                        require(effect, "effect")));
                                                o.put(
                                                        "probability",
                                                        ((Number) require(effect, "probability"))
                                                                .floatValue());
                                                return o;
                                            }));
                    default -> throw new IllegalArgumentException("Unknown food data " + key);
                }
            });
            return out;
        }

        private Map<String, Object> tool(Object value) {
            Map<String, Object> saved = ((PaperSavedComponents.Tool) value).values();
            Map<String, Object> out = new LinkedHashMap<>();
            saved.forEach((key, v) -> {
                switch (key) {
                    case "default-mining-speed" ->
                            out.put("default_mining_speed", ((Number) v).floatValue());
                    case "damage-per-block" -> out.put("damage_per_block", integer(v));
                    case "rules" -> out.put("rules", each(v, Reader::rule));
                    default -> throw new IllegalArgumentException("Unknown tool data " + key);
                }
            });
            out.putIfAbsent("rules", new ArrayList<>());
            return out;
        }

        private static Map<String, Object> rule(Object value) {
            Map<String, Object> saved = ((PaperSavedComponents.ToolRule) value).values();
            Map<String, Object> out = new LinkedHashMap<>();
            saved.forEach((key, v) -> {
                switch (key) {
                    case "blocks" ->
                            out.put(
                                    "blocks",
                                    v instanceof Iterable<?>
                                            ? each(v, SavedTypes::text)
                                            : SavedTypes.text(v));
                    case "speed" -> out.put("speed", ((Number) v).floatValue());
                    case "correct-for-drops" -> out.put("correct_for_drops", bool(v));
                    default -> throw new IllegalArgumentException("Unknown rule data " + key);
                }
            });
            return out;
        }

        private static Map<String, Object> jukebox(Object value) {
            Map<String, Object> saved = ((PaperSavedComponents.JukeboxPlayable) value).values();
            Map<String, Object> out = new LinkedHashMap<>();
            out.put("song", SavedTypes.text(require(saved, "song")));
            if (Boolean.FALSE.equals(saved.get("show-in-tooltip"))) {
                out.put("show_in_tooltip", (byte) 0);
            }
            return out;
        }

        /** An owner the game cannot hold throws, so {@link #key} keeps the saved value. */
        private void profile(Object value) {
            if (value == null) {
                return;
            }
            if (!(value instanceof ErisPlayerProfile profile)) {
                // A file of before profiles held the name only.
                String name = SavedTypes.text(value);
                components.put(
                        ErisSkullMeta.PROFILE, compound("name", ErisPlayerProfile.checkName(name)));
                return;
            }
            ErisSkullMeta skull =
                    new ErisSkullMeta(server, ItemSnapshot.of("minecraft:player_head", 1));
            skull.setPlayerProfile(profile);
            components.put(ErisSkullMeta.PROFILE, skull.tree(ErisSkullMeta.PROFILE));
        }

        private void pages(Object value, String type) {
            boolean signed = MetaKind.of(type) == MetaKind.SIGNED_BOOK;
            List<Object> pages =
                    each(
                            value,
                            page -> compound("raw", signed ? json(page) : SavedTypes.text(page)));
            (signed ? book() : section("minecraft:writable_book_content")).put("pages", pages);
        }

        private Map<String, Object> stack(Object value) {
            ItemSnapshot item = server.items().snapshotOf((ItemStack) value);
            if (item.isEmpty()) {
                throw new IllegalArgumentException("Empty nested item");
            }
            return nestedStack(item);
        }

        private static Map<String, Object> effect(PotionEffect effect) {
            Map<String, Object> out = new LinkedHashMap<>();
            out.put("id", effect.getType().getKey().asString());
            out.put("amplifier", (byte) effect.getAmplifier());
            out.put("duration", effect.getDuration());
            out.put("ambient", (byte) (effect.isAmbient() ? 1 : 0));
            out.put("show_particles", (byte) (effect.hasParticles() ? 1 : 0));
            out.put("show_icon", (byte) (effect.hasIcon() ? 1 : 0));
            return out;
        }

        private static Map<String, Object> stew(PotionEffect effect) {
            Map<String, Object> out = new LinkedHashMap<>();
            out.put("id", effect.getType().getKey().asString());
            out.put("duration", effect.getDuration());
            return out;
        }

        @SuppressWarnings("deprecation") // as ErisBannerMeta: the registry key of a pattern
        private static Map<String, Object> pattern(org.bukkit.block.banner.Pattern pattern) {
            Map<String, Object> out = new LinkedHashMap<>();
            out.put("color", pattern.getColor().name().toLowerCase(Locale.ROOT));
            out.put("pattern", pattern.getPattern().getKey().asString());
            return out;
        }

        private static Map<String, Object> explosion(FireworkEffect effect) {
            Map<String, Object> out = new LinkedHashMap<>();
            out.put(
                    "shape",
                    switch (effect.getType()) {
                        case BALL -> "small_ball";
                        case BALL_LARGE -> "large_ball";
                        case STAR -> "star";
                        case CREEPER -> "creeper";
                        case BURST -> "burst";
                    });
            out.put("colors", effect.getColors().stream().mapToInt(Color::asRGB).toArray());
            out.put(
                    "fade_colors",
                    effect.getFadeColors().stream().mapToInt(Color::asRGB).toArray());
            out.put("has_trail", (byte) (effect.hasTrail() ? 1 : 0));
            out.put("has_twinkle", (byte) (effect.hasFlicker() ? 1 : 0));
            return out;
        }
    }

    // --- a stack inside a component ------------------------------------------------------------

    /** The highest count the game's stack codec holds. */
    private static final int MAX_NESTED_COUNT = 99;

    /**
     * A stack as the game's codec writes it inside a component ({@code id}, count, patch). A count
     * above what the codec holds is cut to it: the game would read such a stack back as one.
     */
    static Map<String, Object> nestedStack(ItemSnapshot item) {
        Map<String, Object> out = new LinkedHashMap<>();
        out.put("id", item.typeKey());
        out.put("count", Math.min(item.count(), MAX_NESTED_COUNT));
        Map<String, Object> inner = new LinkedHashMap<>();
        item.set().forEach((key, snbt) -> inner.put(key, Snbt.parse(snbt)));
        item.removed().forEach(key -> inner.put("!" + key, new LinkedHashMap<>()));
        if (!inner.isEmpty()) {
            out.put("components", inner);
        }
        return out;
    }

    /** The reverse of {@link #nestedStack}; every component is kept, a mod's too. */
    static ItemSnapshot nestedStack(Map<?, ?> tree) {
        Map<String, String> set = new LinkedHashMap<>();
        Set<String> removed = new LinkedHashSet<>();
        if (tree.get("components") instanceof Map<?, ?> components) {
            components.forEach((key, value) -> {
                String name = String.valueOf(key);
                if (name.startsWith("!")) {
                    removed.add(name.substring(1));
                } else {
                    set.put(name, Snbt.write(value));
                }
            });
        }
        int count = tree.get("count") instanceof Number number ? number.intValue() : 1;
        return new ItemSnapshot(String.valueOf(tree.get("id")), count, set, removed, null);
    }

    private static final Set<String> BOOK_KEYS =
            Set.of("title", "author", "pages", "resolved", "generation");

    private static final Set<String> RARITIES = Set.of("common", "uncommon", "rare", "epic");

    /** Two maps as one, the first winning; null when they are not both maps. */
    private static Object merge(Object first, Object second) {
        if (first instanceof Map<?, ?> a && second instanceof Map<?, ?> b) {
            Map<Object, Object> result = new LinkedHashMap<>(b);
            result.putAll(a);
            return result;
        }
        return null;
    }

    private static final String[] OPERATIONS = {
        "add_value", "add_multiplied_base", "add_multiplied_total"
    };

    private static String namespaced(String key) {
        String lower = key.toLowerCase(Locale.ROOT);
        return lower.indexOf(':') < 0 ? "minecraft:" + lower : lower;
    }

    /** Names Paper's {@code FieldRename} still reads, from files saved before 1.20.5. */
    private static final Map<String, String> OLD_ENCHANTMENTS =
            Map.ofEntries(
                    Map.entry("protection_environmental", "protection"),
                    Map.entry("protection_fire", "fire_protection"),
                    Map.entry("protection_fall", "feather_falling"),
                    Map.entry("protection_explosions", "blast_protection"),
                    Map.entry("protection_projectile", "projectile_protection"),
                    Map.entry("oxygen", "respiration"),
                    Map.entry("water_worker", "aqua_affinity"),
                    Map.entry("damage_all", "sharpness"),
                    Map.entry("damage_undead", "smite"),
                    Map.entry("damage_arthropods", "bane_of_arthropods"),
                    Map.entry("loot_bonus_mobs", "looting"),
                    Map.entry("dig_speed", "efficiency"),
                    Map.entry("durability", "unbreaking"),
                    Map.entry("loot_bonus_blocks", "fortune"),
                    Map.entry("arrow_damage", "power"),
                    Map.entry("arrow_knockback", "punch"),
                    Map.entry("arrow_fire", "flame"),
                    Map.entry("arrow_infinite", "infinity"),
                    Map.entry("luck", "luck_of_the_sea"),
                    Map.entry("sweeping", "sweeping_edge"));

    static String enchantmentKey(String name) {
        String lower = name.toLowerCase(Locale.ROOT);
        String path = lower.startsWith("minecraft:") ? lower.substring(10) : lower;
        String renamed = OLD_ENCHANTMENTS.get(path);
        return renamed != null ? "minecraft:" + renamed : namespaced(lower);
    }

    private static final Pattern OLD_ATTRIBUTE = Pattern.compile("(generic|player|zombie)_(.+)");

    static String attributeKey(String name) {
        String lower = name.toLowerCase(Locale.ROOT);
        if (lower.equals("horse_jump_strength")) {
            return "minecraft:generic.jump_strength";
        }
        var old = OLD_ATTRIBUTE.matcher(lower);
        return namespaced(old.matches() ? old.group(1) + "." + old.group(2) : lower);
    }

    // --- persistent data ---------------------------------------------------------------------

    private static final Pattern OLD_INTEGER = Pattern.compile("[-+]?(?:0|[1-9][0-9]*)i", 2);
    private static final Pattern OLD_DOUBLE =
            Pattern.compile("[-+]?(?:[0-9]+[.]?|[0-9]*[.][0-9]+)(?:e[-+]?[0-9]+)?d", 2);

    /** The SNBT text of today, or the maps of older files, as Paper's serializer reads both. */
    private static Object pdc(Object value) {
        if (value instanceof String || value instanceof byte[]) {
            return require(Snbt.parse(SavedTypes.text(value)) instanceof Map<?, ?> m ? m : null);
        }
        return legacyNbt(require(value instanceof Map<?, ?> m ? m : null));
    }

    private static Object require(Object value) {
        if (value == null) {
            throw new IllegalArgumentException("Persistent data is not a compound");
        }
        return value;
    }

    private static Object legacyNbt(Object value) {
        if (value instanceof Map<?, ?> map) {
            Map<String, Object> out = new LinkedHashMap<>();
            map.forEach((k, v) -> out.put(SavedTypes.text(k), legacyNbt(v)));
            return out;
        }
        if (value instanceof List<?> list) {
            return list.stream().map(PaperMetaFormat::legacyNbt).toList();
        }
        String text = SavedTypes.text(value);
        if (text.startsWith("[") && text.endsWith("]")) {
            return Snbt.parse(text);
        }
        if (OLD_INTEGER.matcher(text).matches()) {
            return Integer.valueOf(text.substring(0, text.length() - 1));
        }
        if (OLD_DOUBLE.matcher(text).matches()) {
            return Double.valueOf(text.substring(0, text.length() - 1));
        }
        Object parsed = Snbt.parse(text.startsWith("{") ? text : Snbt.write(text));
        return parsed;
    }

    // --- writing -----------------------------------------------------------------------------

    private static Map<String, Object> loadKept(String text) {
        YamlConfiguration yaml = new YamlConfiguration();
        yaml.options().pathSeparator('\u0000');
        try {
            yaml.loadFromString(text);
        } catch (org.bukkit.configuration.InvalidConfigurationException e) {
            throw new IllegalArgumentException("Damaged " + KEPT, e);
        }
        return plainMap(yaml);
    }

    /** A section and the sections in it as maps, the form the values were saved from. */
    private static Map<String, Object> plainMap(
            org.bukkit.configuration.ConfigurationSection section) {
        Map<String, Object> result = new LinkedHashMap<>();
        section.getValues(false)
                .forEach((key, value) ->
                        result.put(
                                key,
                                value instanceof org.bukkit.configuration.ConfigurationSection inner
                                        ? plainMap(inner)
                                        : value));
        return result;
    }

    /** Whether a string survives Paper's YAML: not written as {@code !!binary}, no lost U+0085. */
    private static boolean plain(Object value) {
        if (value instanceof String s) {
            for (int i = 0; i < s.length(); i++) {
                char c = s.charAt(i);
                if (c < 0x20 && c != '\t' && c != '\n' && c != '\r' || c >= 0x7f && c <= 0x9f) {
                    return false;
                }
            }
        }
        return true;
    }

    /**
     * The meta as Paper writes it, or null when Paper could not read it: a mod item or component,
     * or text its YAML cannot carry.
     */
    @SuppressWarnings("unchecked")
    static Map<String, Object> write(ErisItemMeta meta) {
        ItemSnapshot data = meta.data();
        if (!isVanilla(data)) {
            return null;
        }
        Map<String, Object> out = new LinkedHashMap<>();
        out.put("meta-type", "UNSPECIFIC");
        if (!ItemSnapshot.EMPTY_KEY.equals(data.typeKey())) {
            out.put("eris-type", data.typeKey());
        }
        Set<ItemFlag> flags = new LinkedHashSet<>(meta.pendingFlags());
        Map<String, Object> unhandled = new LinkedHashMap<>();
        Map<String, Object> custom = new LinkedHashMap<>();
        // The snapshot's maps iterate in a per-JVM order; what is written must not (a plugin may
        // key data on the saved text, as ChestShop's item codes do).
        for (Map.Entry<String, String> entry : new TreeMap<>(data.set()).entrySet()) {
            String component = entry.getKey();
            Object tree;
            try {
                tree = Snbt.parse(entry.getValue());
            } catch (RuntimeException e) {
                return null;
            }
            switch (component) {
                case ErisItemMeta.CUSTOM_NAME, ErisItemMeta.ITEM_NAME -> {
                    String key =
                            component.equals(ErisItemMeta.CUSTOM_NAME)
                                    ? "display-name"
                                    : "item-name";
                    if (tree instanceof String s && plain(s) && roundTrips(s)) {
                        out.put(key, s);
                    } else {
                        unhandled.put(component, tree);
                    }
                }
                case ErisItemMeta.LORE -> {
                    if (tree instanceof List<?> l
                            && !l.isEmpty()
                            && l.stream()
                                    .allMatch(e ->
                                            e instanceof String s && plain(s) && roundTrips(s))) {
                        out.put("lore", l);
                    } else {
                        unhandled.put(component, tree);
                    }
                }
                case ErisItemMeta.CUSTOM_MODEL_DATA ->
                        number(out, unhandled, "custom-model-data", component, tree);
                case ErisItemMeta.REPAIR_COST ->
                        number(out, unhandled, "repair-cost", component, tree);
                case ErisItemMeta.DAMAGE -> number(out, unhandled, "Damage", component, tree);
                case ErisItemMeta.MAX_DAMAGE ->
                        number(out, unhandled, "max-damage", component, tree);
                case "minecraft:max_stack_size" ->
                        number(out, unhandled, "max-stack-size", component, tree);
                case ErisItemMeta.ENCHANTMENTS -> {
                    if (tree instanceof Map<?, ?> m
                            && m.get("levels") instanceof Map<?, ?> levels
                            && !levels.isEmpty()
                            && levels.values().stream().allMatch(v -> v instanceof Integer)) {
                        out.put("enchants", levels);
                        if (hidden(m)) {
                            flags.add(ItemFlag.HIDE_ENCHANTS);
                        }
                    } else {
                        unhandled.put(component, tree);
                    }
                }
                case ErisItemMeta.UNBREAKABLE -> {
                    out.put("Unbreakable", true);
                    if (tree instanceof Map<?, ?> m && hidden(m)) {
                        flags.add(ItemFlag.HIDE_UNBREAKABLE);
                    }
                }
                case ErisItemMeta.HIDE_ADDITIONAL -> flags.add(ItemFlag.HIDE_ADDITIONAL_TOOLTIP);
                // Paper takes these two out of unhandled and writes them again from its flags.
                case "minecraft:can_break", "minecraft:can_place_on" -> {
                    unhandled.put(component, tree);
                    if (tree instanceof Map<?, ?> m && hidden(m)) {
                        flags.add(
                                component.endsWith("break")
                                        ? ItemFlag.HIDE_DESTROYS
                                        : ItemFlag.HIDE_PLACED_ON);
                    }
                }
                // Paper's signed book meta writes its content over what unhandled holds.
                case "minecraft:written_book_content" -> {
                    if (!"minecraft:written_book".equals(data.typeKey())) {
                        unhandled.put(component, tree);
                    } else if (!signedBook(out, tree)) {
                        return null;
                    }
                }
                case "minecraft:hide_tooltip" -> out.put("hide-tool-tip", true);
                case "minecraft:fire_resistant" -> out.put("fire-resistant", true);
                case "minecraft:enchantment_glint_override" -> {
                    if (tree instanceof Byte b) {
                        out.put("enchantment-glint-override", b != 0);
                    } else {
                        unhandled.put(component, tree);
                    }
                }
                case CUSTOM_DATA -> {
                    if (tree instanceof Map<?, ?>) {
                        custom.putAll((Map<String, Object>) tree);
                    } else {
                        unhandled.put(component, tree);
                    }
                }
                default -> unhandled.put(component, tree);
            }
        }
        if (!unhandled.isEmpty()) {
            String blob = blob(unhandled);
            if (blob == null) {
                return null;
            }
            out.put("unhandled", blob);
        }
        if (!data.removed().isEmpty()) {
            out.put("removed", new ArrayList<>(new TreeSet<>(data.removed())));
        }
        if (!flags.isEmpty()) {
            // Enum order, as Paper's getItemFlags.
            out.put("ItemFlags", EnumSet.copyOf(flags).stream().map(Enum::name).toList());
        }
        if (!writeCustom(out, custom)) {
            return null;
        }
        return inPaperOrder(out);
    }

    /**
     * The key order of {@code CraftMetaItem#serialize} followed by that of the signed book meta
     * (read with {@code javap} from Paper 1.21.1 build 133). Paper has no {@code eris-type}; it
     * follows {@code meta-type}. Other keys kept from an earlier read come last, by name.
     */
    private static final List<String> PAPER_ORDER =
            List.of(
                    "meta-type",
                    "eris-type",
                    "display-name",
                    "item-name",
                    "lore",
                    "custom-model-data",
                    "BlockData",
                    "enchants",
                    "attribute-modifiers",
                    "repair-cost",
                    "ItemFlags",
                    "hide-tool-tip",
                    "Unbreakable",
                    "enchantment-glint-override",
                    "fire-resistant",
                    "max-stack-size",
                    "rarity",
                    "food",
                    "tool",
                    "jukebox-playable",
                    "Damage",
                    "max-damage",
                    "internal",
                    "unhandled",
                    "removed",
                    PDC,
                    "custom",
                    "title",
                    "author",
                    "pages",
                    "resolved",
                    "generation");

    private static Map<String, Object> inPaperOrder(Map<String, Object> out) {
        Map<String, Object> ordered = new LinkedHashMap<>();
        for (String key : PAPER_ORDER) {
            if (out.containsKey(key)) {
                ordered.put(key, out.get(key));
            }
        }
        new TreeMap<>(out).forEach(ordered::putIfAbsent);
        // Paper's EnchantmentMap is sorted by key.
        if (ordered.get("enchants") instanceof Map<?, ?> levels) {
            Map<Object, Object> sorted = new LinkedHashMap<>();
            levels.entrySet().stream()
                    .sorted(Comparator.comparing(e -> String.valueOf(e.getKey())))
                    .forEach(e -> sorted.put(e.getKey(), e.getValue()));
            ordered.put("enchants", sorted);
        }
        return ordered;
    }

    /**
     * Whether a component string under Paper's own key is read back unchanged, and as the same
     * component: JSON the API cannot parse stays in {@code unhandled}, which the game reads.
     */
    private static boolean roundTrips(String json) {
        return json.equals(Reader.componentJson(json));
    }

    /** The keys of {@code CraftMetaBookSigned}; false when the content has no such form. */
    private static boolean signedBook(Map<String, Object> out, Object tree) {
        if (!(tree instanceof Map<?, ?> book) || !BOOK_KEYS.containsAll(book.keySet())) {
            return false;
        }
        Object title = raw(book.get("title"));
        Object author = book.get("author");
        List<Object> pages = new ArrayList<>();
        if (book.get("pages") instanceof List<?> list) {
            for (Object page : list) {
                Object text = raw(page);
                if (!(text instanceof String s) || !plain(s) || !s.equals(Reader.json(s))) {
                    return false;
                }
                pages.add(text);
            }
        }
        if (title == null || author == null || !plain(title) || !plain(author)) {
            return false;
        }
        out.put("meta-type", "BOOK_SIGNED");
        out.put("title", title);
        out.put("author", author);
        out.put("pages", pages);
        out.put("resolved", Byte.valueOf((byte) 1).equals(book.get("resolved")));
        out.put("generation", book.get("generation") instanceof Integer i ? i : 0);
        return true;
    }

    /** The text of a filterable string that has no filtered form; null otherwise. */
    private static Object raw(Object filterable) {
        if (filterable instanceof String) {
            return filterable;
        }
        return filterable instanceof Map<?, ?> m && m.size() == 1 ? m.get("raw") : null;
    }

    /**
     * The persistent data and the custom data; what was read and could not be understood goes back
     * under its own key, or stays in the custom data when the meta has that key now.
     */
    private static boolean writeCustom(Map<String, Object> out, Map<String, Object> custom) {
        Map<String, Object> kept = Map.of();
        if (custom.get(KEPT) instanceof String yaml) {
            try {
                kept = loadKept(yaml);
                custom.remove(KEPT);
            } catch (RuntimeException e) {
                // Damaged: stays where it is.
            }
        }
        if (custom.get(PDC) instanceof Map<?, ?> values) {
            String text = Snbt.write(values);
            if (plain(text)) {
                custom.remove(PDC);
                out.put(PDC, text);
            }
        }
        Map<String, Object> collided = new LinkedHashMap<>();
        for (Map.Entry<String, Object> entry : kept.entrySet()) {
            Object now = out.get(entry.getKey());
            Object merged = merge(now, entry.getValue());
            if (now == null) {
                out.put(entry.getKey(), entry.getValue());
            } else if (merged != null && entry.getKey().endsWith("enchants")) {
                out.put(entry.getKey(), merged);
            } else {
                collided.put(entry.getKey(), entry.getValue());
            }
        }
        if (!collided.isEmpty()) {
            custom.put(KEPT, saveKept(collided));
        }
        if (!custom.isEmpty()) {
            String blob = blob(custom);
            if (blob == null) {
                return false;
            }
            out.put("custom", blob);
        }
        return true;
    }

    private static String saveKept(Map<String, Object> kept) {
        YamlConfiguration yaml = new YamlConfiguration();
        yaml.options().pathSeparator('\u0000');
        kept.forEach(yaml::set);
        return yaml.saveToString();
    }

    private static void number(
            Map<String, Object> out,
            Map<String, Object> unhandled,
            String key,
            String component,
            Object tree) {
        if (tree instanceof Integer) {
            out.put(key, tree);
        } else {
            unhandled.put(component, tree);
        }
    }

    private static boolean hidden(Map<?, ?> tree) {
        return Byte.valueOf((byte) 0).equals(tree.get("show_in_tooltip"));
    }

    private static String blob(Map<String, Object> tree) {
        try {
            return Base64.getEncoder().encodeToString(writeGzip(tree));
        } catch (RuntimeException | java.io.IOException e) {
            return null;
        }
    }
}
