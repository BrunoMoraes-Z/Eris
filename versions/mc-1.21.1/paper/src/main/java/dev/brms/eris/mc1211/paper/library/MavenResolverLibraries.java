// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.paper.library;

import dev.brms.eris.plugin.loader.LibraryRepository;
import dev.brms.eris.plugin.loader.LibraryResolutionException;
import dev.brms.eris.plugin.loader.PluginLibraries;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import org.eclipse.aether.artifact.DefaultArtifact;
import org.eclipse.aether.graph.Dependency;
import org.eclipse.aether.repository.RemoteRepository;

/**
 * The {@link PluginLibraries} of the Paper binding: the {@code libraries:} of {@code plugin.yml},
 * resolved the way Paper 1.21.1's {@code LibraryLoader} does (Maven Central, transitive, checksums
 * enforced), into Eris's own cache. The resolver is created on the first call, so nothing of Maven
 * is loaded for a plugin that declares no libraries.
 */
public final class MavenResolverLibraries implements PluginLibraries {

    @Override
    public List<Path> resolve(
            String plugin, List<String> coordinates, List<LibraryRepository> repositories)
            throws LibraryResolutionException {
        List<Dependency> dependencies = new ArrayList<>();
        for (String coordinate : coordinates) {
            try {
                dependencies.add(new Dependency(new DefaultArtifact(coordinate), null));
            } catch (IllegalArgumentException e) {
                throw new LibraryResolutionException("Error resolving libraries", e);
            }
        }
        List<RemoteRepository> remotes = new ArrayList<>();
        for (LibraryRepository repository :
                repositories.isEmpty() ? List.of(LibraryRepository.central()) : repositories) {
            remotes.add(
                    new RemoteRepository.Builder(repository.id(), "default", repository.url())
                            .build());
        }
        return LibrarySupport.resolver().resolve(dependencies, remotes, "SpigotLibraryLoader");
    }
}
