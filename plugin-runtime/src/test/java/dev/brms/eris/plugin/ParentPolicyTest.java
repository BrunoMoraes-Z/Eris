// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.plugin;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import dev.brms.eris.plugin.loader.ParentPolicy;
import dev.brms.eris.plugin.loader.PluginClassLoader;
import dev.brms.eris.plugin.loader.PluginClassTransformer;
import dev.brms.eris.plugin.loader.PluginLayerLoader;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class ParentPolicyTest {

    private static Path leakJar(Path dir) throws IOException {
        ByteArrayOutputStream bytes = new ByteArrayOutputStream();
        try (ZipOutputStream zip = new ZipOutputStream(bytes);
                InputStream in =
                        dev.brms.eris.probe.Leak.class.getResourceAsStream(
                                "/dev/brms/eris/probe/Leak.class")) {
            zip.putNextEntry(new ZipEntry("dev/brms/eris/probe/Leak.class"));
            zip.write(in.readAllBytes());
            zip.closeEntry();
        }
        Path jar = dir.resolve("plugin.jar");
        Files.write(jar, bytes.toByteArray());
        return jar;
    }

    @Test
    void standardPolicySharesBridgeAndRuntimeOnly() {
        ParentPolicy policy = ParentPolicy.standard();

        assertThat(policy.shared("dev.brms.eris.bridge.GameBridge")).isTrue();
        assertThat(policy.shared("dev.brms.eris.plugin.PluginBinding")).isTrue();
        assertThat(policy.shared("dev.brms.eris.mc1211.paper.ErisServer")).isFalse();
        assertThat(policy.shared("net.minecraft.server.MinecraftServer")).isFalse();
        assertThat(policy.overlayFor("any")).isNull();
    }

    @Test
    void log4jIsTheServersOwnForEveryPlugin() {
        ParentPolicy policy = ParentPolicy.standard();

        assertThat(policy.shared("org.apache.logging.log4j.LogManager")).isTrue();
        assertThat(policy.shared("org.apache.logging.log4j.spi.LoggerContext")).isTrue();
        assertThat(policy.shared("org.apache.logging.log4j.core.Filter")).isTrue();
        assertThat(policy.shared("org.apache.logging.log4jx.Other")).isFalse();
    }

    @Test
    void sparkApiIsSharedExactlyAsThePackageWhenAdded() {
        ParentPolicy policy = ParentPolicy.standard().withShared(List.of("me.lucko.spark.api."));

        assertThat(policy.shared("me.lucko.spark.api.SparkProvider")).isTrue();
        assertThat(policy.shared("me.lucko.spark.api.statistic.StatisticWindow")).isTrue();
        assertThat(policy.shared("me.lucko.spark.common.SparkPlatform")).isFalse();
        assertThat(policy.shared("me.lucko.spark.bukkit.BukkitSparkPlugin")).isFalse();
        assertThat(policy.shared("me.lucko.spark.apix.Evil")).isFalse();
        assertThat(ParentPolicy.standard().shared("me.lucko.spark.api.Spark")).isFalse();
    }

    @Test
    void aCustomAllowListReplacesTheDefault(@TempDir Path tmp) throws Exception {
        try (PluginLayerLoader layer =
                new PluginLayerLoader(
                        List.of(),
                        getClass().getClassLoader(),
                        ParentPolicy.of(List.of("dev.brms.eris.probe.")))) {
            assertThat(layer.loadClass("dev.brms.eris.probe.Leak"))
                    .isSameAs(dev.brms.eris.probe.Leak.class);
            assertThatThrownBy(() -> layer.loadClass("dev.brms.eris.bridge.GameBridge"))
                    .isInstanceOf(ClassNotFoundException.class);
        }
    }

    @Test
    void anOverlayIsPerPlugin(@TempDir Path tmp) throws Exception {
        Path jar = leakJar(tmp);
        ParentPolicy policy =
                ParentPolicy.standard()
                        .withOverlays(plugin ->
                                plugin.equals("granted")
                                        ? name ->
                                                name.equals("org.junit.jupiter.api.Test")
                                                        ? org.junit.jupiter.api.Test.class
                                                        : null
                                        : null);
        try (PluginLayerLoader layer =
                        new PluginLayerLoader(List.of(), getClass().getClassLoader(), policy);
                PluginClassLoader granted =
                        new PluginClassLoader("granted", jar, layer, List.of(), n -> null);
                PluginClassLoader denied =
                        new PluginClassLoader("denied", jar, layer, List.of(), n -> null)) {
            assertThat(granted.loadClass("org.junit.jupiter.api.Test"))
                    .isSameAs(org.junit.jupiter.api.Test.class);
            assertThatThrownBy(() -> granted.loadClass("org.junit.jupiter.api.Disabled"))
                    .isInstanceOf(ClassNotFoundException.class);
            assertThatThrownBy(() -> denied.loadClass("org.junit.jupiter.api.Test"))
                    .isInstanceOf(ClassNotFoundException.class);
        }
    }

    @Test
    void theTransformerSeamSeesEveryClassAndKeepsTheCodeSource(@TempDir Path tmp) throws Exception {
        Path jar = leakJar(tmp);
        AtomicInteger seen = new AtomicInteger();
        PluginClassTransformer counting =
                (name, bytes) -> {
                    seen.incrementAndGet();
                    return bytes;
                };
        try (PluginClassLoader loader =
                new PluginClassLoader(
                        "p",
                        jar,
                        ClassLoader.getPlatformClassLoader(),
                        List.of(),
                        n -> null,
                        counting)) {
            Class<?> leak = loader.loadClass("dev.brms.eris.probe.Leak");

            assertThat(leak.getClassLoader()).isSameAs(loader);
            assertThat(seen).hasValue(1);
            assertThat(leak.getProtectionDomain().getCodeSource().getLocation())
                    .isEqualTo(jar.toUri().toURL());
            assertThat(leak.getPackage()).isNotNull();
        }
    }

    @Test
    void aTransformerResultIsWhatGetsDefinedAndIdentityTakesTheDefaultPath(@TempDir Path tmp)
            throws Exception {
        Path jar = leakJar(tmp);
        try (PluginClassLoader broken =
                new PluginClassLoader(
                        "p",
                        jar,
                        ClassLoader.getPlatformClassLoader(),
                        List.of(),
                        n -> null,
                        (name, bytes) -> new byte[] {1, 2, 3})) {
            assertThatThrownBy(() -> broken.loadClass("dev.brms.eris.probe.Leak"))
                    .isInstanceOf(ClassFormatError.class);
        }
        try (PluginClassLoader plain =
                new PluginClassLoader(
                        "p",
                        jar,
                        ClassLoader.getPlatformClassLoader(),
                        List.of(),
                        n -> null,
                        PluginClassTransformer.IDENTITY)) {
            assertThat(plain.loadClass("dev.brms.eris.probe.Leak").getClassLoader())
                    .isSameAs(plain);
        }
    }

    @Test
    void theSharedPrefixesDoNotServeErisMetaToPlugins() {
        assertThat(ParentPolicy.DEFAULT_SHARED_PREFIXES)
                .noneMatch(prefix -> prefix.startsWith("dev.brms.eris.meta"));
    }

    /**
     * The layer holds the binding's copy of eris-meta (ADR-032), and a layer loader answers any
     * class it holds, so the gate that matters is the plugin loader's deny prefix.
     */
    @Test
    void aPluginLoaderNeverResolvesTheBindingsErisMetaButTheLayerStillDoes(@TempDir Path tmp)
            throws Exception {
        String name = "dev.brms.eris.meta.config.HiddenProbe";
        String path = name.replace('.', '/') + ".class";
        Path layerJar = tmp.resolve("layer.jar");
        try (ZipOutputStream zip = new ZipOutputStream(Files.newOutputStream(layerJar));
                InputStream in = getClass().getClassLoader().getResourceAsStream(path)) {
            zip.putNextEntry(new ZipEntry(path));
            zip.write(in.readAllBytes());
            zip.closeEntry();
        }
        Path pluginJar = leakJar(tmp);
        // A parent that cannot see the test class path, so only the layer jar can serve the probe.
        try (PluginLayerLoader layer =
                        new PluginLayerLoader(
                                List.of(layerJar),
                                ClassLoader.getPlatformClassLoader(),
                                ParentPolicy.standard());
                PluginClassLoader plugin =
                        new PluginClassLoader("p", pluginJar, layer, List.of(), n -> null);
                dev.brms.eris.plugin.loader.LibraryClassLoader library =
                        new dev.brms.eris.plugin.loader.LibraryClassLoader("p", List.of(), layer)) {
            assertThat(layer.loadClass(name).getClassLoader()).isSameAs(layer);
            assertThat(layer.getResource(path)).isNotNull();

            assertThatThrownBy(() -> plugin.loadClass(name))
                    .isInstanceOf(ClassNotFoundException.class);
            assertThatThrownBy(() -> Class.forName(name, true, plugin))
                    .isInstanceOf(ClassNotFoundException.class);
            assertThat(plugin.getResource(path)).isNull();
            assertThat(plugin.getResourceAsStream(path)).isNull();
            assertThat(plugin.getResources(path).hasMoreElements()).isFalse();
            assertThatThrownBy(() -> library.loadClass(name))
                    .isInstanceOf(ClassNotFoundException.class);
            assertThat(library.getResource(path)).isNull();
        }
    }
}
