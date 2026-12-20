// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.fixture.loaderuser;

import io.papermc.paper.plugin.loader.PluginClasspathBuilder;
import io.papermc.paper.plugin.loader.PluginLoader;
import io.papermc.paper.plugin.loader.library.impl.JarLibrary;
import io.papermc.paper.plugin.loader.library.impl.MavenLibraryResolver;
import java.io.IOException;
import java.io.InputStream;
import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import org.eclipse.aether.artifact.DefaultArtifact;
import org.eclipse.aether.graph.Dependency;
import org.eclipse.aether.repository.RemoteRepository;

/**
 * Fixture (ADR-026): a {@code paper-plugin.yml} loader that adds a Maven library from the local
 * test repository (the URL is the system property {@code eris.fixture.repo}, else the first line of
 * {@code fixture-repo-url.txt} in the server directory, which the system tests write) and a jar
 * bundled in the plugin with {@code JarLibrary}.
 */
public final class FixtureLoader implements PluginLoader {

    @Override
    public void classloader(PluginClasspathBuilder builder) {
        try {
            String url = System.getProperty("eris.fixture.repo");
            if (url == null) {
                url = Files.readString(Path.of("fixture-repo-url.txt")).trim();
            }
            MavenLibraryResolver resolver = new MavenLibraryResolver();
            resolver.addRepository(new RemoteRepository.Builder("fixture", "default", url).build());
            resolver.addDependency(
                    new Dependency(
                            new DefaultArtifact("dev.brms.eris.test:fixture-lib:1.0"), null));
            builder.addLibrary(resolver);

            Path data = builder.getContext().getDataDirectory();
            Files.createDirectories(data);
            Path bundled = data.resolve("bundled.jar");
            try (InputStream in = getClass().getResourceAsStream("/bundled/bundled.jar")) {
                Files.copy(in, bundled, StandardCopyOption.REPLACE_EXISTING);
            }
            builder.addLibrary(new JarLibrary(bundled));
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }
}
