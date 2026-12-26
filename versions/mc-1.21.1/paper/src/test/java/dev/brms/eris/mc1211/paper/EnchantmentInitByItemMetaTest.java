// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.paper;

import static org.assertj.core.api.Assertions.assertThat;

import dev.brms.eris.bridge.ItemSnapshot;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Map;
import org.bukkit.NamespacedKey;
import org.bukkit.Registry;
import org.bukkit.enchantments.Enchantment;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/**
 * Reading the enchantments of an item before anything else touched {@code Enchantment} (EssentialsX
 * {@code /createkit}). Each test class runs in its own JVM ({@code forkEvery = 1}) and holds one
 * test, so this really is the first use of the class after boot.
 */
@SuppressWarnings({"deprecation", "removal"})
class EnchantmentInitByItemMetaTest {

    @Test
    void theClassInitialisesAndItsConstantsAreTheRegistryEntries(@TempDir Path tmp)
            throws IOException {
        Path plugins = Files.createDirectories(tmp.resolve("plugins"));
        PaperBinding binding =
                new PaperBinding(
                        new FakeBridge(),
                        getClass().getClassLoader(),
                        plugins,
                        System.getLogger("eris-test"));
        binding.start();
        try {
            ErisServer server = (ErisServer) org.bukkit.Bukkit.getServer();
            ItemSnapshot bare = ItemSnapshot.of("minecraft:diamond_sword", 1);
            ItemSnapshot enchanted =
                    new ItemSnapshot(
                            bare.typeKey(),
                            1,
                            Map.of(
                                    "minecraft:enchantments",
                                    "{levels:{\"minecraft:sharpness\":2}}"),
                            bare.removed(),
                            bare.origin());

            Map<Enchantment, Integer> read =
                    server.items().stack(enchanted).getItemMeta().getEnchants();

            assertThat(read).containsExactly(Map.entry(Enchantment.SHARPNESS, 2));
            Enchantment first = read.keySet().iterator().next();
            assertThat(first).isSameAs(Enchantment.SHARPNESS);
            assertThat(Registry.ENCHANTMENT.get(NamespacedKey.minecraft("sharpness")))
                    .isSameAs(Enchantment.SHARPNESS);
            assertThat(Enchantment.getByKey(NamespacedKey.minecraft("unbreaking")))
                    .isSameAs(Enchantment.UNBREAKING);
        } finally {
            binding.close();
        }
    }
}
