// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.bootstrap.core;

import java.io.IOException;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;

/**
 * Finds out, by content and not by file name, whether a mod id is already provided by a jar in
 * {@code mods/} (ADR-021 step-aside rule). Pure logic over the {@link ModsFolder} port.
 */
public final class ModScan {

    /** The descriptor names FML 21.1 reads, newest first. */
    static final List<String> DESCRIPTORS =
            List.of("META-INF/neoforge.mods.toml", "META-INF/mods.toml");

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
        } catch (IOException e) {
            return new Result.Failed("mods/", e.toString());
        }
        Result.Failed failure = null;
        for (String name : names) {
            try {
                Optional<String> version = versionOf(folder, name, modId);
                if (version.isPresent()) {
                    return new Result.Found(name, version.get());
                }
            } catch (IOException | RuntimeException e) {
                if (failure == null) {
                    failure = new Result.Failed(name, e.toString());
                }
            }
        }
        return failure != null ? failure : new Result.NotFound();
    }

    private static Optional<String> versionOf(ModsFolder folder, String jar, String modId)
            throws IOException {
        for (String descriptor : DESCRIPTORS) {
            Optional<String> toml = folder.readText(jar, descriptor);
            if (toml.isEmpty()) {
                continue;
            }
            for (ModEntry entry : modEntries(toml.get())) {
                if (entry.modId().equals(modId)) {
                    String version = entry.version();
                    if (version == null || version.startsWith("${")) {
                        version = manifestVersion(folder, jar).orElse("unknown");
                    }
                    return Optional.of(version);
                }
            }
        }
        return Optional.empty();
    }

    private static Optional<String> manifestVersion(ModsFolder folder, String jar)
            throws IOException {
        Optional<String> manifest = folder.readText(jar, "META-INF/MANIFEST.MF");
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
        for (String raw : toml.split("\\R")) {
            String line = TomlLines.stripComment(raw).strip();
            if (line.isEmpty()) {
                continue;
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
}
