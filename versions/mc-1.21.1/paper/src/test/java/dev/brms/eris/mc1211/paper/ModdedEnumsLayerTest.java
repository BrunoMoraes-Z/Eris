// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.paper;

import static org.assertj.core.api.Assertions.assertThat;

import dev.brms.eris.plugin.PluginBinding;
import dev.brms.eris.plugin.loader.LayerFiles;
import dev.brms.eris.plugin.loader.PluginLayerLoader;
import java.io.InputStream;
import java.net.URLClassLoader;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Collections;
import java.util.List;
import java.util.ServiceLoader;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/**
 * ADR-057 against the real layer directory and the real {@code start}: the two enums come from the
 * binding jar, and {@code start} publishes before anything initialises them. A new layer loader has
 * its own copies of every class, so nothing earlier in this JVM initialised them.
 */
class ModdedEnumsLayerTest {

    private static List<Path> layerJars() throws Exception {
        Path dir = Path.of(System.getProperty("eris.layerDir"));
        try (InputStream index = Files.newInputStream(dir.resolve("layer.sha256"))) {
            return LayerFiles.parseIndex(new String(index.readAllBytes())).stream()
                    .map(entry -> dir.resolve(entry.name()))
                    .toList();
        }
    }

    /** The constant name the layer's {@code Registry} answers for a key. */
    private static String registered(ClassLoader layer, String registry, String key)
            throws ReflectiveOperationException {
        Class<?> registryType = layer.loadClass("org.bukkit.Registry");
        Class<?> keyType = layer.loadClass("org.bukkit.NamespacedKey");
        Object found =
                registryType
                        .getMethod("get", keyType)
                        .invoke(
                                registryType.getField(registry).get(null),
                                keyType.getMethod("fromString", String.class).invoke(null, key));
        return ((Enum<?>) found).name();
    }

    @Test
    void startingTheLayerGivesTheModsConstants(@TempDir Path tmp) throws Exception {
        FakeBridge bridge = new FakeBridge();
        // The hard cases of ModdedEnumsTest: minecraft:custom, colliding names, cave:spider.
        ModdedEnumsTest.KEYS.forEach(
                (registry, keys) -> bridge.items.registries.put(registry, () -> keys));
        EnumFixtures.RecordingLogger log = new EnumFixtures.RecordingLogger();
        Path plugins = Files.createDirectories(tmp.resolve("plugins"));
        Thread thread = Thread.currentThread();
        ClassLoader previous = thread.getContextClassLoader();
        try (PluginLayerLoader layer =
                new PluginLayerLoader(layerJars(), getClass().getClassLoader())) {
            thread.setContextClassLoader(layer);
            PluginBinding binding =
                    ServiceLoader.load(PluginBinding.class, layer).findFirst().orElseThrow();
            binding.start(bridge, layer, plugins, log);
            try {
                Class<?> entityType = layer.loadClass("org.bukkit.entity.EntityType");
                Class<?> biome = layer.loadClass("org.bukkit.block.Biome");
                for (Class<?> type : List.of(entityType, biome)) {
                    assertThat(type.getClassLoader()).isSameAs(layer);
                    assertThat(type.getProtectionDomain().getCodeSource().getLocation().toString())
                            .contains("eris-paper-binding");
                    String resource = type.getName().replace('.', '/') + ".class";
                    assertThat(Collections.list(layer.getResources(resource))).hasSize(2);
                }
                try (URLClassLoader originals = EnumFixtures.originals()) {
                    for (Class<?> type : List.of(entityType, biome)) {
                        List<String> vanilla =
                                EnumFixtures.constants(originals.loadClass(type.getName()));
                        assertThat(EnumFixtures.constants(type))
                                .startsWith(vanilla.toArray(String[]::new))
                                .hasSizeGreaterThan(vanilla.size());
                    }
                }
                assertThat(registered(layer, "ENTITY_TYPE", "somemod:boar"))
                        .startsWith("SOMEMOD_BOAR");
                assertThat(registered(layer, "ENTITY_TYPE", "cave:spider"))
                        .startsWith("CAVE_SPIDER_");
                assertThat(registered(layer, "ENTITY_TYPE", "a_b:c")).startsWith("A_B_C_");
                assertThat(registered(layer, "BIOME", "somemod:deep/forest"))
                        .isEqualTo("SOMEMOD_DEEP_FOREST");
                assertThat(log.at(System.Logger.Level.ERROR)).isEmpty();
            } finally {
                binding.close();
            }
        } finally {
            thread.setContextClassLoader(previous);
        }
    }
}
