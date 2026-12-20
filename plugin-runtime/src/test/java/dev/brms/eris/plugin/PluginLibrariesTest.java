// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.plugin;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import dev.brms.eris.plugin.descriptor.DescriptorException;
import dev.brms.eris.plugin.descriptor.DescriptorFormat;
import dev.brms.eris.plugin.descriptor.DescriptorParser;
import dev.brms.eris.plugin.descriptor.PluginDescriptor;
import dev.brms.eris.plugin.descriptor.YamlTreeParser;
import dev.brms.eris.plugin.event.EventBus;
import dev.brms.eris.plugin.loader.LibraryClassLoader;
import dev.brms.eris.plugin.loader.LibraryRepository;
import dev.brms.eris.plugin.loader.LibraryResolutionException;
import dev.brms.eris.plugin.loader.PluginClassLoader;
import dev.brms.eris.plugin.loader.PluginLibraries;
import dev.brms.eris.plugin.scheduler.Scheduler;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.URL;
import java.net.URLClassLoader;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.function.Function;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.yaml.snakeyaml.LoaderOptions;
import org.yaml.snakeyaml.Yaml;
import org.yaml.snakeyaml.constructor.SafeConstructor;

/**
 * ADR-026, runtime side: the descriptor keys, the lookup order of a plugin loader with libraries
 * (own jar, layer, libraries, dependencies), and what the runtime does with a {@link
 * PluginLibraries} port, with a fake one: no network, no Maven.
 */
class PluginLibrariesTest {

    @TempDir Path tmp;

    private final ManualTicks ticks = new ManualTicks();
    private final Scheduler scheduler = new Scheduler(ticks, 2, 64, System.getLogger("test"));
    private final List<String> log = Collections.synchronizedList(new ArrayList<>());
    private final List<String> runtimeLog = Collections.synchronizedList(new ArrayList<>());
    private final List<String> resolved = Collections.synchronizedList(new ArrayList<>());
    private Path libraryJar;
    private boolean failResolution;

    private final List<PluginRuntime> runtimes = new ArrayList<>();

    @AfterEach
    void close() throws IOException {
        scheduler.close();
        for (PluginRuntime runtime : runtimes) {
            for (LoadedPlugin plugin : runtime.plugins()) {
                if (plugin.classLoader() != null) {
                    plugin.classLoader().close();
                }
            }
        }
    }

    // ---- helpers ------------------------------------------------------------------------------

    private static Map<String, Object> yaml(String text) {
        return new Yaml(new SafeConstructor(new LoaderOptions())).load(text);
    }

    private Path jar(String file, Map<String, byte[]> entries) throws IOException {
        Path path = tmp.resolve(file);
        try (OutputStream out = Files.newOutputStream(path);
                ZipOutputStream zip = new ZipOutputStream(out)) {
            for (Map.Entry<String, byte[]> entry : entries.entrySet()) {
                zip.putNextEntry(new ZipEntry(entry.getKey()));
                zip.write(entry.getValue());
                zip.closeEntry();
            }
        }
        return path;
    }

    private static byte[] leakClass() throws IOException {
        try (InputStream in =
                dev.brms.eris.probe.Leak.class.getResourceAsStream(
                        "/dev/brms/eris/probe/Leak.class")) {
            return in.readAllBytes();
        }
    }

    private static byte[] text(String value) {
        return value.getBytes(StandardCharsets.UTF_8);
    }

    // ---- descriptor ---------------------------------------------------------------------------

    @Test
    void pluginYmlLibrariesAndLoaderAreParsed() throws Exception {
        PluginDescriptor d =
                DescriptorParser.parse(
                        DescriptorFormat.BUKKIT,
                        yaml(
                                """
                                name: P
                                main: p.Main
                                version: 1
                                paper-plugin-loader: p.Loader
                                libraries:
                                  - com.example:lib:1.2
                                  - com.example:other:jar:linux:3.0
                                """));

        assertThat(d.libraries())
                .containsExactly("com.example:lib:1.2", "com.example:other:jar:linux:3.0");
        assertThat(d.loader()).isEqualTo("p.Loader");
    }

