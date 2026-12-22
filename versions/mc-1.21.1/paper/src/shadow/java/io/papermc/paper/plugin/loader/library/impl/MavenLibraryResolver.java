// SPDX-License-Identifier: GPL-3.0-only

package io.papermc.paper.plugin.loader.library.impl;

// Derived from PaperMC/Paper paper-api
// io/papermc/paper/plugin/loader/library/impl/MavenLibraryResolver.java @ 3cb8529 (ver/1.21.1),
// GPL-3.0; modified for Eris. It was rebuilt from the published class (bytecode, not source) of
// paper-api 1.21.1-R0.1-SNAPSHOT build 128, the jar Paper build 133 (commit 3cb8529) ships.

import dev.brms.eris.mc1211.paper.library.LibrarySupport;
import dev.brms.eris.plugin.loader.LibraryResolutionException;
import io.papermc.paper.plugin.loader.library.ClassPathLibrary;
import io.papermc.paper.plugin.loader.library.LibraryLoadingException;
import io.papermc.paper.plugin.loader.library.LibraryStore;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import org.eclipse.aether.graph.Dependency;
import org.eclipse.aether.repository.RemoteRepository;
import org.jspecify.annotations.NullMarked;

/**
 * Eris's {@code MavenLibraryResolver}. It shadows the class of paper-api (the Paper binding's jar
 * is first on the plugin layer), because the original hard-codes {@code new
 * LocalRepository("libraries")} - the directory NeoForge's installer owns on an Eris server - and
 * cannot honour the operator's mirror, timeouts or offline switch.
 */
@NullMarked
public class MavenLibraryResolver implements ClassPathLibrary {

    private final List<RemoteRepository> repositories = new ArrayList<>();
    private final List<Dependency> dependencies = new ArrayList<>();

    public MavenLibraryResolver() {}

    public void addDependency(Dependency dependency) {
        this.dependencies.add(dependency);
    }

    public void addRepository(RemoteRepository remoteRepository) {
        this.repositories.add(remoteRepository);
    }

    @Override
    public void register(LibraryStore store) throws LibraryLoadingException {
        List<Path> jars;
        try {
            jars =
                    LibrarySupport.resolver()
                            .resolve(this.dependencies, this.repositories, "MavenLibraryResolver");
        } catch (LibraryResolutionException e) {
            throw new LibraryLoadingException("Error resolving libraries", e);
        }
        for (Path jar : jars) {
            store.addLibrary(jar);
        }
    }
}
