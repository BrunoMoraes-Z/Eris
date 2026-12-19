// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.plugin;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import dev.brms.eris.plugin.loader.LayerFiles;
import dev.brms.eris.plugin.loader.PluginLayerLoader;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.MessageDigest;
import java.util.HexFormat;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class PluginLayerTest {

    private static byte[] leakJar() throws IOException {
        ByteArrayOutputStream bytes = new ByteArrayOutputStream();
        try (ZipOutputStream zip = new ZipOutputStream(bytes);
                InputStream in =
                        dev.brms.eris.probe.Leak.class.getResourceAsStream(
                                "/dev/brms/eris/probe/Leak.class")) {
            zip.putNextEntry(new ZipEntry("dev/brms/eris/probe/Leak.class"));
            zip.write(in.readAllBytes());
            zip.closeEntry();
        }
        return bytes.toByteArray();
    }

    private static String sha(byte[] data) throws Exception {
        return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(data));
    }

    @Test
    void layerSharesOnlyTheBridgeAndRuntimePackagesAndTheJdk(@TempDir Path tmp) throws Exception {
        Path jar = tmp.resolve("leak.jar");
        Files.write(jar, leakJar());

        try (PluginLayerLoader layer =
                new PluginLayerLoader(List.of(jar), getClass().getClassLoader())) {
            // Shared with the game layer: one class identity.
            assertThat(layer.loadClass("dev.brms.eris.bridge.GameBridge"))
                    .isSameAs(dev.brms.eris.bridge.GameBridge.class);
            assertThat(layer.loadClass(PluginBinding.class.getName()))
                    .isSameAs(PluginBinding.class);
            // The JDK is visible.
            assertThat(layer.loadClass("java.util.List")).isSameAs(List.class);
            assertThat(layer.loadClass("javax.xml.parsers.DocumentBuilder")).isNotNull();
            // The application class path is not: junit is on it, the layer cannot see it.
            assertThatThrownBy(() -> layer.loadClass("org.junit.jupiter.api.Test"))
                    .isInstanceOf(ClassNotFoundException.class);
            assertThatThrownBy(() -> layer.loadClass("org.assertj.core.api.Assertions"))
                    .isInstanceOf(ClassNotFoundException.class);
            // A class on both: the layer's own jar wins, the app copy is invisible.
            Class<?> leak = layer.loadClass("dev.brms.eris.probe.Leak");
            assertThat(leak.getClassLoader()).isSameAs(layer);
            assertThat(leak).isNotSameAs(dev.brms.eris.probe.Leak.class);
            // Resources of the game layer are not visible either.
            assertThat(layer.getResource("junit-platform.properties")).isNull();
        }
    }

    @Test
    void extractionWritesVerifiesAndCleansUp(@TempDir Path tmp) throws Exception {
        byte[] a = "alpha".getBytes(StandardCharsets.UTF_8);
        byte[] b = "bravo".getBytes(StandardCharsets.UTF_8);
        Map<String, byte[]> resources = new LinkedHashMap<>();
        resources.put("a.jar", a);
        resources.put("b.jar", b);
        resources.put(
                "layer.sha256",
                ("# comment\n" + sha(a) + "  a.jar\n" + sha(b) + "  b.jar\n")
                        .getBytes(StandardCharsets.UTF_8));
        LayerFiles.Source source = name -> new ByteArrayInputStream(resources.get(name));
        Path dir = tmp.resolve("layer");
        Files.createDirectories(dir);
        Files.writeString(dir.resolve("stale.jar"), "old");
        Files.writeString(dir.resolve("b.jar"), "tampered");

        List<Path> paths = LayerFiles.extract(source, "layer.sha256", dir);

        assertThat(paths).containsExactly(dir.resolve("a.jar"), dir.resolve("b.jar"));
        assertThat(Files.readAllBytes(dir.resolve("a.jar"))).isEqualTo(a);
        assertThat(Files.readAllBytes(dir.resolve("b.jar"))).isEqualTo(b);
        assertThat(dir.resolve("stale.jar")).doesNotExist();

        // A warm second run rewrites nothing.
        long modified = Files.getLastModifiedTime(dir.resolve("a.jar")).toMillis();
        LayerFiles.extract(source, "layer.sha256", dir);
        assertThat(Files.getLastModifiedTime(dir.resolve("a.jar")).toMillis()).isEqualTo(modified);
    }

    @Test
    void aCorruptEmbeddedJarFailsAndLeavesNoPartialFile(@TempDir Path tmp) throws Exception {
        byte[] good = "good".getBytes(StandardCharsets.UTF_8);
        Map<String, byte[]> resources = new LinkedHashMap<>();
        resources.put("a.jar", "evil".getBytes(StandardCharsets.UTF_8));
        resources.put("layer.sha256", (sha(good) + "  a.jar\n").getBytes(StandardCharsets.UTF_8));
        Path dir = tmp.resolve("layer");

        assertThatThrownBy(() ->
                        LayerFiles.extract(
                                name -> new ByteArrayInputStream(resources.get(name)),
                                "layer.sha256",
                                dir))
                .isInstanceOf(IOException.class)
                .hasMessageContaining("does not match its hash");
        try (var files = Files.list(dir)) {
            assertThat(files.toList()).isEmpty();
        }
    }
}
