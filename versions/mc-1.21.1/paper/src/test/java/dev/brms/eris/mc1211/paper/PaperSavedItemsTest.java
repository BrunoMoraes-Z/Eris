// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.paper;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import dev.brms.eris.bridge.ItemSnapshot;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.io.Reader;
import java.lang.reflect.Array;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.ArrayList;
import java.util.Base64;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import org.bukkit.Bukkit;
import org.bukkit.Material;
import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.inventory.ItemStack;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.TestInstance;
import org.junit.jupiter.api.io.TempDir;

/**
 * Files written by the pinned Paper build (the {@code savedmeta} fixture): items saved as YAML load
 * with the components Paper's own bytes of the same items hold.
 */
@TestInstance(TestInstance.Lifecycle.PER_CLASS)
@SuppressWarnings("deprecation")
class PaperSavedItemsTest {

    private final FakeBridge bridge = new FakeBridge();
    private PaperBinding binding;

    @BeforeAll
    void start(@TempDir Path tmp) throws IOException {
        Path plugins = tmp.resolve("plugins");
        Files.createDirectories(plugins);
        Files.copy(
                PaperBindingEndToEndTest.fixtureJar("hello"),
                plugins.resolve("hello.jar"),
                StandardCopyOption.REPLACE_EXISTING);
        binding =
                new PaperBinding(
                        bridge,
                        getClass().getClassLoader(),
                        plugins,
                        System.getLogger("eris-test"));
        binding.start();
        register(resource("paper-1.21.1-bytes.yml"));
    }

    /** The fake registry knows a few items; these files name many more. */
    private void register(YamlConfiguration bytes) {
        for (String name : bytes.getConfigurationSection("items").getKeys(false)) {
            register(
                    (Object)
                            PaperMetaFormat.readGzip(
                                    Base64.getDecoder().decode(bytes.getString("items." + name))));
        }
    }

    private void register(Object tree) {
        if (tree instanceof Map<?, ?> map) {
            if (map.get("id") instanceof String id && id.startsWith("minecraft:")) {
                bridge.items.add(id, 64, 0, null);
            }
            map.values().forEach(this::register);
        } else if (tree instanceof List<?> list) {
            list.forEach(this::register);
        }
    }

    @AfterAll
    void stop() {
        binding.close();
    }

    private static YamlConfiguration resource(String name) throws IOException {
        try (InputStream in =
                        PaperSavedItemsTest.class.getResourceAsStream("/saved-items/" + name);
                Reader reader = new InputStreamReader(in, StandardCharsets.UTF_8)) {
            return YamlConfiguration.loadConfiguration(reader);
        }
    }

    private static ItemSnapshot snapshot(ItemStack item) {
        return ((ErisServer) Bukkit.getServer()).items().snapshotOf(item);
    }

    @Test
    void everyItemPaperSavedLoadsWithTheComponentsPaperGaveIt() throws Exception {
        YamlConfiguration yaml = resource("paper-1.21.1.yml");
        YamlConfiguration bytes = resource("paper-1.21.1-bytes.yml");
        List<String> differences = new ArrayList<>();
        for (String name : bytes.getConfigurationSection("items").getKeys(false)) {
            ItemStack loaded = yaml.getItemStack("items." + name);
            Map<String, Object> expected =
                    PaperMetaFormat.readGzip(
                            Base64.getDecoder().decode(bytes.getString("items." + name)));
            assertThat(loaded).as(name).isNotNull();
            Object components = expected.getOrDefault("components", Map.of());
            Map<String, Object> wanted = new TreeMap<>();
            ((Map<?, ?>) components).forEach((k, v) -> wanted.put((String) k, v));
            Map<String, Object> got = new TreeMap<>();
            ItemSnapshot data = snapshot(loaded);
            data.set().forEach((k, v) -> got.put(k, Snbt.parse(v)));
            data.removed().forEach(k -> got.put("!" + k, Map.of()));
            if (!normal(got).equals(normal(wanted))) {
                differences.add(name + "\n  Paper " + normal(wanted) + "\n  Eris  " + normal(got));
            }
            assertThat(data.typeKey()).as(name).isEqualTo(expected.get("id"));
        }
        assertThat(differences).isEmpty();
    }

