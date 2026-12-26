// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.paper;

import static org.assertj.core.api.Assertions.assertThat;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import org.bukkit.NamespacedKey;
import org.bukkit.Registry;
import org.bukkit.enchantments.Enchantment;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/**
 * Iterating the registry before anything else touched {@code Enchantment}. Each test class runs in
 * its own JVM ({@code forkEvery = 1}) and holds one test, so this really is the first use of the
 * class after boot.
 */
@SuppressWarnings({"deprecation", "removal"})
class EnchantmentInitByRegistryStreamTest {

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
            Object first =
                    Registry.ENCHANTMENT.stream()
                            .filter(e -> e.getKey().getKey().equals("sharpness"))
                            .findFirst()
                            .orElseThrow();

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
