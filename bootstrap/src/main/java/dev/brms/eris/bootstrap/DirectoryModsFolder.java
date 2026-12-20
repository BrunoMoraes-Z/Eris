// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.bootstrap;

import dev.brms.eris.bootstrap.core.ModsFolder;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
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
        return Optional.ofNullable(readTexts(jarName, nested, List.of(entry)).texts().get(entry));
    }

    @Override
    public Read readTexts(String jarName, List<String> nested, List<String> entries)
            throws IOException {
        Map<String, String> texts = new LinkedHashMap<>();
        try (ZipFile zip = new ZipFile(directory.resolve(jarName).toFile())) {
            if (nested.isEmpty()) {
                for (String entry : entries) {
                    ZipEntry found = zip.getEntry(entry);
                    if (found != null && !found.isDirectory()) {
                        try (InputStream in = zip.getInputStream(found)) {
                            texts.put(entry, text(in, entry));
                        }
                    }
                }
                return new Read(texts, 0);
            }
            ZipEntry first = zip.getEntry(nested.get(0));
            if (first == null || first.isDirectory()) {
                return new Read(texts, 0);
            }
            long[] bytes = new long[1];
            try (InputStream in = zip.getInputStream(first)) {
                collect(in, nested, 1, entries, texts, bytes);
            }
            return new Read(texts, bytes[0]);
        }
    }

    /**
     * Inflates the nested jar {@code nested[index - 1]} from {@code in} once (counted in {@code
     * bytes}) and either goes one level deeper or collects every wanted entry in one pass.
     */
    private static void collect(
            InputStream in,
            List<String> nested,
            int index,
            List<String> entries,
            Map<String, String> texts,
            long[] bytes)
            throws IOException {
        byte[] jar = bounded(in, ModsFolder.MAX_NESTED_JAR_BYTES, nested.get(index - 1));
        bytes[0] += jar.length;
        try (ZipInputStream zip = new ZipInputStream(new java.io.ByteArrayInputStream(jar))) {
            boolean deeper = index < nested.size();
            ZipEntry current;
            while ((current = zip.getNextEntry()) != null) {
                if (current.isDirectory()) {
                    continue;
                }
                if (deeper) {
                    if (current.getName().equals(nested.get(index))) {
                        collect(zip, nested, index + 1, entries, texts, bytes);
                        return;
                    }
                } else if (entries.contains(current.getName())) {
                    texts.put(current.getName(), text(zip, current.getName()));
                }
            }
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
