// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.plugin;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import dev.brms.eris.plugin.loader.PluginClassLoader;
import dev.brms.eris.plugin.loader.PluginClassTransformer;
import dev.brms.eris.plugin.loader.PluginLayerLoader;
import java.io.ByteArrayOutputStream;
import java.io.InputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/** The transformer seam: a working transformer, and the two ways one can fail (G5). */
class PluginClassTransformerTest {

    private static final String LEAK = "dev.brms.eris.probe.Leak";

    private static Path jar(Path dir) throws Exception {
        ByteArrayOutputStream bytes = new ByteArrayOutputStream();
        try (ZipOutputStream zip = new ZipOutputStream(bytes);
                InputStream in =
                        dev.brms.eris.probe.Leak.class.getResourceAsStream(
                                "/dev/brms/eris/probe/Leak.class")) {
            zip.putNextEntry(new ZipEntry("dev/brms/eris/probe/Leak.class"));
            zip.write(in.readAllBytes());
            zip.closeEntry();
        }
        Path jar = dir.resolve("probe.jar");
        Files.write(jar, bytes.toByteArray());
        return jar;
    }

    private static PluginClassLoader loader(Path dir, PluginClassTransformer transformer)
            throws Exception {
        // An empty layer parent that shares nothing, so the class has to come from the plugin jar.
        PluginLayerLoader layer = new PluginLayerLoader(List.of(), getLoader());
        return new PluginClassLoader(
                "Probe", jar(dir), layer, List.of(), name -> null, transformer);
    }

    private static ClassLoader getLoader() {
        return PluginClassTransformerTest.class.getClassLoader();
    }

    @Test
    void aTransformerThatReturnsBytesIsUsedAndTheClassGetsItsCodeSource(@TempDir Path tmp)
            throws Exception {
        AtomicInteger calls = new AtomicInteger();
        PluginClassTransformer copying =
                (name, bytes) -> {
                    calls.incrementAndGet();
                    return bytes.clone();
                };
        try (PluginClassLoader loader = loader(tmp, copying)) {
            Class<?> type = loader.loadClass(LEAK);

            assertThat(type.getClassLoader()).isSameAs(loader);
            assertThat(calls).hasValue(1);
            assertThat(type.getProtectionDomain().getCodeSource().getLocation())
                    .isEqualTo(tmp.resolve("probe.jar").toUri().toURL());
        }
    }

    @Test
    void aTransformerThatThrowsFailsOnlyThatClassAndNamesPluginAndClass(@TempDir Path tmp)
            throws Exception {
        PluginClassTransformer broken =
                (name, bytes) -> {
                    throw new IllegalStateException("boom");
                };
        try (PluginClassLoader loader = loader(tmp, broken)) {
            assertThatThrownBy(() -> loader.loadClass(LEAK))
                    .isInstanceOf(ClassFormatError.class)
                    .hasMessageContaining("Probe")
                    .hasMessageContaining(LEAK)
                    .hasRootCauseMessage("boom");
            // The loader itself is still usable: a class the transformer is not asked about works.
            assertThat(loader.loadClass("java.lang.String")).isSameAs(String.class);
        }
    }

    @Test
    void aTransformerThatReturnsNullFailsWithAClearError(@TempDir Path tmp) throws Exception {
        try (PluginClassLoader loader = loader(tmp, (name, bytes) -> null)) {
            assertThatThrownBy(() -> loader.loadClass(LEAK))
                    .isInstanceOf(ClassFormatError.class)
                    .hasMessageContaining("Probe")
                    .hasMessageContaining(LEAK)
                    .hasMessageContaining("returned no bytes");
        }
    }
}
