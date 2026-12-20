// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.fixture.loaderfail;

import io.papermc.paper.plugin.loader.PluginClasspathBuilder;
import io.papermc.paper.plugin.loader.PluginLoader;
import io.papermc.paper.plugin.loader.library.impl.MavenLibraryResolver;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.nio.file.Path;
import org.eclipse.aether.artifact.DefaultArtifact;
import org.eclipse.aether.graph.Dependency;
import org.eclipse.aether.repository.RemoteRepository;

/**
 * Fixture (ADR-026): a loader asking for an artifact whose published checksum is wrong, so the
 * resolution fails under the {@code fail} checksum policy on both servers.
 */
public final class FailLoader implements PluginLoader {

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
                            new DefaultArtifact("dev.brms.eris.test:fixture-bad:1.0"), null));
            builder.addLibrary(resolver);
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }
}
