// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.craftbukkit;

import static org.assertj.core.api.Assertions.assertThat;

import java.net.URI;
import java.nio.file.FileSystem;
import java.nio.file.FileSystems;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.stream.Stream;
import org.bukkit.configuration.serialization.ConfigurationSerializable;
import org.bukkit.configuration.serialization.ConfigurationSerialization;
import org.junit.jupiter.api.Test;

/** The facade's objects are saved in a configuration under Paper's type names. */
class FacadeSerializationTest {

    private static final Set<String> PAPER_NAMES =
            Set.of("org.bukkit.inventory.ItemStack", "ItemMeta", "Player", "PlayerProfile");

    private String alias(String name) throws ClassNotFoundException {
        return ConfigurationSerialization.getAlias(
                Class.forName(name, false, getClass().getClassLoader())
                        .asSubclass(ConfigurationSerializable.class));
    }

    @Test
    void stacksAndPlayersUsePapersNames() throws Exception {
        assertThat(alias("org.bukkit.craftbukkit.inventory.CraftItemStack"))
                .isEqualTo("org.bukkit.inventory.ItemStack");
        assertThat(alias("org.bukkit.craftbukkit.entity.CraftPlayer")).isEqualTo("Player");
        assertThat(alias("org.bukkit.craftbukkit.entity.CraftHumanEntity$Delegate"))
                .isEqualTo("Player");
    }

    @Test
    void noClassOfTheFacadeIsSavedUnderItsOwnName() throws Exception {
        Class<?> anchor =
                Class.forName(
                        "org.bukkit.craftbukkit.inventory.CraftItemStack",
                        false,
                        getClass().getClassLoader());
        Path source = Path.of(anchor.getProtectionDomain().getCodeSource().getLocation().toURI());
        if (Files.isDirectory(source)) {
            assertThat(leaks(source)).isEmpty();
            return;
        }
        try (FileSystem jar =
                FileSystems.newFileSystem(URI.create("jar:" + source.toUri()), Map.of())) {
            assertThat(leaks(jar.getPath("/"))).isEmpty();
        }
    }

    private List<String> leaks(Path root) throws Exception {
        List<Path> files;
        try (Stream<Path> walk = Files.walk(root)) {
            files = walk.filter(p -> p.toString().endsWith(".class")).toList();
        }
        List<String> leaks = new ArrayList<>();
        int serializable = 0;
        for (Path file : files) {
            String name = root.relativize(file).toString().replace('\\', '/').replace('/', '.');
            name = name.substring(0, name.length() - ".class".length());
            if (name.endsWith("-info")) {
                continue;
            }
            Class<?> type = Class.forName(name, false, getClass().getClassLoader());
            if (ConfigurationSerializable.class.isAssignableFrom(type)
                    && !type.isInterface()
                    && !java.lang.reflect.Modifier.isAbstract(type.getModifiers())) {
                serializable++;
                if (!PAPER_NAMES.contains(alias(name))) {
                    leaks.add(name + " -> " + alias(name));
                }
            }
        }
        assertThat(serializable).as("serializable classes under %s", root).isPositive();
        return leaks;
    }
}
