// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.bootstrap.core;

import java.util.Optional;

/**
 * The bootstrap's view of {@code eris.toml}. Only the keys the bootstrap needs are read; the
 * platform reads the others. A missing file means the defaults and is never created.
 *
 * @param sparkEnabled {@code [spark] enabled}: offer the bundled spark profiler (ADR-021)
 * @param remapSpigot {@code [plugins] remap-spigot}: remap Spigot-mapped plugins, which needs the
 *     Paper mappings (ADR-017); {@code false} means the bootstrap never fetches them
 * @param remapSpigotPaperJar {@code [plugins] remap-spigot-paper-jar}: a local Paper jar to read
 *     the mappings from instead of downloading them, as written (relative paths are relative to the
 *     server directory)
 */
public record ErisSettings(
        boolean sparkEnabled, boolean remapSpigot, Optional<String> remapSpigotPaperJar) {

    public ErisSettings {
        remapSpigotPaperJar = remapSpigotPaperJar.filter(path -> !path.isBlank());
    }

    /** Settings with the Spigot remapper at its defaults. */
    public ErisSettings(boolean sparkEnabled) {
        this(sparkEnabled, true, Optional.empty());
    }

    /** The settings of a server without {@code eris.toml}. */
    public static ErisSettings defaults() {
        return new ErisSettings(true, true, Optional.empty());
    }

    /**
     * Reads {@code [spark] enabled}, {@code [plugins] remap-spigot} and {@code [plugins]
     * remap-spigot-paper-jar} from the text of {@code eris.toml}. Other tables and keys are
     * ignored; comments and blank lines are skipped.
     *
     * @throws ErisException.UsageError if a boolean key is present but is not a boolean, or the jar
     *     path is not a string
     */
    public static ErisSettings parse(String toml) {
        boolean spark = defaults().sparkEnabled();
        boolean remap = defaults().remapSpigot();
        Optional<String> paperJar = Optional.empty();
        String table = "";
        for (String raw : toml.split("\\R")) {
            String line = TomlLines.stripComment(raw).strip();
            if (line.isEmpty()) {
                continue;
            }
            if (line.startsWith("[")) {
                table = line.replaceAll("^\\[+\\s*|\\s*\\]+$", "");
                continue;
            }
            int eq = line.indexOf('=');
            if (eq < 0) {
                continue;
            }
            String key = line.substring(0, eq).strip();
            String value = line.substring(eq + 1).strip();
            if (table.equals("spark") && key.equals("enabled")) {
                spark = bool("[spark] enabled", value);
            } else if (table.equals("plugins") && key.equals("remap-spigot")) {
                remap = bool("[plugins] remap-spigot", value);
            } else if (table.equals("plugins") && key.equals("remap-spigot-paper-jar")) {
                String path = TomlLines.stringValue(value);
                if (path == null) {
                    throw new ErisException.UsageError(
                            "eris.toml: [plugins] remap-spigot-paper-jar must be a string, got "
                                    + value);
                }
                paperJar = Optional.of(path);
            }
        }
        return new ErisSettings(spark, remap, paperJar);
    }

    private static boolean bool(String key, String value) {
        return switch (value) {
            case "true" -> true;
            case "false" -> false;
            default ->
                    throw new ErisException.UsageError(
                            "eris.toml: " + key + " must be true or false, got " + value);
        };
    }
}