    @Test
    void paperSkipLibrariesEmptiesTheListAsPaperDoes() throws Exception {
        PluginDescriptor d =
                DescriptorParser.parse(
                        DescriptorFormat.BUKKIT,
                        yaml(
                                """
                                name: P
                                main: p.Main
                                version: 1
                                paper-skip-libraries: true
                                libraries: [com.example:lib:1.2]
                                """));

        assertThat(d.libraries()).isEmpty();
    }

    @Test
    void aMalformedCoordinateRejectsThePlugin() {
        assertThatThrownBy(() ->
                        DescriptorParser.parse(
                                DescriptorFormat.BUKKIT,
                                yaml(
                                        """
                                        name: P
                                        main: p.Main
                                        version: 1
                                        libraries: [not-a-coordinate]
                                        """)))
                .isInstanceOf(DescriptorException.class)
                .hasMessageContaining("not-a-coordinate");
        assertThatThrownBy(() ->
                        DescriptorParser.parse(
                                DescriptorFormat.BUKKIT,
                                yaml(
                                        """
                                        name: P
                                        main: p.Main
                                        version: 1
                                        libraries: {a: b}
                                        """)))
                .isInstanceOf(DescriptorException.class);
    }

    @Test
    void aCoordinateThatCouldLeaveTheCacheRejectsThePlugin() {
        for (String bad :
                List.of(
                        "..:b:1",
                        "a:..:1",
                        "a:b:../../x",
                        "a:b:jar:../c:1",
                        "a/b:c:1",
                        "a:b\\c:1")) {
            assertThatThrownBy(() ->
                            DescriptorParser.parse(
                                    DescriptorFormat.BUKKIT,
                                    yaml(
                                            "name: P\nmain: p.Main\nversion: 1\nlibraries: ['"
                                                    + bad.replace("\\", "\\\\")
                                                    + "']\n")))
                    .as(bad)
                    .isInstanceOf(DescriptorException.class)
                    .hasMessageContaining("refused");
        }
        // A groupId that is a single dot is legal.
        assertThat(
                        org.assertj.core.api.Assertions.catchThrowable(() ->
                                DescriptorParser.parse(
                                        DescriptorFormat.BUKKIT,
                                        yaml(
                                                "name: P\nmain: p.Main\nversion: 1\nlibraries: ['.:b:1']\n"))))
                .isNull();
    }

    @Test
    void paperPluginYmlHasNoLibrariesKey() throws Exception {
        PluginDescriptor d =
                DescriptorParser.parse(
                        DescriptorFormat.PAPER,
                        yaml(
                                """
                                name: P
                                main: p.Main
                                version: 1
                                loader: p.Loader
                                libraries: [com.example:lib:1.2]
                                """));

        assertThat(d.libraries()).isEmpty();
        assertThat(d.loader()).isEqualTo("p.Loader");
    }

    // ---- class loader lookup ------------------------------------------------------------------

    private record Loaders(
            URLClassLoader layer, PluginClassLoader plugin, LibraryClassLoader libraries) {}

    private Loaders loaders(
            Map<String, byte[]> layerEntries,
            Map<String, byte[]> pluginEntries,
            Map<String, byte[]> libraryEntries)
            throws Exception {
        Path layerJar = jar("layer.jar", layerEntries);
        Path pluginJar = jar("plugin.jar", pluginEntries);
        Path libJar = jar("lib.jar", libraryEntries);
        URLClassLoader layer = new URLClassLoader(new URL[] {layerJar.toUri().toURL()}, null);
        PluginClassLoader plugin =
                new PluginClassLoader("P", pluginJar, layer, List.of(), name -> null);
        LibraryClassLoader libraries = new LibraryClassLoader("P", List.of(libJar), layer);
        plugin.libraries(libraries);
        return new Loaders(layer, plugin, libraries);
    }

    private static final String LEAK = "dev.brms.eris.probe.Leak";
    private static final String LEAK_PATH = "dev/brms/eris/probe/Leak.class";
    private static final String TICKS = "dev.brms.eris.probe.Other";
    private static final String TICKS_PATH = "dev/brms/eris/probe/Other.class";

    private static byte[] ticksClass() throws IOException {
        try (InputStream in = dev.brms.eris.probe.Other.class.getResourceAsStream("Other.class")) {
            return in.readAllBytes();
        }
    }

