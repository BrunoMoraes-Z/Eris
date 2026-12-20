// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.bootstrap;

import dev.brms.eris.bootstrap.core.ModsFolder;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;
import java.util.Optional;
import java.util.stream.Stream;
import java.util.zip.ZipEntry;
import java.util.zip.ZipFile;

/**
 * The real {@link ModsFolder}: a directory on disk. It takes the same files as FML's {@code
 * ModsFolderLocator} (FancyModLoader {@code 1.21.1}): regular entries directly inside the folder
 * whose lower-cased name ends in {@code .jar}, sorted by lower-cased name.
 */
final class DirectoryModsFolder implements ModsFolder {

    private final Path directory;

    DirectoryModsFolder(Path directory) {
        this.directory = directory;
    }

    @Override
    public List<String> jarNames() throws IOException {
        if (!Files.isDirectory(directory)) {
            return List.of();
        }
        try (Stream<Path> files = Files.list(directory)) {
            return files.filter(Files::isRegularFile)
                    .map(path -> path.getFileName().toString())
                    .filter(name -> name.toLowerCase(Locale.ROOT).endsWith(".jar"))
                    .sorted(Comparator.comparing(name -> name.toLowerCase(Locale.ROOT)))
                    .toList();
        }
    }

    @Override
    public Optional<String> readText(String jarName, String entry) throws IOException {
        try (ZipFile zip = new ZipFile(directory.resolve(jarName).toFile())) {
            ZipEntry found = zip.getEntry(entry);
            if (found == null || found.isDirectory()) {
                return Optional.empty();
            }
            try (InputStream in = zip.getInputStream(found)) {
                return Optional.of(new String(in.readAllBytes(), StandardCharsets.UTF_8));
            }
        }
    }
}
