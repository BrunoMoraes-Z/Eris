// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.bootstrap.core;

import dev.brms.eris.meta.config.ErisConfigDefaults;
import dev.brms.eris.meta.config.ErisConfigFile;
import java.util.Optional;

/**
 * The bootstrap's view of {@code eris.toml} (ADR-032). Only the keys the bootstrap needs are read;
 * the platform and the Paper binding read the others. A missing file means the defaults.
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
        this(sparkEnabled, ErisConfigDefaults.REMAP_SPIGOT, Optional.empty());
    }

    /** The settings of a server without {@code eris.toml}. */
    public static ErisSettings defaults() {
        return new ErisSettings(
                ErisConfigDefaults.SPARK_ENABLED,
                ErisConfigDefaults.REMAP_SPIGOT,
                Optional.of(ErisConfigDefaults.REMAP_SPIGOT_PAPER_JAR));
    }

    /**
     * Reads the bootstrap's keys from the text of {@code eris.toml}. Other tables and keys are
     * ignored; comments and blank lines are skipped.
     *
     * @throws ErisException.UsageError if a key is present but has the wrong type
     */
    public static ErisSettings parse(String toml) {
        return from(ErisConfigFile.parse(toml));
    }

    /**
     * Reads {@code [spark] enabled}, {@code [plugins] remap-spigot} and {@code [plugins]
     * remap-spigot-paper-jar}.
     *
     * @throws ErisException.UsageError if a boolean key is present but is not a boolean, or the jar
     *     path is not a string
     */
    public static ErisSettings from(ErisConfigFile config) {
        try {
            return new ErisSettings(
                    config.getBoolean(ErisConfigDefaults.SPARK, "enabled")
                            .orElse(ErisConfigDefaults.SPARK_ENABLED),
                    config.getBoolean(ErisConfigDefaults.PLUGINS, "remap-spigot")
                            .orElse(ErisConfigDefaults.REMAP_SPIGOT),
                    config.getString(ErisConfigDefaults.PLUGINS, "remap-spigot-paper-jar"));
        } catch (ErisConfigFile.TypeMismatch e) {
            throw new ErisException.UsageError("eris.toml: " + e.getMessage());
        }
    }
}
