// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.plugin.loader;

import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.AtomicMoveNotSupportedException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.security.DigestInputStream;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.ArrayList;
import java.util.HexFormat;
import java.util.List;
import java.util.Locale;

/**
 * Extracts the plugin-layer jars that ship inside the platform jar as data files (ADR-007) to a
 * directory on disk, verifying SHA-256 hashes and writing atomically.
 *
 * <p>The index is a text resource with one line per jar: {@code <sha256 hex> <file name>}. A jar
 * already on disk with the right hash is left alone (no write on a warm boot). A jar with a wrong
 * hash is rewritten; a jar that streams out with a hash different from the index is a corrupt
 * platform and fails the extraction. Jars on disk that the index does not list are deleted, so the
 * layer is exactly what the index says.
 */
public final class LayerFiles {

    /** Opens an embedded resource by name relative to the layer directory in the platform jar. */
    @FunctionalInterface
    public interface Source {
        InputStream open(String name) throws IOException;
    }

    /** One layer jar. */
    public record Entry(String name, String sha256) {}

    private LayerFiles() {}

    /** Parses an index; blank lines and {@code #} comments are skipped. */
    public static List<Entry> parseIndex(String text) throws IOException {
        List<Entry> entries = new ArrayList<>();
        for (String line : text.split("\\R")) {
            String trimmed = line.strip();
            if (trimmed.isEmpty() || trimmed.startsWith("#")) {
                continue;
            }
            String[] parts = trimmed.split("\\s+", 2);
            if (parts.length != 2 || parts[0].length() != 64 || parts[1].contains("/")) {
                throw new IOException("Malformed plugin layer index line: " + line);
            }
            entries.add(new Entry(parts[1], parts[0].toLowerCase(Locale.ROOT)));
        }
        return entries;
    }

    /**
     * Makes {@code directory} hold exactly the indexed jars and returns their paths in index order.
     *
     * @param indexName the resource name of the index
     */
    public static List<Path> extract(Source source, String indexName, Path directory)
            throws IOException {
        List<Entry> entries;
        try (InputStream in = source.open(indexName)) {
            entries = parseIndex(new String(in.readAllBytes(), StandardCharsets.UTF_8));
        }
        Files.createDirectories(directory);
        List<Path> paths = new ArrayList<>();
        for (Entry entry : entries) {
            Path target = directory.resolve(entry.name());
            if (!(Files.isRegularFile(target) && sha256(target).equals(entry.sha256()))) {
                write(source, entry, target);
            }
            paths.add(target);
        }
        removeStale(directory, entries);
        return paths;
    }

    private static void write(Source source, Entry entry, Path target) throws IOException {
        Path temp = target.resolveSibling(entry.name() + ".eris-tmp");
        MessageDigest digest = digest();
        try (InputStream in = source.open(entry.name());
                DigestInputStream hashing = new DigestInputStream(in, digest)) {
            Files.copy(hashing, temp, StandardCopyOption.REPLACE_EXISTING);
        } catch (IOException | RuntimeException e) {
            Files.deleteIfExists(temp);
            throw e;
        }
        String actual = HexFormat.of().formatHex(digest.digest());
        if (!actual.equals(entry.sha256())) {
            Files.deleteIfExists(temp);
            throw new IOException(
                    "Embedded plugin layer jar "
                            + entry.name()
                            + " does not match its hash (expected "
                            + entry.sha256()
                            + ", got "
                            + actual
                            + ")");
        }
        try {
            Files.move(
                    temp,
                    target,
                    StandardCopyOption.ATOMIC_MOVE,
                    StandardCopyOption.REPLACE_EXISTING);
        } catch (AtomicMoveNotSupportedException e) {
            Files.move(temp, target, StandardCopyOption.REPLACE_EXISTING);
        }
    }

    private static void removeStale(Path directory, List<Entry> entries) throws IOException {
        List<String> names = entries.stream().map(Entry::name).toList();
        try (var files = Files.list(directory)) {
            for (Path file : files.toList()) {
                String name = file.getFileName().toString();
                boolean ours = name.endsWith(".jar") || name.endsWith(".eris-tmp");
                if (ours && !names.contains(name)) {
                    Files.deleteIfExists(file);
                }
            }
        }
    }

    private static String sha256(Path file) throws IOException {
        MessageDigest digest = digest();
        try (InputStream in = Files.newInputStream(file)) {
            byte[] buffer = new byte[64 * 1024];
            int read;
            while ((read = in.read(buffer)) > 0) {
                digest.update(buffer, 0, read);
            }
        }
        return HexFormat.of().formatHex(digest.digest());
    }

    private static MessageDigest digest() {
        try {
            return MessageDigest.getInstance("SHA-256");
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException(e);
        }
    }
}
