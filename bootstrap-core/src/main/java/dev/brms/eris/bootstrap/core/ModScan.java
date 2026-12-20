// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.bootstrap.core;

import java.io.IOException;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Finds out, by content and not by file name, whether a mod id is already provided by a jar in
 * {@code mods/} (ADR-021 step-aside rule), including a jar nested through JarInJar. Pure logic over
 * the {@link ModsFolder} port.
 *
 * <p>Fail-safe: anything unexpected (an unreadable jar, an oversized entry, a hostile archive, any
 * {@link Error}) makes the scan {@link Result.Failed}, which the caller turns into "no bundled
 * copy"; nothing escapes as an exception. TOML is read line by line without a parser; multi-line
 * strings are skipped as a whole, so their content can never pose as a header or a key.
 */
public final class ModScan {

    /** The descriptor names FML 21.1 reads, newest first. */
    static final List<String> DESCRIPTORS =
            List.of("META-INF/neoforge.mods.toml", "META-INF/mods.toml");

    /** Nested jars are followed this deep (a jar in a jar in a jar is not looked at). */
    private static final int MAX_DEPTH = 2;

    /** At most this many nested jars are opened per level. */
    private static final int MAX_NESTED = 64;

    private static final Pattern NESTED_PATH = Pattern.compile("\"path\"\\s*:\\s*\"([^\"]+)\"");

    private ModScan() {}

    /** The outcome of a scan. */
    public sealed interface Result {
        /** A jar declares the mod id. */
        record Found(String file, String version) implements Result {}

        /** No readable jar declares the mod id. */
        record NotFound() implements Result {}

        /** A jar could not be read, so absence cannot be proven. */
        record Failed(String file, String reason) implements Result {}
    }

    /** One {@code [[mods]]} entry. */
    record ModEntry(String modId, String version) {}

    /**
     * Scans every jar. A jar that declares the id wins over a failure of another jar: presence is
     * proven, so the caller does not need the unreadable one.
     */
    public static Result find(ModsFolder folder, String modId) {
        List<String> names;
        try {
            names = folder.jarNames();
        } catch (IOException | RuntimeException | Error e) {
            return new Result.Failed("mods/", String.valueOf(e));
        }
        Result.Failed failure = null;
        for (String name : names) {
            try {
                Optional<String> version = versionOf(folder, name, modId);
                if (version.isPresent()) {
                    return new Result.Found(name, version.get());
                }
            } catch (IOException | RuntimeException | Error e) {
                if (failure == null) {
                    failure = new Result.Failed(name, String.valueOf(e));
                }
            }
        }
        return failure != null ? failure : new Result.NotFound();
    }

    private static Optional<String> versionOf(ModsFolder folder, String jar, String modId)
            throws IOException {
        Optional<String> own = versionIn(folder, jar, List.of(), modId);
        return own.isPresent() ? own : nestedVersion(folder, jar, List.of(), modId);
    }

    /** JarInJar: {@code META-INF/jarjar/metadata.json} lists the nested jars by entry path. */
    private static Optional<String> nestedVersion(
            ModsFolder folder, String jar, List<String> path, String modId) throws IOException {
        if (path.size() >= MAX_DEPTH) {
            return Optional.empty();
        }
        Optional<String> metadata = folder.readText(jar, path, "META-INF/jarjar/metadata.json");
        if (metadata.isEmpty()) {
            return Optional.empty();
        }
        Matcher paths = NESTED_PATH.matcher(metadata.get());
        int opened = 0;
        while (paths.find() && opened++ < MAX_NESTED) {
            List<String> inner = new ArrayList<>(path);
            inner.add(paths.group(1));
            Optional<String> version = versionIn(folder, jar, inner, modId);
            if (version.isPresent()) {
                return Optional.of(version.get() + " nested as " + String.join("!", inner));
            }
            version = nestedVersion(folder, jar, inner, modId);
            if (version.isPresent()) {
                return version;
            }
        }
        return Optional.empty();
    }

    private static Optional<String> versionIn(
            ModsFolder folder, String jar, List<String> path, String modId) throws IOException {
        for (String descriptor : DESCRIPTORS) {
            Optional<String> toml = folder.readText(jar, path, descriptor);
            if (toml.isEmpty()) {
                continue;
            }
            for (ModEntry entry : modEntries(toml.get())) {
                if (entry.modId().equals(modId)) {
                    String version = entry.version();
                    if (version == null || version.startsWith("${")) {
                        version = manifestVersion(folder, jar, path).orElse("unknown");
                    }
                    return Optional.of(version);
                }
            }
        }
        return Optional.empty();
    }

    private static Optional<String> manifestVersion(
            ModsFolder folder, String jar, List<String> path) throws IOException {
        Optional<String> manifest = folder.readText(jar, path, "META-INF/MANIFEST.MF");
        if (manifest.isEmpty()) {
            return Optional.empty();
        }
        for (String line : manifest.get().split("\\R")) {
            if (line.startsWith("Implementation-Version:")) {
                return Optional.of(line.substring("Implementation-Version:".length()).strip());
            }
        }
        return Optional.empty();
    }

    /** The {@code [[mods]]} entries of a {@code neoforge.mods.toml} text. */
    static List<ModEntry> modEntries(String toml) {
        List<ModEntry> entries = new ArrayList<>();
        boolean inMods = false;
        String modId = null;
        String version = null;
        String open = null; // the delimiter of a multi-line string that is still open
        for (String raw : toml.split("\\R")) {
            if (open != null) {
                // Inside a multi-line string nothing is a header or a key.
                if (raw.contains(open)) {
                    open = null;
                }
                continue;
            }
            String line = TomlLines.stripComment(raw).strip();
            open = opening(line);
            if (line.isEmpty() || open != null) {
                continue; // a key whose value opens a multi-line string is never modId or version
            }
            if (line.startsWith("[")) {
                if (inMods && modId != null) {
                    entries.add(new ModEntry(modId, version));
                }
                inMods = line.replace(" ", "").equals("[[mods]]");
                modId = null;
                version = null;
                continue;
            }
            int eq = line.indexOf('=');
            if (!inMods || eq < 0) {
                continue;
            }
            String key = line.substring(0, eq).strip();
            if (key.equals("modId")) {
                modId = TomlLines.stringValue(line.substring(eq + 1));
            } else if (key.equals("version")) {
                version = TomlLines.stringValue(line.substring(eq + 1));
            }
        }
        if (inMods && modId != null) {
            entries.add(new ModEntry(modId, version));
        }
        return entries;
    }

    /** The delimiter of a multi-line string that this line opens and does not close, or null. */
    private static String opening(String line) {
        for (String delimiter : new String[] {"\"\"\"", "'''"}) {
            int first = line.indexOf(delimiter);
            if (first >= 0 && line.indexOf(delimiter, first + 3) < 0) {
                return delimiter;
            }
        }
        return null;
    }
}
