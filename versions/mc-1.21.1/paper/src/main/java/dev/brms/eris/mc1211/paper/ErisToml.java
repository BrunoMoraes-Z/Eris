// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.paper;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;

/** The one boolean key of {@code [plugins]} in {@code eris.toml} the binding reads itself. */
final class ErisToml {

    private ErisToml() {}

    /**
     * @param pluginsDirectory the plugins directory; {@code eris.toml} sits beside it
     * @param key a key of the {@code [plugins]} table
     * @param fallback the value for a missing file, a missing key or an unreadable file
     */
    static boolean pluginsFlag(Path pluginsDirectory, String key, boolean fallback) {
        Path root = pluginsDirectory.toAbsolutePath().getParent();
        if (root == null) {
            return fallback;
        }
        Path file = root.resolve("eris.toml");
        if (!Files.isRegularFile(file)) {
            return fallback;
        }
        try {
            String table = "";
            for (String raw : Files.readAllLines(file)) {
                String line = raw.strip();
                int hash = line.indexOf('#');
                if (hash >= 0) {
                    line = line.substring(0, hash).strip();
                }
                if (line.startsWith("[")) {
                    table = line.replaceAll("^\\[+\\s*|\\s*\\]+$", "");
                } else if (table.equals("plugins")) {
                    int eq = line.indexOf('=');
                    if (eq > 0 && line.substring(0, eq).strip().equals(key)) {
                        String value = line.substring(eq + 1).strip();
                        return value.equals("true") || (!value.equals("false") && fallback);
                    }
                }
            }
        } catch (IOException | RuntimeException unreadable) {
            // The default applies.
        }
        return fallback;
    }
}
