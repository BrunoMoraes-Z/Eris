// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.paper;

import static org.assertj.core.api.Assertions.assertThat;

import io.papermc.paper.plugin.configuration.PluginMeta;
import java.io.IOException;
import java.io.OutputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.jar.JarEntry;
import java.util.jar.JarOutputStream;
import javax.tools.JavaCompiler;
import javax.tools.ToolProvider;
import org.bukkit.plugin.PluginDescriptionFile;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/**
 * The loader class of a plugin runs in a temporary loader that Paper closes right after {@code
 * classloader}, and the libraries it added are registered after that (Paper 1.21.1 build 133:
 * {@code PaperPluginProviderFactory#build}, {@code PaperClasspathBuilder#buildLibraryPaths}). On
 * Paper the closed loader can still define the plugin's classes, because its {@code findClass}
 * reads from the jar file the factory keeps open, so a plugin's own {@code ClassPathLibrary} may
 * first touch another class of the plugin inside {@code register}. A closed {@code URLClassLoader}
 * could not; the runner keeps the loader open until every library is registered.
 */
class PluginLoaderRunnerTest {

    private static final String LOADER =
            """
            package fixture;
            public final class Loader implements io.papermc.paper.plugin.loader.PluginLoader {
                public void classloader(io.papermc.paper.plugin.loader.PluginClasspathBuilder builder) {
                    builder.addLibrary(new Library());
                }
            }
            """;
    private static final String LIBRARY =
            """
            package fixture;
            public final class Library implements io.papermc.paper.plugin.loader.library.ClassPathLibrary {
                public void register(io.papermc.paper.plugin.loader.library.LibraryStore store) {
                    // A class of the plugin that nothing has loaded yet.
                    store.addLibrary(java.nio.file.Path.of(Second.name()));
                }
            }
            """;
    private static final String SECOND =
            """
            package fixture;
            final class Second {
                // A method, not a constant: javac would inline a constant and never load Second.
                static String name() {
                    return "second-was-loaded.jar";
                }
            }
            """;

    private static Path pluginJar(Path dir) throws IOException {
        Path sources = Files.createDirectories(dir.resolve("src"));
        Path classes = Files.createDirectories(dir.resolve("classes"));
        List<Path> files =
                List.of(
                        write(sources, "Loader", LOADER),
                        write(sources, "Library", LIBRARY),
                        write(sources, "Second", SECOND));
        JavaCompiler compiler = ToolProvider.getSystemJavaCompiler();
        List<String> args =
                new java.util.ArrayList<>(
                        List.of(
                                "-d",
                                classes.toString(),
                                "-cp",
                                System.getProperty("java.class.path")));
        files.forEach(f -> args.add(f.toString()));
        assertThat(compiler.run(null, null, null, args.toArray(String[]::new))).isZero();
        Path jar = dir.resolve("plugin.jar");
        try (OutputStream out = Files.newOutputStream(jar);
                JarOutputStream zip = new JarOutputStream(out);
                var compiled = Files.walk(classes)) {
            for (Path file : compiled.filter(Files::isRegularFile).toList()) {
                zip.putNextEntry(
                        new JarEntry(classes.relativize(file).toString().replace('\\', '/')));
                zip.write(Files.readAllBytes(file));
                zip.closeEntry();
            }
        }
        return jar;
    }

    private static Path write(Path sources, String name, String text) throws IOException {
        Path file = sources.resolve(name + ".java");
        Files.writeString(file, text, StandardCharsets.UTF_8);
        return file;
    }

    @Test
    void aLibraryOfThePluginMayLoadItsOwnClassesWhileItRegisters(@TempDir Path tmp)
            throws Exception {
        Path jar = pluginJar(tmp);
        PluginMeta meta = new PluginDescriptionFile("P", "1", "fixture.Main");

        List<Path> paths =
                PluginLoaderRunner.run(
                        "fixture.Loader",
                        jar,
                        getClass().getClassLoader(),
                        PluginLoaderRunner.context(meta, tmp.resolve("data"), jar));

        assertThat(paths).containsExactly(Path.of("second-was-loaded.jar"));
    }

    private static Path jarOf(Path dir, String name, String source) throws IOException {
        Path sources = Files.createDirectories(dir.resolve("src2"));
        Path classes = Files.createDirectories(dir.resolve("classes2"));
        Path file = write(sources, name, source);
        assertThat(
                        ToolProvider.getSystemJavaCompiler()
                                .run(
                                        null,
                                        null,
                                        null,
                                        "-d",
                                        classes.toString(),
                                        "-cp",
                                        System.getProperty("java.class.path"),
                                        file.toString()))
                .isZero();
        Path jar = dir.resolve(name + ".jar");
        try (OutputStream out = Files.newOutputStream(jar);
                JarOutputStream zip = new JarOutputStream(out);
                var compiled = Files.walk(classes)) {
            for (Path c : compiled.filter(Files::isRegularFile).toList()) {
                zip.putNextEntry(new JarEntry(classes.relativize(c).toString().replace('\\', '/')));
                zip.write(Files.readAllBytes(c));
                zip.closeEntry();
            }
        }
        return jar;
    }

    @Test
    void aLoaderThatThrowsFailsTheRunWithItsOwnException(@TempDir Path tmp) throws Exception {
        Path jar =
                jarOf(
                        tmp,
                        "Boom",
                        """
                        package fixture;
                        public final class Boom implements io.papermc.paper.plugin.loader.PluginLoader {
                            public void classloader(io.papermc.paper.plugin.loader.PluginClasspathBuilder b) {
                                throw new IllegalStateException("loader exploded");
                            }
                        }
                        """);
        PluginMeta meta = new PluginDescriptionFile("P", "1", "fixture.Main");

        org.assertj.core.api.Assertions.assertThatThrownBy(() ->
                        PluginLoaderRunner.run(
                                "fixture.Boom",
                                jar,
                                getClass().getClassLoader(),
                                PluginLoaderRunner.context(meta, tmp, jar)))
                .isInstanceOf(IllegalStateException.class)
                .hasMessage("loader exploded");
    }

    @Test
    void aClassThatIsNotAPluginLoaderIsRefused(@TempDir Path tmp) throws Exception {
        Path jar = jarOf(tmp, "NotALoader", "package fixture; public final class NotALoader {}");
        PluginMeta meta = new PluginDescriptionFile("P", "1", "fixture.Main");

        org.assertj.core.api.Assertions.assertThatThrownBy(() ->
                        PluginLoaderRunner.run(
                                "fixture.NotALoader",
                                jar,
                                getClass().getClassLoader(),
                                PluginLoaderRunner.context(meta, tmp, jar)))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("does not implement");
    }
}