    /**
     * A tree as text, without what the game's codecs default: absent and default are the same data.
     */
    private static String normal(Object value) {
        if (value instanceof Map<?, ?> map) {
            TreeMap<String, String> out = new TreeMap<>();
            map.forEach((k, v) -> {
                String key = (String) k;
                if (!isDefault(key, v)) {
                    out.put(key, normal(v));
                }
            });
            return out.toString();
        }
        if (value instanceof List<?> list) {
            return list.stream().map(PaperSavedItemsTest::normal).toList().toString();
        }
        if (value != null && value.getClass().isArray()) {
            List<Object> list = new ArrayList<>();
            for (int i = 0; i < Array.getLength(value); i++) {
                list.add(Array.get(value, i));
            }
            return normal(list);
        }
        if (value instanceof Boolean b) {
            return normal(b ? 1 : 0);
        }
        if (value instanceof Number n) {
            double d = n.doubleValue();
            // Floats widened from their text and from their bits.
            return String.valueOf((float) d);
        }
        String text = String.valueOf(value);
        if (text.startsWith("{") || text.startsWith("[")) {
            // A JSON text component: the order of its keys is not part of it.
            return normal(new com.google.gson.Gson().fromJson(text, Object.class));
        }
        return text;
    }

    private static boolean isDefault(String key, Object v) {
        int n = v instanceof Number number ? number.intValue() : -1;
        if (key.equals("fade_colors")) {
            return v.getClass().isArray() && Array.getLength(v) == 0;
        }
        return switch (key) {
            case "ambient", "amplifier", "has_trail", "has_twinkle" -> n == 0;
            case "show_particles", "show_icon", "show_in_tooltip", "count" -> n == 1;
            default -> false;
        };
    }

    @Test
    void theErisFormOfWhatItReadIsReadTheSameAgain() throws Exception {
        YamlConfiguration yaml = resource("paper-1.21.1.yml");
        for (String name : yaml.getConfigurationSection("items").getKeys(false)) {
            ItemStack loaded = yaml.getItemStack("items." + name);
            YamlConfiguration out = new YamlConfiguration();
            out.set("item", loaded);
            String text = out.saveToString();
            assertThat(text)
                    .as(name)
                    .doesNotContain("eris-components")
                    .doesNotContain(PaperMetaFormat.KEPT);
            YamlConfiguration again = new YamlConfiguration();
            again.loadFromString(text);
            ItemStack back = again.getItemStack("item");
            assertThat(snapshot(back).set().keySet())
                    .as(name)
                    .isEqualTo(snapshot(loaded).set().keySet());
            assertThat(back).as(name).isEqualTo(loaded);
            assertThat(back.getItemMeta()).as(name).isEqualTo(loaded.getItemMeta());
        }
    }

    @Test
    void whatCannotBeReadIsKeptAndSavedAgain() throws Exception {
        YamlConfiguration yaml = new YamlConfiguration();
        yaml.loadFromString(
                """
                item:
                  ==: org.bukkit.inventory.ItemStack
                  v: 3955
                  type: DIAMOND_SWORD
                  meta:
                    ==: ItemMeta
                    meta-type: UNSPECIFIC
                    display-name: '{"text":"Kept"}'
                    some-new-key:
                      a.b: 1
                      list: [x, y]
                    enchants:
                      minecraft:sharpness: 2
                      other:unknown: 1
                    rarity: 5
                    custom-model-data: not a number
                """);
        ItemStack loaded = yaml.getItemStack("item");
        assertThat(loaded.getItemMeta().getDisplayName()).isEqualTo("Kept");

        // Through a plugin that changes the item, and through two saves.
        loaded.editMeta(meta -> meta.setUnbreakable(true));
        for (int i = 0; i < 2; i++) {
            YamlConfiguration out = new YamlConfiguration();
            out.set("item", loaded);
            YamlConfiguration in = new YamlConfiguration();
            in.loadFromString(out.saveToString());
            loaded = in.getItemStack("item");
            assertThat(out.saveToString())
                    .contains("some-new-key")
                    .contains("other:unknown: 1")
                    .contains("minecraft:sharpness: 2")
                    .contains("custom-model-data: not a number")
                    .contains("rarity: 5");
        }
        assertThat(loaded.getItemMeta().isUnbreakable()).isTrue();
    }

    private static ItemStack load(String meta) throws Exception {
        YamlConfiguration yaml = new YamlConfiguration();
        yaml.loadFromString(
                "item:\n  ==: org.bukkit.inventory.ItemStack\n  v: 3955\n  type: DIAMOND_SWORD\n"
                        + "  meta:\n    ==: ItemMeta\n    meta-type: UNSPECIFIC\n"
                        + meta.indent(4));
        return yaml.getItemStack("item");
    }

