// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.paper;

import static org.assertj.core.api.Assertions.assertThat;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import org.bukkit.Keyed;
import org.bukkit.NamespacedKey;
import org.bukkit.Registry;
import org.bukkit.potion.PotionEffectType;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/**
 * A registry lookup before anything else touched {@code PotionEffectType}, whose constants come
 * from the same registry. Each test class runs in its own JVM ({@code forkEvery = 1}) and holds one
 * test, so this really is the first use of the class after boot.
 */
@SuppressWarnings({"deprecation", "removal"})
class PotionEffectTypeInitByRegistryGetTest {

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
            Keyed first = Registry.EFFECT.get(NamespacedKey.minecraft("speed"));

            assertThat(first).isSameAs(PotionEffectType.SPEED);
            assertThat(Registry.EFFECT.get(NamespacedKey.minecraft("slowness")))
                    .isSameAs(PotionEffectType.SLOWNESS);
        } finally {
            binding.close();
        }
    }
}
