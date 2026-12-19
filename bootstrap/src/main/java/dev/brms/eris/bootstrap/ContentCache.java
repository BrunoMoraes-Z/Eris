// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.bootstrap;

import dev.brms.eris.bootstrap.core.PinnedComponent;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.Locale;

/** Content-addressed store under {@code .eris/cache/}: {@code <algorithm>/<hex digest>}. */
final class ContentCache {

    private final Path root;

    ContentCache(Path root) {
        this.root = root;
    }

    Path pathOf(PinnedComponent component) {
        return root.resolve(component.checksum().algorithm().name().toLowerCase(Locale.ROOT))
                .resolve(component.checksum().hex());
    }

    /** A cheap check: the entry exists and has the pinned size. Content is verified when used. */
    boolean has(PinnedComponent component) {
        Path path = pathOf(component);
        try {
            return Files.isRegularFile(path) && Files.size(path) == component.size();
        } catch (IOException e) {
            return false;
        }
    }

    /** A fresh temporary file inside the cache (same file system, so the move is atomic). */
    Path newTempFile() {
        try {
            Files.createDirectories(root);
            return Files.createTempFile(root, "download-", ".part");
        } catch (IOException e) {
            throw new UncheckedIOException("Cannot create a temporary file in " + root, e);
        }
    }

    /** Moves an already verified file into its slot. */
    void store(PinnedComponent component, Path verified) {
        Path target = pathOf(component);
        try {
            Files.createDirectories(target.getParent());
            Files.move(
                    verified,
                    target,
                    StandardCopyOption.REPLACE_EXISTING,
                    StandardCopyOption.ATOMIC_MOVE);
        } catch (IOException e) {
            throw new UncheckedIOException("Cannot store " + target, e);
        }
    }

    void evict(PinnedComponent component) {
        try {
            Files.deleteIfExists(pathOf(component));
        } catch (IOException e) {
            throw new UncheckedIOException("Cannot delete " + pathOf(component), e);
        }
    }
}