    @Test
    void theLayerWinsOverThePluginAndTheLibrary() throws Exception {
        Loaders l =
                loaders(
                        Map.of(LEAK_PATH, leakClass()),
                        Map.of(LEAK_PATH, leakClass()),
                        Map.of(LEAK_PATH, leakClass()));
        try (l.layer;
                l.plugin) {
            assertThat(l.plugin.loadClass(LEAK).getClassLoader()).isSameAs(l.layer);
        }
    }

    @Test
    void thePluginsOwnJarWinsOverItsLibrary() throws Exception {
        Loaders l =
                loaders(Map.of(), Map.of(LEAK_PATH, leakClass()), Map.of(LEAK_PATH, leakClass()));
        try (l.layer;
                l.plugin) {
            assertThat(l.plugin.loadClass(LEAK).getClassLoader()).isSameAs(l.plugin);
        }
    }

    @Test
    void aClassOnlyTheLibraryHasComesFromTheLibraryLoader() throws Exception {
        Loaders l = loaders(Map.of(), Map.of(), Map.of(LEAK_PATH, leakClass()));
        try (l.layer;
                l.plugin) {
            assertThat(l.plugin.loadClass(LEAK).getClassLoader()).isSameAs(l.libraries);
        }
    }

    @Test
    void aLibraryNeverSeesThePluginsOwnClasses() throws Exception {
        Loaders l = loaders(Map.of(), Map.of(LEAK_PATH, leakClass()), Map.of());
        try (l.layer;
                l.plugin) {
            assertThat(l.plugin.loadClass(LEAK)).isNotNull();
            assertThatThrownBy(() -> l.libraries.loadClass(LEAK))
                    .isInstanceOf(ClassNotFoundException.class);
        }
    }

    @Test
    void resourcesOfTheLibrariesFollowThePluginsOwn() throws Exception {
        Loaders l =
                loaders(
                        Map.of("layer.txt", text("layer")),
                        Map.of("both.txt", text("plugin")),
                        Map.of(
                                "both.txt", text("library"),
                                "only.txt", text("library only")));
        try (l.layer;
                l.plugin) {
            assertThat(read(l.plugin.getResource("only.txt"))).isEqualTo("library only");
            assertThat(read(l.plugin.getResource("both.txt"))).isEqualTo("plugin");
            List<String> all = new ArrayList<>();
            for (URL url : Collections.list(l.plugin.getResources("both.txt"))) {
                all.add(read(url));
            }
            assertThat(all).containsExactly("plugin", "library");
            // A layer resource is listed once, not again through the library loader's parent.
            assertThat(Collections.list(l.plugin.getResources("layer.txt"))).hasSize(1);
        }
    }

    private static String read(URL url) throws IOException {
        java.net.URLConnection connection = url.openConnection();
        connection.setUseCaches(false); // a cached JarFile would keep the jar open (Windows)
        try (InputStream in = connection.getInputStream()) {
            return new String(in.readAllBytes(), StandardCharsets.UTF_8);
        }
    }

    @Test
    void aDependentSeesItsDependencysLibrariesButNotAnUnrelatedPluginsLibraries() throws Exception {
        Path coreJar = jar("core.jar", Map.of());
        Path libJar = jar("corelib.jar", Map.of(LEAK_PATH, leakClass()));
        Path userJar = jar("user.jar", Map.of());
        Path strangerJar = jar("stranger.jar", Map.of());
        Path strangerLib = jar("strangerlib.jar", Map.of(TICKS_PATH, ticksClass()));
        Map<String, PluginClassLoader> registry = new LinkedHashMap<>();
        URLClassLoader layer = new URLClassLoader(new URL[0], null);
        Function<String, PluginClassLoader> lookup = registry::get;
        PluginClassLoader core = new PluginClassLoader("Core", coreJar, layer, List.of(), lookup);
        core.libraries(new LibraryClassLoader("Core", List.of(libJar), layer));
        PluginClassLoader user =
                new PluginClassLoader("User", userJar, layer, List.of("Core"), lookup);
        PluginClassLoader stranger =
                new PluginClassLoader("Stranger", strangerJar, layer, List.of(), lookup);
        stranger.libraries(new LibraryClassLoader("Stranger", List.of(strangerLib), layer));
        registry.put("Core", core);
        registry.put("User", user);
        registry.put("Stranger", stranger);
        user.globalGroup(registry::values);
        try (layer;
                core;
                user;
                stranger) {
            assertThat(user.loadClass(LEAK).getClassLoader()).isSameAs(core.libraries());
            assertThat(stranger.loadClass(TICKS).getClassLoader()).isSameAs(stranger.libraries());
            // Not a declared dependency: its own jar is visible through the global group, its
            // libraries are not (Paper passes checkLibraries only for transitive dependencies).
            assertThatThrownBy(() -> user.loadClass(TICKS))
                    .isInstanceOf(ClassNotFoundException.class);
        }
    }

