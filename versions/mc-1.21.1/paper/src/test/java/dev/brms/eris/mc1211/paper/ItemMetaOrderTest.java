// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.paper;

import static org.assertj.core.api.Assertions.assertThat;

import dev.brms.eris.bridge.ItemSnapshot;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Base64;
import java.util.List;
import java.util.Map;
import java.util.Set;
import org.bukkit.Bukkit;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.meta.ItemMeta;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.TestInstance;
import org.junit.jupiter.api.io.TempDir;

/**
 * The saved form of a meta does not depend on the order the snapshot's maps iterate in, which
 * changes with every JVM. ChestShop keys its item codes on that text.
 */
@TestInstance(TestInstance.Lifecycle.PER_CLASS)
class ItemMetaOrderTest {

    private final FakeBridge bridge = new FakeBridge();
    private PaperBinding binding;

    @BeforeAll
    void start(@TempDir Path tmp) throws IOException {
        Path plugins = tmp.resolve("plugins");
        Files.createDirectories(plugins);
        binding =
                new PaperBinding(
                        bridge,
                        getClass().getClassLoader(),
                        plugins,
                        System.getLogger("eris-test"));
        binding.start();
    }

    @AfterAll
    void stop() {
        binding.close();
    }

    private static Map<String, Object> serialized(ItemSnapshot snapshot) {
        ItemStack stack = ((ErisServer) Bukkit.getServer()).items().stack(snapshot);
        return ((ErisItemMeta) stack.getItemMeta()).serialize();
    }

    private static List<String> keys(Map<?, ?> map) {
        return map.keySet().stream().map(String::valueOf).toList();
    }

    @Test
    void theKeysFollowPapersOrderAndWhatHasNoneIsSorted() throws IOException {
        Map<String, Object> saved =
                serialized(
                        new ItemSnapshot(
                                "minecraft:stone",
                                1,
                                Map.ofEntries(
                                        Map.entry("minecraft:custom_data", "{z:1,a:2}"),
                                        Map.entry("minecraft:max_damage", "9"),
                                        Map.entry("minecraft:damage", "3"),
                                        Map.entry("minecraft:hide_additional_tooltip", "{}"),
                                        Map.entry("minecraft:unbreakable", "{show_in_tooltip:0b}"),
                                        Map.entry(
                                                "minecraft:enchantments",
                                                "{levels:{\"minecraft:sharpness\":1,"
                                                        + "\"minecraft:efficiency\":2},"
                                                        + "show_in_tooltip:0b}"),
                                        Map.entry("minecraft:repair_cost", "1"),
                                        Map.entry("minecraft:custom_model_data", "7"),
                                        Map.entry("minecraft:lore", "['\"a\"']"),
                                        Map.entry("minecraft:custom_name", "'\"n\"'"),
                                        Map.entry("minecraft:map_id", "1"),
                                        Map.entry("minecraft:base_color", "\"red\""),
                                        Map.entry("minecraft:trim", "{a:1}"),
                                        Map.entry("minecraft:note_block_sound", "\"a:b\"")),
                                Set.of("minecraft:tool", "minecraft:food", "minecraft:rarity"),
                                null));

        assertThat(keys(saved))
                .containsExactly(
                        "meta-type",
                        "eris-type",
                        "display-name",
                        "lore",
                        "custom-model-data",
                        "enchants",
                        "repair-cost",
                        "ItemFlags",
                        "Unbreakable",
                        "Damage",
                        "max-damage",
                        "unhandled",
                        "removed",
                        "custom");
        assertThat(keys((Map<?, ?>) saved.get("enchants")))
                .containsExactly("minecraft:efficiency", "minecraft:sharpness");
        assertThat(saved.get("ItemFlags"))
                .isEqualTo(List.of("HIDE_ENCHANTS", "HIDE_UNBREAKABLE", "HIDE_ADDITIONAL_TOOLTIP"));
        assertThat(saved.get("removed"))
                .isEqualTo(List.of("minecraft:food", "minecraft:rarity", "minecraft:tool"));
        assertThat(
                        keys(
                                PaperMetaFormat.readGzip(
                                        Base64.getDecoder()
                                                .decode((String) saved.get("unhandled")))))
                .containsExactly(
                        "minecraft:base_color",
                        "minecraft:map_id",
                        "minecraft:note_block_sound",
                        "minecraft:trim");
    }

    @Test
    void theErisFormSortsItsComponentsAndRemovals() {
        Map<String, Object> saved =
                serialized(
                        new ItemSnapshot(
                                "mod:widget",
                                1,
                                Map.of(
                                        "mod:e", "1", "mod:c", "1", "mod:a", "1", "mod:d", "1",
                                        "mod:b", "1", "mod:f", "1"),
                                Set.of("mod:z", "mod:x", "mod:y", "mod:w"),
                                null));

        assertThat(keys((Map<?, ?>) saved.get("eris-components")))
                .containsExactly("mod:a", "mod:b", "mod:c", "mod:d", "mod:e", "mod:f");
        assertThat(saved.get("eris-removed"))
                .isEqualTo(List.of("mod:w", "mod:x", "mod:y", "mod:z"));
    }

    @Test
    void theEnchantmentsOfAMetaIterateByKeyAsPapers() {
        ItemStack stack =
                ((ErisServer) Bukkit.getServer())
                        .items()
                        .stack(
                                new ItemSnapshot(
                                        "minecraft:diamond_sword",
                                        1,
                                        Map.of(
                                                "minecraft:enchantments",
                                                "{levels:{\"minecraft:unbreaking\":1,"
                                                        + "\"minecraft:sharpness\":1,"
                                                        + "\"minecraft:mending\":1,"
                                                        + "\"minecraft:looting\":1}}"),
                                        Set.of(),
                                        null));
        ItemMeta meta = stack.getItemMeta();
        List<String> keys = new ArrayList<>();
        meta.getEnchants().keySet().forEach(e -> keys.add(e.getKey().asString()));

        assertThat(keys).hasSizeGreaterThan(1).isSorted();
    }
}