    private static ItemStack savedAndLoaded(ItemStack item) throws Exception {
        YamlConfiguration out = new YamlConfiguration();
        out.set("item", item);
        YamlConfiguration in = new YamlConfiguration();
        in.loadFromString(out.saveToString());
        return in.getItemStack("item");
    }

    @Test
    void textThatOnlyLooksLikeJsonIsLegacyText() throws Exception {
        for (String text : new String[] {"[VIP] Sword", "{x", "\"abc", "\u00a7cName", "plain"}) {
            String quoted = "'" + text + "'";
            ItemStack loaded = load("display-name: " + quoted + "\nlore:\n- " + quoted + "\n");
            // A word without spaces is JSON to the lenient reader, codes and all, as on Paper.
            String expected = text;
            assertThat(plain(loaded.getItemMeta().displayName())).isEqualTo(expected);
            assertThat(plain(loaded.getItemMeta().lore().get(0))).isEqualTo(expected);
        }
    }

    private static String plain(net.kyori.adventure.text.Component component) {
        return net.kyori.adventure.text.serializer.plain.PlainTextComponentSerializer.plainText()
                .serialize(component);
    }

    @Test
    void anUnknownEnchantmentDoesNotTakeTheOthersWithIt() throws Exception {
        ItemStack loaded = load("enchants:\n  minecraft:sharpness: 2\n  other:unknown: 1\n");
        assertThat(
                        loaded.getItemMeta()
                                .getEnchantLevel(org.bukkit.enchantments.Enchantment.SHARPNESS))
                .isEqualTo(2);
        loaded.editMeta(
                meta -> meta.addEnchant(org.bukkit.enchantments.Enchantment.MENDING, 1, true));
        ItemStack again = savedAndLoaded(savedAndLoaded(loaded));
        assertThat(again.getItemMeta().getEnchants()).hasSize(2);
        YamlConfiguration out = new YamlConfiguration();
        out.set("item", again);
        assertThat(out.saveToString())
                .contains("other:unknown: 1")
                .contains("minecraft:sharpness: 2")
                .contains("minecraft:mending: 1");
    }

    @Test
    void aKeptKeyThatTheMetaSetsNowStaysBesideIt() throws Exception {
        ItemStack loaded = load("custom-model-data: not a number\n");
        loaded.editMeta(meta -> meta.setCustomModelData(5));
        ItemStack again = savedAndLoaded(savedAndLoaded(loaded));
        assertThat(again.getItemMeta().getCustomModelData()).isEqualTo(5);
        assertThat(snapshot(again).set().get("minecraft:custom_data")).contains("not a number");
    }

    @Test
    void aComponentTheGameRefusesIsKeptBesideTheItem() throws Exception {
        ItemStack loaded =
                load("trim:\n  material: absent:ruby\n  pattern: minecraft:coast\nDamage: 3\n");
        assertThat(snapshot(loaded).set())
                .doesNotContainKey("minecraft:trim")
                .containsKey("minecraft:damage");
        ItemStack again = savedAndLoaded(savedAndLoaded(loaded));
        assertThat(snapshot(again).set().get("minecraft:custom_data") + yamlOf(again))
                .contains("absent:ruby");
    }

    @Test
    void aRefusedComponentNeverReplacesOneTheItemHasNow() throws Exception {
        ItemStack loaded = load("trim:\n  material: absent:ruby\n  pattern: minecraft:coast\n");
        ItemStack trimmed =
                server().items()
                        .stack(
                                snapshot(loaded)
                                        .withComponent(
                                                "minecraft:trim",
                                                "{material:\"minecraft:gold\","
                                                        + "pattern:\"minecraft:coast\"}"));

        ItemStack again = savedAndLoaded(savedAndLoaded(trimmed));

        assertThat(snapshot(again).set().get("minecraft:trim")).contains("minecraft:gold");
        assertThat(yamlOf(again)).contains("absent:ruby");
    }

