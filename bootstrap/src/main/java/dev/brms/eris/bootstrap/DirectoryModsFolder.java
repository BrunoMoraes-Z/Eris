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
import java.util.zip.ZipInputStream;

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
    public Optional<String> readText(String jarName, List<String> nested, String entry)
            throws IOException {
        try (ZipFile zip = new ZipFile(directory.resolve(jarName).toFile())) {
            if (nested.isEmpty()) {
                ZipEntry found = zip.getEntry(entry);
                if (found == null || found.isDirectory()) {
                    return Optional.empty();
                }
                try (InputStream in = zip.getInputStream(found)) {
                    return Optional.of(text(in, entry));
                }
            }
            ZipEntry first = zip.getEntry(nested.get(0));
            if (first == null || first.isDirectory()) {
                return Optional.empty();
            }
            try (InputStream in = zip.getInputStream(first)) {
                return readNested(in, nested, 1, entry);
            }
        }
    }

    /** Opens the nested jar {@code nested[index - 1]} from {@code in} and goes one level deeper. */
    private static Optional<String> readNested(
            InputStream in, List<String> nested, int index, String entry) throws IOException {
        byte[] jar = bounded(in, ModsFolder.MAX_NESTED_JAR_BYTES, nested.get(index - 1));
        try (ZipInputStream zip = new ZipInputStream(new java.io.ByteArrayInputStream(jar))) {
            String wanted = index < nested.size() ? nested.get(index) : entry;
            ZipEntry current;
            while ((current = zip.getNextEntry()) != null) {
                if (!current.isDirectory() && current.getName().equals(wanted)) {
                    return index < nested.size()
                            ? readNested(zip, nested, index + 1, entry)
                            : Optional.of(text(zip, entry));
                }
            }
            return Optional.empty();
        }
    }

    private static String text(InputStream in, String name) throws IOException {
        return new String(bounded(in, ModsFolder.MAX_ENTRY_BYTES, name), StandardCharsets.UTF_8);
    }

    /** Reads at most {@code limit} bytes; one more is an error, not an out-of-memory crash. */
    private static byte[] bounded(InputStream in, int limit, String name) throws IOException {
        byte[] bytes = in.readNBytes(limit + 1);
        if (bytes.length > limit) {
            throw new IOException(name + " is larger than " + limit + " bytes");
        }
        return bytes;
    }
}
