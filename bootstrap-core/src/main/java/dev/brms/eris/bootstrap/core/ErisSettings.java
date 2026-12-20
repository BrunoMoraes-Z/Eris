// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.bootstrap.core;

/**
 * The bootstrap's view of {@code eris.toml}. Only the keys the bootstrap needs are read; the
 * platform reads the others. A missing file means the defaults and is never created.
 *
 * @param sparkEnabled {@code [spark] enabled}: offer the bundled spark profiler (ADR-021)
 */
public record ErisSettings(boolean sparkEnabled) {

    /** The settings of a server without {@code eris.toml}. */
    public static ErisSettings defaults() {
        return new ErisSettings(true);
    }

    /**
     * Reads {@code [spark] enabled = true|false} from the text of {@code eris.toml}. Other tables
     * and keys are ignored; comments and blank lines are skipped.
     *
     * @throws ErisException.UsageError if {@code enabled} is present but is not a boolean
     */
    public static ErisSettings parse(String toml) {
        boolean spark = defaults().sparkEnabled();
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
            if (eq < 0 || !table.equals("spark")) {
                continue;
            }
            if (line.substring(0, eq).strip().equals("enabled")) {
                String value = line.substring(eq + 1).strip();
                switch (value) {
                    case "true" -> spark = true;
                    case "false" -> spark = false;
                    default ->
                            throw new ErisException.UsageError(
                                    "eris.toml: [spark] enabled must be true or false, got "
                                            + value);
                }
            }
        }
        return new ErisSettings(spark);
    }
}