    /** Text component JSON only the game reads: relative positions, a mod's content type. */
    @Test
    void jsonTheApiCannotParseIsNeverTurnedIntoText() throws Exception {
        for (String json :
                new String[] {
                    "{\"nbt\":\"a.b\",\"block\":\"~ ~ ~\"}",
                    "{\"type\":\"somemod:thing\",\"value\":\"x\"}",
                    "{\"text\":\"\",\"extra\":[{\"somemod\":1}]}"
                }) {
            String snbt = Snbt.write(json);
            ItemStack item =
                    server().items()
                            .stack(
                                    ItemSnapshot.of("minecraft:diamond_sword", 1)
                                            .withComponent("minecraft:custom_name", snbt)
                                            .withComponent("minecraft:item_name", snbt)
                                            .withComponent("minecraft:lore", "[" + snbt + "]"));

            ItemStack again = savedAndLoaded(savedAndLoaded(item));

            assertThat(yamlOf(item)).doesNotContain("display-name:").contains("unhandled:");
            assertThat(snapshot(again).set()).isEqualTo(snapshot(item).set());

            // And read from a file that has it under Paper's own keys.
            ItemStack loaded = load("display-name: '" + json + "'\nlore:\n- '" + json + "'\n");
            assertThat(Snbt.parse(snapshot(loaded).set().get("minecraft:custom_name")))
                    .isEqualTo(json);
        }
    }

    @Test
    void anUnreadableItemInsideDoesNotCostTheOthers() throws Exception {
        for (String[] held :
                new String[][] {
                    {"minecraft:container", "[{slot:0,item:{id:\"absent:thing\",count:2}}]"},
                    {"minecraft:bundle_contents", "[{id:\"absent:thing\",count:2}]"},
                    {"minecraft:charged_projectiles", "[{id:\"absent:thing\",count:1}]"},
                    {"minecraft:food", "{using_converts_to:{id:\"absent:thing\",count:1}}"}
                }) {
            ItemStack item =
                    server().items()
                            .stack(
                                    ItemSnapshot.of("minecraft:diamond_sword", 1)
                                            .withComponent(held[0], held[1]));

            ItemStack again = savedAndLoaded(item);

            assertThat(snapshot(again).set()).containsKey(held[0]);
        }
    }

    @Test
    void damagedOrForeignKeptDataCostsNothing() throws Exception {
        for (String kept : new String[] {"\"a: [\"", "\"- 1\"", "5"}) {
            ItemStack item =
                    server().items()
                            .stack(
                                    ItemSnapshot.of("minecraft:diamond_sword", 1)
                                            .withComponent(
                                                    "minecraft:custom_data",
                                                    "{ErisPaperData:" + kept + ",z:1}")
                                            .withComponent("minecraft:damage", "3"));

            ItemStack again = savedAndLoaded(savedAndLoaded(item));

            assertThat(snapshot(again).set()).containsKey("minecraft:damage");
            assertThat(Snbt.parse(snapshot(again).set().get("minecraft:custom_data")))
                    .isEqualTo(Snbt.parse("{ErisPaperData:" + kept + ",z:1}"));
        }
    }

    private static ErisServer server() {
        return (ErisServer) Bukkit.getServer();
    }

    private static String yamlOf(ItemStack item) {
        YamlConfiguration out = new YamlConfiguration();
        out.set("item", item);
        return out.saveToString();
    }

    @Test
    void oldMaterialNamesLoadWithTheVersionThatSavedThem() {
        assertThat(Bukkit.getUnsafe().getMaterial("GRASS", 3465)).isEqualTo(Material.SHORT_GRASS);
        assertThat(Bukkit.getUnsafe().getMaterial("SCUTE", 3465)).isEqualTo(Material.TURTLE_SCUTE);
        assertThat(Bukkit.getUnsafe().getMaterial("SCUTE", 3800)).isNull();
        assertThat(Bukkit.getUnsafe().getMaterial("GRIMSTONE", 2586)).isEqualTo(Material.DEEPSLATE);
        assertThat(Bukkit.getUnsafe().getMaterial("WEATHERED_CUT_COPPER", 3465))
                .isEqualTo(Material.WEATHERED_CUT_COPPER);
        assertThat(Bukkit.getUnsafe().getMaterial("WEATHERED_CUT_COPPER", 2586))
                .isEqualTo(Material.OXIDIZED_CUT_COPPER);
        assertThat(Bukkit.getUnsafe().getMaterial("STONE_SLAB", 1519))
                .isEqualTo(Material.SMOOTH_STONE_SLAB);
        assertThat(Bukkit.getUnsafe().getMaterial("STONE_SLAB", 3955))
                .isEqualTo(Material.STONE_SLAB);
        assertThatThrownBy(() -> Bukkit.getUnsafe().getMaterial("STONE", 4000))
                .isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void bytesOfAnotherDataVersionAreRefused() throws IOException {
        byte[] old =
                PaperMetaFormat.writeGzip(
                        new java.util.LinkedHashMap<>(
                                Map.of("id", "minecraft:stone", "count", 1, "DataVersion", 3465)));
        assertThatThrownBy(() -> ItemStack.deserializeBytes(old))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("3465");
    }
}