    @Test
    void closingThePluginLoaderClosesItsLibraries() throws Exception {
        Loaders l = loaders(Map.of(), Map.of(), Map.of(LEAK_PATH, leakClass()));
        l.plugin.close();
        l.layer.close();

        assertThatThrownBy(() -> l.libraries.loadClass(LEAK))
                .isInstanceOf(ClassNotFoundException.class);
    }

    // ---- runtime ------------------------------------------------------------------------------

    private final class FakeLibraries implements PluginLibraries {
        @Override
        public List<Path> resolve(
                String plugin, List<String> coordinates, List<LibraryRepository> repositories)
                throws LibraryResolutionException {
            resolved.add(plugin + " " + coordinates);
            if (failResolution) {
                throw new LibraryResolutionException(
                        "Error resolving libraries", new IOException("no such artifact"));
            }
            return List.of(libraryJar);
        }
    }

    private final class Host implements PluginHost {
        @Override
        public YamlTreeParser yaml() {
            return in ->
                    new Yaml(new SafeConstructor(new LoaderOptions()))
                            .load(new String(in.readAllBytes(), StandardCharsets.UTF_8));
        }

        @Override
        public PluginClassLoader createClassLoader(
                LoadedPlugin plugin,
                ClassLoader parent,
                Function<String, PluginClassLoader> registry)
                throws IOException {
            return new PluginClassLoader(plugin.name(), plugin.jar(), parent, List.of(), registry);
        }

        @Override
        public List<Path> classpathLibraries(LoadedPlugin plugin) {
            log.add("loader " + plugin.name());
            return List.of(tmp.resolve("from-loader.jar"));
        }

        @Override
        public PluginInstance instantiate(LoadedPlugin plugin) {
            return new PluginInstance() {
                @Override
                public void load() {
                    log.add("load " + plugin.name());
                }

                @Override
                public void enable() {
                    log.add("enable " + plugin.name());
                }

                @Override
                public void disable() {
                    log.add("disable " + plugin.name());
                }
            };
        }
    }

    private PluginRuntime runtime(PluginLibraries libraries) {
        System.Logger capture =
                new System.Logger() {
                    @Override
                    public String getName() {
                        return "capture";
                    }

                    @Override
                    public boolean isLoggable(Level level) {
                        return true;
                    }

                    @Override
                    public void log(
                            Level level,
                            java.util.ResourceBundle bundle,
                            String message,
                            Throwable t) {
                        runtimeLog.add(message);
                    }

                    @Override
                    public void log(
                            Level level,
                            java.util.ResourceBundle bundle,
                            String format,
                            Object... params) {
                        runtimeLog.add(format);
                    }
                };
        PluginRuntime runtime =
                new PluginRuntime(
                        new Host(),
                        new URLClassLoader(new URL[0], null),
                        new EventBus(e -> false),
                        scheduler,
                        ticks::isMainThread,
                        capture);
        runtime.libraries(libraries);
        runtimes.add(runtime);
        return runtime;
    }

    private void plugin(String name, String descriptor, String body) throws IOException {
        Path dir = Files.createDirectories(tmp.resolve("plugins"));
        try (OutputStream out = Files.newOutputStream(dir.resolve(name + ".jar"));
                ZipOutputStream zip = new ZipOutputStream(out)) {
            zip.putNextEntry(new ZipEntry(descriptor));
            zip.write(text("name: " + name + "\nmain: x.Main\nversion: '1'\n" + body));
            zip.closeEntry();
        }
    }

