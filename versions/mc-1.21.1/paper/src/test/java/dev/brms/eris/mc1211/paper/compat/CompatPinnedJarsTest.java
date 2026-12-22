// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.paper.compat;

import static org.assertj.core.api.Assertions.assertThat;

import dev.brms.eris.mc1211.paper.PaperPluginBinding;
import dev.brms.eris.plugin.compat.CompatDecisions;
import dev.brms.eris.plugin.compat.CompatSettings;
import dev.brms.eris.plugin.compat.PluginCompat;
import dev.brms.eris.plugin.loader.NmsGrants;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.zip.ZipEntry;
import java.util.zip.ZipFile;
import java.util.zip.ZipOutputStream;
import org.junit.jupiter.api.Assumptions;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;

/**
 * The scan and the decision over the pinned jars (read as data, never loaded). Skipped when a jar
 * is not cached, unless {@code ERIS_REQUIRE_SERVICE_PLUGINS=1}.
 */
class CompatPinnedJarsTest {

    @TempDir Path root;

    private static Path pinned(String file) {
        Path jar = Path.of(System.getProperty("eris.servicePluginCache")).resolve(file);
        if (!Files.isRegularFile(jar)) {
            assertThat(Boolean.getBoolean("eris.requireServicePlugins"))
                    .as(file + " is not in local/cache/service-plugins")
                    .isFalse();
            Assumptions.abort(file + " is not cached");
        }
        return jar;
    }

    @ParameterizedTest
    @ValueSource(
            strings = {
                "ChestShop-3.12.2.jar",
                "EssentialsX-2.21.0.jar",
                "FastAsyncWorldEdit-Paper-2.16.3.jar",
                "ProtocolLib-5.3.0.jar",
                "SkinsRestorer-15.12.7.jar",
                "WorldEdit-7.3.9.jar",
                "WorldGuard-7.0.12.jar",
            })
    void aRealJarIsScannedCompletely(String file) throws IOException {
        List<String> warnings = new ArrayList<>();

        new CompatScanner(null, warnings::add).scan(pinned(file), null);

        assertThat(warnings).isEmpty();
    }

    /** The pinned classes with another version in plugin.yml: an older build of the plugin. */
    @ParameterizedTest
    @CsvSource({
        "WorldEdit-7.3.9.jar, WorldEdit, 7.3.6",
        "FastAsyncWorldEdit-Paper-2.16.3.jar, FastAsyncWorldEdit, 2.12.2",
    })
    void anOlderBuildOfAnOffPluginIsNotGranted(String file, String name, String version)
            throws IOException {
        Path plugins = root.resolve("plugins");
        Files.createDirectories(plugins);
        Path older = plugins.resolve("older.jar");
        try (ZipFile in = new ZipFile(pinned(file).toFile());
                OutputStream out = Files.newOutputStream(older);
                ZipOutputStream zip = new ZipOutputStream(out)) {
            for (ZipEntry entry : in.stream().toList()) {
                zip.putNextEntry(new ZipEntry(entry.getName()));
                if (entry.getName().equals("plugin.yml")) {
                    String yml;
                    try (InputStream stream = in.getInputStream(entry)) {
                        yml = new String(stream.readAllBytes(), StandardCharsets.UTF_8);
                    }
                    zip.write(
                            yml.replaceFirst("(?m)^version:.*$", "version: '" + version + "'")
                                    .getBytes(StandardCharsets.UTF_8));
                } else {
                    try (InputStream stream = in.getInputStream(entry)) {
                        stream.transferTo(zip);
                    }
                }
                zip.closeEntry();
            }
        }
        // The jar itself shows a 1.21 adapter or other signals: only the database holds it back.
        assertThat(CompatScanner.scanJar(older).grant()).isTrue();
        CompatSettings auto =
                new CompatSettings(
                        true,
                        NmsGrants.none(),
                        NmsGrants.none(),
                        true,
                        NmsGrants.none(),
                        NmsGrants.none());

        CompatDecisions decisions =
                new PaperPluginBinding().compat(plugins, auto, new CompatJars.Log());

        assertThat(decisions.nms(name)).isFalse();
        assertThat(decisions.all())
                .singleElement()
                .extracting(PluginCompat::nmsSource)
                .isEqualTo(PluginCompat.Source.DATABASE);
    }
}
