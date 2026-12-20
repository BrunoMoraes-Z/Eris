// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.paper;

import static org.assertj.core.api.Assertions.assertThat;

import com.sun.net.httpserver.HttpServer;
import dev.brms.eris.plugin.LoadedPlugin;
import dev.brms.eris.plugin.PluginState;
import dev.brms.eris.plugin.loader.LibraryConfig;
import java.io.IOException;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Map;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.TestInstance;
import org.junit.jupiter.api.io.TempDir;

/**
 * ADR-026 end to end, through the fake bridge: a plugin with {@code libraries:} (resolved from the
 * local fixture repository through the mirror setting), a {@code paper-plugin.yml} plugin whose
 * loader adds a Maven library and a bundled jar, and one whose loader's library fails its checksum.
 * The failing plugin must not stop the other two.
 */
@TestInstance(TestInstance.Lifecycle.PER_CLASS)
class PluginLibrariesEndToEndTest {

    private final FakeBridge bridge = new FakeBridge();
    private HttpServer repository;
    private Path cache;
    private PaperBinding binding;

    @BeforeAll
    void start(@TempDir Path tmp) throws IOException {
        Path root = Path.of(System.getProperty("eris.fixtureRepo"));
        repository =
                HttpServer.create(new InetSocketAddress(InetAddress.getLoopbackAddress(), 0), 0);
        repository.createContext(
                "/",
                exchange -> {
                    Path file =
                            root.resolve(exchange.getRequestURI().getPath().substring(1))
                                    .normalize();
                    if (!file.startsWith(root) || !Files.isRegularFile(file)) {
                        exchange.sendResponseHeaders(404, -1);
                    } else {
                        byte[] body = Files.readAllBytes(file);
                        exchange.sendResponseHeaders(200, body.length);
                        exchange.getResponseBody().write(body);
                    }
                    exchange.close();
                });
        repository.start();
        String url = "http://127.0.0.1:" + repository.getAddress().getPort();
        System.setProperty("eris.fixture.repo", url);

        Path plugins = tmp.resolve("plugins");
        Files.createDirectories(plugins);
        for (String fixture : new String[] {"libuser", "loaderuser", "loaderfail"}) {
            Files.copy(
                    PaperBindingEndToEndTest.fixtureJar(fixture),
                    plugins.resolve(fixture + ".jar"));
        }
        cache = tmp.resolve(".eris").resolve("plugin-libraries");
        binding =
                new PaperBinding(
                        bridge,
                        getClass().getClassLoader(),
                        plugins,
                        System.getLogger("eris-test"));
        // libraries: is Central only, as on Paper; the mirror setting points Central at the fixture
        // repository, which is also how the operator of an air-gapped server would do it.
        binding.libraryConfig(new LibraryConfig(cache, url, 10, 30, false, true));
        binding.start();
    }

    @AfterAll
    void stop() {
        if (binding != null) {
            binding.close();
        }
        repository.stop(0);
        System.clearProperty("eris.fixture.repo");
    }

    private LoadedPlugin plugin(String name) {
        return binding.runtime().plugin(name).orElseThrow();
    }

    private Map<String, String> fields(String line) {
        Map<String, String> out = new java.util.LinkedHashMap<>();
        for (String part : line.substring(line.indexOf(':') + 2).split(" (?=[a-zA-Z]+=)")) {
            int eq = part.indexOf('=');
            out.put(part.substring(0, eq), part.substring(eq + 1));
        }
        return out;
    }

    private String line(String prefix) {
        return bridge.console.messages.stream()
                .filter(m -> m.startsWith(prefix))
                .findFirst()
                .orElseThrow(() -> new AssertionError("no console line " + prefix));
    }

    @Test
    void aPluginYmlLibraryIsResolvedLoadedAndSeenOnlyByThatPlugin() {
        assertThat(plugin("LibUser").state()).isEqualTo(PluginState.ENABLED);
        assertThat(bridge.console.messages).contains("LibUser load: library class visible");

        Map<String, String> probe = fields(line("LibUser enable: "));

        assertThat(probe)
                .containsEntry("describe", "fixture-lib 1.0 + fixture-lib-dep 1.0")
                .containsEntry("libLoaderIsUrlLoader", "true")
                .containsEntry("libLoaderIsPluginLoader", "false")
                .containsEntry("libLoaderIsServerLoader", "false")
                .containsEntry("libJar", "fixture-lib-1.0.jar")
                .containsEntry("depJar", "fixture-lib-dep-1.0.jar")
                .containsEntry("pluginCopyWins", "plugin")
                .containsEntry("libraryOwnCopy", "library")
                .containsEntry("libraryCannotSeePlugin", "true")
                .containsEntry("resourceOnlyInLibrary", "true")
                .containsEntry("firstResource", "plugin")
                .containsEntry("allResources", "[plugin, library]");
        assertThat(Files.isDirectory(cache)).isTrue();
    }

    @Test
    void aLoaderClassAddsAMavenLibraryAndABundledJar() {
        assertThat(plugin("LoaderUser").state()).isEqualTo(PluginState.ENABLED);

        Map<String, String> probe = fields(line("LoaderUser enable: "));

        assertThat(probe)
                .containsEntry("describe", "fixture-lib 1.0 + fixture-lib-dep 1.0")
                .containsEntry("libJar", "fixture-lib-1.0.jar")
                .containsEntry("bundled", "bundled 1.0@bundled.jar")
                .containsEntry("allResources", "[plugin, library]");
        assertThat(bridge.console.messages).contains("LoaderUser load: library class visible");
    }

    @Test
    void aLoaderWhoseLibraryFailsItsChecksumFailsOnlyThatPlugin() {
        assertThat(plugin("LoaderFail").state()).isEqualTo(PluginState.FAILED);
        assertThat(plugin("LoaderFail").failure()).contains("construction failed");
        assertThat(bridge.console.messages).doesNotContain("LoaderFail enable: reached");
        assertThat(fields(line("LoaderUser enable: "))).containsEntry("loaderFailPlugin", "false");
    }
}
