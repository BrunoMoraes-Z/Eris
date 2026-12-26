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
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.ServiceLoader;
import java.util.Set;
import java.util.function.Predicate;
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

    private static void entityTagsStayPapers(PluginLayerLoader layer) throws Exception {
        Class<?> tags = layer.loadClass("io.papermc.paper.tag.EntityTags");
        assertThat(tags.getProtectionDomain().getCodeSource().getLocation().toString())
                .contains("eris-paper-binding");
        try (URLClassLoader originals = EnumFixtures.originals()) {
            Class<?> papers = originals.loadClass(tags.getName());
            for (String set :
                    List.of("UNDEADS", "HORSES", "MINECARTS", "SPLITTING_MOBS", "WATER_BASED")) {
                List<String> expected = names(papers.getField(set).get(null));
                assertThat(expected).as(set).isNotEmpty();
                assertThat(names(tags.getField(set).get(null)))
                        .as(set)
                        .containsExactlyInAnyOrderElementsOf(expected);
            }
        }
        // A set a plugin builds by predicate still sees the mods' entities.
        Class<?> keyType = layer.loadClass("org.bukkit.NamespacedKey");
        Predicate<Object> every = type -> true;
        Object all =
                layer.loadClass("io.papermc.paper.tag.EntitySetTag")
                        .getConstructor(keyType, Predicate.class)
                        .newInstance(
                                keyType.getMethod("fromString", String.class)
                                        .invoke(null, "somemod:every"),
                                every);
        assertThat(names(all))
                .contains("SOMEMOD_WAR_HORSE", "SOMEMOD_BIG_MINECART", "HORSEMOD_FROG", "HORSE");
    }

    /** Not through {@code org.bukkit.Tag}, whose initialiser needs a server. */
    private static List<String> names(Object tag) throws ReflectiveOperationException {
        Set<?> values = (Set<?>) tag.getClass().getMethod("getValues").invoke(tag);
        return values.stream().map(value -> ((Enum<?>) value).name()).toList();
    }

    /** ADR-029 Amendment A: Material and MaterialSetTag of the binding jar, and the name table. */
    private static void materialIsTheBindings(PluginLayerLoader layer, Path server)
            throws Exception {
        Class<?> material = layer.loadClass("org.bukkit.Material");
        for (String name :
                List.of("org.bukkit.Material", "com.destroystokyo.paper.MaterialSetTag")) {
            assertThat(
                            layer.loadClass(name)
                                    .getProtectionDomain()
                                    .getCodeSource()
                                    .getLocation()
                                    .toString())
                    .contains("eris-paper-binding");
        }
        try (URLClassLoader originals = EnumFixtures.originals()) {
            List<String> vanilla =
                    java.util.Arrays.stream(
                                    originals.loadClass(material.getName()).getEnumConstants())
                            .map(constant -> ((Enum<?>) constant).name())
                            .toList();
            assertThat(java.util.Arrays.stream(material.getEnumConstants()))
                    .extracting(constant -> ((Enum<?>) constant).name())
                    .startsWith(vanilla.toArray(String[]::new))
                    .contains("MOD_WIDGET");
        }
        assertThat(server.resolve(".eris/material-names.tsv")).content().contains("MOD_WIDGET");
    }

    @Test
    void startingTheLayerGivesTheModsConstants(@TempDir Path tmp) throws Exception {
        FakeBridge bridge = new FakeBridge();
        // The hard cases of ModdedEnumsTest: minecraft:custom, colliding names, cave:spider.
        ModdedEnumsTest.KEYS.forEach(
                (registry, keys) -> bridge.items.registries.put(registry, () -> keys));
        // Section 6: names that EntityTags would take for horses and minecarts.
        List<String> entities = new ArrayList<>(ModdedEnumsTest.KEYS.get("minecraft:entity_type"));
        entities.addAll(List.of("somemod:war_horse", "somemod:big_minecart", "horsemod:frog"));
        bridge.items.registries.put("minecraft:entity_type", () -> entities);
        EnumFixtures.RecordingLogger log = new EnumFixtures.RecordingLogger();
        Path plugins = Files.createDirectories(tmp.resolve("plugins"));
        Thread thread = Thread.currentThread();
        ClassLoader previous = thread.getContextClassLoader();
        try (PluginLayerLoader layer =
                new PluginLayerLoader(layerJars(), getClass().getClassLoader())) {
            thread.setContextClassLoader(layer);
            PluginBinding binding =
                    ServiceLoader.load(PluginBinding.class, layer).findFirst().orElseThrow();
            // What runs before start must not initialise Material.
            binding.compat(
                    plugins,
                    new dev.brms.eris.plugin.compat.CompatSettings(
                            false,
                            dev.brms.eris.plugin.loader.NmsGrants.none(),
                            dev.brms.eris.plugin.loader.NmsGrants.none(),
                            false,
                            dev.brms.eris.plugin.loader.NmsGrants.none(),
                            dev.brms.eris.plugin.loader.NmsGrants.none()),
                    log);
            binding.start(bridge, layer, plugins, log);
            try {
                materialIsTheBindings(layer, tmp);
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
                entityTagsStayPapers(layer);
                // Section 7: the two learning tags are the binding's, in the layer.
                Class<?> tags = layer.loadClass("io.papermc.paper.tag.EntityTags");
                for (String set : List.of("HORSES", "MINECARTS")) {
                    Class<?> tag = tags.getField(set).get(null).getClass();
                    assertThat(tag.getSimpleName()).as(set).isEqualTo("LearnedEntityTag");
                    assertThat(tag.getClassLoader()).isSameAs(layer);
                }
                assertThat(log.at(System.Logger.Level.ERROR)).isEmpty();
            } finally {
                binding.close();
            }
        } finally {
            thread.setContextClassLoader(previous);
        }
    }
}
