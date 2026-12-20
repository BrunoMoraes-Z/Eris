// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.paper;

import static org.assertj.core.api.Assertions.assertThat;

import dev.brms.eris.plugin.loader.LayerFiles;
import dev.brms.eris.plugin.loader.PluginLayerLoader;
import java.io.InputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Collections;
import java.util.List;
import org.junit.jupiter.api.Test;

/**
 * ADR-026 decision 3, option Y, against the real layer directory the build produces: the Eris
 * {@code MavenLibraryResolver} must be the one a plugin gets, because the Paper API's copy
 * hard-codes {@code libraries}.
 */
class LayerShadowTest {

    private static final String RESOLVER =
            "io/papermc/paper/plugin/loader/library/impl/MavenLibraryResolver.class";

    private PluginLayerLoader layer() throws Exception {
        Path dir = Path.of(System.getProperty("eris.layerDir"));
        List<Path> jars;
        try (InputStream index = Files.newInputStream(dir.resolve("layer.sha256"))) {
            jars =
                    LayerFiles.parseIndex(new String(index.readAllBytes())).stream()
                            .map(entry -> dir.resolve(entry.name()))
                            .toList();
        }
        return new PluginLayerLoader(jars, getClass().getClassLoader());
    }

    @Test
    void theLayerServesTheErisMavenLibraryResolverAheadOfPapersCopy() throws Exception {
        try (PluginLayerLoader layer = layer()) {
            Class<?> type = layer.loadClass(RESOLVER.replace('/', '.').replaceAll("\\.class$", ""));

            assertThat(type.getProtectionDomain().getCodeSource().getLocation().toString())
                    .contains("eris-paper-binding");
            // Paper's own copy is still in paper-api, behind ours.
            assertThat(Collections.list(layer.getResources(RESOLVER))).hasSize(2);
        }
    }

    @Test
    void theLayerHoldsTheThreeDriversPaperShipsAndTheTransportChain() throws Exception {
        try (PluginLayerLoader layer = layer()) {
            assertThat(Collections.list(layer.getResources("META-INF/services/java.sql.Driver")))
                    .hasSize(2); // mysql-connector-j and sqlite-jdbc; none is loaded by this call
            for (String type :
                    List.of(
                            "com.mysql.cj.jdbc.Driver",
                            "com.google.protobuf.Message",
                            "org.sqlite.JDBC",
                            "org.eclipse.aether.connector.basic.BasicRepositoryConnectorFactory",
                            "org.eclipse.aether.transport.http.HttpTransporterFactory",
                            "org.apache.http.client.HttpClient",
                            "org.apache.commons.logging.LogFactory")) {
                assertThat(layer.getResource(type.replace('.', '/') + ".class"))
                        .as(type)
                        .isNotNull();
            }
        }
    }
}