    @Test
    void aPluginWithoutLibrariesNeverTouchesTheResolverOrGetsALoader() throws Exception {
        plugin("Plain", "plugin.yml", "");
        PluginRuntime runtime = runtime(new FakeLibraries());

        runtime.loadAll(tmp.resolve("plugins"));
        runtime.enableAll();

        assertThat(resolved).isEmpty();
        assertThat(log).doesNotContain("loader Plain");
        assertThat(runtime.plugin("Plain").orElseThrow().classLoader().libraries()).isNull();
        assertThat(runtimeLog).noneMatch(line -> line.contains("libraries"));
    }

    @Test
    void resolvedLibrariesAreHandedToThePluginLoaderWithPapersLogLines() throws Exception {
        libraryJar = jar("fixture-lib.jar", Map.of(LEAK_PATH, leakClass()));
        plugin("Needy", "plugin.yml", "libraries: [com.example:lib:1.0]\n");
        PluginRuntime runtime = runtime(new FakeLibraries());

        runtime.loadAll(tmp.resolve("plugins"));

        LoadedPlugin needy = runtime.plugin("Needy").orElseThrow();
        try {
            assertThat(needy.state()).isEqualTo(PluginState.LOADED);
            assertThat(resolved).containsExactly("Needy [com.example:lib:1.0]");
            assertThat(needy.classLoader().loadClass(LEAK).getClassLoader())
                    .isSameAs(needy.classLoader().libraries());
            assertThat(runtimeLog)
                    .contains(
                            "[Needy] Loading 1 libraries... please wait",
                            "[Needy] Loaded library " + libraryJar);
        } finally {
            needy.classLoader().close();
        }
    }

    @Test
    void theLoaderClassJarsComeBeforeTheResolvedOnesAndPaperPluginYmlLogsNoLibraryLines()
            throws Exception {
        libraryJar = jar("fixture-lib.jar", Map.of());
        jar("from-loader.jar", Map.of());
        plugin("Legacy", "plugin.yml", "paper-plugin-loader: x.Loader\nlibraries: [a:b:1]\n");
        plugin("Modern", "paper-plugin.yml", "loader: x.Loader\n");
        PluginRuntime runtime = runtime(new FakeLibraries());

        runtime.loadAll(tmp.resolve("plugins"));

        List<URL> legacy =
                List.of(runtime.plugin("Legacy").orElseThrow().classLoader().libraries().getURLs());
        assertThat(
                        legacy.stream()
                                .map(u ->
                                        Path.of(java.net.URI.create(u.toString()))
                                                .getFileName()
                                                .toString()))
                .containsExactly("from-loader.jar", "fixture-lib.jar");
        assertThat(runtimeLog)
                .contains("[Legacy] Loading 1 libraries... please wait")
                .noneMatch(line -> line.startsWith("[Modern]"));
        assertThat(resolved).containsExactly("Legacy [a:b:1]");
    }

    @Test
    void aFailedResolutionFailsOnlyThatPluginAndItsDependents() throws Exception {
        failResolution = true;
        plugin("Needy", "plugin.yml", "libraries: [com.example:missing:1.0]\n");
        plugin("Fine", "plugin.yml", "");
        plugin("Dependent", "plugin.yml", "depend: [Needy]\n");
        PluginRuntime runtime = runtime(new FakeLibraries());

        runtime.loadAll(tmp.resolve("plugins"));
        runtime.enableAll();

        assertThat(runtime.plugin("Needy").orElseThrow().state()).isEqualTo(PluginState.FAILED);
        assertThat(runtime.plugin("Dependent").orElseThrow().state()).isEqualTo(PluginState.FAILED);
        assertThat(runtime.plugin("Fine").orElseThrow().state()).isEqualTo(PluginState.ENABLED);
        assertThat(log).doesNotContain("load Needy", "enable Needy", "load Dependent");
        assertThat(runtime.plugin("Needy").orElseThrow().failure()).contains("construction failed");
    }

    @Test
    void withoutAResolverAPluginThatDeclaresLibrariesFailsAlone() throws Exception {
        plugin("Needy", "plugin.yml", "libraries: [com.example:lib:1.0]\n");
        plugin("Fine", "plugin.yml", "");
        PluginRuntime runtime = runtime(null);

        runtime.loadAll(tmp.resolve("plugins"));

        assertThat(runtime.plugin("Needy").orElseThrow().state()).isEqualTo(PluginState.FAILED);
        assertThat(runtime.plugin("Fine").orElseThrow().state()).isEqualTo(PluginState.LOADED);
    }
}
