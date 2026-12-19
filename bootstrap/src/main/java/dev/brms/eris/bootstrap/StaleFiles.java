// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.bootstrap;

import dev.brms.eris.bootstrap.core.PinnedComponent;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.stream.Stream;

/** Removes the partial files an interrupted earlier run can leave behind. */
final class StaleFiles {

    private static final List<String> SUFFIXES = List.of(".part", ".tmp", ".eris-tmp");

    private StaleFiles() {}

    /** Cleans the cache directory and the temp files next to the given placed components. */
    static void clean(ServerDirectory server, List<PinnedComponent> placed) {
        Path cache = server.cacheDir();
        if (Files.isDirectory(cache)) {
            try (Stream<Path> files = Files.walk(cache)) {
                files.filter(Files::isRegularFile)
                        .filter(StaleFiles::isStale)
                        .forEach(StaleFiles::delete);
            } catch (IOException e) {
                // Best effort: a stale file only wastes disk space.
            }
        }
        for (PinnedComponent component : placed) {
            Path target = server.resolve(component.relativePath());
            for (String suffix : SUFFIXES) {
                delete(target.resolveSibling(target.getFileName() + suffix));
            }
        }
    }

    private static boolean isStale(Path file) {
        String name = file.getFileName().toString();
        return SUFFIXES.stream().anyMatch(name::endsWith);
    }

    private static void delete(Path file) {
        try {
            Files.deleteIfExists(file);
        } catch (IOException ignored) {
            // Best effort.
        }
    }
}
